package no.nav.dagpenger.saksbehandling.db.oppgave

import io.github.oshai.kotlinlogging.KotlinLogging
import kotliquery.Row
import kotliquery.queryOf
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.Arbeidsnotatversjon
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Notat
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Avbrutt
import no.nav.dagpenger.saksbehandling.Oppgave.AvbruttMaskinelt
import no.nav.dagpenger.saksbehandling.Oppgave.AvventerLåsAvBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.AvventerOpplåsingAvBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.FerdigBehandlet
import no.nav.dagpenger.saksbehandling.Oppgave.KlarTilBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.KlarTilKontroll
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde
import no.nav.dagpenger.saksbehandling.Oppgave.Opprettet
import no.nav.dagpenger.saksbehandling.Oppgave.PåVent
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT_MASKINELT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVVENTER_LÅS_AV_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVVENTER_OPPLÅSING_AV_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.OPPRETTET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.PAA_VENT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.UgyldigTilstandException
import no.nav.dagpenger.saksbehandling.Oppgave.UnderBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.UnderKontroll
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.PostgresUnitOfWork
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.oppgave.Periode.Companion.UBEGRENSET_PERIODE
import no.nav.dagpenger.saksbehandling.db.person.PostgresPersonRepository
import no.nav.dagpenger.saksbehandling.erDatertEmneknagg
import no.nav.dagpenger.saksbehandling.hendelser.Hendelse
import no.nav.dagpenger.saksbehandling.hendelser.NesteOppgaveHendelse
import no.nav.dagpenger.saksbehandling.serder.rehydrerHendelse
import no.nav.dagpenger.saksbehandling.serder.tilJson
import org.postgresql.util.PGobject
import java.sql.SQLException
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration

private val logger = KotlinLogging.logger {}
private val sikkerlogger = KotlinLogging.logger("tjenestekall")

//language=PostgreSQL
private val oppgaveSelect =
    """
    SELECT  beha.person_id AS person_id,
            oppg.id AS oppgave_id,
            oppg.tilstand,
            oppg.opprettet AS oppgave_opprettet,
            oppg.behandling_id,
            oppg.behandler_ident,
            oppg.siste_saksbehandler_ident,
            oppg.siste_beslutter_ident,
            oppg.utsatt_til,
            oppg.melding_om_vedtak_kilde,
            oppg.kontrollert_brev,
            beha.opprettet AS behandling_opprettet,
            beha.utlost_av,
            hend.hendelse_type AS hendelse_type,
            hend.hendelse_data AS hendelse_data
    """.trimIndent()

//language=PostgreSQL
private val oppgaveFromBasic =
    """
    FROM        oppgave_v1 oppg
    JOIN        behandling_v1 beha ON beha.id = oppg.behandling_id
    JOIN        person_v1     pers ON pers.id = beha.person_id
    LEFT JOIN   hendelse_v1   hend ON hend.behandling_id = beha.id
    """.trimIndent()

