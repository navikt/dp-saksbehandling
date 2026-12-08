package no.nav.dagpenger.saksbehandling.meldekort

import io.github.oshai.kotlinlogging.KLogger
import io.github.oshai.kotlinlogging.KotlinLogging
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.dagpenger.saksbehandling.Emneknagg
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.job.Job
import no.nav.dagpenger.saksbehandling.utboks.Utboks
import java.util.UUID
import javax.sql.DataSource

/**
 * Engangsjobb: sender MeldekortPeriode-behov for meldekortoppgaver som mangler Meldeperiode-emneknagg.
 * Kjører kl. 02. Fjernes manuelt etter første kjøring.
 */
internal class MeldeperiodeMigreringJob(
    private val repository: MeldeperiodeMigreringRepository,
    private val transaksjoner: Transaksjoner,
    private val utboks: Utboks,
) : Job() {
    override val jobName: String = "MeldeperiodeMigreringJob"
    override val logger: KLogger = KotlinLogging.logger {}

    override suspend fun executeJob() {
        val kandidater = repository.hentOppgaverUtenMeldeperiode()
        logger.info { "Fant ${kandidater.size} meldekortoppgaver uten meldeperiode" }

        var sendt = 0
        kandidater.forEach { kandidat ->
            runCatching {
                transaksjoner.transaksjon { ctx ->
                    utboks.send(
                        key = kandidat.ident,
                        message =
                            meldekortPeriodeBehov(
                                ident = kandidat.ident,
                                meldekortId = kandidat.meldekortId,
                                behandlingId = kandidat.behandlingId,
                                oppgaveId = kandidat.oppgaveId,
                            ),
                        ctx = ctx,
                    )
                }
            }.onSuccess { sendt++ }
                .onFailure { logger.error(it) { "Kunne ikke sende MeldekortPeriode-behov for oppgave ${kandidat.oppgaveId}" } }
        }
        logger.info { "Sendte MeldekortPeriode-behov for $sendt av ${kandidater.size} meldekortoppgaver" }
    }
}

internal data class MeldeperiodeKandidat(
    val oppgaveId: UUID,
    val behandlingId: UUID,
    val ident: String,
    val meldekortId: String,
)

internal class MeldeperiodeMigreringRepository(
    private val ds: DataSource,
) {
    fun hentOppgaverUtenMeldeperiode(): List<MeldeperiodeKandidat> =
        sessionOf(ds).use { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT DISTINCT ON (oppg.id)
                               oppg.id                                  AS oppgave_id,
                               beha.id                                  AS behandling_id,
                               pers.ident                               AS ident,
                               logg.hendelse ->> 'behandletHendelseId'  AS meldekort_id
                        FROM   oppgave_v1 oppg
                        JOIN   behandling_v1 beha ON beha.id = oppg.behandling_id
                        JOIN   person_v1 pers     ON pers.id = beha.person_id
                        JOIN   oppgave_tilstand_logg_v1 logg ON logg.oppgave_id = oppg.id
                        WHERE  beha.utlost_av = 'MELDEKORT'
                        AND    logg.hendelse_type IN ('ForslagTilVedtakHendelse', 'VedtakFattetHendelse')
                        AND    logg.hendelse ->> 'behandletHendelseId' IS NOT NULL
                        AND    NOT EXISTS (
                                   SELECT 1
                                   FROM   emneknagg_v1 emne
                                   WHERE  emne.oppgave_id = oppg.id
                                   AND    emne.emneknagg LIKE :prefiks
                               )
                        ORDER BY oppg.id, logg.tidspunkt DESC
                        """.trimIndent(),
                    paramMap = mapOf("prefiks" to "${Emneknagg.Meldeperiode.PREFIKS}(%"),
                ).map { row ->
                    MeldeperiodeKandidat(
                        oppgaveId = row.uuid("oppgave_id"),
                        behandlingId = row.uuid("behandling_id"),
                        ident = row.string("ident"),
                        meldekortId = row.string("meldekort_id"),
                    )
                }.asList,
            )
        }
}
