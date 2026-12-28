package no.nav.dagpenger.saksbehandling.db.oppgave

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.mockk
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.FORTROLIG
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.STRENGT_FORTROLIG
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.UGRADERT
import no.nav.dagpenger.saksbehandling.Applikasjon
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.Emneknagg
import no.nav.dagpenger.saksbehandling.EmneknaggKategori
import no.nav.dagpenger.saksbehandling.FjernOppgaveAnsvarÅrsak
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Person
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TestHelper.lagBehandling
import no.nav.dagpenger.saksbehandling.TestHelper.lagOppgave
import no.nav.dagpenger.saksbehandling.TestHelper.lagPerson
import no.nav.dagpenger.saksbehandling.TestHelper.opprettetNå
import no.nav.dagpenger.saksbehandling.TestHelper.testOppgave
import no.nav.dagpenger.saksbehandling.TestHelper.testPerson
import no.nav.dagpenger.saksbehandling.TilgangType
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.adressebeskyttelseTilganger
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DBTestHelper.Companion.dbOpprettetNå
import no.nav.dagpenger.saksbehandling.db.DBTestHelper.Companion.dbTestPerson
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.db.person.PostgresPersonRepository
import no.nav.dagpenger.saksbehandling.db.sak.PostgresSakRepository
import no.nav.dagpenger.saksbehandling.hendelser.GodkjentBehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NesteOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.PåVentFristUtgåttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SkriptHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SøknadsbehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TilbakekrevingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TomHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import no.nav.dagpenger.saksbehandling.tilbakekreving.PostgresTilbakekrevingRepository
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus
import no.nav.dagpenger.saksbehandling.tilbakekreving.TilbakekrevingMediator
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.fail
import org.postgresql.util.PSQLException
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class PostgresOppgaveRepositoryTest {
    private val saksbehandler =
        Saksbehandler("saksbehandler", setOf("SaksbehandlerADGruppe"), setOf(TilgangType.SAKSBEHANDLER))
    private val beslutter =
        Saksbehandler(
            "beslutter",
            setOf("SaksbehandlerADGruppe", "BeslutterADGruppe"),
            setOf(TilgangType.BESLUTTER, TilgangType.SAKSBEHANDLER),
        )
    private val oppgaveIdTest = UUIDv7.ny()

    @Test
    fun `Det finnes ikke flere ledige oppgaver`() {
        val behandling =
            Behandling(
                behandlingId = UUIDv7.ny(),
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
                opprettet = LocalDateTime.now(),
                hendelse = TomHendelse,
            )

        DBTestHelper.withBehandling(behandling = behandling) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val saksbehandler =
                Saksbehandler(
                    navIdent = "NAVIdent2",
                    grupper = emptySet(),
                )
            val oppgave = lagOppgave(tilstand = Oppgave.FerdigBehandlet, behandling = behandling)
            repo.lagre(oppgave)
            repo.tildelOgHentNesteOppgave(
                nesteOppgaveHendelse =
                    NesteOppgaveHendelse(
                        ansvarligIdent = saksbehandler.navIdent,
                        utførtAv = saksbehandler,
                    ),
                filter =
                    TildelNesteOppgaveFilter(
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = emptyMap(),
                        adressebeskyttelseTilganger = setOf(FORTROLIG),
                        navIdent = saksbehandler.navIdent,
                    ),
            ) shouldBe null
        }
    }

    @Test
    fun `Tildel neste ledige kontroll-oppgave ved søk på tilstand KLAR_TIL_KONTROLL`() {
        DBTestHelper.withMigratedDb { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgaveKlarTilBehandling =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(2),
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_BEHANDLING,
                                hendelse = TomHendelse,
                                tidspunkt = opprettetNå,
                            ),
                        ),
                )

            val eldsteOppgaveSendtTilKontrollSist =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(40),
                    saksbehandlerIdent = saksbehandler.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå,
                            ),
                            Tilstandsendring(
                                tilstand = UNDER_BEHANDLING,
                                hendelse =
                                    SettOppgaveAnsvarHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        ansvarligIdent = saksbehandler.navIdent,
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(40),
                            ),
                        ),
                )

            val midtersteOppgaveSendtTilKontrollMidt =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(30),
                    saksbehandlerIdent = saksbehandler.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(2),
                            ),
                            Tilstandsendring(
                                tilstand = UNDER_BEHANDLING,
                                hendelse =
                                    SettOppgaveAnsvarHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        ansvarligIdent = saksbehandler.navIdent,
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(30),
                            ),
                        ),
                )
            val yngsteOppgaveSendtTilKontrollFørst =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(10),
                    saksbehandlerIdent = saksbehandler.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(5),
                            ),
                            Tilstandsendring(
                                tilstand = UNDER_BEHANDLING,
                                hendelse =
                                    SettOppgaveAnsvarHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        ansvarligIdent = saksbehandler.navIdent,
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(10),
                            ),
                        ),
                )

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutter.navIdent,
                            utførtAv = beslutter,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            tilstander = setOf(KLAR_TIL_KONTROLL),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = beslutter.navIdent,
                            harBeslutterRolle = beslutter.tilganger.contains(TilgangType.BESLUTTER),
                            sorteringsfelt = TildelNesteOppgaveFilter.Sorteringsfelt.SENDT_TIL_KONTROLL,
                            sortering = TildelNesteOppgaveFilter.Sortering.ASC,
                        ),
                )?.let { nesteOppgave ->

                    nesteOppgave.oppgaveId shouldBe yngsteOppgaveSendtTilKontrollFørst.oppgaveId
                    nesteOppgave.behandlerIdent shouldBe beslutter.navIdent
                    nesteOppgave.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
                    nesteOppgave.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                } ?: fail { "Forventet å få tildelt oppgaven som først ble sendt til kontroll" }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutter.navIdent,
                            utførtAv = beslutter,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            tilstander = setOf(KLAR_TIL_KONTROLL),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = beslutter.navIdent,
                            harBeslutterRolle = beslutter.tilganger.contains(TilgangType.BESLUTTER),
                        ),
                )?.let { nesteOppgave ->

                    nesteOppgave.oppgaveId shouldBe eldsteOppgaveSendtTilKontrollSist.oppgaveId
                    nesteOppgave.behandlerIdent shouldBe beslutter.navIdent
                    nesteOppgave.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
                    nesteOppgave.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                } ?: fail { "Forventet å få tildelt eldste oppgave" }
        }
    }

    @Test
    fun `Tildel neste ledige klage-oppgave`() {
        val klageBehandling = lagBehandling(utløstAvType = HendelseBehandler.Intern.Klage)
        val søknadBehandling = lagBehandling(utløstAvType = HendelseBehandler.DpBehandling.Søknad)
        DBTestHelper.withBehandlinger(
            person = testPerson,
            behandlinger = listOf(klageBehandling, søknadBehandling),
        ) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            lagOppgave(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå.minusDays(1),
                behandling = søknadBehandling,
                person = testPerson,
            ).also { repo.lagre(it) }

            val klageOppgave =
                lagOppgave(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå,
                    behandling = klageBehandling,
                    person = testPerson,
                ).also { repo.lagre(it) }

            val nesteOppgave =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            utløstAvTyper = setOf(HendelseBehandler.Intern.Klage),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = saksbehandler.navIdent,
                        ),
                )!!

            nesteOppgave.oppgaveId shouldBe klageOppgave.oppgaveId
            nesteOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING
        }
    }

    @Test
    fun `Tildel neste ledige oppgave som ikke gjelder egne ansatte`() {
        DBTestHelper.withMigratedDb { ds ->
            val eldsteOppgaveMedSkjermingSomEgneAnsatte =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(5),
                    person =
                        Person(
                            ident = "12345123451",
                            skjermesSomEgneAnsatte = true,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            val eldsteOppgaveUtenSkjermingAvEgenAnsatt =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(1),
                    person =
                        Person(
                            ident = "11111222222",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå,
                person =
                    Person(
                        ident = "11111333333",
                        skjermesSomEgneAnsatte = false,
                        adressebeskyttelseGradering = UGRADERT,
                        inhabileNavIdenter = emptyList(),
                    ),
            )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            val saksbehandlerUtenTilgangTilEgneAnsatte =
                Saksbehandler(
                    navIdent = "NAVIdent2",
                    grupper = emptySet(),
                )

            val nesteOppgave =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandlerUtenTilgangTilEgneAnsatte.navIdent,
                            utførtAv = saksbehandlerUtenTilgangTilEgneAnsatte,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = saksbehandlerUtenTilgangTilEgneAnsatte.navIdent,
                        ),
                )!!
            nesteOppgave.oppgaveId shouldBe eldsteOppgaveUtenSkjermingAvEgenAnsatt.oppgaveId
            nesteOppgave.behandlerIdent shouldBe saksbehandlerUtenTilgangTilEgneAnsatte.navIdent
            nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING

            val saksbehandlerMedTilgangTilEgneAnsatte =
                Saksbehandler(
                    navIdent = "NAVIdent3",
                    grupper = emptySet(),
                )
            val nesteOppgaveMedTilgang =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandlerMedTilgangTilEgneAnsatte.navIdent,
                            utførtAv = saksbehandlerMedTilgangTilEgneAnsatte,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            egneAnsatteTilgang = true,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = saksbehandlerMedTilgangTilEgneAnsatte.navIdent,
                        ),
                )!!

            nesteOppgaveMedTilgang.oppgaveId shouldBe eldsteOppgaveMedSkjermingSomEgneAnsatte.oppgaveId
            nesteOppgaveMedTilgang.behandlerIdent shouldBe saksbehandlerMedTilgangTilEgneAnsatte.navIdent
            nesteOppgaveMedTilgang.tilstand().type shouldBe UNDER_BEHANDLING
        }
    }

    @Test
    fun `Tildel neste ledige oppgave ekskluderer personer saksbehandler er inhabil for`() {
        DBTestHelper.withMigratedDb { ds ->
            val inhabilSaksbehandler =
                Saksbehandler(
                    navIdent = "inhabilSaksbehandler",
                    grupper = emptySet(),
                )

            val eldsteOppgaveMedInhabilitet =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(5),
                    person =
                        Person(
                            ident = "12345123451",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = listOf(inhabilSaksbehandler.navIdent),
                        ),
                )

            val nyesteOppgaveUtenInhabilitet =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(1),
                    person =
                        Person(
                            ident = "11111222222",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            val nesteOppgave =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = inhabilSaksbehandler.navIdent,
                            utførtAv = inhabilSaksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = inhabilSaksbehandler.navIdent,
                        ),
                )!!

            // Den eldste oppgaven er filtrert bort fordi saksbehandler er inhabil for personen,
            // så den nest eldste (uten inhabilitet) blir tildelt i stedet.
            nesteOppgave.oppgaveId shouldBe nyesteOppgaveUtenInhabilitet.oppgaveId
            nesteOppgave.behandlerIdent shouldBe inhabilSaksbehandler.navIdent
            nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING

            val habilSaksbehandler =
                Saksbehandler(
                    navIdent = "habilSaksbehandler",
                    grupper = emptySet(),
                )
            val nesteOppgaveForHabilSaksbehandler =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = habilSaksbehandler.navIdent,
                            utførtAv = habilSaksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = habilSaksbehandler.navIdent,
                        ),
                )!!

            nesteOppgaveForHabilSaksbehandler.oppgaveId shouldBe eldsteOppgaveMedInhabilitet.oppgaveId
            nesteOppgaveForHabilSaksbehandler.behandlerIdent shouldBe habilSaksbehandler.navIdent
        }
    }

    @Test
    fun `Tildel neste ledige oppgave som ikke gjelder adressebeskyttede personer`() {
        DBTestHelper.withMigratedDb { ds ->

            val eldsteOppgaveMedAdressebeskyttelse =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(5),
                    person =
                        Person(
                            ident = "12345123451",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = FORTROLIG,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            val eldsteOppgaveUtenAdressebeskyttelse =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(1),
                    person =
                        Person(
                            ident = "11111222222",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            val saksbehandlernUtenTilgangTilAdressebeskyttede =
                Saksbehandler(
                    navIdent = "NAVIdent2",
                    grupper = emptySet(),
                    tilganger = emptySet(),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val nesteOppgave =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandlernUtenTilgangTilAdressebeskyttede.navIdent,
                            utførtAv = saksbehandlernUtenTilgangTilAdressebeskyttede,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            harBeslutterRolle = false,
                            navIdent = saksbehandlernUtenTilgangTilAdressebeskyttede.navIdent,
                        ),
                )
            requireNotNull(nesteOppgave)
            nesteOppgave.oppgaveId shouldBe eldsteOppgaveUtenAdressebeskyttelse.oppgaveId
            nesteOppgave.behandlerIdent shouldBe saksbehandlernUtenTilgangTilAdressebeskyttede.navIdent
            nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING

            val saksbehandlerMedTilgangTilEgneAnsatte =
                Saksbehandler(
                    navIdent = "NAVIdent3",
                    grupper = emptySet(),
                )
            val nesteOppgaveMedTilgang =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandlerMedTilgangTilEgneAnsatte.navIdent,
                            utførtAv = saksbehandlerMedTilgangTilEgneAnsatte,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            egneAnsatteTilgang = true,
                            adressebeskyttelseTilganger =
                                setOf(
                                    UGRADERT,
                                    FORTROLIG,
                                ),
                            navIdent = saksbehandlerMedTilgangTilEgneAnsatte.navIdent,
                        ),
                )!!

            nesteOppgaveMedTilgang.oppgaveId shouldBe eldsteOppgaveMedAdressebeskyttelse.oppgaveId
            nesteOppgaveMedTilgang.behandlerIdent shouldBe saksbehandlerMedTilgangTilEgneAnsatte.navIdent
            nesteOppgaveMedTilgang.tilstand().type shouldBe UNDER_BEHANDLING
        }
    }

    @Test
    fun `Tildel neste ledige oppgave ved sortering på personident`() {
        DBTestHelper.withMigratedDb { ds ->
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå.minusDays(5),
                person =
                    Person(
                        ident = "12345123451",
                        skjermesSomEgneAnsatte = false,
                        adressebeskyttelseGradering = UGRADERT,
                        inhabileNavIdenter = emptyList(),
                    ),
            )

            val oppgaveSomSkalTildeles =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(1),
                    person =
                        Person(
                            ident = "11111222222",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                )

            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå,
                person =
                    Person(
                        ident = "25016988888",
                        skjermesSomEgneAnsatte = false,
                        adressebeskyttelseGradering = UGRADERT,
                        inhabileNavIdenter = emptyList(),
                    ),
            )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            val nesteOppgave =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = saksbehandler.navIdent,
                            sorteringsfelt = TildelNesteOppgaveFilter.Sorteringsfelt.PERSONIDENT,
                            sortering = TildelNesteOppgaveFilter.Sortering.ASC,
                        ),
                )!!
            nesteOppgave.oppgaveId shouldBe oppgaveSomSkalTildeles.oppgaveId
            nesteOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING
        }
    }

    @Test
    fun `Ved tildeling av neste oppgave, skal det lagres en tilstandsendring i tilstandsendringsloggen`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå,
                    emneknagger = setOf("Testknagg"),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val saksbehandler =
                Saksbehandler(
                    navIdent = "NAVIdent",
                    grupper = emptySet(),
                )

            val nesteOppgaveHendelse =
                NesteOppgaveHendelse(
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                )
            val rehydrertOppgave = repo.hentOppgave(oppgave.oppgaveId)
            val antallTilstandsendringer = rehydrertOppgave.tilstandslogg.size

            val filter =
                TildelNesteOppgaveFilter(
                    periode = Periode.UBEGRENSET_PERIODE,
                    emneknaggGruppertPerKategori = mapOf(EmneknaggKategori.UDEFINERT to setOf("Testknagg")),
                    adressebeskyttelseTilganger = setOf(UGRADERT),
                    navIdent = saksbehandler.navIdent,
                )
            val nesteOppgave = repo.tildelOgHentNesteOppgave(nesteOppgaveHendelse, filter)
            nesteOppgave!!.tilstandslogg.size shouldBe antallTilstandsendringer + 1
        }
    }

    @Test
    fun `Skal ikke få tildelt kontrolloppgave som man selv har saksbehandlet`() {
        DBTestHelper.withMigratedDb { ds ->
            val saksbehandlerUtført =
                Saksbehandler(
                    navIdent = "saksbehandlerUtført",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )

            val annenBeslutter =
                Saksbehandler(
                    navIdent = "annenBeslutter",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )
            val oppgaveId = UUIDv7.ny()

            val tilstandsloggUnderBehandling =
                OppgaveTilstandslogg(
                    Tilstandsendring(
                        tilstand = UNDER_BEHANDLING,
                        hendelse =
                            NesteOppgaveHendelse(
                                ansvarligIdent = annenBeslutter.navIdent,
                                utførtAv = annenBeslutter,
                            ),
                        tidspunkt = LocalDateTime.now().minusDays(3),
                    ),
                    Tilstandsendring(
                        tilstand = UNDER_BEHANDLING,
                        hendelse =
                            NesteOppgaveHendelse(
                                ansvarligIdent = saksbehandlerUtført.navIdent,
                                utførtAv = saksbehandlerUtført,
                            ),
                        tidspunkt = LocalDateTime.now().minusDays(2),
                    ),
                    Tilstandsendring(
                        tilstand = Oppgave.Tilstand.Type.PAA_VENT,
                        hendelse =
                            UtsettOppgaveHendelse(
                                oppgaveId = oppgaveId,
                                navIdent = saksbehandlerUtført.navIdent,
                                utsattTil = LocalDate.now(),
                                beholdOppgave = true,
                                utførtAv = saksbehandlerUtført,
                            ),
                        tidspunkt = LocalDateTime.now().minusDays(1),
                    ),
                    Tilstandsendring(
                        tilstand = UNDER_BEHANDLING,
                        hendelse =
                            PåVentFristUtgåttHendelse(
                                oppgaveId = oppgaveId,
                                utførtAv = Applikasjon.DpSaksbehandling,
                            ),
                        tidspunkt = LocalDateTime.now().minusHours(1),
                    ),
                    Tilstandsendring(
                        tilstand = KLAR_TIL_KONTROLL,
                        hendelse =
                            SendTilKontrollHendelse(
                                oppgaveId = oppgaveId,
                                utførtAv = saksbehandlerUtført,
                            ),
                        tidspunkt = LocalDateTime.now(),
                    ),
                )

            val oppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    id = oppgaveId,
                    tilstand = Oppgave.KlarTilKontroll,
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    tilstandslogg = tilstandsloggUnderBehandling,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo.tildelOgHentNesteOppgave(
                nesteOppgaveHendelse =
                    NesteOppgaveHendelse(
                        ansvarligIdent = saksbehandlerUtført.navIdent,
                        utførtAv = saksbehandlerUtført,
                    ),
                filter =
                    TildelNesteOppgaveFilter(
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = emptyMap(),
                        egneAnsatteTilgang = saksbehandlerUtført.tilganger.contains(TilgangType.EGNE_ANSATTE),
                        adressebeskyttelseTilganger = saksbehandlerUtført.adressebeskyttelseTilganger(),
                        harBeslutterRolle = saksbehandlerUtført.tilganger.contains(TilgangType.BESLUTTER),
                        navIdent = saksbehandlerUtført.navIdent,
                    ),
            ) shouldBe null

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = annenBeslutter.navIdent,
                            utførtAv = annenBeslutter,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = annenBeslutter.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = annenBeslutter.adressebeskyttelseTilganger(),
                            harBeslutterRolle = annenBeslutter.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = annenBeslutter.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe oppgave.oppgaveId
                        it.behandlerIdent shouldBe annenBeslutter.navIdent
                        it.tilstand() shouldBe Oppgave.UnderKontroll()
                    }
                }
        }
    }

    @Test
    fun `Etter overføring sperres mottaker fra kontroll uten at overføringen blir en statistikkandidat`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.UnderBehandling,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = UNDER_BEHANDLING,
                                hendelse =
                                    NesteOppgaveHendelse(
                                        ansvarligIdent = saksbehandler.navIdent,
                                        utførtAv = saksbehandler,
                                    ),
                            ),
                        ),
                )
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            oppgave.overfør(
                SettOppgaveAnsvarHendelse(oppgave.oppgaveId, beslutter.navIdent, saksbehandler, FjernOppgaveAnsvarÅrsak.FRAVÆR),
                beslutter,
            )
            val overføring = oppgave.tilstandslogg.first()
            oppgave.sendTilKontroll(SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = beslutter))
            repo.lagre(oppgave)

            repo
                .hentOppgave(oppgave.oppgaveId)
                .tilstandslogg
                .first { it.id == overføring.id }
                .hendelse shouldBe overføring.hendelse
            sessionOf(ds).use { session ->
                session.run(
                    queryOf(
                        "SELECT tilstand_id FROM statistikk_kandidat_v1 WHERE tilstand_id = :id",
                        mapOf("id" to overføring.id),
                    ).map { it.uuid("tilstand_id") }.asSingle,
                ) shouldBe null
            }

            fun nesteTilKontroll(kandidat: Saksbehandler) =
                repo.tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse = NesteOppgaveHendelse(ansvarligIdent = kandidat.navIdent, utførtAv = kandidat),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            tilstander = setOf(KLAR_TIL_KONTROLL),
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            harBeslutterRolle = TilgangType.BESLUTTER in kandidat.tilganger,
                            navIdent = kandidat.navIdent,
                        ),
                )

            nesteTilKontroll(beslutter) shouldBe null
            repo.hentOppgave(oppgave.oppgaveId).tilstand() shouldBe Oppgave.KlarTilKontroll

            val tidligereSaksbehandler = saksbehandler.copy(tilganger = saksbehandler.tilganger + TilgangType.BESLUTTER)
            nesteTilKontroll(tidligereSaksbehandler)?.oppgaveId shouldBe oppgave.oppgaveId
        }
    }

    @Test
    fun `Tildeling av neste oppgave ut fra søkefilter og tilganger`() {
        DBTestHelper.withMigratedDb { ds ->
            val saksbehandlerUtført =
                Saksbehandler(
                    navIdent = "saksbehandlerUtført",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER),
                )

            fun tilstandsloggUnderBehandling() =
                OppgaveTilstandslogg(
                    Tilstandsendring(
                        tilstand = UNDER_BEHANDLING,
                        hendelse =
                            NesteOppgaveHendelse(
                                ansvarligIdent = saksbehandlerUtført.navIdent,
                                utførtAv = saksbehandlerUtført,
                            ),
                    ),
                )

            val testSaksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandler",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER),
                )
            val vanligBeslutter =
                Saksbehandler(
                    navIdent = "vanligBeslutter",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )
            val beslutterEgneAnsatte =
                Saksbehandler(
                    navIdent = "beslutterEgneAnsatte",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER, TilgangType.EGNE_ANSATTE),
                )
            val beslutterFortroligAdresse =
                Saksbehandler(
                    navIdent = "beslutterFortroligAdresse",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER, TilgangType.FORTROLIG_ADRESSE),
                )
            val beslutterStrengtFortroligAdresse =
                Saksbehandler(
                    navIdent = "beslutterStrengtFortroligAdresse",
                    grupper = emptySet(),
                    tilganger =
                        setOf(
                            TilgangType.SAKSBEHANDLER,
                            TilgangType.BESLUTTER,
                            TilgangType.STRENGT_FORTROLIG_ADRESSE,
                        ),
                )
            val beslutterStrengtFortroligAdresseUtland =
                Saksbehandler(
                    navIdent = "beslutterStrengtFortroligAdresseUtland",
                    grupper = emptySet(),
                    tilganger =
                        setOf(
                            TilgangType.SAKSBEHANDLER,
                            TilgangType.BESLUTTER,
                            TilgangType.STRENGT_FORTROLIG_ADRESSE_UTLAND,
                        ),
                )
            val beslutterStrengtFortroligOgEgneAnsatte =
                Saksbehandler(
                    navIdent = "beslutterStrengtFortroligOgEgneAnsatte",
                    grupper = emptySet(),
                    tilganger =
                        setOf(
                            TilgangType.SAKSBEHANDLER,
                            TilgangType.BESLUTTER,
                            TilgangType.STRENGT_FORTROLIG_ADRESSE,
                            TilgangType.EGNE_ANSATTE,
                        ),
                )

            val yngsteLedigeOppgaveOpprettetIDag =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå,
                )

            val oppgaveMedEmneknagg =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(5),
                    emneknagger = setOf("Testknagg"),
                )

            val eldsteLedigeOppgaveKlarTilBehandling =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(10),
                    emneknagger = setOf("Mikke", "Mus"),
                )

            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.UnderBehandling,
                opprettet = opprettetNå.minusDays(11),
                saksbehandlerIdent = saksbehandler.navIdent,
            )

            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.FerdigBehandlet,
                opprettet = opprettetNå.minusDays(12),
                saksbehandlerIdent = testSaksbehandler.navIdent,
                tilstandslogg = tilstandsloggUnderBehandling(),
            )

            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.Opprettet,
                opprettet = opprettetNå.minusDays(13),
            )

            val eldsteKontrollOppgaveUtenSkjermingOgAdressegradering =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(14),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val eldsteKontrollOppgaveEgneAnsatteSkjerming =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(15),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    person = lagPerson(skjermesSomEgneAnsatte = true),
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val eldsteKontrollOppgaveFortroligAdresse =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(16),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    person = lagPerson(addresseBeskyttelseGradering = FORTROLIG),
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val eldsteKontrollOppgaveStrengtFortroligAdresse =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(17),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    person = lagPerson(addresseBeskyttelseGradering = STRENGT_FORTROLIG),
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val eldsteKontrollOppgaveStrengtFortroligAdresseUtland =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(18),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    person =
                        lagPerson(
                            addresseBeskyttelseGradering = AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND,
                        ),
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val eldsteKontrollOppgaveStrengtFortroligAdresseOgEgneAnsatteSkjerming =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    opprettet = opprettetNå.minusDays(19),
                    saksbehandlerIdent = saksbehandlerUtført.navIdent,
                    person =
                        lagPerson(
                            skjermesSomEgneAnsatte = true,
                            addresseBeskyttelseGradering = STRENGT_FORTROLIG,
                        ),
                    tilstandslogg = tilstandsloggUnderBehandling(),
                )

            val emneknaggFilterForTestSaksbehandler =
                TildelNesteOppgaveFilter(
                    periode = Periode.UBEGRENSET_PERIODE,
                    emneknaggGruppertPerKategori = mapOf(EmneknaggKategori.SØKNADSRESULTAT to setOf("Testknagg")),
                    adressebeskyttelseTilganger = setOf(UGRADERT),
                    navIdent = testSaksbehandler.navIdent,
                )

            val ekskluderEmneknaggMikkeFilterForTestSaksbehandler =
                TildelNesteOppgaveFilter(
                    periode = Periode.UBEGRENSET_PERIODE,
                    ekskluderEmneknagger = setOf("Mikke"),
                    adressebeskyttelseTilganger = setOf(UGRADERT),
                    navIdent = testSaksbehandler.navIdent,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = testSaksbehandler.navIdent,
                            utførtAv = testSaksbehandler,
                        ),
                    filter = emneknaggFilterForTestSaksbehandler,
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe oppgaveMedEmneknagg.oppgaveId
                        it.behandlerIdent shouldBe testSaksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = testSaksbehandler.navIdent,
                            utførtAv = testSaksbehandler,
                        ),
                    filter = ekskluderEmneknaggMikkeFilterForTestSaksbehandler,
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe yngsteLedigeOppgaveOpprettetIDag.oppgaveId
                        it.behandlerIdent shouldBe testSaksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }

            // Skal ikke hente beslutter-oppgaver
            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = testSaksbehandler.navIdent,
                            utførtAv = testSaksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = testSaksbehandler.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = testSaksbehandler.adressebeskyttelseTilganger(),
                            harBeslutterRolle = testSaksbehandler.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = testSaksbehandler.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteLedigeOppgaveKlarTilBehandling.oppgaveId
                        it.behandlerIdent shouldBe testSaksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = vanligBeslutter.navIdent,
                            utførtAv = vanligBeslutter,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = beslutter.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = beslutter.adressebeskyttelseTilganger(),
                            harBeslutterRolle = beslutter.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = beslutter.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveUtenSkjermingOgAdressegradering.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe vanligBeslutter.navIdent
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutterEgneAnsatte.navIdent,
                            utførtAv = beslutterEgneAnsatte,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = beslutterEgneAnsatte.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = beslutterEgneAnsatte.adressebeskyttelseTilganger(),
                            harBeslutterRolle = beslutterEgneAnsatte.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = beslutterEgneAnsatte.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveEgneAnsatteSkjerming.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe beslutterEgneAnsatte.navIdent
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutterFortroligAdresse.navIdent,
                            utførtAv = beslutterFortroligAdresse,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = beslutterFortroligAdresse.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = beslutterFortroligAdresse.adressebeskyttelseTilganger(),
                            harBeslutterRolle = beslutterFortroligAdresse.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = beslutterFortroligAdresse.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveFortroligAdresse.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe beslutterFortroligAdresse.navIdent
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutterStrengtFortroligAdresse.navIdent,
                            utførtAv = beslutterStrengtFortroligAdresse,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = beslutterStrengtFortroligAdresse.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = beslutterStrengtFortroligAdresse.adressebeskyttelseTilganger(),
                            harBeslutterRolle = beslutterStrengtFortroligAdresse.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = beslutterStrengtFortroligAdresse.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveStrengtFortroligAdresse.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe beslutterStrengtFortroligAdresse.navIdent
                        it.opprettet shouldBe eldsteKontrollOppgaveStrengtFortroligAdresse.opprettet
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutterStrengtFortroligAdresseUtland.navIdent,
                            utførtAv = beslutterStrengtFortroligAdresseUtland,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang = beslutterStrengtFortroligAdresseUtland.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = beslutterStrengtFortroligAdresseUtland.adressebeskyttelseTilganger(),
                            harBeslutterRolle = beslutterStrengtFortroligAdresseUtland.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = beslutterStrengtFortroligAdresseUtland.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveStrengtFortroligAdresseUtland.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe beslutterStrengtFortroligAdresseUtland.navIdent
                    }
                }

            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = beslutterStrengtFortroligOgEgneAnsatte.navIdent,
                            utførtAv = beslutterStrengtFortroligOgEgneAnsatte,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            egneAnsatteTilgang =
                                beslutterStrengtFortroligOgEgneAnsatte.tilganger.contains(
                                    TilgangType.EGNE_ANSATTE,
                                ),
                            adressebeskyttelseTilganger = beslutterStrengtFortroligOgEgneAnsatte.adressebeskyttelseTilganger(),
                            harBeslutterRolle =
                                beslutterStrengtFortroligOgEgneAnsatte.tilganger.contains(
                                    TilgangType.BESLUTTER,
                                ),
                            navIdent = beslutterStrengtFortroligOgEgneAnsatte.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteKontrollOppgaveStrengtFortroligAdresseOgEgneAnsatteSkjerming.oppgaveId
                        it.tilstand().type shouldBe Oppgave.Tilstand.Type.UNDER_KONTROLL
                        it.sisteBeslutterIdent shouldBe beslutterStrengtFortroligOgEgneAnsatte.navIdent
                    }
                }
        }
    }

    @Test
    fun `Skal få tildelt oppgave sortert etter id hvis opprettet har samme verdi`() {
        DBTestHelper.withMigratedDb { ds ->
            val iDag = LocalDate.now()
            val iGår = LocalDate.now().minusDays(1)
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = iDag.atStartOfDay(),
            )
            val forventetOppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iGår.atStartOfDay(),
                )
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = iGår.atStartOfDay(),
            )
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = iGår.atStartOfDay(),
            )

            PostgresOppgaveRepository(DatabaseSession(ds))
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            egneAnsatteTilgang = saksbehandler.tilganger.contains(TilgangType.EGNE_ANSATTE),
                            adressebeskyttelseTilganger = saksbehandler.adressebeskyttelseTilganger(),
                            harBeslutterRolle = saksbehandler.tilganger.contains(TilgangType.BESLUTTER),
                            navIdent = saksbehandler.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe forventetOppgave.oppgaveId
                    }
                }
        }
    }

    @Test
    fun `Tildeling av neste oppgave ut fra søkefilter med og uten harDpSak`() {
        DBTestHelper.withMigratedDb { ds ->
            val sakRepo = PostgresSakRepository(DatabaseSession(ds))
            val eldsteOppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(8),
                    person = testPerson,
                )
            val nestEldsteOppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(4),
                    person = testPerson,
                )

            val personSomHarDpSak =
                Person(
                    ident = "03030311221",
                    skjermesSomEgneAnsatte = false,
                    adressebeskyttelseGradering = UGRADERT,
                    inhabileNavIdenter = emptyList(),
                )
            val oppgaveForPersonMedDpSak =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(1),
                    person = personSomHarDpSak,
                )
            sakRepo.hentSakIdForBehandlingId(oppgaveForPersonMedDpSak.behandling.behandlingId).let { sakId ->
                sakRepo.merkSakenSomDpSak(sakId = sakId, erDpSak = true)
            }

            val personSomHarDpSakMedNødbrems =
                Person(
                    ident = "08080066226",
                    skjermesSomEgneAnsatte = false,
                    adressebeskyttelseGradering = UGRADERT,
                    inhabileNavIdenter = emptyList(),
                )
            val oppgaveForNødbremsetPersonMedDpSak =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå.minusDays(2),
                    person = personSomHarDpSakMedNødbrems,
                )
            sakRepo.hentSakIdForBehandlingId(oppgaveForNødbremsetPersonMedDpSak.behandling.behandlingId).let { sakId ->
                sakRepo.merkSakenSomDpSak(sakId = sakId, erDpSak = true)
            }
            ds.nødbremsPerson(personSomHarDpSakMedNødbrems.id)
            val åpentFilter =
                TildelNesteOppgaveFilter(
                    periode = Periode.UBEGRENSET_PERIODE,
                    adressebeskyttelseTilganger = setOf(UGRADERT),
                    navIdent = saksbehandler.navIdent,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter = åpentFilter,
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe eldsteOppgave.oppgaveId
                        it.behandlerIdent shouldBe saksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }
            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            harDpSak = true,
                            navIdent = saksbehandler.navIdent,
                        ),
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe oppgaveForPersonMedDpSak.oppgaveId
                        it.behandlerIdent shouldBe saksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }
            repo
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter = åpentFilter,
                ).let {
                    assertSoftly {
                        require(it != null) { "Skal finne en oppgave" }
                        it.oppgaveId shouldBe nestEldsteOppgave.oppgaveId
                        it.behandlerIdent shouldBe saksbehandler.navIdent
                        it.tilstand() shouldBe Oppgave.UnderBehandling
                    }
                }
        }
    }

    @Test
    fun `Skal kunne lagre en oppgave flere ganger`() {
        DBTestHelper.withOppgave(oppgave = testOppgave) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            shouldNotThrowAny {
                repo.lagre(testOppgave)
                repo.lagre(testOppgave)
            }
        }
    }

    @Test
    fun `Skal kunne lagre og hente en oppgave med notat`() {
        val testOppgave = lagOppgave(tilstand = Oppgave.KlarTilKontroll)
        DBTestHelper.withOppgave(testOppgave) { ds ->
            testOppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = testOppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            testOppgave.lagreNotat(
                NotatHendelse(
                    oppgaveId = testOppgave.oppgaveId,
                    tekst = "Dette er et notat",
                    utførtAv = beslutter,
                ),
            )
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(testOppgave)
            val oppgaveFraDatabase = repo.hentOppgave(testOppgave.oppgaveId)

            oppgaveFraDatabase shouldBe testOppgave
        }
    }

    @Test
    fun `Skal kunne lagre notatet til en oppgave`() {
        val oppgave = lagOppgave(tilstand = Oppgave.KlarTilKontroll)
        DBTestHelper.withOppgave(oppgave) { ds ->

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            oppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    beslutter.navIdent,
                    beslutter,
                ),
            )
            repo.lagre(oppgave)
            repo.hentOppgave(oppgave.oppgaveId).tilstand().notat() shouldBe null

            oppgave.lagreNotat(
                NotatHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    tekst = "Dette er et notat",
                    utførtAv = beslutter,
                ),
            )
            repo.lagreNotatFor(oppgave)
            repo.finnNotat(oppgave.tilstandslogg.first().id)?.hentTekst().let {
                it shouldBe "Dette er et notat"
            }
        }
    }

    @Test
    fun `Skal kunne finne et notat`() {
        val oppgave = lagOppgave(tilstand = Oppgave.KlarTilKontroll)
        DBTestHelper.withOppgave(oppgave) { ds ->

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            oppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    beslutter.navIdent,
                    beslutter,
                ),
            )
            oppgave.lagreNotat(
                NotatHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    tekst = "Dette er et notat",
                    utførtAv = beslutter,
                ),
            )
            repo.lagre(oppgave)

            repo.finnNotat(oppgave.tilstandslogg.first().id)?.hentTekst().let {
                it shouldBe "Dette er et notat"
            }

            repo.finnNotat(UUIDv7.ny()) shouldBe null
        }
    }

    @Test
    fun `Skal kunne lagre og hente en oppgave`() {
        val behandling = lagBehandling()
        val testOppgave = lagOppgave(behandling = behandling, person = testPerson)

        DBTestHelper.withBehandling(behandling = behandling, person = testPerson) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(testOppgave)
            val oppgaveFraDatabase = repo.hentOppgave(testOppgave.oppgaveId)
            oppgaveFraDatabase shouldBe testOppgave
        }
    }

    @Test
    fun `Skal kunne slette et notat for en oppgave`() {
        val testOppgave = lagOppgave(tilstand = Oppgave.KlarTilKontroll)
        DBTestHelper.withOppgave(testOppgave) { ds ->

            testOppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = testOppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            testOppgave.lagreNotat(
                NotatHendelse(
                    oppgaveId = testOppgave.oppgaveId,
                    tekst = "Dette er et notat",
                    utførtAv = beslutter,
                ),
            )
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(testOppgave)

            val oppgaveFraDatabase = repo.hentOppgave(testOppgave.oppgaveId)

            oppgaveFraDatabase shouldBe testOppgave
            oppgaveFraDatabase.tilstand().notat()!!.hentTekst() shouldBe "Dette er et notat"

            repo.slettNotatFor(oppgaveFraDatabase)
            repo.hentOppgave(testOppgave.oppgaveId).tilstand().notat() shouldBe null

            repo.slettNotatFor(oppgaveFraDatabase)
        }
    }

    @Test
    fun `Skal kunne lagre og hente tilstandslogg for en spesifikk oppgave`() {
        val nå = LocalDateTime.now()
        val tilstandslogg =
            OppgaveTilstandslogg(
                Tilstandsendring(
                    tilstand = KLAR_TIL_KONTROLL,
                    hendelse =
                        SendTilKontrollHendelse(
                            oppgaveId = oppgaveIdTest,
                            utførtAv = saksbehandler,
                        ),
                    tidspunkt = nå.minusDays(2).truncatedTo(ChronoUnit.SECONDS),
                ),
                Tilstandsendring(
                    tilstand = Oppgave.Tilstand.Type.UNDER_KONTROLL,
                    hendelse =
                        SettOppgaveAnsvarHendelse(
                            oppgaveId = oppgaveIdTest,
                            beslutter.navIdent,
                            beslutter,
                        ),
                    tidspunkt = nå.minusDays(1).truncatedTo(ChronoUnit.SECONDS),
                ),
                Tilstandsendring(
                    tilstand = Oppgave.Tilstand.Type.FERDIG_BEHANDLET,
                    hendelse =
                        GodkjentBehandlingHendelse(
                            oppgaveId = oppgaveIdTest,
                            meldingOmVedtak = "<h1>This is HTML</h1>",
                            utførtAv = beslutter,
                        ),
                    tidspunkt = nå.truncatedTo(ChronoUnit.SECONDS),
                ),
            )
        val testOppgave = lagOppgave(tilstandslogg = tilstandslogg, oppgaveId = oppgaveIdTest)
        DBTestHelper.withOppgave(testOppgave) { ds ->

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgaveFraDatabase = repo.hentOppgave(testOppgave.oppgaveId)
            oppgaveFraDatabase.tilstandslogg.size shouldBe testOppgave.tilstandslogg.size
            oppgaveFraDatabase.tilstandslogg.forEachIndexed { index, tilstandsendring ->
                val testOppgaveTilstandsendring = testOppgave.tilstandslogg[index]
                tilstandsendring.tilstand shouldBe testOppgaveTilstandsendring.tilstand
                tilstandsendring.id shouldBe testOppgaveTilstandsendring.id
                tilstandsendring.hendelse shouldBe testOppgaveTilstandsendring.hendelse
                tilstandsendring.tidspunkt.truncatedTo(ChronoUnit.MILLIS) shouldBe
                    testOppgaveTilstandsendring.tidspunkt.truncatedTo(ChronoUnit.MILLIS)
            }
        }
    }

    @Test
    fun `Skal kunne endre tilstand på en oppgave`() {
        val testOppgave = lagOppgave(tilstand = Oppgave.KlarTilBehandling)
        DBTestHelper.withOppgave(testOppgave) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo.lagre(testOppgave)
            repo.hentOppgave(testOppgave.oppgaveId).tilstand().type shouldBe KLAR_TIL_BEHANDLING

            repo.lagre(testOppgave.copy(tilstand = Oppgave.FerdigBehandlet))
            repo
                .hentOppgave(testOppgave.oppgaveId)
                .tilstand()
                .type shouldBe Oppgave.Tilstand.Type.FERDIG_BEHANDLET
        }
    }

    @Test
    fun `CRUD på oppgave i tilstand PAA_VENT`() {
        val testOppgave = lagOppgave(tilstand = Oppgave.UnderBehandling)
        val utsattTil = LocalDate.now().plusDays(1)
        DBTestHelper.withOppgave(testOppgave) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(
                testOppgave.copy(
                    tilstand = Oppgave.PåVent,
                    utsattTil = utsattTil,
                ),
            )
            repo.hentOppgave(testOppgave.oppgaveId).let { oppgave: Oppgave ->
                oppgave.tilstand() shouldBe Oppgave.PåVent
                oppgave.utsattTil() shouldBe utsattTil
            }
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver filtrert på type utløsende hendelse`() {
        DBTestHelper.withMigratedDb { ds ->
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                type = HendelseBehandler.DpBehandling.Søknad,
                opprettet = opprettetNå,
            )
            val klageOppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    type = HendelseBehandler.Intern.Klage,
                    opprettet = opprettetNå,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .søk(
                    søkeFilter =
                        Søkefilter(
                            tilstander =
                                Oppgave.Tilstand.Type.entries
                                    .toSet(),
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = emptyMap(),
                            utløstAvTyper = setOf(HendelseBehandler.Intern.Klage),
                        ),
                ).oppgaver shouldBe listOf(klageOppgave.tilOppgaveOversikt())
        }
    }

    @Test
    fun `Skal kunne søke fram alle oppgaver for en gitt person, sortert på opprettet`() {
        val ola =
            Person(
                ident = "12345678910",
                skjermesSomEgneAnsatte = false,
                adressebeskyttelseGradering = UGRADERT,
                inhabileNavIdenter = emptyList(),
            )
        val gry =
            Person(
                ident = "10987654321",
                skjermesSomEgneAnsatte = false,
                adressebeskyttelseGradering = UGRADERT,
                inhabileNavIdenter = emptyList(),
            )

        DBTestHelper.withMigratedDb { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgave1TilOla =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    person = ola,
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = opprettetNå,
                )
            val oppgave2TilOla =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    person = ola,
                    tilstand = Oppgave.FerdigBehandlet,
                    opprettet = opprettetNå.minusDays(1),
                )
            val oppgave3TilOlaSomIkkeErSøkbar =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    person = ola,
                    tilstand = Oppgave.AvbruttMaskinelt,
                    opprettet = opprettetNå.minusDays(1),
                )
            val oppgave1TilGry =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    person = gry,
                    tilstand = Oppgave.FerdigBehandlet,
                    opprettet = opprettetNå.minusDays(2),
                )
            repo.finnOppgaverFor(ola.ident) shouldNotContain oppgave3TilOlaSomIkkeErSøkbar.tilOppgaveOversikt()
            repo.finnOppgaverFor(ola.ident) shouldBe
                listOf(
                    oppgave1TilOla.tilOppgaveOversikt(),
                    oppgave2TilOla.tilOppgaveOversikt(),
                )
            repo.finnOppgaverFor(gry.ident) shouldBe listOf(oppgave1TilGry.tilOppgaveOversikt())
        }
    }

    @Test
    fun `Skal hente en oppgave basert på behandlingId`() {
        DBTestHelper.withOppgave(oppgave = testOppgave) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.hentOppgaveForBehandling(testOppgave.behandling.behandlingId) shouldBe testOppgave

            shouldThrow<DataNotFoundException> {
                repo.hentOppgaveForBehandling(behandlingId = UUIDv7.ny())
            }
        }
    }

    @Test
    fun `Skal finne en oppgave basert på behandlingId hvis den finnes`() {
        DBTestHelper.withOppgave(testOppgave) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.finnOppgaveForBehandling(testOppgave.behandling.behandlingId) shouldBe testOppgave
            repo.finnOppgaveForBehandling(behandlingId = UUIDv7.ny()) shouldBe null
        }
    }

    @Test
    fun `Skal kunne hente oppgave basert på søknadId og personIdent`() {
        val søknadId = UUIDv7.ny()
        val hendelse =
            SøknadsbehandlingOpprettetHendelse(
                søknadId = søknadId,
                behandlingId = UUIDv7.ny(),
                ident = dbTestPerson.ident,
                opprettet = dbOpprettetNå,
            )
        val behandling =
            Behandling(
                behandlingId = hendelse.behandlingId,
                opprettet = hendelse.opprettet,
                hendelse = hendelse,
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
            )
        DBTestHelper.withBehandling(
            behandling = behandling,
        ) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgave =
                lagOppgave(
                    oppgaveId = UUIDv7.ny(),
                    behandling = behandling,
                    person = dbTestPerson,
                )
            repo.lagre(oppgave = oppgave)
            repo.finnOppgaveForSøknad(ident = hendelse.ident, søknadId = søknadId) shouldBe oppgave
        }
    }

    @Test
    fun `Skal kunne hente oppgavetilstand for søknad`() {
        val hendelse =
            SøknadsbehandlingOpprettetHendelse(
                søknadId = UUIDv7.ny(),
                behandlingId = UUIDv7.ny(),
                ident = "12345678910",
                opprettet = LocalDateTime.now(),
            )
        val person =
            Person(
                id = UUIDv7.ny(),
                ident = hendelse.ident,
                skjermesSomEgneAnsatte = false,
                adressebeskyttelseGradering = UGRADERT,
                inhabileNavIdenter = emptyList(),
            )

        val behandling =
            Behandling(
                behandlingId = hendelse.behandlingId,
                opprettet = hendelse.opprettet,
                hendelse = hendelse,
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
            )

        DBTestHelper.withBehandling(
            person = person,
            sak =
                Sak(
                    sakId = UUIDv7.ny(),
                    opprettet = hendelse.opprettet,
                    behandlinger = mutableSetOf(behandling),
                ),
        ) { ds ->
            val oppgave =
                lagOppgave(
                    oppgaveId = UUIDv7.ny(),
                    behandling = behandling,
                    person = person,
                )
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(oppgave = oppgave)

            repo.oppgaveTilstandForSøknad(
                ident = hendelse.ident,
                søknadId = hendelse.søknadId,
            ) shouldBe KLAR_TIL_BEHANDLING

            repo.oppgaveTilstandForSøknad(
                ident = hendelse.ident,
                søknadId = UUIDv7.ny(),
            ) shouldBe null
        }
    }

    @Test
    fun `Skal hente oppgaveId fra behandlingId`() {
        val behandling = lagBehandling(utløstAvType = HendelseBehandler.DpBehandling.Søknad)
        val oppgave = lagOppgave(behandling = behandling)

        DBTestHelper.withBehandling(behandling = behandling) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(oppgave)
            repo.hentOppgaveIdFor(behandlingId = behandling.behandlingId) shouldBe oppgave.oppgaveId
            repo.hentOppgaveIdFor(behandlingId = UUIDv7.ny()) shouldBe null
        }
    }

    @Test
    fun `Skal kunne finne behandlingId fra oppgaveId`() {
        val behandling = lagBehandling(utløstAvType = HendelseBehandler.DpBehandling.Søknad)
        val oppgave = lagOppgave(behandling = behandling)

        DBTestHelper.withBehandling(behandling = behandling) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(oppgave)
            repo.hentBehandlingIdFor(oppgaveId = oppgave.oppgaveId) shouldBe behandling.behandlingId

            shouldThrow<DataNotFoundException> { repo.hentBehandlingIdFor(oppgaveId = UUIDv7.ny()) }
        }
    }

    @Test
    fun `Skal lagre distinkte emneknagger`() {
        DBTestHelper.withMigratedDb { ds ->
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(emneknagger = setOf("hubba", "bubba"))
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(emneknagger = setOf("hubba"))
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                emneknagger =
                    setOf(
                        "Ettersending av dokumentasjon",
                        "Ettersending2",
                        "Meldeperiode(2026-01-05)",
                    ),
            )

            PostgresOppgaveRepository(DatabaseSession(ds)).let {
                it.hentDistinkteEmneknagger() shouldBe setOf("hubba", "bubba")
            }
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver filtrert på emneknagger`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgave1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    emneknagger = setOf("hubba", "bubba"),
                    opprettet = opprettetNå,
                )
            val oppgave2 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(emneknagger = setOf("hubba"), opprettet = opprettetNå)
            val oppgave3 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(emneknagger = emptySet(), opprettet = opprettetNå)
            val oppgave4 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    emneknagger = setOf("mummitrollet"),
                    opprettet = opprettetNå,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = emptyMap(),
                    ),
                ).oppgaver shouldBe
                listOf(
                    oppgave1.tilOppgaveOversikt(),
                    oppgave2.tilOppgaveOversikt(),
                    oppgave3.tilOppgaveOversikt(),
                    oppgave4.tilOppgaveOversikt(),
                )

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = mapOf(EmneknaggKategori.UDEFINERT to setOf("hubba")),
                    ),
                ).oppgaver shouldBe listOf(oppgave1.tilOppgaveOversikt(), oppgave2.tilOppgaveOversikt())

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = mapOf(EmneknaggKategori.UDEFINERT to setOf("bubba")),
                    ),
                ).oppgaver shouldBe listOf(oppgave1.tilOppgaveOversikt())

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori =
                            mapOf(
                                EmneknaggKategori.UDEFINERT to
                                    setOf(
                                        "hubba",
                                        "bubba",
                                    ),
                            ),
                    ),
                ).oppgaver shouldBe listOf(oppgave1.tilOppgaveOversikt(), oppgave2.tilOppgaveOversikt())

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        emneknaggGruppertPerKategori = mapOf(EmneknaggKategori.UDEFINERT to setOf("hubba")),
                        ekskluderEmneknagger = setOf("bubba"),
                    ),
                ).oppgaver shouldBe listOf(oppgave2.tilOppgaveOversikt())

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        ekskluderEmneknagger = setOf("hubba", "bubba"),
                    ),
                ).oppgaver shouldBe listOf(oppgave3.tilOppgaveOversikt(), oppgave4.tilOppgaveOversikt())
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver tilhørende personer med sak i dp-sak`() {
        DBTestHelper.withMigratedDb { ds ->
            val sakRepo = PostgresSakRepository(DatabaseSession(ds))
            val oppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(3))

            val personMedDpSak =
                Person(
                    ident = "02020299999",
                    skjermesSomEgneAnsatte = false,
                    adressebeskyttelseGradering = UGRADERT,
                    inhabileNavIdenter = emptyList(),
                )
            val oppgaveDpSak =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå.minusDays(2),
                    person = personMedDpSak,
                )
            sakRepo.hentSakIdForBehandlingId(oppgaveDpSak.behandling.behandlingId).let { sakId ->
                sakRepo.merkSakenSomDpSak(sakId = sakId, erDpSak = true)
            }

            val nødbremsetPerson =
                Person(
                    ident = "11220077777",
                    skjermesSomEgneAnsatte = false,
                    adressebeskyttelseGradering = UGRADERT,
                    inhabileNavIdenter = emptyList(),
                )
            val oppgaveForNødbremset =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå.minusDays(1),
                    person = nødbremsetPerson,
                )
            sakRepo.hentSakIdForBehandlingId(oppgaveForNødbremset.behandling.behandlingId).let { sakId ->
                sakRepo.merkSakenSomDpSak(sakId = sakId, erDpSak = true)
            }
            ds.nødbremsPerson(nødbremsetPerson.id)

            val oppgaveRepo = PostgresOppgaveRepository(DatabaseSession(ds))
            oppgaveRepo
                .søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode = Periode.UBEGRENSET_PERIODE,
                    ),
                ).oppgaver shouldBe
                listOf(
                    oppgave.tilOppgaveOversikt(),
                    oppgaveDpSak.tilOppgaveOversikt(),
                    oppgaveForNødbremset.tilOppgaveOversikt(),
                )

            oppgaveRepo
                .søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode = Periode.UBEGRENSET_PERIODE,
                        harDpSak = true,
                    ),
                ).oppgaver shouldBe listOf(oppgaveDpSak.tilOppgaveOversikt())
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver for en gitt saksbehandlerident`() {
        val enUkeSiden = opprettetNå.minusDays(7)
        val saksbehandler1 = "saksbehandler1"
        val saksbehandler2 = "saksbehandler2"

        DBTestHelper.withMigratedDb { ds ->
            val oppgaveUnderBehandlingEidAvSB1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.UnderBehandling,
                    opprettet = enUkeSiden,
                    saksbehandlerIdent = saksbehandler1,
                    emneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn),
                )
            val oppgaveUnderBehandlingEidAvSB2 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.UnderBehandling,
                    saksbehandlerIdent = saksbehandler2,
                    emneknagger = setOf(Emneknagg.Regelknagg.AVSLAG_MINSTEINNTEKT.visningsnavn),
                )
            val oppgaveFerdigBehandletEidAvSB1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.FerdigBehandlet,
                    saksbehandlerIdent = saksbehandler2,
                    beslutterIdent = saksbehandler1,
                    emneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn),
                )
            val oppgaveKlarTilBehandlingUtenSaksbehandler =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    saksbehandlerIdent = null,
                    emneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler1,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 2
                    it.oppgaver
                        .let {
                            it.size shouldBe 2
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB1
                            it[1] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler1,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 2
                    it.oppgaver
                        .let {
                            it.size shouldBe 2
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB1
                            it[1] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler1,
                        kunTildelteOppgaver = true,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 2
                    it.oppgaver
                        .let {
                            it.size shouldBe 2
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB1
                            it[1] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler2,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 2
                    it.oppgaver
                        .let {
                            it.size shouldBe 2
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB2
                            it[1] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler2,
                        kunTildelteOppgaver = true,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 1
                    it.oppgaver
                        .let {
                            it.size shouldBe 1
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB2
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        kunTildelteOppgaver = true,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 3
                    it.oppgaver
                        .let {
                            it.size shouldBe 3
                            it[0] shouldBeSame oppgaveUnderBehandlingEidAvSB1
                            it[1] shouldBeSame oppgaveUnderBehandlingEidAvSB2
                            it[2] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = null,
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 4
                    it.oppgaver.size shouldBe 4
                }
            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        behandlerIdent = saksbehandler2,
                        emneknaggGruppertPerKategori =
                            mapOf(
                                Emneknagg.Regelknagg.INNVILGELSE.kategori to setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn),
                            ),
                    ),
                ).let {
                    it.totaltAntallOppgaver shouldBe 1
                    it.oppgaver
                        .let {
                            it.size shouldBe 1
                            it[0] shouldBeSame oppgaveFerdigBehandletEidAvSB1
                        }
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        utenBehandler = true,
                    ),
                ).oppgaver
                .let {
                    it.size shouldBe 1
                    it[0] shouldBeSame oppgaveKlarTilBehandlingUtenSaksbehandler
                }
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver filtrert på tilstand og opprettet`() {
        val enUkeSiden = opprettetNå.minusDays(7)

        DBTestHelper.withMigratedDb { ds ->
            val oppgaveUnderBehandlingEnUkeGammel =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.UnderBehandling,
                    opprettet = enUkeSiden,
                    saksbehandlerIdent = saksbehandler.navIdent,
                )
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå,
            )
            this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                tilstand = Oppgave.KlarTilBehandling,
                opprettet = opprettetNå.minusDays(1),
            )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .søk(
                    Søkefilter(
                        tilstander = setOf(UNDER_BEHANDLING),
                        periode = Periode.UBEGRENSET_PERIODE,
                    ),
                ).oppgaver
                .single() shouldBeSame oppgaveUnderBehandlingEnUkeGammel

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            setOf(
                                KLAR_TIL_BEHANDLING,
                                UNDER_BEHANDLING,
                            ),
                        periode = Periode.UBEGRENSET_PERIODE,
                    ),
                ).oppgaver.size shouldBe 3

            repo
                .søk(
                    Søkefilter(
                        periode = Periode.UBEGRENSET_PERIODE,
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        behandlerIdent = null,
                        personIdent = null,
                        oppgaveId = null,
                        behandlingId = null,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 3
                    it.oppgaver.map { oppgave -> oppgave.tilstand }.toSet() shouldBe
                        setOf(UNDER_BEHANDLING, KLAR_TIL_BEHANDLING)
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode =
                            Periode(
                                fom = enUkeSiden.plusDays(1).toLocalDate(),
                                tom = enUkeSiden.plusDays(2).toLocalDate(),
                            ),
                    ),
                ).oppgaver.size shouldBe 0

            repo
                .søk(
                    Søkefilter(
                        tilstander = setOf(UNDER_BEHANDLING),
                        periode =
                            Periode(
                                fom = enUkeSiden.minusDays(1).toLocalDate(),
                                tom = enUkeSiden.plusDays(2).toLocalDate(),
                            ),
                    ),
                ).oppgaver.size shouldBe 1

            repo
                .søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode =
                            Periode(
                                fom = opprettetNå.toLocalDate(),
                                tom = opprettetNå.toLocalDate(),
                            ),
                    ),
                ).oppgaver.size shouldBe 1

            repo
                .søk(
                    Søkefilter(
                        tilstander = emptySet(),
                        periode =
                            Periode(
                                fom = opprettetNå.toLocalDate(),
                                tom = opprettetNå.toLocalDate(),
                            ),
                    ),
                ).oppgaver.size shouldBe 1
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver opprettet en bestemt dato, uavhengig av tid på døgnet`() {
        DBTestHelper.withMigratedDb { ds ->
            val iDag = LocalDate.now()
            val iGår: LocalDate = iDag.minusDays(1)
            val iForgårs = iDag.minusDays(2)
            val iForgårsSåSeintPåDagenSomMulig = LocalDateTime.of(iForgårs, LocalTime.MAX.minusSeconds(1))
            val iGårSåTidligPåDagenSomMulig = LocalDateTime.of(iGår, LocalTime.MIN)
            val iGårSåSeintPåDagenSomMulig = LocalDateTime.of(iGår, LocalTime.MAX.minusSeconds(1))
            val iDagSåTidligPåDagenSomMulig = LocalDateTime.of(iDag, LocalTime.MIN)
            val oppgaveOpprettetTidligIGår =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iGårSåTidligPåDagenSomMulig,
                )
            val oppgaveOpprettetSeintIGår =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iGårSåSeintPåDagenSomMulig,
                )
            val oppgaveiForgårsSåSeintPåDagenSomMulig =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iForgårsSåSeintPåDagenSomMulig,
                )

            val oppgaveiDagSåTidligPåDagenSomMulig =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iDagSåTidligPåDagenSomMulig,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgaver =
                repo.søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode = Periode(fom = iGår, tom = iGår),
                    ),
                )
            oppgaver.oppgaver.size shouldBe 2
            oppgaver.oppgaver.filter { it.oppgaveId == oppgaveOpprettetTidligIGår.oppgaveId }.size shouldBe 1
            oppgaver.oppgaver.filter { it.oppgaveId == oppgaveOpprettetSeintIGår.oppgaveId }.size shouldBe 1
        }
    }

    @Test
    fun `Skal kunne søke og tildele tilbakekrevingsoppgaver sortert på feilutbetalt beløp`() {
        val søknadBehandling =
            Behandling(
                behandlingId = UUIDv7.ny(),
                opprettet = dbOpprettetNå.minusDays(2),
                hendelse = TomHendelse,
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
            )
        DBTestHelper.withBehandling(
            behandling = søknadBehandling,
        ) { ds ->
            val databaseSession = DatabaseSession(ds)
            val personMediator =
                PersonMediator(
                    personRepository = PostgresPersonRepository(databaseSession = databaseSession),
                    oppslag = mockk(relaxed = true),
                )
            val oppgaveRepository =
                PostgresOppgaveRepository(
                    databaseSession = databaseSession,
                )
            val oppgaveMediator =
                OppgaveMediator(
                    oppgaveRepository = oppgaveRepository,
                    personMediator = mockk(relaxed = true),
                    behandlingKlient = mockk(relaxed = true),
                    utsendingMediator = mockk(relaxed = true),
                    sakMediator =
                        SakMediator(
                            personMediator = personMediator,
                            sakRepository = PostgresSakRepository(databaseSession = databaseSession),
                            rapidsConnection = mockk(relaxed = true),
                            behandlingKlient = mockk(relaxed = true),
                        ),
                    utboks = mockk(relaxed = true),
                    transaksjoner = mockk(relaxed = true),
                    dpMeldekortKlient = mockk(relaxed = true),
                )
            val mediator =
                TilbakekrevingMediator(
                    oppgaveMediator = oppgaveMediator,
                    personMediator =
                        PersonMediator(
                            personRepository = PostgresPersonRepository(databaseSession = databaseSession),
                            oppslag = mockk(relaxed = true),
                        ),
                    tilbakekrevingRepository = PostgresTilbakekrevingRepository(databaseSession = databaseSession),
                    transaksjoner = Transaksjoner(databaseSession = databaseSession),
                )

            val tilbakekrevingBehandlingIdMinst = UUIDv7.ny()
            val tilbakekrevingBehandlingIdStørst = UUIDv7.ny()
            val tilbakekrevingBehandlingIdMiddels = UUIDv7.ny()
            val tilbakekrevingHendelseStørst =
                lagTilbakekrevingHendelse(
                    eksternBehandlingId = søknadBehandling.behandlingId,
                    tilbakekrevingBehandlingId = tilbakekrevingBehandlingIdStørst,
                    status = BehandlingStatus.TIL_FORHÅNDSVARSEL,
                    forrigeStatus = BehandlingStatus.OPPRETTET,
                    totaltFeilutbetaltBeløp = BigDecimal("50000"),
                )
            mediator.håndter(tilbakekrevingHendelseStørst)

            val tilbakekrevingHendelseMinst =
                lagTilbakekrevingHendelse(
                    eksternBehandlingId = søknadBehandling.behandlingId,
                    tilbakekrevingBehandlingId = tilbakekrevingBehandlingIdMinst,
                    status = BehandlingStatus.TIL_FORHÅNDSVARSEL,
                    forrigeStatus = BehandlingStatus.OPPRETTET,
                    totaltFeilutbetaltBeløp = BigDecimal("1000"),
                )

            mediator.håndter(tilbakekrevingHendelseMinst)

            val tilbakekrevingHendelseMiddels =
                lagTilbakekrevingHendelse(
                    eksternBehandlingId = søknadBehandling.behandlingId,
                    tilbakekrevingBehandlingId = tilbakekrevingBehandlingIdMiddels,
                    status = BehandlingStatus.TIL_FORHÅNDSVARSEL,
                    forrigeStatus = BehandlingStatus.OPPRETTET,
                    totaltFeilutbetaltBeløp = BigDecimal("33200"),
                )
            mediator.håndter(tilbakekrevingHendelseMiddels)

            oppgaveMediator
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sortering = Søkefilter.Sortering.DESC,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.TOTALT_FEILUTBETALT_BELOP,
                    ),
                ).oppgaver
                .let {
                    it.size shouldBe 3
                    it[0].behandlingId shouldBe tilbakekrevingBehandlingIdStørst
                    it[1].behandlingId shouldBe tilbakekrevingBehandlingIdMiddels
                    it[2].behandlingId shouldBe tilbakekrevingBehandlingIdMinst
                }
            oppgaveRepository
                .tildelOgHentNesteOppgave(
                    nesteOppgaveHendelse =
                        NesteOppgaveHendelse(
                            ansvarligIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                    filter =
                        TildelNesteOppgaveFilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            emneknaggGruppertPerKategori = mapOf(),
                            tilstander = setOf(KLAR_TIL_BEHANDLING),
                            egneAnsatteTilgang = false,
                            adressebeskyttelseTilganger = setOf(UGRADERT),
                            navIdent = saksbehandler.navIdent,
                            harBeslutterRolle = saksbehandler.tilganger.contains(TilgangType.SAKSBEHANDLER),
                            sorteringsfelt = TildelNesteOppgaveFilter.Sorteringsfelt.TOTALT_FEILUTBETALT_BELOP,
                            sortering = TildelNesteOppgaveFilter.Sortering.DESC,
                        ),
                )?.let { nesteOppgave ->

                    nesteOppgave.behandling.behandlingId shouldBe tilbakekrevingBehandlingIdStørst
                    nesteOppgave.behandlerIdent shouldBe saksbehandler.navIdent
                    nesteOppgave.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
                    nesteOppgave.tilstand().type shouldBe UNDER_BEHANDLING
                } ?: fail { "Forventet å få tildelt oppgaven med størst totalt feilutbetalt beløp" }
        }
    }

    @Test
    fun `Skal kunne søke etter oppgaver til kontroll og sortere på sendt til kontroll tidspunkt`() {
        DBTestHelper.withMigratedDb { ds ->
            val klarTilBehandlingOppgave =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    opprettet = opprettetNå.minusDays(4),
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_BEHANDLING,
                                hendelse = TomHendelse,
                                tidspunkt = opprettetNå.minusDays(4),
                            ),
                        ),
                )
            val klarTilKontrollIGår =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    opprettet = opprettetNå.minusDays(1),
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(1),
                            ),
                        ),
                )
            val klarTilKontrollIForgårs =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    opprettet = opprettetNå.minusDays(2),
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå.minusDays(2),
                            ),
                        ),
                )
            val klarTilKontrollIDag =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilKontroll,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    opprettet = opprettetNå,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_KONTROLL,
                                hendelse =
                                    SendTilKontrollHendelse(
                                        oppgaveId = UUIDv7.ny(),
                                        utførtAv = saksbehandler,
                                    ),
                                tidspunkt = opprettetNå,
                            ),
                        ),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .søk(
                    søkeFilter =
                        Søkefilter(
                            tilstander = setOf(KLAR_TIL_KONTROLL),
                            periode = Periode.UBEGRENSET_PERIODE,
                            sorteringsfelt = Søkefilter.Sorteringsfelt.SENDT_TIL_KONTROLL,
                            sortering = Søkefilter.Sortering.ASC,
                        ),
                ).oppgaver shouldBe
                listOf(
                    klarTilKontrollIForgårs.tilOppgaveOversikt(),
                    klarTilKontrollIGår.tilOppgaveOversikt(),
                    klarTilKontrollIDag.tilOppgaveOversikt(),
                )
            repo
                .søk(
                    søkeFilter =
                        Søkefilter(
                            tilstander = setOf(KLAR_TIL_KONTROLL, KLAR_TIL_BEHANDLING),
                            periode = Periode.UBEGRENSET_PERIODE,
                            sorteringsfelt = Søkefilter.Sorteringsfelt.SENDT_TIL_KONTROLL,
                            sortering = Søkefilter.Sortering.ASC,
                        ),
                ).oppgaver shouldBe
                listOf(
                    klarTilKontrollIForgårs.tilOppgaveOversikt(),
                    klarTilKontrollIGår.tilOppgaveOversikt(),
                    klarTilKontrollIDag.tilOppgaveOversikt(),
                    klarTilBehandlingOppgave.tilOppgaveOversikt(),
                )
        }
    }

    @Test
    fun `Skal kunne hente paginerte oppgaver`() {
        DBTestHelper.withMigratedDb { ds ->
            val nyesteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå)
            val nestNyesteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(1))
            val nestEldsteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(3))
            val eldsteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(7))

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.totaltAntallOppgaver shouldBe 4
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(2, 0),
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame eldsteOppgave
                    it.oppgaver[1] shouldBeSame nestEldsteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander =
                            Oppgave.Tilstand.Type.entries
                                .toSet(),
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(2, 1),
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame nestNyesteOppgave
                    it.oppgaver[1] shouldBeSame nyesteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(10, 0),
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.oppgaver[0] shouldBeSame eldsteOppgave
                    it.oppgaver[1] shouldBeSame nestEldsteOppgave
                    it.oppgaver[2] shouldBeSame nestNyesteOppgave
                    it.oppgaver[3] shouldBeSame nyesteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(10, 1),
                    ),
                ).let {
                    it.oppgaver.size shouldBe 0
                    it.totaltAntallOppgaver shouldBe 4
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver med default, ASC og DESC`() {
        DBTestHelper.withMigratedDb { ds ->
            val nyesteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå)
            val nestNyesteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(1))
            val nestEldsteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(3))
            val eldsteOppgave = this.leggTilOppgaveMedBehandlingOgSakHistorikk(opprettet = opprettetNå.minusDays(7))

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            // Default sortering (uten å oppgi sortering) skal gi eldste først
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.oppgaver[0] shouldBeSame eldsteOppgave
                    it.oppgaver[1] shouldBeSame nestEldsteOppgave
                    it.oppgaver[2] shouldBeSame nestNyesteOppgave
                    it.oppgaver[3] shouldBeSame nyesteOppgave
                }

            // Eksplisitt ASC skal gi eldste først
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(2, 0),
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame eldsteOppgave
                    it.oppgaver[1] shouldBeSame nestEldsteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }

            // DESC skal gi nyeste først
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sortering = Søkefilter.Sortering.DESC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.oppgaver[0] shouldBeSame nyesteOppgave
                    it.oppgaver[1] shouldBeSame nestNyesteOppgave
                    it.oppgaver[2] shouldBeSame nestEldsteOppgave
                    it.oppgaver[3] shouldBeSame eldsteOppgave
                }

            // DESC med paginering side 1
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(2, 0),
                        sortering = Søkefilter.Sortering.DESC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame nyesteOppgave
                    it.oppgaver[1] shouldBeSame nestNyesteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }

            // DESC med paginering side 2
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = Søkefilter.Paginering(2, 1),
                        sortering = Søkefilter.Sortering.DESC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame nestEldsteOppgave
                    it.oppgaver[1] shouldBeSame eldsteOppgave
                    it.totaltAntallOppgaver shouldBe 4
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på utløst av`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgaveKlage =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "zulu",
                    type = HendelseBehandler.Intern.Klage,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val oppgaveSøknad =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "mikael",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.UTLOST_AV,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 2
                    it.oppgaver[0] shouldBeSame oppgaveKlage
                    it.oppgaver[1] shouldBeSame oppgaveSøknad
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på personident`() {
        DBTestHelper.withMigratedDb { ds ->
            val søknadOppgavePerson1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val søknadOppgavePerson2 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    person =
                        Person(
                            id = UUIDv7.ny(),
                            ident = "12121288888",
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = UGRADERT,
                            inhabileNavIdenter = emptyList(),
                        ),
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val klageOppgavePerson1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    type = HendelseBehandler.Intern.Klage,
                    tilstand = Oppgave.KlarTilBehandling,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.PERSONIDENT,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 3
                    it.oppgaver[0] shouldBeSame søknadOppgavePerson2
                    it.oppgaver[1] shouldBeSame søknadOppgavePerson1
                    it.oppgaver[2] shouldBeSame klageOppgavePerson1
                }
            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.PERSONIDENT,
                        sortering = Søkefilter.Sortering.DESC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 3
                    it.oppgaver[0] shouldBeSame klageOppgavePerson1
                    it.oppgaver[1] shouldBeSame søknadOppgavePerson1
                    it.oppgaver[2] shouldBeSame søknadOppgavePerson2
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på status`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgaveAvbrutt =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "zulu",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.Avbrutt,
                )
            val oppgaveFerdigBehandlet =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "zulu",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.FerdigBehandlet,
                )
            val oppgaveKlarTilBehandling =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "mikael",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val oppgavePåVent =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "anders",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.PåVent,
                )
            val oppgaveUnderBehandling =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "ole",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.UnderBehandling,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.STATUS,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 5
                    it.oppgaver[0] shouldBeSame oppgaveAvbrutt
                    it.oppgaver[1] shouldBeSame oppgaveFerdigBehandlet
                    it.oppgaver[2] shouldBeSame oppgaveKlarTilBehandling
                    it.oppgaver[3] shouldBeSame oppgavePåVent
                    it.oppgaver[4] shouldBeSame oppgaveUnderBehandling
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på utsattTil`() {
        DBTestHelper.withMigratedDb { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            val oppgaveOmToDager =
                this
                    .leggTilOppgaveMedBehandlingOgSakHistorikk(
                        opprettet = opprettetNå,
                        tilstand = Oppgave.UnderBehandling,
                    ).let {
                        repo.lagre(it.copy(tilstand = Oppgave.PåVent, utsattTil = LocalDate.now().plusDays(2)))
                        repo.hentOppgave(it.oppgaveId)
                    }
            val oppgaveOmEnDag =
                this
                    .leggTilOppgaveMedBehandlingOgSakHistorikk(
                        opprettet = opprettetNå,
                        tilstand = Oppgave.UnderBehandling,
                    ).let {
                        repo.lagre(it.copy(tilstand = Oppgave.PåVent, utsattTil = LocalDate.now().plusDays(1)))
                        repo.hentOppgave(it.oppgaveId)
                    }
            val oppgaveUtenUtsattTil =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    tilstand = Oppgave.KlarTilBehandling,
                )

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.UTSATT_TIL,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 3
                    it.oppgaver[0] shouldBeSame oppgaveOmEnDag
                    it.oppgaver[1] shouldBeSame oppgaveOmToDager
                    it.oppgaver[2] shouldBeSame oppgaveUtenUtsattTil
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på saksbehandler`() {
        DBTestHelper.withMigratedDb { ds ->
            val oppgaveAd =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "aad",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val oppgaveBj =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "bjørn",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val oppgaveMo =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "mikael",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )
            val oppgaveZu =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = "zulu",
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilBehandling,
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.SAKSBEHANDLER,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.oppgaver[0] shouldBeSame oppgaveAd
                    it.oppgaver[1] shouldBeSame oppgaveBj
                    it.oppgaver[2] shouldBeSame oppgaveMo
                    it.oppgaver[3] shouldBeSame oppgaveZu
                }
        }
    }

    @Test
    fun `Skal kunne sortere oppgaver på beslutter`() {
        DBTestHelper.withMigratedDb { ds ->
            val saksbehandler =
                Saksbehandler(
                    navIdent = "kasper",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER),
                )
            val trikkeførerSyvertsen =
                Saksbehandler(
                    navIdent = "trikkefører syvertsen",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )
            val tanteSofie =
                Saksbehandler(
                    navIdent = "tante sofie",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )
            val politimesterBastian =
                Saksbehandler(
                    navIdent = "politimester bastian",
                    grupper = emptySet(),
                    tilganger = setOf(TilgangType.SAKSBEHANDLER, TilgangType.BESLUTTER),
                )
            val oppgaveTrikkeførerSyvertsen =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    opprettet = opprettetNå,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    beslutterIdent = trikkeførerSyvertsen.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.UnderBehandling,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            OppgaveTilstandslogg(
                                Tilstandsendring(
                                    tilstand = UNDER_BEHANDLING,
                                    hendelse =
                                        NesteOppgaveHendelse(
                                            ansvarligIdent = saksbehandler.navIdent,
                                            utførtAv = saksbehandler,
                                        ),
                                ),
                            ),
                        ),
                )
            val oppgaveIdNullBeslutter = UUIDv7.ny()
            val oppgaveNullBeslutter =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    id = oppgaveIdNullBeslutter,
                    opprettet = opprettetNå,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.KlarTilKontroll,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = Oppgave.Tilstand.Type.OPPRETTET,
                                hendelse = TomHendelse,
                            ),
                        ),
                )
            val oppgaveIdTanteSofie = UUIDv7.ny()
            val oppgaveTanteSofie =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    id = oppgaveIdTanteSofie,
                    opprettet = opprettetNå,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    beslutterIdent = tanteSofie.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.UnderKontroll(),
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = Oppgave.Tilstand.Type.OPPRETTET,
                                hendelse = TomHendelse,
                            ),
                        ),
                )

            val oppgaveIdPolitimesterBastian = UUIDv7.ny()
            val oppgavePolitimesterBastian =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    id = oppgaveIdPolitimesterBastian,
                    opprettet = opprettetNå,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    beslutterIdent = politimesterBastian.navIdent,
                    type = HendelseBehandler.DpBehandling.Søknad,
                    tilstand = Oppgave.FerdigBehandlet,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = Oppgave.Tilstand.Type.OPPRETTET,
                                hendelse = TomHendelse,
                            ),
                        ),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))

            repo
                .søk(
                    Søkefilter(
                        tilstander = Oppgave.Tilstand.Type.søkbareTilstander,
                        periode = Periode.UBEGRENSET_PERIODE,
                        paginering = null,
                        sorteringsfelt = Søkefilter.Sorteringsfelt.BESLUTTER,
                        sortering = Søkefilter.Sortering.ASC,
                    ),
                ).let {
                    it.oppgaver.size shouldBe 4
                    it.oppgaver[0].oppgaveId shouldBe oppgavePolitimesterBastian.oppgaveId
                    it.oppgaver[1].oppgaveId shouldBe oppgaveTanteSofie.oppgaveId
                    it.oppgaver[2].oppgaveId shouldBe oppgaveTrikkeførerSyvertsen.oppgaveId
                    it.oppgaver[3].oppgaveId shouldBe oppgaveNullBeslutter.oppgaveId
                }
        }
    }

    @Test
    fun `Skal få oppgaver sortert etter id hvis opprettet har samme verdi`() {
        DBTestHelper.withMigratedDb { ds ->
            val iDag = LocalDate.now()
            val iGår = LocalDate.now().minusDays(1)
            val oppgave1 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iDag.atStartOfDay(),
                )
            val oppgave2 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iDag.atStartOfDay(),
                )
            val oppgaveIGår =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iGår.atStartOfDay(),
                )
            val oppgave3 =
                this.leggTilOppgaveMedBehandlingOgSakHistorikk(
                    tilstand = Oppgave.KlarTilBehandling,
                    opprettet = iDag.atStartOfDay(),
                )

            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgaver =
                repo.søk(
                    Søkefilter(
                        tilstander = setOf(KLAR_TIL_BEHANDLING),
                        periode = Periode(fom = iGår, tom = iDag),
                    ),
                )
            oppgaver.oppgaver.size shouldBe 4
            oppgaver.oppgaver[0] shouldBeSame oppgaveIGår
            oppgaver.oppgaver[1] shouldBeSame oppgave1
            oppgaver.oppgaver[2] shouldBeSame oppgave2
            oppgaver.oppgaver[3] shouldBeSame oppgave3
        }
    }

    @Test
    fun `Skal kunne lagre og hente en oppgave med SkriptHendelse i logginnslaget`() {
        val behandling = lagBehandling()
        val tilstandsendring =
            Tilstandsendring(
                tilstand = Oppgave.Tilstand.Type.AVBRUTT,
                hendelse = SkriptHendelse(Applikasjon.Generell("Dette er et skript")),
                tidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS),
            )
        val testOppgave =
            lagOppgave(
                behandling = behandling,
                tilstandslogg = OppgaveTilstandslogg(tilstandsendring),
            )
        DBTestHelper.withBehandling(behandling = behandling) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            repo.lagre(testOppgave)
            val oppgaveFraDatabase = repo.hentOppgave(testOppgave.oppgaveId)
            oppgaveFraDatabase.tilstandslogg shouldBe testOppgave.tilstandslogg
        }
    }

    @Test
    fun `hentDistinkteEmneknagger returnerer unike emneknagger fra alle oppgaver`() {
        val behandling1 =
            Behandling(
                behandlingId = UUIDv7.ny(),
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
                opprettet = opprettetNå,
                hendelse = TomHendelse,
            )
        val behandling2 =
            Behandling(
                behandlingId = UUIDv7.ny(),
                utløstAv = HendelseBehandler.DpBehandling.Søknad,
                opprettet = opprettetNå,
                hendelse = TomHendelse,
            )

        DBTestHelper.withBehandlinger(behandlinger = listOf(behandling1, behandling2)) { ds ->
            val repo = PostgresOppgaveRepository(DatabaseSession(ds))
            val oppgave1 =
                lagOppgave(
                    tilstand = Oppgave.KlarTilBehandling,
                    behandling = behandling1,
                    emneknagger = setOf("Avslag", "EØS-inntekt"),
                )
            val oppgave2 =
                lagOppgave(
                    tilstand = Oppgave.KlarTilBehandling,
                    behandling = behandling2,
                    emneknagger = setOf("Avslag", "D-nummer"),
                )
            repo.lagre(oppgave1)
            repo.lagre(oppgave2)

            val distinkteEmneknagger = repo.hentDistinkteEmneknagger()
            distinkteEmneknagger shouldBe setOf("Avslag", "EØS-inntekt", "D-nummer")
        }
    }

    @Test
    fun `Lesing for oppdatering venter på lås og ser committede endringer, vanlig lesing venter ikke`() {
        DBTestHelper.withOppgave(oppgave = testOppgave) { ds ->
            val oppgaveId = testOppgave.oppgaveId
            val behandlingId = testOppgave.behandling.behandlingId
            val databaseSession = DatabaseSession(ds)
            val repo = PostgresOppgaveRepository(databaseSession)
            val transaksjoner = Transaksjoner(databaseSession)

            listOf<Pair<String, (Transaksjonskontekst.Aktiv) -> Oppgave>>(
                Pair("hentOppgaveForOppdatering") { ctx ->
                    repo.hentOppgaveForOppdatering(
                        oppgaveId = oppgaveId,
                        ctx = ctx,
                        lockTimeout = 10.seconds,
                    )
                },
                Pair("finnOppgaveForOppdateringMedBehandlingId") { ctx ->
                    requireNotNull(
                        repo.finnOppgaveForOppdateringMedBehandlingId(
                            behandlingId = behandlingId,
                            ctx = ctx,
                            lockTimeout = 10.seconds,
                        ),
                    )
                },
            ).forEach { (beskrivelse, funksjonUnderTest) ->
                withClue("Testing $beskrivelse") {
                    runBlocking {
                        withTimeout(3.seconds) {
                            val (låsendeLesing, vanligLesing) =
                                transaksjoner.transaksjon { ctx ->
                                    val oppgave = funksjonUnderTest(ctx)
                                    oppgave.leggTilEmneknagger(setOf(beskrivelse))
                                    repo.lagre(oppgave, ctx)

                                    // Raden er låst av denne transaksjonen frem til commit
                                    val låsendeLesing =
                                        async(Dispatchers.IO) {
                                            transaksjoner.transaksjon { annenCtx -> funksjonUnderTest(annenCtx) }
                                        }

                                    val vanligLesing =
                                        async(Dispatchers.IO) { repo.hentOppgave(oppgaveId) }

                                    Thread.sleep(500)
                                    låsendeLesing.isCompleted shouldBe false
                                    vanligLesing.isCompleted shouldBe true
                                    Pair(låsendeLesing, vanligLesing)
                                }

                            låsendeLesing.await().emneknagger shouldContain beskrivelse
                            vanligLesing.await().emneknagger shouldNotContain beskrivelse
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `Lesing for oppdatering feiler når lock timeout overskrides`() {
        DBTestHelper.withOppgave(oppgave = testOppgave) { ds ->
            val oppgaveId = testOppgave.oppgaveId
            val behandlingId = testOppgave.behandling.behandlingId
            val databaseSession = DatabaseSession(ds)
            val repo = PostgresOppgaveRepository(databaseSession)
            val transaksjoner = Transaksjoner(databaseSession)

            listOf<Pair<String, (Transaksjonskontekst.Aktiv) -> Oppgave>>(
                Pair("hentOppgaveForOppdatering") { ctx ->
                    repo.hentOppgaveForOppdatering(
                        oppgaveId = oppgaveId,
                        ctx = ctx,
                        lockTimeout = 100.milliseconds,
                    )
                },
                Pair("finnOppgaveForOppdateringMedBehandlingId") { ctx ->
                    requireNotNull(
                        repo.finnOppgaveForOppdateringMedBehandlingId(
                            behandlingId = behandlingId,
                            ctx = ctx,
                            lockTimeout = 100.milliseconds,
                        ),
                    )
                },
            ).forEach { (beskrivelse, funksjonUnderTest) ->
                withClue("Testing $beskrivelse") {
                    runBlocking {
                        withTimeout(3.seconds) {
                            val oppgave: Deferred<Result<Oppgave>> =
                                transaksjoner.transaksjon { ctx ->
                                    repo.hentOppgaveForOppdatering(oppgaveId, ctx, 10.seconds)
                                    val deferredOppgave =
                                        async(Dispatchers.IO) {
                                            runCatching {
                                                transaksjoner.transaksjon { annenCtx -> funksjonUnderTest(annenCtx) }
                                            }
                                        }
                                    Thread.sleep(500)
                                    deferredOppgave
                                }
                            oppgave.await().let {
                                it.isFailure shouldBe true
                                it
                                    .exceptionOrNull()
                                    .shouldBeInstanceOf<PSQLException>()
                                    .sqlState shouldBe "55P03" // lock_not_available
                            }
                        }
                    }
                }
            }
        }
    }

    private fun DataSource.nødbremsPerson(personId: UUID) =
        sessionOf(this).use { session ->
            session.run(
                action =
                    queryOf(
                        //language=PostgreSQL
                        statement =
                            """
                            INSERT INTO nodbremset_person_v1
                            ( person_id )
                            VALUES
                            ( :person_id )
                            ON CONFLICT DO NOTHING 
                            """.trimIndent(),
                        paramMap =
                            mapOf(
                                "person_id" to personId,
                            ),
                    ).asUpdate,
            )
        }
}

private infix fun OppgaveOversikt.shouldBeSame(other: Oppgave) {
    this.oppgaveId shouldBe other.oppgaveId
    this.behandlingId shouldBe other.behandling.behandlingId
    this.personIdent shouldBe other.personIdent()
    this.behandlingId shouldBe other.behandling.behandlingId
    this.saksbehandlerIdent shouldBe other.sisteSaksbehandlerIdent
    this.beslutterIdent shouldBe other.sisteBeslutterIdent
    this.tidspunktOpprettet shouldBe other.opprettet
    this.utlostAv shouldBe other.behandling.utløstAv
    this.emneknagger shouldBe other.emneknagger
    this.skjermesSomEgneAnsatte shouldBe other.person.skjermesSomEgneAnsatte
    this.adressebeskyttelseGradering shouldBe other.person.adressebeskyttelseGradering
    this.tilstand shouldBe other.tilstand().type
    this.utsattTilDato shouldBe other.utsattTil()
}

// TODO: fix totaltFeilutbetaltBelop?
private fun Oppgave.tilOppgaveOversikt(): OppgaveOversikt =
    OppgaveOversikt(
        oppgaveId = this.oppgaveId,
        behandlingId = this.behandling.behandlingId,
        personIdent = this.personIdent(),
        saksbehandlerIdent = this.sisteSaksbehandlerIdent,
        beslutterIdent = this.sisteBeslutterIdent,
        behandlerIdent = this.behandlerIdent,
        tidspunktOpprettet = this.opprettet,
        utlostAv = this.behandling.utløstAv,
        emneknagger = this.emneknagger,
        skjermesSomEgneAnsatte = this.person.skjermesSomEgneAnsatte,
        adressebeskyttelseGradering = this.person.adressebeskyttelseGradering,
        tilstand = this.tilstand().type,
        utsattTilDato = this.utsattTil(),
        totaltFeilutbetaltBelop = null,
        sendtTilKontroll = this.tilstandslogg.lastOrNull { it.tilstand == KLAR_TIL_KONTROLL }?.tidspunkt,
    )

private fun lagTilbakekrevingHendelse(
    eksternBehandlingId: UUID,
    tilbakekrevingBehandlingId: UUID,
    status: BehandlingStatus,
    forrigeStatus: BehandlingStatus? = null,
    avventBehandlingTilDato: LocalDate? = null,
    totaltFeilutbetaltBeløp: BigDecimal = BigDecimal("25000"),
): TilbakekrevingHendelse {
    val now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
    return TilbakekrevingHendelse(
        eksternBehandlingId = eksternBehandlingId,
        hendelseOpprettet = now,
        tilbakekreving =
            Tilbakekreving(
                behandlingId = tilbakekrevingBehandlingId,
                opprettet = now,
                avventBehandlingTilDato = avventBehandlingTilDato,
                varselSendt = LocalDate.now(),
                behandlingsstatus = status,
                forrigeBehandlingsstatus = forrigeStatus,
                totaltFeilutbetaltBeløp = totaltFeilutbetaltBeløp,
                saksbehandlingURL = "https://tilbakekreving.intern.nav.no/behandling/$tilbakekrevingBehandlingId",
                fullstendigPeriode =
                    Tilbakekreving.Periode(
                        fom = LocalDate.of(2025, 1, 1),
                        tom = LocalDate.of(2025, 6, 30),
                    ),
            ),
    )
}