class PostgresOppgaveRepository(
    private val databaseSession: DatabaseSession,
) : OppgaveRepository {
    private val personRepository = PostgresPersonRepository(databaseSession)

    override fun tildelOgHentNesteOppgave(
        nesteOppgaveHendelse: NesteOppgaveHendelse,
        filter: TildelNesteOppgaveFilter,
    ): Oppgave? =
        tildelNesteOppgave(nesteOppgaveHendelse, filter)?.let {
            hentOppgave(it)
        }

    private fun tildelNesteOppgave(
        nesteOppgaveHendelse: NesteOppgaveHendelse,
        filter: TildelNesteOppgaveFilter,
    ): UUID? =
        databaseSession.transaction {
            val tillatteGraderinger = filter.adressebeskyttelseTilganger.joinToString { "'$it'" }
            val utløstAvTyperAsText = filter.utløstAvTyper.joinToString { "'${it.name}'" }
            val tilstanderAsText = filter.tilstander.joinToString { "'$it'" }
            val ekskluderEmneknaggerAsText = filter.ekskluderEmneknagger.joinToString { "'$it'" }
            val utløstAvTypeClause =
                if (filter.utløstAvTyper.isNotEmpty()) {
                    " AND beha.utlost_av IN ($utløstAvTyperAsText) "
                } else {
                    ""
                }
            val tilstandClause =
                if (filter.tilstander.isNotEmpty()) {
                    " AND oppg.tilstand IN ($tilstanderAsText) "
                } else {
                    ""
                }

            // language=SQL
            val emneknaggClause =
                when {
                    filter.emneknaggGruppertPerKategori.isNotEmpty() -> {
                        // AND mellom kategorier, OR innenfor samme kategori
                        val categoryConditions =
                            filter.emneknaggGruppertPerKategori.map { (_, emneknagger) ->
                                val emneknaggList = emneknagger.joinToString { "'$it'" }
                                """
                                AND EXISTS(
                                    SELECT 1
                                    FROM   emneknagg_v1 emne
                                    WHERE  emne.oppgave_id = oppg.id
                                    AND    emne.emneknagg IN ($emneknaggList)
                                )
                                """.trimIndent()
                            }
                        categoryConditions.joinToString(" ")
                    }

                    else -> {
                        ""
                    }
                }

            // language=SQL
            val ekskluderEmneknaggerClause =
                when {
                    filter.ekskluderEmneknagger.isNotEmpty() -> {
                        """
                        AND NOT EXISTS(
                                SELECT 1
                                FROM   emneknagg_v1 emne
                                WHERE  emne.oppgave_id = oppg.id
                                AND    emne.emneknagg IN ($ekskluderEmneknaggerAsText)
                            )
                        """.trimIndent()
                    }

                    else -> {
                        ""
                    }
                }

            //language=PostgreSQL
            val harDpSakClause =
                if (filter.harDpSak) {
                    """
                    AND EXISTS(
                        SELECT 1
                        FROM        sak_v2 sak
                        LEFT JOIN   nodbremset_person_v1 nod on nod.person_id = sak.person_id
                        WHERE       sak.person_id = pers.id
                        AND         sak.er_dp_sak
                        AND         nod.person_id IS NULL
                        )
                    """.trimIndent()
                } else {
                    ""
                }

            val orderBy = filter.sorteringsfelt.orderByClause(filter.sortering)

            //language=PostgreSQL
            val sendtTilKontrollSelect =
                if (filter.sorteringsfelt == TildelNesteOppgaveFilter.Sorteringsfelt.SENDT_TIL_KONTROLL) {
                    """
                    , kont.tidspunkt AS sendt_til_kontroll
                    """.trimIndent()
                } else {
                    """ 
                    , null AS sendt_til_kontroll 
                    """.trimIndent()
                }
            //language=PostgreSQL
            val sendtTilKontrollFrom =
                if (filter.sorteringsfelt == TildelNesteOppgaveFilter.Sorteringsfelt.SENDT_TIL_KONTROLL) {
                    """
                    LEFT JOIN oppgave_tilstand_logg_v1 kont ON kont.id = 
                        (   SELECT logg2.id
                            FROM   oppgave_tilstand_logg_v1 logg2
                            WHERE  logg2.oppgave_id = oppg.id
                            AND    logg2.tilstand = 'KLAR_TIL_KONTROLL'
                            AND    logg2.hendelse_type = 'SendTilKontrollHendelse'
                            AND    logg2.tidspunkt = 
                            (   SELECT MIN(logg3.tidspunkt)
                                FROM   oppgave_tilstand_logg_v1 logg3
                                WHERE  logg3.oppgave_id = oppg.id
                                AND    logg3.tilstand = 'KLAR_TIL_KONTROLL'
                                AND    logg3.hendelse_type = 'SendTilKontrollHendelse'
                            )
                        )
                    """.trimIndent()
                } else {
                    ""
                }

            // Oppdaterer behandler_ident og tilstand avhengig av om oppgaven som hentes som neste er klar til
            // behandling eller klar til kontroll. Pålogget saksbehandler må ha rettighet til aktuell oppgave.
            // Det sjekkes derfor mot tilganger i utplukket.

            // language=SQL
            val withStatement =
                """
                WITH neste_oppgave AS ( WITH alle_oppgaver AS (
                """.trimIndent()

            // language=SQL
            val selectKlarTilBehandlingOppgaver =
                """
                    SELECT      oppg.*
                              , beha.utlost_av
                              , tilb.totalt_feilutbetalt_belop
                              , pers.ident
                              , null AS sendt_til_kontroll
                    FROM        oppgave_v1    oppg
                    JOIN        behandling_v1 beha ON beha.id = oppg.behandling_id
                    JOIN        person_v1     pers ON pers.id = beha.person_id
                    LEFT JOIN   tilbakekreving_v1 tilb ON tilb.id = beha.id
                    WHERE       oppg.tilstand = 'KLAR_TIL_BEHANDLING'
                    AND         oppg.behandler_ident IS NULL
                    AND         oppg.opprettet >= :fom
                    AND         oppg.opprettet <  :tom_pluss_1_dag
                    AND       ( NOT pers.skjermes_som_egne_ansatte
                             OR :har_tilgang_til_egne_ansatte )
                    AND         pers.adressebeskyttelse_gradering IN ($tillatteGraderinger)
                    AND NOT EXISTS (
                        SELECT 1 FROM inhabilitet_v1 inh
                        WHERE  inh.nav_ident = :navIdent
                        AND    inh.person_id = pers.id
                    )
                    """ + utløstAvTypeClause + tilstandClause + emneknaggClause + ekskluderEmneknaggerClause + harDpSakClause

            // language=SQL
            val unionAll = """UNION ALL"""

            // language=SQL
            val selectKlarTilKontrollOppgaver =
                """ 
                    SELECT      oppg.*
                              , beha.utlost_av
                              , tilb.totalt_feilutbetalt_belop
                              , pers.ident
                              $sendtTilKontrollSelect
                    FROM        oppgave_v1    oppg
                    JOIN        behandling_v1 beha ON beha.id = oppg.behandling_id
                    JOIN        person_v1     pers ON pers.id = beha.person_id
                    JOIN        oppgave_tilstand_logg_v1 logg ON logg.id = 
                            (   SELECT logg2.id
                                FROM   oppgave_tilstand_logg_v1 logg2
                                WHERE  logg2.oppgave_id = oppg.id
                                AND    logg2.tilstand = 'UNDER_BEHANDLING'
                                AND    logg2.hendelse_type IN ('NesteOppgaveHendelse','SettOppgaveAnsvarHendelse')
                                AND    logg2.tidspunkt = 
                                (   SELECT MAX(logg3.tidspunkt)
                                    FROM   oppgave_tilstand_logg_v1 logg3
                                    WHERE  logg3.oppgave_id = oppg.id
                                    AND    logg3.tilstand = 'UNDER_BEHANDLING'
                                    AND    logg3.hendelse_type IN ('NesteOppgaveHendelse','SettOppgaveAnsvarHendelse')
                                )
                        )
                    LEFT JOIN   tilbakekreving_v1 tilb ON tilb.id = beha.id
                    $sendtTilKontrollFrom
                    WHERE       :har_beslutter_rolle
                    AND         oppg.tilstand = 'KLAR_TIL_KONTROLL'
                    AND         oppg.behandler_ident IS NULL
                    AND         oppg.opprettet >= :fom
                    AND         oppg.opprettet <  :tom_pluss_1_dag
                    AND       ( NOT pers.skjermes_som_egne_ansatte
                             OR :har_tilgang_til_egne_ansatte )
                    AND         pers.adressebeskyttelse_gradering IN ($tillatteGraderinger) 
                    AND         logg.hendelse->'utførtAv'->>'navIdent'::text != :navIdent
                    AND         oppg.siste_saksbehandler_ident != :navIdent
                    AND NOT EXISTS (
                        SELECT 1 FROM inhabilitet_v1 inh
                        WHERE  inh.nav_ident = :navIdent
                        AND    inh.person_id = pers.id
                    )
                """ + utløstAvTypeClause + tilstandClause + emneknaggClause + ekskluderEmneknaggerClause + harDpSakClause +
                    """
                    )
                    """.trimIndent()

            // language=SQL
            val selectAlleAktuelleOppgaverOrderByOpprettet =
                """
                    SELECT *
                    FROM   alle_oppgaver alop
                    $orderBy
                    FETCH FIRST 1 ROWS ONLY
                )
                """.trimIndent()

            // language=SQL
            val updateNesteOppgave =
                """
                UPDATE oppgave_v1 oppu
                SET    behandler_ident           = :behandler_ident
                     , siste_saksbehandler_ident = CASE oppu.tilstand
                                                       WHEN 'KLAR_TIL_BEHANDLING' THEN :behandler_ident
                                                       ELSE oppu.siste_saksbehandler_ident
                                                   END
                     , siste_beslutter_ident     = CASE oppu.tilstand
                                                       WHEN 'KLAR_TIL_KONTROLL' THEN :behandler_ident
                                                       ELSE oppu.siste_beslutter_ident
                                                   END
                     , tilstand                  = CASE oppu.tilstand
                                                       WHEN 'KLAR_TIL_BEHANDLING' THEN 'UNDER_BEHANDLING'
                                                       WHEN 'KLAR_TIL_KONTROLL' THEN 'UNDER_KONTROLL'
                                                   END
                FROM  neste_oppgave next
                WHERE next.id = oppu.id
                RETURNING *
                """
            val statement =
                withStatement +
                    selectKlarTilBehandlingOppgaver +
                    unionAll +
                    selectKlarTilKontrollOppgaver +
                    selectAlleAktuelleOppgaverOrderByOpprettet +
                    updateNesteOppgave

            sikkerlogger.info { "Henter oppgaver med SQL i tildelNesteOppgave: $statement - Filter = $filter" }

            val oppgaveIdOgTilstandType: Pair<UUID, Type>? =
                session.run(
                    queryOf(
                        statement = statement,
                        paramMap =
                            mapOf(
                                "behandler_ident" to nesteOppgaveHendelse.ansvarligIdent,
                                "fom" to filter.periode.fom,
                                "tom_pluss_1_dag" to filter.periode.tom.plusDays(1),
                                "har_tilgang_til_egne_ansatte" to filter.egneAnsatteTilgang,
                                "har_beslutter_rolle" to filter.harBeslutterRolle,
                                "navIdent" to filter.navIdent,
                            ),
                    ).map { row ->
                        val tilstandType = Type.valueOf(row.string("tilstand"))
                        Pair(row.uuid("id"), tilstandType)
                    }.asSingle,
                )
            oppgaveIdOgTilstandType?.let {
                lagre(
                    it.first,
                    Tilstandsendring(
                        tilstand = it.second,
                        hendelse = nesteOppgaveHendelse,
                    ),
                )
            }
            oppgaveIdOgTilstandType?.first
        }

    override fun lagre(
        oppgave: Oppgave,
        ctx: Transaksjonskontekst,
    ) {
        databaseSession.inContext(ctx) {
            lagre(oppgave)
        }
    }

    override fun hentOppgave(oppgaveId: UUID): Oppgave =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        $oppgaveSelect
                        $oppgaveFromBasic
                        WHERE       oppg.id = :oppgave_id
                        """.trimIndent(),
                    paramMap = mapOf("oppgave_id" to oppgaveId),
                ).map { row ->
                    row.rehydrerOppgave()
                }.asSingle,
            )
        } ?: throw DataNotFoundException("Fant ikke oppgave med id $oppgaveId")

    override fun finnOppgaverFor(
        ident: String,
        antall: Int?,
    ): List<OppgaveOversikt> =
        søk(
            søkeFilter =
                Søkefilter(
                    periode = UBEGRENSET_PERIODE,
                    tilstander = Type.søkbareTilstander,
                    behandlerIdent = null,
                    personIdent = ident,
                    paginering = antall?.let { Søkefilter.Paginering(antallOppgaver = it, side = 0) },
                    sortering = Søkefilter.Sortering.DESC,
                ),
        ).oppgaver

    override fun hentOppgaveIdFor(behandlingId: UUID): UUID? =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT id
                        FROM   oppgave_v1
                        WHERE  behandling_id = :behandling_id
                        """.trimIndent(),
                    paramMap = mapOf("behandling_id" to behandlingId),
                ).map { row ->
                    row.uuidOrNull("id")
                }.asSingle,
            )
        }

    override fun hentBehandlingIdFor(oppgaveId: UUID): UUID =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT behandling_id
                        FROM   oppgave_v1
                        WHERE  id = :oppgave_id
                        """.trimIndent(),
                    paramMap = mapOf("oppgave_id" to oppgaveId),
                ).map { row ->
                    row.uuidOrNull("behandling_id")
                }.asSingle,
            )
        } ?: throw DataNotFoundException("Fant ikke behandlingId for oppgaveId $oppgaveId")

    override fun hentOppgaveForBehandling(behandlingId: UUID): Oppgave =
        finnOppgaveForBehandling(behandlingId)
            ?: throw DataNotFoundException("Fant ikke oppgave for behandlingId $behandlingId")

    override fun finnOppgaveForBehandling(behandlingId: UUID): Oppgave? {
        val behandlingId = map(behandlingId) ?: behandlingId
        return databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        $oppgaveSelect
                        $oppgaveFromBasic
                        WHERE       beha.id = :behandling_id
                        """.trimIndent(),
                    paramMap = mapOf("behandling_id" to behandlingId),
                ).map { row ->
                    row.rehydrerOppgave()
                }.asSingle,
            )
        }
    }

    override fun finnOppgaveForSøknad(
        ident: String,
        søknadId: UUID,
    ): Oppgave? =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        $oppgaveSelect
                        $oppgaveFromBasic
                        WHERE       pers.ident = :ident
                        AND         hend.hendelse_type = 'SøknadsbehandlingOpprettetHendelse' 
                        AND         hend.hendelse_data ->> 'søknadId' = :soknad_id 
                        """.trimIndent(),
                    paramMap = mapOf("ident" to ident, "soknad_id" to søknadId.toString()),
                ).map { row ->
                    row.rehydrerOppgave()
                }.asSingle,
            )
        }

    override fun finnNotat(oppgaveTilstandLoggId: UUID): Notat? = finnNotat(oppgaveTilstandLoggId, databaseSession)

    override fun lagreNotatFor(oppgave: Oppgave): LocalDateTime =
        when (val notat = oppgave.tilstand().notat()) {
            null -> {
                throw IllegalStateException("Kan ikke lagre notat for oppgave uten notat")
            }

            else -> {
                databaseSession.transaction {
                    lagreNotat(
                        notatId = notat.notatId,
                        tilstandsendringId = oppgave.tilstandslogg.first().id,
                        tekst = notat.hentTekst(),
                        skrevetAv = notat.skrevetAv,
                    )
                }
            }
        }

    override fun slettNotatFor(oppgave: Oppgave) {
        val tilstandsloggId = oppgave.tilstandslogg.first().id

        databaseSession.transaction {
            slettNotat(tilstandsloggId)
        }
    }

    override fun hentGjeldendeArbeidsnotatversjon(oppgaveId: UUID): Arbeidsnotatversjon? =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    """
                    SELECT versjon, tekst, skrevet_av, opprettet
                    FROM arbeidsnotatversjon_v1
                    WHERE oppgave_id = :oppgave_id
                    ORDER BY versjon DESC
                    LIMIT 1
                    """.trimIndent(),
                    mapOf("oppgave_id" to oppgaveId),
                ).map { it.tilArbeidsnotatversjon() }.asSingle,
            )
        }

    override fun leggTilArbeidsnotatversjon(
        oppgaveId: UUID,
        forventetVersjon: Int,
        tekst: String,
        opprettetAv: String,
        ctx: Transaksjonskontekst.Aktiv,
    ): Arbeidsnotatversjon? =
        databaseSession.inContext(ctx) {
            try {
                session.run(
                    queryOf(
                        """
                        INSERT INTO arbeidsnotatversjon_v1 (oppgave_id, versjon, tekst, skrevet_av)
                        SELECT :oppgave_id, gjeldende.versjon + 1, :tekst, :skrevet_av
                        FROM (
                            SELECT COALESCE(MAX(versjon), 0) AS versjon
                            FROM arbeidsnotatversjon_v1
                            WHERE oppgave_id = :oppgave_id
                        ) AS gjeldende
                        WHERE gjeldende.versjon = :forventet_versjon
                        ON CONFLICT (oppgave_id, versjon) DO NOTHING
                        RETURNING versjon, tekst, skrevet_av, opprettet
                        """.trimIndent(),
                        mapOf(
                            "oppgave_id" to oppgaveId,
                            "tekst" to tekst,
                            "skrevet_av" to opprettetAv,
                            "forventet_versjon" to forventetVersjon,
                        ),
                    ).map { it.tilArbeidsnotatversjon() }.asSingle,
                )
            } catch (e: SQLException) {
                // JDBC-feil kan inneholde parameterverdier.
                logger.error { "Lagring av arbeidsnotat feilet. SQLSTATE: ${e.sqlState}" }
                throw IllegalStateException("Kunne ikke lagre arbeidsnotatet")
            }
        }

    private fun Row.tilArbeidsnotatversjon() =
        Arbeidsnotatversjon(
            versjon = int("versjon"),
            tekst = string("tekst"),
            opprettetAv = string("skrevet_av"),
            opprettet = localDateTime("opprettet"),
        )

    override fun finnOppgaverPåVentMedUtgåttFrist(frist: LocalDate): List<UUID> =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT  id
                        FROM    oppgave_v1
                        WHERE   tilstand = :tilstand
                        AND     utsatt_til <= :frist
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "frist" to frist,
                            "tilstand" to PAA_VENT.name,
                        ),
                ).map { row ->
                    row.uuid("id")
                }.asList,
            )
        }

    override fun oppgaveTilstandForSøknad(
        ident: String,
        søknadId: UUID,
    ): Type? =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    """
                        SELECT  oppg.tilstand AS tilstand
                        FROM    oppgave_v1      oppg
                        JOIN    behandling_v1   beha ON beha.id = oppg.behandling_id
                        JOIN    person_v1       pers ON pers.id = beha.person_id
                        JOIN    hendelse_v1     hend ON beha.id = hend.behandling_id
                        WHERE   pers.ident = :ident
                        AND     hend.hendelse_type = 'SøknadsbehandlingOpprettetHendelse'
                        AND     hend.hendelse_data->>'søknadId' = :soknad_id
                    """.trimMargin(),
                    mapOf(
                        "ident" to ident,
                        "soknad_id" to søknadId.toString(),
                    ),
                ).map { row ->
                    Type.valueOf(row.string("tilstand"))
                }.asSingle,
            )
        }

    override fun søk(søkeFilter: Søkefilter): OppgaveOversiktResultat =
        databaseSession.session { session ->
            //language=PostgreSQL
            val sendtTilKontrollSelect =
                if (søkeFilter.sorteringsfelt == Søkefilter.Sorteringsfelt.SENDT_TIL_KONTROLL) {
                    """
                    logg.tidspunkt AS sendt_til_kontroll
                    """.trimIndent()
                } else {
                    """
                    null AS sendt_til_kontroll
                    """.trimIndent()
                }

            //language=PostgreSQL
            val oppgaveOversiktKontrollFrom =
                if (søkeFilter.sorteringsfelt == Søkefilter.Sorteringsfelt.SENDT_TIL_KONTROLL) {
                    """
                    LEFT JOIN oppgave_tilstand_logg_v1 logg ON logg.id = 
                        (   SELECT logg2.id
                            FROM   oppgave_tilstand_logg_v1 logg2
                            WHERE  logg2.oppgave_id = oppg.id
                            AND    logg2.tilstand = 'KLAR_TIL_KONTROLL'
                            AND    logg2.hendelse_type = 'SendTilKontrollHendelse'
                            AND    logg2.tidspunkt = 
                            (   SELECT MIN(logg3.tidspunkt)
                                FROM   oppgave_tilstand_logg_v1 logg3
                                WHERE  logg3.oppgave_id = oppg.id
                                AND    logg3.tilstand = 'KLAR_TIL_KONTROLL'
                                AND    logg3.hendelse_type = 'SendTilKontrollHendelse'
                            )
                        )
                    """.trimIndent()
                } else {
                    ""
                }

            //language=PostgreSQL
            val oppgaveOversiktSelect =
                """
                SELECT  oppg.id AS oppgave_id,
                        oppg.behandling_id,
                        pers.id AS person_id,
                        pers.ident AS person_ident,
                        oppg.behandler_ident,
                        oppg.siste_saksbehandler_ident,
                        oppg.siste_beslutter_ident,
                        oppg.opprettet AS oppgave_opprettet,
                        beha.utlost_av,
                        oppg.tilstand,
                        oppg.utsatt_til,
                        tilb.totalt_feilutbetalt_belop,
                        pers.adressebeskyttelse_gradering,
                        pers.skjermes_som_egne_ansatte,
                        $sendtTilKontrollSelect
                """.trimIndent()

            //language=PostgreSQL
            val oppgaveOversiktFrom =
                """
                FROM        oppgave_v1        oppg
                JOIN        behandling_v1     beha ON beha.id = oppg.behandling_id
                JOIN        person_v1         pers ON pers.id = beha.person_id
                LEFT JOIN   tilbakekreving_v1 tilb ON tilb.id = beha.id
                LEFT JOIN   hendelse_v1       hend ON hend.behandling_id = beha.id
                $oppgaveOversiktKontrollFrom
                """.trimIndent()

            val tilstanderAsText = søkeFilter.tilstander.joinToString { "'$it'" }
            val tilstandClause =
                when (søkeFilter.tilstander.isNotEmpty()) {
                    true -> " AND oppg.tilstand IN ($tilstanderAsText) "
                    false -> ""
                }
            val utløstAvTyperAsText: String = søkeFilter.utløstAvTyper.joinToString { "'${it.name}'" }
            val utløstAvTypeClause =
                when (søkeFilter.utløstAvTyper.isNotEmpty()) {
                    true -> " AND beha.utlost_av IN ($utløstAvTyperAsText) "
                    false -> ""
                }

            val saksbehandlerClause =
                when {
                    søkeFilter.utenBehandler -> {
                        " AND oppg.behandler_ident IS NULL "
                    }

                    søkeFilter.behandlerIdent != null && søkeFilter.kunTildelteOppgaver -> {
                        "AND oppg.behandler_ident = :behandler_ident "
                    }

                    søkeFilter.behandlerIdent != null -> {
                        "AND ( oppg.siste_saksbehandler_ident = :behandler_ident " +
                            "OR oppg.siste_beslutter_ident = :behandler_ident ) "
                    }

                    søkeFilter.kunTildelteOppgaver -> {
                        "AND oppg.behandler_ident IS NOT NULL "
                    }

                    else -> {
                        ""
                    }
                }

            val personIdentClause = søkeFilter.personIdent?.let { "AND pers.ident = :person_ident " } ?: ""

            val oppgaveIdClause = søkeFilter.oppgaveId?.let { "AND oppg.id = :oppgave_id " } ?: ""

            val behandlingIdClause =
                søkeFilter.behandlingId?.let { "AND oppg.behandling_id = :behandling_id " } ?: ""

            val emneknaggClause =
                when {
                    søkeFilter.emneknaggGruppertPerKategori.isNotEmpty() -> {
                        // Benytter AND mellom kategorier, OR innenfor samme kategori
                        // language=SQL
                        val categoryConditions =
                            søkeFilter.emneknaggGruppertPerKategori.map { (_, emneknagger) ->
                                val emneknaggList = emneknagger.joinToString { "'$it'" }
                                """
                                AND EXISTS(
                                    SELECT 1
                                    FROM   emneknagg_v1 emne
                                    WHERE  emne.oppgave_id = oppg.id
                                    AND    emne.emneknagg IN ($emneknaggList)
                                )
                                """.trimIndent()
                            }
                        categoryConditions.joinToString(" ")
                    }

                    else -> {
                        ""
                    }
                }

            val ekskluderEmneknaggerAsText = søkeFilter.ekskluderEmneknagger.joinToString { "'$it'" }
            // language=PostgreSQL
            val ekskluderEmneknaggerClause =
                when {
                    søkeFilter.ekskluderEmneknagger.isNotEmpty() -> {
                        """
                        AND NOT EXISTS(
                                SELECT 1
                                FROM   emneknagg_v1 emne
                                WHERE  emne.oppgave_id = oppg.id
                                AND    emne.emneknagg IN ($ekskluderEmneknaggerAsText)
                            )
                        """.trimIndent()
                    }

                    else -> {
                        ""
                    }
                }

            //language=PostgreSQL
            val harDpSakClause =
                if (søkeFilter.harDpSak) {
                    """
                    AND EXISTS(
                        SELECT 1
                        FROM        sak_v2 sak
                        LEFT JOIN   nodbremset_person_v1 nod ON nod.person_id = sak.person_id
                        WHERE       sak.person_id = pers.id
                        AND         sak.er_dp_sak
                        AND         nod.person_id IS NULL
                    )
                    """.trimIndent()
                } else {
                    ""
                }

            val oppgaveOrderBy = søkeFilter.sorteringsfelt.orderByClause(søkeFilter.sortering)

            val oppgaveSøkLimitAndOffset =
                søkeFilter.paginering?.let {
                    """ LIMIT ${it.antallOppgaver} OFFSET ${it.side * it.antallOppgaver} """
                } ?: ""

            val antallSelect =
                """
                SELECT COUNT(*) as total_count
                """.trimIndent()

            // OBS: P.g.a. at vi sammenligner "opprettet" (som er en timestamp) med fom- og tom-datoer (uten tidsdel),
            //     sjekker vi at "opprettet" er MINDRE enn "til og med datoen + 1 dag".
            //     Dette for å sikre at vi får med alle oppgaver som er opprettet på tom-datoen, uavhengig av tidspunkt.
            val oppgaveWhere =
                StringBuilder(
                    """
                    WHERE     oppg.opprettet >= :fom
                    AND       oppg.opprettet <  :tom_pluss_1_dag
                    """.trimIndent(),
                ).append(
                    tilstandClause,
                    utløstAvTypeClause,
                    saksbehandlerClause,
                    personIdentClause,
                    oppgaveIdClause,
                    behandlingIdClause,
                    emneknaggClause,
                    ekskluderEmneknaggerClause,
                    harDpSakClause,
                ).toString()

            //language=PostgreSQL
            val oppgaverQuery =
                """
                $oppgaveOversiktSelect
                $oppgaveOversiktFrom
                $oppgaveWhere
                $oppgaveOrderBy
                $oppgaveSøkLimitAndOffset   
                """.trimIndent()

            val antallOppgaverQuery =
                """
                $antallSelect
                $oppgaveOversiktFrom
                $oppgaveWhere
                """.trimIndent()

            val paramMap =
                mapOf(
                    "fom" to søkeFilter.periode.fom,
                    "tom_pluss_1_dag" to søkeFilter.periode.tom.plusDays(1),
                    "behandler_ident" to søkeFilter.behandlerIdent,
                    "person_ident" to søkeFilter.personIdent,
                    "oppgave_id" to søkeFilter.oppgaveId,
                    "behandling_id" to søkeFilter.behandlingId,
                )
            sikkerlogger.info { "Søker etter antall oppgaver med følgende SQL: $antallOppgaverQuery" }
            sikkerlogger.info { "Henter oppgaver med følgende SQL: $oppgaverQuery" }
            val antallOppgaver: Int =
                session.run(
                    queryOf(
                        statement = antallOppgaverQuery,
                        paramMap = paramMap,
                    ).map { row -> row.int("total_count") }.asSingle,
                ) ?: throw DataNotFoundException("Query for å telle antall oppgaver feilet")

            val oppgaver =
                session.run(
                    queryOf(statement = oppgaverQuery, paramMap = paramMap)
                        .map { row ->
                            row.tilOppgaveOversikt()
                        }.asList,
                )
            OppgaveOversiktResultat(oppgaver = oppgaver, totaltAntallOppgaver = antallOppgaver)
        }

    fun Row.tilOppgaveOversikt(): OppgaveOversikt =
        OppgaveOversikt(
            oppgaveId = uuid("oppgave_id"),
            behandlingId = this.uuid("behandling_id"),
            personIdent = this.string("person_ident"),
            behandlerIdent = this.stringOrNull("behandler_ident"),
            saksbehandlerIdent = this.stringOrNull("siste_saksbehandler_ident"),
            beslutterIdent = this.stringOrNull("siste_beslutter_ident"),
            tidspunktOpprettet = this.localDateTime("oppgave_opprettet"),
            utlostAv = HendelseBehandler.valueOf(this.string("utlost_av")),
            emneknagger = hentEmneknaggerForOppgave(uuid("oppgave_id"), databaseSession),
            skjermesSomEgneAnsatte = this.boolean("skjermes_som_egne_ansatte"),
            adressebeskyttelseGradering = AdressebeskyttelseGradering.valueOf(string("adressebeskyttelse_gradering")),
            tilstand = Oppgave.Tilstand.Type.valueOf(this.string("tilstand")),
            utsattTilDato = this.localDateOrNull("utsatt_til"),
            totaltFeilutbetaltBelop = this.doubleOrNull("totalt_feilutbetalt_belop"),
            sendtTilKontroll = this.localDateTimeOrNull("sendt_til_kontroll"),
        )

    override fun hentDistinkteEmneknagger(): Set<String> =
        databaseSession.session { session ->
            session
                .run(
                    queryOf(
                        //language=PostgreSQL
                        """
                        SELECT  emneknagg 
                        FROM emneknagg_type_v1
                        """.trimIndent(),
                    ).map { row ->
                        row.string("emneknagg")
                    }.asList,
                ).toSet()
        }

    private fun PostgresUnitOfWork.setLockTimeout(lockTimeout: Duration) {
        val lockTimeoutInMillis = lockTimeout.inWholeMilliseconds
        require(lockTimeoutInMillis > 0) { "Lock timeout må være positiv" }
        this.session.run(
            queryOf("SET LOCAL lock_timeout = '${lockTimeoutInMillis}ms'").asExecute,
        )
    }

    override fun hentOppgaveForOppdatering(
        oppgaveId: UUID,
        ctx: Transaksjonskontekst.Aktiv,
        lockTimeout: Duration?,
    ): Oppgave =
        databaseSession.inContext(ctx) {
            lockTimeout?.let {
                setLockTimeout(it)
            }
            session
                .run(
                    queryOf(
                        //language=PostgreSQL
                        statement =
                            """
                            SELECT id
                            FROM    oppgave_v1
                            WHERE   id = :oppgave_id
                            FOR UPDATE
                            """.trimIndent(),
                        paramMap = mapOf("oppgave_id" to oppgaveId),
                    ).map { row ->
                        row.uuid("id")
                    }.asSingle,
                )?.let {
                    hentOppgave(it)
                } ?: throw DataNotFoundException("Fant ikke oppgave med id $oppgaveId")
        }

    override fun finnOppgaveForOppdateringMedBehandlingId(
        behandlingId: UUID,
        ctx: Transaksjonskontekst.Aktiv,
        lockTimeout: Duration?,
    ): Oppgave? =
        databaseSession.inContext(ctx) {
            lockTimeout?.let {
                setLockTimeout(it)
            }
            session
                .run(
                    queryOf(
                        //language=PostgreSQL
                        statement =
                            """
                            SELECT id
                            FROM    oppgave_v1
                            WHERE   behandling_id = :behandling_id
                            FOR UPDATE
                            """.trimIndent(),
                        paramMap = mapOf("behandling_id" to behandlingId),
                    ).map { row ->
                        row.uuid("id")
                    }.asSingle,
                )?.let {
                    hentOppgave(it)
                }
        }

    private fun Row.rehydrerOppgave(): Oppgave {
        val oppgaveId = this.uuid("oppgave_id")
        val person = personRepository.hentPerson(this.uuid("person_id"))
        val tilstandslogg = hentTilstandsloggForOppgave(oppgaveId, databaseSession)

        val tilstand =
            runCatching {
                when (Type.valueOf(value = string("tilstand"))) {
                    OPPRETTET -> Opprettet
                    KLAR_TIL_BEHANDLING -> KlarTilBehandling
                    UNDER_BEHANDLING -> UnderBehandling
                    PAA_VENT -> PåVent
                    AVVENTER_LÅS_AV_BEHANDLING -> AvventerLåsAvBehandling
                    KLAR_TIL_KONTROLL -> KlarTilKontroll
                    UNDER_KONTROLL -> UnderKontroll(finnNotat(tilstandslogg.first().id, databaseSession))
                    AVVENTER_OPPLÅSING_AV_BEHANDLING -> AvventerOpplåsingAvBehandling
                    FERDIG_BEHANDLET -> FerdigBehandlet
                    AVBRUTT -> Avbrutt
                    AVBRUTT_MASKINELT -> AvbruttMaskinelt
                }
            }.getOrElse { t ->
                logger.error { "Kunne ikke rehydrere oppgave $oppgaveId til tilstand: ${string("tilstand")}" }
                throw UgyldigTilstandException("Kunne ikke rehydrere oppgave til tilstand: ${string("tilstand")} ${t.message}")
            }

        return Oppgave.rehydrer(
            oppgaveId = oppgaveId,
            behandlerIdent = this.stringOrNull("behandler_ident"),
            sisteSaksbehandlerIdent = this.stringOrNull("siste_saksbehandler_ident"),
            sisteBeslutterIdent = this.stringOrNull("siste_beslutter_ident"),
            opprettet = this.localDateTime("oppgave_opprettet"),
            emneknagger = hentEmneknaggerForOppgave(oppgaveId, databaseSession),
            tilstand = tilstand,
            utsattTil = this.localDateOrNull("utsatt_til"),
            tilstandslogg = tilstandslogg,
            behandling =
                Behandling.rehydrer(
                    behandlingId = this.uuid("behandling_id"),
                    opprettet = this.localDateTime("behandling_opprettet"),
                    hendelse = this.rehydrerHendelse(),
                    utløstAv = HendelseBehandler.valueOf(this.string("utlost_av")),
                ),
            person = person,
            meldingOmVedtak =
                Oppgave.MeldingOmVedtak(
                    kilde = MeldingOmVedtakKilde.valueOf(this.string("melding_om_vedtak_kilde")),
                    kontrollertGosysBrev = Oppgave.KontrollertBrev.valueOf(this.string("kontrollert_brev")),
                ),
        )
    }
}

private fun rehydrerTilstandsendringHendelse(
    hendelseType: String,
    hendelseJson: String,
): Hendelse = rehydrerHendelse(hendelseType, hendelseJson)

private fun hentEmneknaggerForOppgave(
    oppgaveId: UUID,
    databaseSession: DatabaseSession,
): Set<String> =
    databaseSession
        .session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT emneknagg
                        FROM   emneknagg_v1
                        WHERE  oppgave_id = :oppgave_id
                        """.trimIndent(),
                    paramMap = mapOf("oppgave_id" to oppgaveId),
                ).map { row ->
                    row.string("emneknagg")
                }.asList,
            )
        }.toSet()

