package no.nav.dagpenger.saksbehandling.meldekort

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.utboks.Utboks
import org.junit.jupiter.api.Test

class MeldeperiodeMigreringJobTest {
    private fun tilstandslogg(
        behandletHendelseId: String,
        behandletHendelseType: String,
    ) = OppgaveTilstandslogg(
        Tilstandsendring(
            tilstand = KLAR_TIL_BEHANDLING,
            hendelse =
                ForslagTilVedtakHendelse(
                    ident = DBTestHelper.dbTestPerson.ident,
                    behandletHendelseId = behandletHendelseId,
                    behandletHendelseType = behandletHendelseType,
                    behandlingId = UUIDv7.ny(),
                ),
        ),
    )

    @Test
    fun `Sender MeldekortPeriode-behov kun for meldekortoppgaver uten meldeperiode`() {
        DBTestHelper.withMigratedDb { ds ->
            val meldekortOppgave =
                leggTilOppgaveMedBehandlingOgSakHistorikk(
                    type = HendelseBehandler.DpBehandling.Meldekort,
                    tilstandslogg = tilstandslogg("meldekort-1", "Meldekort"),
                )
            leggTilOppgaveMedBehandlingOgSakHistorikk(
                type = HendelseBehandler.DpBehandling.Meldekort,
                tilstandslogg = tilstandslogg("meldekort-2", "Meldekort"),
                emneknagger = setOf("Meldeperiode(2026-01-05)"),
            )
            leggTilOppgaveMedBehandlingOgSakHistorikk(
                type = HendelseBehandler.DpBehandling.Søknad,
                tilstandslogg = tilstandslogg(UUIDv7.ny().toString(), "Søknad"),
            )

            val utboks = InmemoryUtboks()
            runBlocking {
                MeldeperiodeMigreringJob(
                    repository = MeldeperiodeMigreringRepository(ds),
                    transaksjoner = Transaksjoner(DatabaseSession(ds)),
                    utboks = utboks,
                ).executeJob()
            }

            utboks.sendt.map { it.first } shouldContainExactly listOf(DBTestHelper.dbTestPerson.ident)
            val melding = utboks.sendt.single().second
            melding.contains("\"MeldekortPeriode\"") shouldBe true
            melding.contains("\"meldekortId\":\"meldekort-1\"") shouldBe true
            melding.contains("\"oppgaveId\":\"${meldekortOppgave.oppgaveId}\"") shouldBe true
            melding.contains("\"behandlingId\":\"${meldekortOppgave.behandling.behandlingId}\"") shouldBe true
        }
    }

    private class InmemoryUtboks : Utboks {
        val sendt = mutableListOf<Pair<String, String>>()

        override fun send(
            key: String,
            message: String,
            ctx: Transaksjonskontekst.Aktiv,
        ) {
            sendt.add(key to message)
        }
    }
}