private fun finnNotat(
    oppgaveTilstandLoggId: UUID,
    databaseSession: DatabaseSession,
): Notat? =
    databaseSession.session { session ->
        session.run(
            queryOf(
                //language=PostgreSQL
                statement =
                    """
                    SELECT id,tekst,endret_tidspunkt, skrevet_av
                    FROM   notat_v1
                    WHERE  oppgave_tilstand_logg_id = :oppgaveTilstandLoggId
                    """.trimIndent(),
                paramMap = mapOf("oppgaveTilstandLoggId" to oppgaveTilstandLoggId),
            ).map { row ->
                Notat(
                    notatId = row.uuid("id"),
                    tekst = row.string("tekst"),
                    sistEndretTidspunkt = row.localDateTime("endret_tidspunkt"),
                    skrevetAv = row.string("skrevet_av"),
                )
            }.asSingle,
        )
    }

private fun hentTilstandsloggForOppgave(
    oppgaveId: UUID,
    databaseSession: DatabaseSession,
): OppgaveTilstandslogg =
    databaseSession.session { session ->
        session
            .run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT id, oppgave_id, tilstand,hendelse_type, hendelse, tidspunkt
                        FROM   oppgave_tilstand_logg_v1
                        WHERE  oppgave_id = :oppgave_id
                        """.trimIndent(),
                    paramMap = mapOf("oppgave_id" to oppgaveId),
                ).map { row ->
                    Tilstandsendring<Type>(
                        id = row.uuid("id"),
                        tilstand = Type.valueOf(row.string("tilstand")),
                        hendelse =
                            rehydrerTilstandsendringHendelse(
                                hendelseType = row.string("hendelse_type"),
                                hendelseJson = row.string("hendelse"),
                            ),
                        tidspunkt = row.localDateTime("tidspunkt"),
                    )
                }.asList,
            ).let { OppgaveTilstandslogg(it) }
    }

private fun PostgresUnitOfWork.lagre(oppgave: Oppgave) {
    session.run(
        queryOf(
            //language=PostgreSQL
            statement =
                """
                INSERT INTO oppgave_v1
                    (
                        id,
                        behandling_id,
                        tilstand,
                        opprettet,
                        behandler_ident,
                        siste_saksbehandler_ident,
                        siste_beslutter_ident,
                        utsatt_til,
                        melding_om_vedtak_kilde,
                        kontrollert_brev
                    )
                VALUES
                    (
                        :id,
                        :behandling_id,
                        :tilstand,
                        :opprettet,
                        :behandler_ident,
                        :siste_saksbehandler_ident,
                        :siste_beslutter_ident,
                        :utsatt_til,
                        :melding_om_vedtak_kilde,
                        :kontrollert_brev
                    ) 
                ON CONFLICT(id) DO UPDATE SET
                 tilstand = :tilstand,
                 behandler_ident = :behandler_ident,
                 siste_saksbehandler_ident = :siste_saksbehandler_ident,
                 siste_beslutter_ident = :siste_beslutter_ident,
                 utsatt_til = :utsatt_til,
                 melding_om_vedtak_kilde = :melding_om_vedtak_kilde,
                 kontrollert_brev = :kontrollert_brev
                """.trimIndent(),
            paramMap =
                mapOf(
                    "id" to oppgave.oppgaveId,
                    "behandling_id" to oppgave.behandling.behandlingId,
                    "tilstand" to oppgave.tilstand().type.name,
                    "opprettet" to oppgave.opprettet,
                    "behandler_ident" to oppgave.behandlerIdent,
                    "siste_saksbehandler_ident" to oppgave.sisteSaksbehandlerIdent,
                    "siste_beslutter_ident" to oppgave.sisteBeslutterIdent,
                    "utsatt_til" to oppgave.utsattTil(),
                    "melding_om_vedtak_kilde" to oppgave.meldingOmVedtakKilde().name,
                    "kontrollert_brev" to oppgave.kontrollertBrev().name,
                ),
        ).asUpdate,
    )
    this.lagre(oppgave.oppgaveId, oppgave.emneknagger)
    this.lagre(oppgave.oppgaveId, oppgave.tilstandslogg)
    oppgave.tilstand().notat()?.let {
        lagreNotat(
            notatId = it.notatId,
            tilstandsendringId = oppgave.tilstandslogg.first().id,
            tekst = it.hentTekst(),
            skrevetAv = it.skrevetAv,
        )
    }
}

private fun PostgresUnitOfWork.lagreNotat(
    notatId: UUID,
    tilstandsendringId: UUID,
    tekst: String,
    skrevetAv: String,
): LocalDateTime =
    session.run(
        queryOf(
            //language=PostgreSQL
            statement =
                """
                INSERT INTO notat_v1
                    (id, oppgave_tilstand_logg_id, tekst, skrevet_av) 
                VALUES
                    (:notat_id, :oppgave_tilstand_logg_id, :tekst, :skrevet_av) 
                ON CONFLICT (oppgave_tilstand_logg_id) DO UPDATE SET tekst = :tekst
                RETURNING endret_tidspunkt
                """.trimIndent(),
            paramMap =
                mapOf(
                    "notat_id" to notatId,
                    "oppgave_tilstand_logg_id" to tilstandsendringId,
                    "tekst" to tekst,
                    "skrevet_av" to skrevetAv,
                ),
        ).map { row -> row.localDateTime("endret_tidspunkt") }.asSingle,
    ) ?: throw KanIkkeLagreNotatException(
        "Kunne ikke lagre notat for tilstandsendringId: $tilstandsendringId",
    )

private fun PostgresUnitOfWork.slettNotat(tilstandsloggId: UUID) {
    session.run(
        queryOf(
            //language=PostgreSQL
            statement = "DELETE FROM notat_v1 WHERE oppgave_tilstand_logg_id = :oppgave_tilstand_logg_id",
            paramMap = mapOf("oppgave_tilstand_logg_id" to tilstandsloggId),
        ).asUpdate,
    )
}

private fun PostgresUnitOfWork.lagre(
    oppgaveId: UUID,
    emneknagger: Set<String>,
) {
    session.run(
        queryOf(
            //language=PostgreSQL
            statement =
                """
                DELETE
                FROM  emneknagg_v1
                WHERE oppgave_id = :oppgave_id
                """.trimIndent(),
            paramMap = mapOf("oppgave_id" to oppgaveId),
        ).asUpdate,
    )
    emneknagger.forEach { emneknagg ->
        session.run(
            queryOf(
                //language=PostgreSQL
                statement =
                    """
                    INSERT INTO emneknagg_v1
                        (oppgave_id, emneknagg) 
                    VALUES
                        (:oppgave_id, :emneknagg)
                    ON CONFLICT ON CONSTRAINT emneknagg_oppgave_unique DO NOTHING
                    """.trimIndent(),
                paramMap = mapOf("oppgave_id" to oppgaveId, "emneknagg" to emneknagg),
            ).asUpdate,
        )
    }
    this.lagreEmneknaggTyper(emneknagger)
}

private fun PostgresUnitOfWork.lagreEmneknaggTyper(emneknagger: Set<String>): List<Int> {
    val filtrerteEmneknagger = emneknagger.filterNot { erDatertEmneknagg(it) }
    return session.batchPreparedNamedStatement(
        //language=PostgreSQL
        statement =
            """
            INSERT INTO emneknagg_type_v1 (emneknagg)
            VALUES (:emneknagg)
            ON CONFLICT DO NOTHING
            """.trimIndent(),
        params = filtrerteEmneknagger.map { mapOf("emneknagg" to it) },
    )
}

private fun PostgresUnitOfWork.lagre(
    oppgaveId: UUID,
    tilstandsendring: Tilstandsendring<Type>,
) {
    val antallLagrede =
        session.run(
            queryOf(
                //language=PostgreSQL
                statement =
                    """
                    INSERT INTO oppgave_tilstand_logg_v1
                        (id, oppgave_id, tilstand, hendelse_type, hendelse, tidspunkt)
                    VALUES
                        (:id, :oppgave_id, :tilstand,:hendelse_type, :hendelse, :tidspunkt)
                    ON CONFLICT DO NOTHING
                    """.trimIndent(),
                paramMap =
                    mapOf(
                        "id" to tilstandsendring.id,
                        "oppgave_id" to oppgaveId,
                        "tilstand" to tilstandsendring.tilstand.name,
                        "hendelse_type" to tilstandsendring.hendelse.javaClass.simpleName,
                        "hendelse" to
                            PGobject().also {
                                it.type = "JSONB"
                                it.value = tilstandsendring.hendelse.tilJson()
                            },
                        "tidspunkt" to tilstandsendring.tidspunkt,
                    ),
            ).asUpdate,
        )
    if (antallLagrede > 0) {
        registrerStatistikkKandidat(tilstandsendring.id)
    }
}

private fun PostgresUnitOfWork.registrerStatistikkKandidat(tilstandsendringId: UUID) {
    session.run(
        queryOf(
            //language=PostgreSQL
            statement =
                """
                INSERT INTO statistikk_kandidat_v1
                    (tilstand_id)
                VALUES
                    (:tilstand_id)
                ON CONFLICT DO NOTHING
                """.trimIndent(),
            paramMap = mapOf("tilstand_id" to tilstandsendringId),
        ).asUpdate,
    )
}

private fun PostgresUnitOfWork.lagre(
    oppgaveId: UUID,
    tilstandslogg: OppgaveTilstandslogg,
) {
    logger.debug { "Lagrer tilstandslogg for oppgave $oppgaveId med ${tilstandslogg.size} tilstandsendringer" }
    tilstandslogg.reversed().forEach { tilstandsendring ->
        this.lagre(oppgaveId, tilstandsendring)
    }
}

private fun Row.rehydrerHendelse(): Hendelse =
    rehydrerHendelse(
        hendelseType = this.stringOrNull("hendelse_type"),
        hendelseJson = this.stringOrNull("hendelse_data") ?: "{}",
    )

private fun Søkefilter.Sorteringsfelt.orderByClause(sortering: Søkefilter.Sortering): String =
    when (this) {
        Søkefilter.Sorteringsfelt.OPPRETTET -> {
            """ 
            ORDER BY oppg.opprettet ${sortering.name}, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.UTLOST_AV -> {
            """ 
            ORDER BY beha.utlost_av ${sortering.name}, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.STATUS -> {
            """ 
            ORDER BY oppg.tilstand ${sortering.name}, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.SAKSBEHANDLER -> {
            """ 
            ORDER BY oppg.siste_saksbehandler_ident ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.BESLUTTER -> {
            """ 
            ORDER BY oppg.siste_beslutter_ident ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.UTSATT_TIL -> {
            """ 
            ORDER BY oppg.utsatt_til ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.TOTALT_FEILUTBETALT_BELOP -> {
            """ 
            ORDER BY tilb.totalt_feilutbetalt_belop ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.SENDT_TIL_KONTROLL -> {
            """ 
            ORDER BY logg.tidspunkt ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }

        Søkefilter.Sorteringsfelt.PERSONIDENT -> {
            """ 
            ORDER BY pers.ident ${sortering.name} NULLS LAST, oppg.id ${sortering.name} 
            """.trimIndent()
        }
    }

private fun TildelNesteOppgaveFilter.Sorteringsfelt.orderByClause(sortering: TildelNesteOppgaveFilter.Sortering): String =
    when (this) {
        TildelNesteOppgaveFilter.Sorteringsfelt.OPPRETTET -> {
            """ 
            ORDER BY alop.opprettet ${sortering.name}, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.UTLOST_AV -> {
            """ 
            ORDER BY alop.utlost_av ${sortering.name}, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.STATUS -> {
            """ 
            ORDER BY alop.tilstand ${sortering.name}, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.SAKSBEHANDLER -> {
            """ 
            ORDER BY alop.siste_saksbehandler_ident ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.BESLUTTER -> {
            """ 
            ORDER BY alop.siste_beslutter_ident ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.UTSATT_TIL -> {
            """ 
            ORDER BY alop.utsatt_til ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.TOTALT_FEILUTBETALT_BELOP -> {
            """ 
            ORDER BY alop.totalt_feilutbetalt_belop ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.SENDT_TIL_KONTROLL -> {
            """ 
            ORDER BY alop.sendt_til_kontroll ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }

        TildelNesteOppgaveFilter.Sorteringsfelt.PERSONIDENT -> {
            """ 
            ORDER BY alop.ident ${sortering.name} NULLS LAST, alop.id ${sortering.name} 
            """.trimIndent()
        }
    }

class DataNotFoundException(
    message: String,
) : RuntimeException(message)

class KanIkkeLagreNotatException(
    message: String,
) : RuntimeException(message)
