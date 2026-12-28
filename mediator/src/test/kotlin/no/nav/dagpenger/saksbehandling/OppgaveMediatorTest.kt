package no.nav.dagpenger.saksbehandling

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import io.kotest.assertions.nondeterministic.eventually
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowWithMessage
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotliquery.queryOf
import no.nav.dagpenger.pdl.PDLPerson
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.UGRADERT
import no.nav.dagpenger.saksbehandling.Emneknagg.AvbrytBehandling
import no.nav.dagpenger.saksbehandling.Emneknagg.Kontroll.RETUR_FRA_KONTROLL
import no.nav.dagpenger.saksbehandling.Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT
import no.nav.dagpenger.saksbehandling.Emneknagg.PåVent.AVVENT_MELDEKORT
import no.nav.dagpenger.saksbehandling.Emneknagg.PåVent.FORHÅNDSVARSEL_FRIST_UTGÅTT
import no.nav.dagpenger.saksbehandling.HendelseBehandler.DpBehandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler.Intern
import no.nav.dagpenger.saksbehandling.Oppgave.AvventerLåsAvBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.AvventerOpplåsingAvBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.FerdigBehandlet
import no.nav.dagpenger.saksbehandling.Oppgave.KlarTilBehandling
import no.nav.dagpenger.saksbehandling.Oppgave.KlarTilKontroll
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.IKKE_RELEVANT
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.JA
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.DP_SAK
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.GOSYS
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.INGEN
import no.nav.dagpenger.saksbehandling.Oppgave.Opprettet
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.OPPRETTET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.PAA_VENT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.UnderBehandling
import no.nav.dagpenger.saksbehandling.TestHelper.finnOppgaverForPerson
import no.nav.dagpenger.saksbehandling.TestHelper.lagBehandling
import no.nav.dagpenger.saksbehandling.TilgangType.BESLUTTER
import no.nav.dagpenger.saksbehandling.TilgangType.EGNE_ANSATTE
import no.nav.dagpenger.saksbehandling.TilgangType.FORTROLIG_ADRESSE
import no.nav.dagpenger.saksbehandling.TilgangType.SAKSBEHANDLER
import no.nav.dagpenger.saksbehandling.TilgangType.STRENGT_FORTROLIG_ADRESSE
import no.nav.dagpenger.saksbehandling.TilgangType.STRENGT_FORTROLIG_ADRESSE_UTLAND
import no.nav.dagpenger.saksbehandling.api.Oppslag
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.behandling.BehandlingException
import no.nav.dagpenger.saksbehandling.behandling.BehandlingKlient
import no.nav.dagpenger.saksbehandling.behandling.BehandlingKreverIkkeTotrinnskontrollException
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Postgres.withMigratedDb
import no.nav.dagpenger.saksbehandling.db.PostgresDataSourceBuilder.dataSource
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.innsending.PostgresInnsendingRepository
import no.nav.dagpenger.saksbehandling.db.kjørendeTransaksjoner
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversikt
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.Periode
import no.nav.dagpenger.saksbehandling.db.oppgave.PostgresOppgaveRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.Søkefilter
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.db.person.PersonRepository
import no.nav.dagpenger.saksbehandling.db.person.PostgresPersonRepository
import no.nav.dagpenger.saksbehandling.db.sak.PostgresSakRepository
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingAvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingTilGodkjenningHendelse
import no.nav.dagpenger.saksbehandling.hendelser.DpBehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Hendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SøknadsbehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TilbakekrevingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TomHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.innsending.Aksjon
import no.nav.dagpenger.saksbehandling.innsending.InnsendingMediator
import no.nav.dagpenger.saksbehandling.klage.UtfallType
import no.nav.dagpenger.saksbehandling.meldekort.BrukerHarEndretMeldesyklusException
import no.nav.dagpenger.saksbehandling.meldekort.DpMeldekortKlient
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient
import no.nav.dagpenger.saksbehandling.pdl.PDLPersonIntern
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslag
import no.nav.dagpenger.saksbehandling.serder.asUUID
import no.nav.dagpenger.saksbehandling.skjerming.SkjermingKlient
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus
import no.nav.dagpenger.saksbehandling.tilgangsstyring.SaksbehandlerErIkkeEier
import no.nav.dagpenger.saksbehandling.utboks.TestUtboks
import no.nav.dagpenger.saksbehandling.utsending.Utsending
import no.nav.dagpenger.saksbehandling.utsending.UtsendingMediator
import no.nav.dagpenger.saksbehandling.utsending.db.PostgresUtsendingRepository
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.provider.Arguments
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.stream.Stream
import javax.sql.DataSource
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds

class
OppgaveMediatorTest {
    @Test
    fun `Overføring stopper hvis oppgaven har fått en ny eier under mottakeroppslaget`(): Unit =
        runBlocking {
            val oppgave = TestHelper.lagOppgave(tilstand = UnderBehandling, saksbehandlerIdent = saksbehandler.navIdent)
            val oppdatert =
                TestHelper.lagOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    tilstand = UnderBehandling,
                    saksbehandlerIdent = "A000002",
                )
            val repo = mockk<OppgaveRepository>()
            every { repo.hentOppgave(oppgave.oppgaveId) } returns oppgave
            every { repo.hentOppgaveForOppdatering(oppgave.oppgaveId, any(), any()) } returns oppdatert
            val mediator =
                OppgaveMediator(
                    oppgaveRepository = repo,
                    personMediator = mockk(),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = mockk(),
                    utboks = mockk(),
                    transaksjoner = kjørendeTransaksjoner(),
                    dpMeldekortKlient = mockk(),
                    finnMottaker = { Saksbehandler(it, emptySet(), setOf(SAKSBEHANDLER)) },
                )

            shouldThrow<SaksbehandlerErIkkeEier> {
                mediator.overførOppgave(FjernOppgaveAnsvarHendelse(oppgave.oppgaveId, utførtAv = saksbehandler), "A000001")
            }
            verify(exactly = 0) { repo.lagre(any(), any()) }
        }

    private val testIdent = "12345612345"
    private val saksbehandler = Saksbehandler("saksbehandlerIdent", setOf())
    private val beslutter = Saksbehandler("beslutterIdent", setOf(), setOf(BESLUTTER))
    private val behandlerDTO =
        BehandlerDTO(
            ident = "saksbehandlerIdent",
            fornavn = "Saks",
            etternavn = "Behandler",
            enhet =
                BehandlerDTOEnhetDTO(
                    navn = "Enhet",
                    enhetNr = "1234",
                    postadresse = "Postadresse",
                ),
        )

    private val testInspektør =
        Saksbehandler(
            "beslutterIdent",
            setOf(),
            setOf(
                SAKSBEHANDLER,
                BESLUTTER,
                EGNE_ANSATTE,
                FORTROLIG_ADRESSE,
                STRENGT_FORTROLIG_ADRESSE,
                STRENGT_FORTROLIG_ADRESSE_UTLAND,
            ),
        )
    private val testRapid = TestRapid()
    private val pdlKlientMock =
        mockk<PDLKlient>(relaxed = true).also {
            coEvery { it.person(any()) } returns
                Result.success(
                    PDLPersonIntern(
                        ident = "tacimates",
                        fornavn = "commune",
                        etternavn = "convallis",
                        mellomnavn = null,
                        fødselsdato = LocalDate.of(1984, 3, 1),
                        alder = 20,
                        statsborgerskap = null,
                        kjønn = PDLPerson.Kjonn.KVINNE,
                        adresseBeskyttelseGradering = UGRADERT,
                        sikkerhetstiltak =
                            listOf(
                                SikkerhetstiltakIntern(
                                    type = "Tiltakstype",
                                    beskrivelse = "To ansatte i samtale",
                                    gyldigFom = LocalDate.now(),
                                    gyldigTom = LocalDate.now().plusDays(1),
                                ),
                            ),
                    ),
                )
        }

    private val behandlingIdKreverIkkeTotrinnskontroll = UUIDv7.ny()

    private val dpMeldekortKlientMock =
        mockk<DpMeldekortKlient>().also {
            coEvery { it.harMeldekortMedEndretMeldesyklus(any(), any()) } returns Result.success(false)
        }

    private val behandlingKlientMock =
        mockk<BehandlingKlient>().also {
            coEvery { it.godkjenn(any(), any(), any()) } returns Result.success(Unit)
            coEvery { it.kreverTotrinnskontroll(behandlingIdKreverIkkeTotrinnskontroll, any()) } returns
                Result.success(
                    false,
                )
            coEvery {
                it.kreverTotrinnskontroll(
                    not(behandlingIdKreverIkkeTotrinnskontroll),
                    any(),
                )
            } returns Result.success(true)
            coEvery { it.sendTilbake(any(), any(), any()) } returns Result.success(Unit)
            coEvery { it.beslutt(any(), any(), any()) } returns Result.success(Unit)
        }
    private val skjermingKlientMock =
        mockk<SkjermingKlient>(relaxed = true).also {
            coEvery { it.erSkjermetPerson(any()) } returns Result.success(false)
        }

    private val saksbehandlerOppslagMock =
        mockk<SaksbehandlerOppslag>().also {
            coEvery { it.hentSaksbehandlerprofil(saksbehandler.navIdent) } returns behandlerDTO
        }

    private val personRepositoryMock =
        mockk<PersonRepository>().also {
            every { it.erNødbremset(any()) } returns false
        }

    private val oppslagMock =
        Oppslag(
            pdlKlient = pdlKlientMock,
            relevanteJournalpostIdOppslag = mockk(),
            saksbehandlerOppslag = saksbehandlerOppslagMock,
            skjermingKlient = skjermingKlientMock,
            personRepository = personRepositoryMock,
        )

    private val emneknagger = setOf("Emneknagg 1", "Emneknagg 2")

    @Test
    fun `Kan ikke opprette oppgave dersom sak eller behandling ikke finnes`() {
        val personUtenSakHistorikk = "12345678901"
        val personUtenBehandling = "12345678902"

        val sakMediatorMock =
            mockk<SakMediator>().also {
                every { it.finnSakHistorikk(personUtenSakHistorikk) } returns null
                every { it.finnSakHistorikk(personUtenBehandling) } returns
                    SakHistorikk(
                        person =
                            Person(
                                id = UUIDv7.ny(),
                                ident = personUtenBehandling,
                                skjermesSomEgneAnsatte = false,
                                adressebeskyttelseGradering = UGRADERT,
                                inhabileNavIdenter = emptyList(),
                            ),
                        saker = mutableSetOf(),
                    )
            }

        val oppgaveMediator =
            OppgaveMediator(
                personMediator = mockk(relaxed = true),
                oppgaveRepository =
                    mockk<OppgaveRepository>().also {
                        every { it.finnOppgaveForBehandling(behandlingId = any()) } returns null
                    },
                behandlingKlient = mockk(),
                utsendingMediator = mockk(),
                sakMediator = sakMediatorMock,
                utboks = TestUtboks(testRapid),
                transaksjoner = kjørendeTransaksjoner(),
                dpMeldekortKlient = mockk(relaxed = true),
            )

        oppgaveMediator.opprettEllerOppdaterOppgave(
            ForslagTilVedtakHendelse(
                ident = personUtenBehandling,
                behandlingId = UUIDv7.ny(),
                behandletHendelseId = UUIDv7.ny().toString(),
                behandletHendelseType = "Søknad",
            ),
        ) shouldBe null

        oppgaveMediator.opprettEllerOppdaterOppgave(
            ForslagTilVedtakHendelse(
                ident = personUtenSakHistorikk,
                behandlingId = UUIDv7.ny(),
                behandletHendelseId = UUIDv7.ny().toString(),
                behandletHendelseType = "Søknad",
            ),
        ) shouldBe null

        testRapid.inspektør.let {
            it.size shouldBe 2
            for (i in 0 until it.size) {
                it.message(i).let { message ->
                    message["@event_name"].asString() shouldBe "saksbehandling_alert"
                    message["alertType"].asString() shouldBe "BEHANDLING_IKKE_FUNNET"
                }
            }
        }
    }

    @Test
    fun `Skal kunne sette oppgave til totrinnskontroll`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(UNDER_BEHANDLING)
            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = saksbehandler,
                    ),
                    saksbehandlerToken = "testToken",
                )
            }
            val oppgaveTilKontroll = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            oppgaveTilKontroll.tilstand().type shouldBe KLAR_TIL_KONTROLL
            oppgaveTilKontroll.behandlerIdent shouldBe null
            oppgaveTilKontroll.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
        }
    }

    @Test
    fun `Skal kunne utføre kvalitetskontroll når ikke totrinnskontroll kreves`() {
        settOppOppgaveMediator(
            behandlingKlient =
                mockk<BehandlingKlient>().also {
                    coEvery { it.kreverTotrinnskontroll(any(), any()) } returns Result.success(false)
                    coEvery {
                        it.godkjenn(
                            behandlingId = any(),
                            ident = any(),
                            saksbehandlerToken = any(),
                        )
                    } returns Result.success(Unit)
                },
        ) { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(UNDER_BEHANDLING)
            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = saksbehandler,
                    ),
                    saksbehandlerToken = "testToken",
                )
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe KLAR_TIL_KONTROLL
                it.behandlerIdent shouldBe null
                it.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
            }

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_KONTROLL
                it.behandlerIdent shouldBe beslutter.navIdent
                it.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
                it.sisteBeslutterIdent shouldBe beslutter.navIdent
            }

            runBlocking {
                oppgaveMediator.returnerTilSaksbehandling(
                    returnerTilSaksbehandlingHendelse =
                        ReturnerTilSaksbehandlingHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = beslutter,
                        ),
                    beslutterToken = "testToken",
                )
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_BEHANDLING
                it.behandlerIdent shouldBe saksbehandler.navIdent
                it.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
                it.sisteBeslutterIdent shouldBe beslutter.navIdent
            }
            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = saksbehandler,
                    ),
                    saksbehandlerToken = "testToken",
                )
            }
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_KONTROLL
                it.behandlerIdent shouldBe beslutter.navIdent
            }
            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = beslutter,
                    saksbehandlerToken = "testToken",
                )
            }
        }
    }

    @Test
    fun `Skal håndtere at dp-behandling sender behandling_endret_tilstand(TilGodkjenning) når beslutter returnerer oppgaven`() {
        lateinit var oppgaveMediator: OppgaveMediator
        lateinit var mottakTråd: Thread
        var mottakFeil: Throwable? = null

        val behandlingKlient: BehandlingKlient =
            mockk<BehandlingKlient>().also {
                coEvery { it.kreverTotrinnskontroll(any(), any()) } returns Result.success(true)
                coEvery { it.sendTilbake(any(), any(), any()) } answers {
                    mottakTråd =
                        thread {
                            runCatching {
                                oppgaveMediator.behandlingTilGodkjenning(
                                    BehandlingTilGodkjenningHendelse(
                                        behandlingId = firstArg(),
                                        ident = saksbehandler.navIdent,
                                    ),
                                )
                            }.onFailure { mottakFeil = it }
                        }
                    mottakTråd.join(500)
                    Result.success(Unit)
                }
            }

        settOppOppgaveMediator(
            behandlingKlient = behandlingKlient,
        ) { datasource, mediator ->
            oppgaveMediator = mediator
            val oppgave = datasource.lagTestoppgave(UNDER_KONTROLL)
            runBlocking {
                oppgaveMediator.returnerTilSaksbehandling(
                    returnerTilSaksbehandlingHendelse =
                        ReturnerTilSaksbehandlingHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = beslutter,
                        ),
                    beslutterToken = "testToken",
                )

                eventually(2.seconds) {
                    withClue("Tråden som håndterer behandling_endret_tilstand(TilGodkjenning) må være ferdig") {
                        mottakTråd.isAlive shouldBe false
                    }
                }
            }

            withClue("Tråden som håndterer behandling_endret_tilstand(TilGodkjenning) skal ikke kaste feil") {
                mottakFeil shouldBe null
            }

            oppgaveMediator
                .hentOppgave(
                    oppgave.oppgaveId,
                    testInspektør,
                ).tilstandslogg
                .find { it.hendelse is BehandlingTilGodkjenningHendelse } shouldBe null
        }
    }

    @Test
    fun `Skal kunne ta en oppgave under kontroll`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(KLAR_TIL_KONTROLL)
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            val oppgaveUnderKontroll = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            oppgaveUnderKontroll.tilstand().type shouldBe UNDER_KONTROLL
            oppgaveUnderKontroll.behandlerIdent shouldBe beslutter.navIdent
            oppgaveUnderKontroll.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
            oppgaveUnderKontroll.sisteBeslutterIdent shouldBe beslutter.navIdent
        }
    }

    @Test
    fun `Skal oppdatere emneknagg på klageoppgave og legge til tilstandslogg når vi mottar utfall fra klageinstans`() {
        val behandling = lagBehandling(utløstAvType = Intern.Klage)
        val oppgave =
            TestHelper.lagOppgave(
                person = TestHelper.testPerson,
                tilstand = FerdigBehandlet,
                tilstandslogg =
                    OppgaveTilstandslogg(
                        Tilstandsendring(
                            tilstand = OPPRETTET,
                            hendelse = TomHendelse,
                            tidspunkt = LocalDateTime.of(2025, 6, 3, 12, 14, 33),
                        ),
                        Tilstandsendring(
                            tilstand = KLAR_TIL_BEHANDLING,
                            hendelse =
                                BehandlingOpprettetHendelse(
                                    behandlingId = behandling.behandlingId,
                                    ident = TestHelper.testPerson.ident,
                                    sakId = UUIDv7.ny(),
                                    opprettet = behandling.opprettet,
                                    type = behandling.utløstAv,
                                ),
                            tidspunkt = LocalDateTime.of(2025, 6, 3, 12, 14, 42),
                        ),
                        Tilstandsendring(
                            tilstand = FERDIG_BEHANDLET,
                            hendelse =
                                KlageBehandlingUtført(
                                    behandlingId = behandling.behandlingId,
                                    utførtAv = saksbehandler,
                                ),
                            tidspunkt = LocalDateTime.of(2025, 6, 17, 8, 22, 2),
                        ),
                    ),
                behandling = behandling,
                saksbehandlerIdent = saksbehandler.navIdent,
                emneknagger = setOf(Emneknagg.Klage.KLAGE_OVERSENDT_KLAGEINSTANS.visningsnavn),
            )
        DBTestHelper.withOppgave(oppgave) { ds ->
            val oppgaveMediator =
                OppgaveMediator(
                    personMediator = mockk(relaxed = true),
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(ds)),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = mockk(),
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(DatabaseSession(ds)),
                    dpMeldekortKlient = mockk(relaxed = true),
                )
            val klageinstansVedtakHendelse =
                KlageinstansVedtakHendelse(
                    type = KlageinstansVedtakHendelse.KlageinstansVedtakType.KLAGE,
                    klageId = oppgave.behandling.behandlingId,
                    klageinstansVedtakId = UUIDv7.ny(),
                    avsluttet = LocalDateTime.now(),
                    utfall = "OPPHEVET",
                    journalpostIder = listOf("KA-JP-33"),
                )
            oppgaveMediator.håndterUtfallFraKlageinstans(klageinstansVedtakHendelse)

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let { oppgaveFraDb ->
                oppgaveFraDb.tilstand().type shouldBe FERDIG_BEHANDLET
                oppgaveFraDb.emneknagger shouldContain Emneknagg.Klage.KLAGE_UTFALL_KLAGEINSTANS_OPPHEVET.visningsnavn
                oppgaveFraDb.emneknagger shouldNotContain Emneknagg.Klage.KLAGE_OVERSENDT_KLAGEINSTANS.visningsnavn
                oppgaveFraDb.tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
                oppgaveFraDb.tilstandslogg.first().hendelse shouldBe klageinstansVedtakHendelse
            }
        }
    }

    @Test
    fun `Skal kunne lagre og slette et notat på en oppgave`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(UNDER_KONTROLL)
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().notat() shouldBe null

            oppgaveMediator.lagreNotat(
                notatHendelse =
                    NotatHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        tekst = "Dette er et notat",
                        utførtAv = testInspektør,
                    ),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().notat().let {
                require(it != null) { "Notatet er null" }
                it.hentTekst() shouldBe "Dette er et notat"
            }

            oppgaveMediator.slettNotat(
                slettNotatHendelse =
                    SlettNotatHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = testInspektør,
                    ),
            )
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().notat() shouldBe null
        }
    }

    @Test
    fun `Arbeidsnotat beholder versjonene når en annen saksbehandler redigerer og oppgaven avsluttes`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(UNDER_BEHANDLING)
            val oppgaveId = oppgave.oppgaveId
            oppgave.behandlerIdent shouldBe saksbehandler.navIdent
            val tomtArbeidsnotat = requireNotNull(oppgaveMediator.hentOppgaveMedArbeidsnotat(oppgaveId, testInspektør).arbeidsnotat)
            tomtArbeidsnotat.kanRedigeres shouldBe true
            tomtArbeidsnotat.gjeldendeVersjon shouldBe null

            val førsteUtkast = "a".repeat(10_001)
            oppgaveMediator.lagreArbeidsnotat(oppgaveId, saksbehandler, 0, førsteUtkast).versjon shouldBe 1
            val oppdatert = oppgaveMediator.lagreArbeidsnotat(oppgaveId, testInspektør, 1, "Oppdatert utkast")
            oppdatert.versjon shouldBe 2
            oppdatert.opprettetAv shouldBe testInspektør.navIdent
            shouldThrow<Arbeidsnotatkonflikt> {
                oppgaveMediator.lagreArbeidsnotat(oppgaveId, saksbehandler, 1, "Utdatert redigering")
            }

            oppgaveMediator.avbrytOppgave(
                BehandlingAvbruttHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    behandletHendelseId = requireNotNull(oppgave.søknadId()).toString(),
                    behandletHendelseType = "Søknad",
                    ident = testIdent,
                    årsak = "Avbrutt i test",
                ),
            )

            val arbeidsnotat = requireNotNull(oppgaveMediator.hentOppgaveMedArbeidsnotat(oppgaveId, testInspektør).arbeidsnotat)
            arbeidsnotat.kanRedigeres shouldBe false
            arbeidsnotat.gjeldendeVersjon?.tekst shouldBe "Oppdatert utkast"
            shouldThrow<Arbeidsnotatkonflikt> {
                oppgaveMediator.lagreArbeidsnotat(oppgaveId, testInspektør, 2, "Redigering etter avslutning")
            }
            val lagredeVersjoner =
                DatabaseSession(datasource).session { session ->
                    session.run(
                        queryOf(
                            "SELECT tekst FROM arbeidsnotatversjon_v1 WHERE oppgave_id = ? ORDER BY versjon",
                            oppgaveId,
                        ).map { it.string("tekst") }.asList,
                    )
                }
            lagredeVersjoner shouldBe listOf(førsteUtkast, "Oppdatert utkast")
        }
    }

    @Test
    fun `Inhabil saksbehandler kan ikke lese arbeidsnotat eller skrive en ny versjon`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgaveId = datasource.lagTestoppgave(UNDER_BEHANDLING).oppgaveId
            oppgaveMediator.lagreArbeidsnotat(oppgaveId, saksbehandler, 0, "Et arbeidsnotat")
            oppgaveMediator.fristillOppgave(
                FjernOppgaveAnsvarHendelse(
                    oppgaveId = oppgaveId,
                    årsak = FjernOppgaveAnsvarÅrsak.INHABILITET,
                    utførtAv = saksbehandler,
                ),
            )

            shouldThrow<Inhabil> { oppgaveMediator.hentOppgaveMedArbeidsnotat(oppgaveId, saksbehandler) }
            shouldThrow<Inhabil> { oppgaveMediator.lagreArbeidsnotat(oppgaveId, saksbehandler, 1, "Ikke tillatt") }
        }
    }

    @Test
    fun `Skal ignorere ForslagTilVedtakHendelse hvis behandlingen ikke finnes`() {
        settOppOppgaveMediator { _, oppgaveMediator ->

            val forslagTilVedtakHendelse =
                ForslagTilVedtakHendelse(
                    ident = "ad",
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = UUIDv7.ny(),
                )
            oppgaveMediator.opprettEllerOppdaterOppgave(forslagTilVedtakHendelse)
            oppgaveMediator.hentAlleOppgaverMedTilstand(KLAR_TIL_BEHANDLING).size shouldBe 0
        }
    }

    @Test
    fun `Skal lagre egen hendelse med tilstand OPPRETTET når oppgave opprettes`() {
        val behandling =
            Behandling(
                behandlingId = UUIDv7.ny(),
                utløstAv = DpBehandling.Søknad,
                opprettet = LocalDateTime.now(),
                hendelse = TomHendelse,
            )
        val søknadHendelse =
            SøknadsbehandlingOpprettetHendelse(
                søknadId = UUIDv7.ny(),
                behandlingId = behandling.behandlingId,
                ident = testIdent,
                opprettet = behandling.opprettet,
                behandlingskjedeId = behandling.behandlingId,
            )
        settOppOppgaveMediator(hendelse = søknadHendelse) { _, oppgaveMediator ->
            val forventedeEmneknagger = setOf("knagg1", "knagg2")
            val forslagTilVedtakHendelse =
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandling.behandlingId,
                    emneknagger = forventedeEmneknagger,
                )
            oppgaveMediator.opprettEllerOppdaterOppgave(forslagTilVedtakHendelse)
            val oppgaveId =
                oppgaveMediator.hentOppgaveIdFor(behandling.behandlingId).also {
                    it shouldNotBe null
                }
            with(oppgaveMediator.hentOppgave(oppgaveId!!, testInspektør)) {
                tilstand().type shouldBe KLAR_TIL_BEHANDLING
                tilstandslogg.first().tilstand shouldBe KLAR_TIL_BEHANDLING
                tilstandslogg.first().hendelse shouldBe forslagTilVedtakHendelse
                tilstandslogg.last().tilstand shouldBe OPPRETTET
                tilstandslogg.last().hendelse shouldBe TomHendelse
                forventedeEmneknagger shouldBe forventedeEmneknagger
            }
        }
    }

    @Test
    fun `Opprett oppgave for automatisk VedtakFattetHendelse`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        val opprettet = LocalDateTime.now()

        fun lagVedtakHendelse(
            behandlingId: UUID,
            automatiskBehandlet: Boolean,
        ): VedtakFattetHendelse =
            VedtakFattetHendelse(
                behandlingId = behandlingId,
                behandletHendelseId = søknadId.toString(),
                behandletHendelseType = "Søknad",
                ident = testIdent,
                sak = null,
                automatiskBehandlet = automatiskBehandlet,
            )

        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = opprettet,
                    behandlingskjedeId = behandlingId,
                ),
        ) { _, oppgaveMediator ->

            oppgaveMediator.hentOppgaveIdFor(behandlingId) shouldBe null

            shouldThrowWithMessage<IllegalArgumentException>(
                "Mottatt manuell VedtakFattetHendelse uten tilhørende oppgave for " +
                    "behandlingId $behandlingId. " +
                    "Oppgave skal alltid eksistere for manuelle vedtak.",
            ) {
                oppgaveMediator.håndter(
                    vedtakFattetHendelse =
                        lagVedtakHendelse(
                            behandlingId = behandlingId,
                            automatiskBehandlet = false,
                        ),
                    emneknagger = emneknagger,
                )
            }

            val automatiskVedtakfattetHendelse =
                lagVedtakHendelse(
                    behandlingId = behandlingId,
                    automatiskBehandlet = true,
                )

            val forventetEmneKnagger = setOf("e1", "e2")
            oppgaveMediator.håndter(
                vedtakFattetHendelse = automatiskVedtakfattetHendelse,
                emneknagger = forventetEmneKnagger,
            )

            val oppgaveId =
                oppgaveMediator.hentOppgaveIdFor(behandlingId).also {
                    it shouldNotBe null
                }
            with(oppgaveMediator.hentOppgave(oppgaveId!!, testInspektør)) {
                tilstand().type shouldBe FERDIG_BEHANDLET
                tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
                tilstandslogg.first().hendelse shouldBe automatiskVedtakfattetHendelse
                tilstandslogg.last().tilstand shouldBe OPPRETTET
                tilstandslogg.last().hendelse shouldBe TomHendelse
                emneknagger shouldBe forventetEmneKnagger
            }
        }
    }

    @Test
    fun `Skal publisere søknadsavklaring behov når ny oppgave opprettes for Søknad`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingId,
                ),
        ) { _, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                ),
            )

            testRapid.inspektør.size shouldBe 1
            testRapid.inspektør.message(0).let { melding ->
                melding["ident"].asString() shouldBe testIdent
                melding["søknadId"].asString() shouldBe søknadId.toString()
                melding["behandlingId"].asString() shouldBe behandlingId.toString()
                val behov = melding["@behov"].values().map { it.asString() }.toSet()
                behov shouldBe
                    setOf(
                        "EØSArbeid",
                        "BostedslandErNorge",
                        "PermittertGrensearbeider",
                        "Sanksjon",
                        "BarnOver16",
                        "PlanleggerUtdanning",
                        "EØSPengestøtte",
                    )
            }
        }
    }

    @Test
    fun `Skal publisere meldekortperiode behov når ny oppgave opprettes for Meldekort`() {
        val behandlingskjedeId = UUIDv7.ny()
        val behandlingId = UUIDv7.ny()
        val meldekortId = UUIDv7.ny().toString()
        settOppOppgaveMediator(
            hendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingskjedeId,
                    basertPåBehandling = null,
                    type = DpBehandling.Meldekort,
                ),
        ) { _, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = meldekortId,
                    behandletHendelseType = "Meldekort",
                    behandlingId = behandlingId,
                ),
            )

            val oppgaveId = oppgaveMediator.hentOppgaveIdFor(behandlingId)

            testRapid.inspektør.size shouldBe 1
            testRapid.inspektør.message(0).let { melding ->
                melding["ident"].asString() shouldBe testIdent
                melding["meldekortId"].asString() shouldBe meldekortId
                melding["behandlingId"].asUUID() shouldBe behandlingId
                melding["oppgaveId"].asUUID() shouldBe oppgaveId
                val behov = melding["@behov"].values().map { it.asString() }.toSet()
                behov shouldBe setOf("MeldekortPeriode")
            }
        }
    }

    @Test
    fun `Skal publisere meldekortperiode behov når oppgave opprettes for automatisk vedtak på Meldekort`() {
        val behandlingId = UUIDv7.ny()
        val meldekortId = "1987012356"
        settOppOppgaveMediator(
            hendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = UUIDv7.ny(),
                    basertPåBehandling = null,
                    type = DpBehandling.Meldekort,
                ),
        ) { _, oppgaveMediator ->
            val vedtakFattetHendelse =
                VedtakFattetHendelse(
                    behandlingId = behandlingId,
                    behandletHendelseId = meldekortId,
                    behandletHendelseType = "Meldekort",
                    ident = testIdent,
                    sak = null,
                    automatiskBehandlet = true,
                )

            oppgaveMediator.håndter(vedtakFattetHendelse)
            oppgaveMediator.håndter(vedtakFattetHendelse)

            val oppgaveId = oppgaveMediator.hentOppgaveIdFor(behandlingId)
            oppgaveMediator.hentOppgave(oppgaveId!!, testInspektør).tilstand().type shouldBe FERDIG_BEHANDLET

            testRapid.inspektør.size shouldBe 1
            testRapid.inspektør.message(0).let { melding ->
                melding["ident"].asString() shouldBe testIdent
                melding["meldekortId"].asString() shouldBe meldekortId
                melding["behandlingId"].asUUID() shouldBe behandlingId
                melding["oppgaveId"].asUUID() shouldBe oppgaveId
                melding["@behov"].values().map { it.asString() }.toSet() shouldBe setOf("MeldekortPeriode")
            }
        }
    }

    @Test
    fun `Skal ikke publisere søknadsavklaring eller meldekortperiode behov ved oppdatering av eksisterende oppgave`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)
            val meldingFørTest = testRapid.inspektør.size

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = oppgave.behandling.behandlingId,
                ),
            )
            testRapid.inspektør.size shouldBe meldingFørTest

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Meldekort",
                    behandlingId = oppgave.behandling.behandlingId,
                ),
            )
            testRapid.inspektør.size shouldBe meldingFørTest
        }
    }

    @Test
    fun `Skal ikke publisere søknadsavklaring eller meldekortperiode behov for ny oppgave som ikke er Søknad eller Meldekort`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingId,
                ),
        ) { _, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Manuell",
                    behandlingId = behandlingId,
                ),
            )
            testRapid.inspektør.size shouldBe 0
        }
    }

    @Test
    fun `Skal legge til D-nummer emneknagg for søknad med D-nummer ident`() {
        val dNummerIdent = "42345612345"
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = dNummerIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingId,
                ),
        ) { datasource, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = dNummerIdent,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                ),
            )

            val oppgave =
                PostgresOppgaveRepository(DatabaseSession(datasource))
                    .hentOppgaveIdFor(behandlingId)
                    .let { PostgresOppgaveRepository(DatabaseSession(datasource)).hentOppgave(it!!) }
            oppgave.emneknagger shouldContain "D-nummer"
        }
    }

    @Test
    fun `Skal ikke legge til D-nummer emneknagg for søknad med vanlig fødselsnummer`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingId,
                ),
        ) { datasource, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                ),
            )

            val oppgave =
                PostgresOppgaveRepository(DatabaseSession(datasource))
                    .hentOppgaveIdFor(behandlingId)
                    .let { PostgresOppgaveRepository(DatabaseSession(datasource)).hentOppgave(it!!) }
            oppgave.emneknagger shouldNotContain "D-nummer"
        }
    }

    companion object {
        @JvmStatic
        private fun oppgaveTilstandForSøknad(): Stream<Arguments> =
            Stream.of(
                Arguments.of(Opprettet, false),
                Arguments.of(KlarTilBehandling, false),
                Arguments.of(AvventerOpplåsingAvBehandling, false),
                Arguments.of(AvventerLåsAvBehandling, false),
                Arguments.of(Oppgave.PåVent, true),
                Arguments.of(UnderBehandling, true),
                Arguments.of(KlarTilKontroll, true),
                Arguments.of(Oppgave.UnderKontroll(), true),
                Arguments.of(FerdigBehandlet, false),
            )
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir vedtatt med vedtaksbrev uten totrinnskontroll`() {
        val behandlingId = UUIDv7.ny()

        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent

            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = saksbehandler,
                    saksbehandlerToken = "token",
                )
            }

            val ferdigbehandletOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            ferdigbehandletOppgave.kontrollertBrev() shouldBe IKKE_RELEVANT
            ferdigbehandletOppgave.tilstand().type shouldBe FERDIG_BEHANDLET
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir vedtatt med vedtaksbrev i Gosys uten totrinnskontroll`() {
        val behandlingId = UUIDv7.ny()

        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            tildeltOppgave.meldingOmVedtakKilde() shouldBe DP_SAK
            tildeltOppgave.kontrollertBrev() shouldBe IKKE_RELEVANT

            oppgaveMediator.endreMeldingOmVedtakKilde(
                oppgaveId = tildeltOppgave.oppgaveId,
                meldingOmVedtakKilde = GOSYS,
                saksbehandler = saksbehandler,
            )
            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = saksbehandler,
                    saksbehandlerToken = "token",
                )
            }

            val ferdigBehandletOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            ferdigBehandletOppgave.tilstand().type shouldBe FERDIG_BEHANDLET
            ferdigBehandletOppgave.meldingOmVedtakKilde() shouldBe GOSYS
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir vedtatt uten vedtaksbrev`() {
        val behandlingId = UUIDv7.ny()

        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            tildeltOppgave.meldingOmVedtakKilde() shouldBe DP_SAK

            oppgaveMediator.endreMeldingOmVedtakKilde(
                oppgaveId = tildeltOppgave.oppgaveId,
                meldingOmVedtakKilde = INGEN,
                saksbehandler = saksbehandler,
            )
            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = saksbehandler,
                    saksbehandlerToken = "token",
                )
            }

            val ferdigBehandletOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            ferdigBehandletOppgave.tilstand().type shouldBe FERDIG_BEHANDLET
            ferdigBehandletOppgave.meldingOmVedtakKilde() shouldBe INGEN
        }
    }

    @Test
    fun `Livssyklus for oppgave ferdigstilles med melding om vedtak fra saksbehandler`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = UUIDv7.ny()
        val saksbehandlerToken = "token"
        val behandlingClientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.godkjenn(
                        behandlingId = behandlingId,
                        ident = testIdent,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.success(Unit)
                coEvery {
                    it.kreverTotrinnskontroll(
                        behandlingId = behandlingId,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.success(false)
            }
        settOppOppgaveMediator(
            behandlingKlient = behandlingClientMock,
        ) { datasource, oppgaveMediator ->
            val utsendingMediator =
                UtsendingMediator(
                    utsendingRepository = PostgresUtsendingRepository(DatabaseSession(datasource)),
                    brevProdusent = mockk(),
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(DatabaseSession(datasource)),
                )

            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                    søknadId = søknadId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            tildeltOppgave.meldingOmVedtakKilde() shouldBe DP_SAK

            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = saksbehandler,
                    saksbehandlerToken = "token",
                )
            }

            coVerify(exactly = 1) {
                behandlingClientMock.godkjenn(behandlingId, testIdent, saksbehandlerToken)
            }

            val ferdigbehandletOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            ferdigbehandletOppgave.tilstand().type shouldBe FERDIG_BEHANDLET
            ferdigbehandletOppgave.meldingOmVedtakKilde() shouldBe DP_SAK

            val utsending =
                utsendingMediator.hentUtsendingForBehandlingId(ferdigbehandletOppgave.behandling.behandlingId)
            utsending.behandlingId shouldBe ferdigbehandletOppgave.behandling.behandlingId
            utsending.ident shouldBe ferdigbehandletOppgave.personIdent()
        }
    }

    @Test
    fun `Skal ikke slette utsending selv om godkjenning av behandling feiler, men slett hvis brevkilde endres`() {
        val behandlingId = UUIDv7.ny()
        val saksbehandlerToken = "token"
        val søknadId = UUIDv7.ny()
        val behandlingClientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.godkjenn(
                        behandlingId = behandlingId,
                        ident = testIdent,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.failure(BehandlingException("Feil ved godkjenning av behandling", 403))
                coEvery {
                    it.kreverTotrinnskontroll(
                        behandlingId = behandlingId,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.success(false)
            }

        settOppOppgaveMediator(behandlingKlient = behandlingClientMock) { datasource, oppgaveMediator ->
            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                    emneknagger = emneknagger,
                ),
            )

            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                    søknadId = søknadId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent

            shouldThrow<BehandlingException> {
                runBlocking {
                    oppgaveMediator.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = saksbehandler,
                        saksbehandlerToken = "token",
                    )
                }
            }

            coVerify(exactly = 1) {
                behandlingClientMock.godkjenn(behandlingId, testIdent, saksbehandlerToken)
            }

            val oppgaveFraDB = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            oppgaveFraDB.tilstand().type shouldBe UNDER_BEHANDLING

            UtsendingMediator(
                utsendingRepository = PostgresUtsendingRepository(DatabaseSession(datasource)),
                brevProdusent = mockk(),
                utboks = mockk(relaxed = true),
                transaksjoner = Transaksjoner(DatabaseSession(datasource)),
            ).also { utsendingMediator ->
                utsendingMediator.finnUtsendingForBehandlingId(oppgaveFraDB.behandling.behandlingId) shouldNotBe null
            }

            oppgaveMediator.endreMeldingOmVedtakKilde(
                oppgaveId = oppgave.oppgaveId,
                meldingOmVedtakKilde = INGEN,
                saksbehandler = saksbehandler,
            )
            UtsendingMediator(
                utsendingRepository = PostgresUtsendingRepository(DatabaseSession(datasource)),
                brevProdusent = mockk(),
                utboks = mockk(relaxed = true),
                transaksjoner = Transaksjoner(DatabaseSession(datasource)),
            ).also { utsendingMediator ->
                utsendingMediator.finnUtsendingForBehandlingId(oppgaveFraDB.behandling.behandlingId) shouldBe null
            }
        }
    }

    @Test
    fun `Endring av meldingOmVedtakKilde er atomisk - rulles tilbake hvis sletting av utsending feiler`() {
        settOppOppgaveMediator { datasource, _ ->
            val oppgave = datasource.lagTestoppgave(UNDER_BEHANDLING)
            oppgave.meldingOmVedtakKilde() shouldBe DP_SAK

            val kastendeUtsendingMediator =
                mockk<UtsendingMediator>().also {
                    every { it.finnUtsendingForBehandlingId(any()) } returns
                        Utsending(
                            behandlingId = oppgave.behandling.behandlingId,
                            brev = null,
                            ident = testIdent,
                        )
                    every {
                        it.slettUtsending(any(), any<Transaksjonskontekst.Aktiv>())
                    } throws RuntimeException("Simulert DB-feil ved sletting av utsending")
                }

            val oppgaveMediatorMedKastendeSlett =
                OppgaveMediator(
                    personMediator = mockk(relaxed = true),
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(datasource)),
                    behandlingKlient = mockk(relaxed = true),
                    utsendingMediator = kastendeUtsendingMediator,
                    sakMediator = mockk(relaxed = true),
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(DatabaseSession(datasource)),
                    dpMeldekortKlient = mockk(relaxed = true),
                )

            shouldThrow<RuntimeException> {
                oppgaveMediatorMedKastendeSlett.endreMeldingOmVedtakKilde(
                    oppgaveId = oppgave.oppgaveId,
                    meldingOmVedtakKilde = GOSYS,
                    saksbehandler = saksbehandler,
                )
            }

            PostgresOppgaveRepository(DatabaseSession(datasource))
                .hentOppgave(oppgave.oppgaveId)
                .meldingOmVedtakKilde() shouldBe DP_SAK
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling med test av inhabilitet`() {
        val behandlingId = UUIDv7.ny()

        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                )
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            oppgaveMediator.fristillOppgave(
                FjernOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    årsak = FjernOppgaveAnsvarÅrsak.INHABILITET,
                    utførtAv = saksbehandler,
                ),
            )

            shouldThrow<Inhabil> {
                oppgaveMediator.tildelOppgave(
                    SettOppgaveAnsvarHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        ansvarligIdent = saksbehandler.navIdent,
                        utførtAv = saksbehandler,
                    ),
                )
            }
            shouldThrow<Inhabil> {
                oppgaveMediator.hentOppgave(oppgaveId = oppgave.oppgaveId, saksbehandler = saksbehandler)
            }

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            with(oppgaveMediator.hentOppgave(oppgaveId = oppgave.oppgaveId, saksbehandler = beslutter)) {
                this.oppgaveId shouldBe oppgave.oppgaveId
                this.person.inhabileNavIdenter shouldBe listOf(saksbehandler.navIdent)
                this.behandlerIdent shouldBe beslutter.navIdent
            }
        }
    }

    @Test
    fun `Livssyklus for oppgave når godkjenning av behandling feiler, men vedtaket likevel fattes av regelmotor`() {
        val behandlingId = UUIDv7.ny()
        val saksbehandlerToken = "token"
        val søknadId = UUIDv7.ny()
        val behandlingClientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.godkjenn(
                        behandlingId = behandlingId,
                        ident = testIdent,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.failure(BehandlingException("Feil ved godkjenning av behandling", 403))
                coEvery {
                    it.kreverTotrinnskontroll(
                        behandlingId = behandlingId,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.success(false)
            }

        settOppOppgaveMediator(behandlingKlient = behandlingClientMock) { datasource, oppgaveMediator ->
            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                    emneknagger = emneknagger,
                ),
            )

            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                    søknadId = søknadId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val tildeltOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            tildeltOppgave.tilstand().type shouldBe UNDER_BEHANDLING
            tildeltOppgave.behandlerIdent shouldBe saksbehandler.navIdent

            shouldThrow<BehandlingException> {
                runBlocking {
                    oppgaveMediator.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = saksbehandler,
                        saksbehandlerToken = "token",
                    )
                }
            }

            coVerify(exactly = 1) {
                behandlingClientMock.godkjenn(behandlingId, testIdent, saksbehandlerToken)
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe UNDER_BEHANDLING

            val vedtakFattetHendelse =
                VedtakFattetHendelse(
                    behandlingId = behandlingId,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    ident = testIdent,
                    sak = null,
                    automatiskBehandlet = false,
                    saksbehandlerIdent = saksbehandler.navIdent,
                    beslutterIdent = null,
                    utførtAv =
                        Saksbehandler(
                            navIdent = saksbehandler.navIdent,
                            grupper = emptySet(),
                            tilganger = emptySet(),
                        ),
                )
            oppgaveMediator.håndter(
                vedtakFattetHendelse = vedtakFattetHendelse,
                emneknagger = setOf("Avslag", "Ordinær"),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let { dbOppgave ->
                dbOppgave.tilstand().type shouldBe FERDIG_BEHANDLET
                dbOppgave.behandlerIdent shouldBe saksbehandler.navIdent
                dbOppgave.tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
                dbOppgave.tilstandslogg.first().hendelse shouldBe vedtakFattetHendelse
            }
        }
    }

    @Test
    fun `Skal kaste feil dersom godkjenn behandling feiler`() {
        val behandlingId = UUIDv7.ny()
        val saksbehandlerToken = "token"
        val søknadId = UUIDv7.ny()
        val behandlingClientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.godkjenn(
                        behandlingId = behandlingId,
                        ident = testIdent,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.failure(BehandlingException("Feil ved godkjenning av behandling", 403))
                coEvery {
                    it.kreverTotrinnskontroll(
                        behandlingId = behandlingId,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns Result.success(false)
            }
        settOppOppgaveMediator(behandlingKlient = behandlingClientMock) { datasource, oppgaveMediator ->

            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = KLAR_TIL_BEHANDLING,
                    behandlingId = behandlingId,
                    søknadId = søknadId,
                )

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            shouldThrow<BehandlingException> {
                runBlocking {
                    oppgaveMediator.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = saksbehandler,
                        saksbehandlerToken = "token",
                    )
                }
            }

            coVerify(exactly = 1) {
                behandlingClientMock.godkjenn(behandlingId, testIdent, saksbehandlerToken)
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe UNDER_BEHANDLING
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir avbrutt fra regelmotor`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave()
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            oppgaveMediator.avbrytOppgave(
                BehandlingAvbruttHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    behandletHendelseId = oppgave.søknadId()!!.toString(),
                    behandletHendelseType = "Søknad",
                    ident = testIdent,
                    årsak = "Hubba bubba",
                ),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe AVBRUTT
                it.emneknagger shouldContain "Hubba bubba"
            }
        }
    }

    @Test
    fun `Håndtering av ettersending for søknad oppgaver`() {
        val behandlingId = UUIDv7.ny()
        val søknadId = behandlingId
        settOppOppgaveMediator(
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId,
                    behandlingId = behandlingId,
                    ident = testIdent,
                    opprettet = LocalDateTime.now(),
                    behandlingskjedeId = behandlingId,
                ),
        ) { _, oppgaveMediator ->

            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                    emneknagger = emneknagger,
                ),
            )

            val søknadOppgave = oppgaveMediator.finnOppgaverForPerson(testIdent).single()

            val ettersendingSomManglerSøknadId =
                InnsendingMottattHendelse(
                    ident = søknadOppgave.personIdent(),
                    journalpostId = "asdf",
                    registrertTidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS),
                    søknadId = null,
                    skjemaKode = "NAV 11-12.05",
                    kategori = Kategori.ETTERSENDING,
                )
            oppgaveMediator.settEmneknaggEttersending(ettersendingSomManglerSøknadId)
            oppgaveMediator.hentOppgave(søknadOppgave.oppgaveId, testInspektør) shouldBe søknadOppgave

            val klage =
                InnsendingMottattHendelse(
                    ident = søknadOppgave.personIdent(),
                    journalpostId = "asdf",
                    registrertTidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS),
                    søknadId = søknadOppgave.søknadId(),
                    skjemaKode = "NAV 11-12.05",
                    kategori = Kategori.KLAGE,
                )
            oppgaveMediator.settEmneknaggEttersending(klage)
            oppgaveMediator.hentOppgave(søknadOppgave.oppgaveId, testInspektør) shouldBe søknadOppgave

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = søknadOppgave.oppgaveId,
                    ansvarligIdent = testInspektør.navIdent,
                    utførtAv = testInspektør,
                ),
            )

            oppgaveMediator.utsettOppgave(
                UtsettOppgaveHendelse(
                    oppgaveId = søknadOppgave.oppgaveId,
                    navIdent = testInspektør.navIdent,
                    utsattTil = LocalDate.now().plusDays(1),
                    beholdOppgave = false,
                    utførtAv = testInspektør,
                ),
            )

            oppgaveMediator.settEmneknaggEttersending(
                ettersendingSomManglerSøknadId.copy(
                    søknadId = søknadOppgave.søknadId(),
                    kategori = Kategori.ETTERSENDING,
                ),
            )

            oppgaveMediator.hentOppgave(søknadOppgave.oppgaveId, testInspektør).let { actual ->
                actual shouldNotBe søknadOppgave
                actual.emneknagger shouldContain ("Ettersending(${LocalDate.now()})")
                actual.tilstand().type shouldBe KLAR_TIL_BEHANDLING
            }
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir avbrutt av saksbehandler`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave()
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val avbrytOppgaveHendelse =
                AvbrytOppgaveHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    årsak = AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA,
                    navIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                )
            oppgaveMediator.avbryt(avbrytOppgaveHendelse)

            val avbruttOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)

            avbruttOppgave.tilstand().type shouldBe AVBRUTT
            avbruttOppgave.tilstandslogg.first().tilstand shouldBe AVBRUTT
            avbruttOppgave.emneknagger.contains(AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA.visningsnavn)
            avbruttOppgave.behandlerIdent shouldBe saksbehandler.navIdent
            val avbrytMelding =
                testRapid.inspektør.let { inspektør ->
                    (0 until inspektør.size)
                        .map { inspektør.message(it) }
                        .single { it["@event_name"].asString() == "avbryt_behandling" }
                }
            avbrytMelding["behandlingId"].asString() shouldBe oppgave.behandling.behandlingId.toString()
            avbrytMelding["ident"].asString() shouldBe oppgave.personIdent()
            avbrytMelding["årsak"].asString() shouldBe avbrytOppgaveHendelse.årsak.visningsnavn
        }
    }

    @Test
    fun `Når oppgave avbrytes skal utsending som venter på vedtak også avbrytes`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave()
            val utsendingRepository = PostgresUtsendingRepository(DatabaseSession(datasource))
            utsendingRepository.lagre(
                Utsending(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = oppgave.personIdent(),
                    brev = "<html>brev</html>",
                ),
            )
            utsendingRepository
                .hentUtsendingForBehandlingId(oppgave.behandling.behandlingId)
                .tilstand()
                .type shouldBe Utsending.Tilstand.Type.VenterPåVedtak

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            oppgaveMediator.avbryt(
                AvbrytOppgaveHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    årsak = AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA,
                    navIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe AVBRUTT
            utsendingRepository
                .hentUtsendingForBehandlingId(oppgave.behandling.behandlingId)
                .tilstand()
                .type shouldBe Utsending.Tilstand.Type.Avbrutt
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling som blir satt på vent`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            val utSattTil = LocalDate.now().plusDays(17)
            oppgaveMediator.utsettOppgave(
                UtsettOppgaveHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    navIdent = saksbehandler.navIdent,
                    utsattTil = utSattTil,
                    beholdOppgave = false,
                    utførtAv = saksbehandler,
                    årsak = AVVENT_MELDEKORT,
                ),
            )

            oppgaveMediator
                .hentAlleOppgaverMedTilstand(PAA_VENT)
                .single()
                .emneknagger shouldContain AVVENT_MELDEKORT.visningsnavn
        }
    }

    @Test
    fun `Kast feil når send til kontroll kalles uten at det kreves totrinnskontroll`() {
        val behandlingKlientMock =
            behandlingKlientMock.also {
                coEvery {
                    it.kreverTotrinnskontroll(any(), any())
                } throws BehandlingKreverIkkeTotrinnskontrollException("Behandling krever ikke totrinnskontroll")
            }
        settOppOppgaveMediator(behandlingKlient = behandlingKlientMock) { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            shouldThrow<BehandlingKreverIkkeTotrinnskontrollException> {
                runBlocking {
                    oppgaveMediator.sendTilKontroll(
                        sendTilKontrollHendelse =
                            SendTilKontrollHendelse(
                                oppgaveId = oppgave.oppgaveId,
                                utførtAv = saksbehandler,
                            ),
                        saksbehandlerToken = "testtoken",
                    )
                }
            }
        }
    }

    @Test
    fun `Feil når en søknads oppgave har avvikende meldekort syklus`() {
        val dpMeldekortKlientMock =
            mockk<DpMeldekortKlient>().also {
                coEvery { it.harMeldekortMedEndretMeldesyklus(any(), any()) } returns Result.success(true)
            }
        settOppOppgaveMediator(dpMeldekortKlient = dpMeldekortKlientMock) { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(tilstand = UNDER_KONTROLL)
            shouldThrow<BrukerHarEndretMeldesyklusException> {
                runBlocking {
                    oppgaveMediator.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = beslutter,
                        saksbehandlerToken = "token",
                    )
                }
            }
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling med brev i dp-sak som krever totrinnskontroll`() {
        val behandlingKlientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.kreverTotrinnskontroll(any(), any())
                } returns Result.success(true)
                coEvery { it.godkjenn(behandlingId = any(), any(), any()) } returns Result.success(Unit)
                coEvery { it.beslutt(behandlingId = any(), any(), any()) } returns Result.success(Unit)
                coEvery { it.sendTilbake(behandlingId = any(), any(), any()) } returns Result.success(Unit)
            }

        settOppOppgaveMediator(behandlingKlient = behandlingKlientMock) { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    sendTilKontrollHendelse =
                        SendTilKontrollHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = saksbehandler,
                        ),
                    saksbehandlerToken = "testtoken",
                )
            }

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )

            runBlocking {
                oppgaveMediator.returnerTilSaksbehandling(
                    ReturnerTilSaksbehandlingHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = beslutter,
                    ),
                    beslutterToken = "testtoken",
                )
            }

            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    sendTilKontrollHendelse =
                        SendTilKontrollHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = saksbehandler,
                        ),
                    saksbehandlerToken = "testtoken",
                )
            }

            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = beslutter,
                    saksbehandlerToken = "token",
                )
            }
        }
    }

    @Test
    fun `Behandling til godkjenning flytter oppgave UnderKontroll til UnderBehandling hos siste saksbehandler`() {
        val behandlingKlientMock =
            mockk<BehandlingKlient>().also {
                coEvery { it.kreverTotrinnskontroll(any(), any()) } returns Result.success(true)
                coEvery { it.godkjenn(behandlingId = any(), any(), any()) } returns Result.success(Unit)
            }

        settOppOppgaveMediator(behandlingKlient = behandlingKlientMock) { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
                    saksbehandlerToken = "testToken",
                )
            }
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe UNDER_KONTROLL

            oppgaveMediator.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = oppgave.personIdent(),
                ),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_BEHANDLING
                it.behandlerIdent shouldBe saksbehandler.navIdent
                it.emneknagger shouldContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
            }
        }
    }

    @Test
    fun `Send til kontroll skal ikke feile dersom behandlingen er allerede til beslutning`() {
        val behandlingKlientMock =
            mockk<BehandlingKlient>().also {
                coEvery { it.kreverTotrinnskontroll(any(), any()) } returns Result.success(true)
                coEvery { it.godkjenn(behandlingId = any(), any(), any()) } returns
                    Result.failure(
                        BehandlingException(
                            """{"nåværendeTilstand":"TilBeslutning","operasjon":"godkjenn"}""",
                            409,
                        ),
                    )
            }

        settOppOppgaveMediator(behandlingKlient = behandlingKlientMock) { datasource, oppgaveMediator ->
            val oppgave =
                datasource.lagTestoppgave(
                    tilstand = UNDER_BEHANDLING,
                )

            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
                    saksbehandlerToken = "testToken",
                )
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe KLAR_TIL_KONTROLL
        }
    }

    @Test
    fun `Behandling til godkjenning flytter oppgave KlarTilKontroll til UnderBehandling hos siste saksbehandler`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
                    saksbehandlerToken = "testToken",
                )
            }
            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).tilstand().type shouldBe KLAR_TIL_KONTROLL

            oppgaveMediator.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = oppgave.personIdent(),
                ),
            )

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_BEHANDLING
                it.behandlerIdent shouldBe saksbehandler.navIdent
                it.emneknagger shouldContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
            }
        }
    }

    @Test
    fun `Behandling til godkjenning er idempotent når oppgave allerede er UnderBehandling`() {
        settOppOppgaveMediator { datasource, oppgaveMediator ->
            val oppgave = datasource.lagTestoppgave(tilstand = UNDER_BEHANDLING)

            shouldNotThrowAny {
                oppgaveMediator.behandlingTilGodkjenning(
                    BehandlingTilGodkjenningHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        ident = oppgave.personIdent(),
                    ),
                )
            }

            oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør).let {
                it.tilstand().type shouldBe UNDER_BEHANDLING
                it.emneknagger shouldNotContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
            }
        }
    }

    @Test
    fun `Behandling til godkjenning ignoreres stille når det ikke finnes oppgave for behandlingen`() {
        val behandlingId = UUIDv7.ny()
        settOppOppgaveMediator { _, oppgaveMediator ->
            shouldNotThrowAny {
                oppgaveMediator.behandlingTilGodkjenning(
                    BehandlingTilGodkjenningHendelse(
                        behandlingId = behandlingId,
                        ident = "12345678901",
                    ),
                )
            }

            testRapid.inspektør.size shouldBe 0
        }
    }

    @Test
    fun `Livssyklus for søknadsbehandling med brev i gosys som krever totrinnskontroll`() {
        val behandlingKlientMock =
            mockk<BehandlingKlient>().also {
                coEvery {
                    it.kreverTotrinnskontroll(any(), any())
                } returns Result.success(true)
                coEvery { it.godkjenn(behandlingId = any(), any(), any()) } returns Result.success(Unit)
                coEvery { it.beslutt(behandlingId = any(), any(), any()) } returns Result.success(Unit)
                coEvery { it.sendTilbake(behandlingId = any(), any(), any()) } returns Result.success(Unit)
            }

        settOppOppgaveMediator(behandlingKlient = behandlingKlientMock) { datasource, oppgaveMediator ->

            val oppgave = datasource.lagTestoppgave(tilstand = KLAR_TIL_BEHANDLING)

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            oppgaveMediator.endreMeldingOmVedtakKilde(
                oppgaveId = oppgave.oppgaveId,
                meldingOmVedtakKilde = GOSYS,
                saksbehandler = saksbehandler,
            )

            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    sendTilKontrollHendelse =
                        SendTilKontrollHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = saksbehandler,
                        ),
                    saksbehandlerToken = "testtoken",
                )
            }

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )

            oppgaveMediator.lagreKontrollertBrev(
                oppgaveId = oppgave.oppgaveId,
                kontrollertBrev = JA,
                saksbehandler = beslutter,
            )

            runBlocking {
                oppgaveMediator.returnerTilSaksbehandling(
                    ReturnerTilSaksbehandlingHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = beslutter,
                    ),
                    beslutterToken = "testtoken",
                )
            }

            runBlocking {
                oppgaveMediator.sendTilKontroll(
                    sendTilKontrollHendelse =
                        SendTilKontrollHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            utførtAv = saksbehandler,
                        ),
                    saksbehandlerToken = "testtoken",
                )
            }

            shouldThrow<Oppgave.Tilstand.KreverKontrollAvGosysBrev> {
                runBlocking {
                    oppgaveMediator.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = beslutter,
                        saksbehandlerToken = "token",
                    )
                }
            }

            oppgaveMediator.lagreKontrollertBrev(
                oppgaveId = oppgave.oppgaveId,
                kontrollertBrev = JA,
                saksbehandler = beslutter,
            )

            runBlocking {
                oppgaveMediator.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = beslutter,
                    saksbehandlerToken = "token",
                )
            }
        }
    }

    @Test
    fun `Livssyklus for behandling av klage som ferdigstilles`() {
        val behandling = lagBehandling(utløstAvType = Intern.Klage)
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = UnderBehandling,
                behandling = behandling,
                saksbehandlerIdent = saksbehandler.navIdent,
            )
        val klageUtfall = UtfallType.OPPRETTHOLDELSE
        DBTestHelper.withOppgave(oppgave) { ds ->
            val oppgaveMediator =
                OppgaveMediator(
                    personMediator = mockk(relaxed = true),
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(ds)),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = mockk(),
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(DatabaseSession(ds)),
                    dpMeldekortKlient = mockk(relaxed = true),
                )

            oppgaveMediator
                .ferdigstillKlageOppgave(
                    klageBehandlingUtført =
                        KlageBehandlingUtført(
                            behandlingId = behandling.behandlingId,
                            utførtAv = saksbehandler,
                        ),
                    klageUtfall = klageUtfall,
                ).getOrThrow() shouldBe oppgave.oppgaveId

            val ferdigBehandletOppgave = oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
            ferdigBehandletOppgave.tilstand() shouldBe FerdigBehandlet
            ferdigBehandletOppgave.tilstandslogg.first().hendelse shouldBe
                KlageBehandlingUtført(
                    behandlingId = oppgave.behandling.behandlingId,
                    utførtAv = saksbehandler,
                )
        }
    }

    @Test
    fun `Livssyklus for behandling av innsending som ferdigstilles`() {
        val testPerson = DBTestHelper.dbTestPerson
        val behandlingskjedeId = UUIDv7.ny()
        val sakId = behandlingskjedeId
        val søknadId = UUIDv7.ny()
        val behandlingIdSøknad = UUIDv7.ny()
        val journalpostId = "journalpostId123"
        val registrertTidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
        val personMediatorMock: PersonMediator =
            mockk<PersonMediator>().also {
                every { it.finnEllerOpprettPerson(testPerson.ident) } returns testPerson
            }
        val sak =
            Sak(
                sakId = behandlingskjedeId,
                opprettet = DBTestHelper.dbOpprettetNå,
                behandlinger = mutableSetOf(),
            )
        DBTestHelper.withMigratedDb {
            val behandling =
                Behandling(
                    behandlingId = behandlingIdSøknad,
                    opprettet = DBTestHelper.dbOpprettetNå,
                    hendelse =
                        SøknadsbehandlingOpprettetHendelse(
                            søknadId = søknadId,
                            behandlingId = behandlingIdSøknad,
                            ident = testPerson.ident,
                            opprettet = DBTestHelper.dbOpprettetNå,
                            behandlingskjedeId = behandlingskjedeId,
                        ),
                    utløstAv = DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = KlarTilKontroll,
                    ),
            )
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(DatabaseSession(it)),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val oppgaveMediator =
                OppgaveMediator(
                    personMediator = personMediatorMock,
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(it)),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = sakMediator,
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    dpMeldekortKlient = mockk(relaxed = true),
                )
            val innsendingRepository = PostgresInnsendingRepository(DatabaseSession(it))
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler = mockk(),
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    rapidsConnection = mockk(relaxed = true),
                    journalpostOppslag = mockk(relaxed = true),
                )
            sakMediator.merkSakenSomDpSak(
                vedtakFattetHendelse =
                    VedtakFattetHendelse(
                        behandlingId = sak.behandlinger().first().behandlingId,
                        behandletHendelseId = søknadId.toString(),
                        behandletHendelseType = "Søknad",
                        ident = testPerson.ident,
                        sak =
                            UtsendingSak(
                                id = sakId.toString(),
                                kontekst = "Dagpenger",
                            ),
                        automatiskBehandlet = false,
                    ),
            )
            innsendingMediator.taImotInnsending(
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = null,
                    skjemaKode = "SkjemaKode123",
                    kategori = Kategori.KLAGE,
                ),
            )
            oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).size shouldBe 2
            val innsendingOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single { oppgave ->
                    oppgave.behandling.utløstAv == Intern.Innsending
                }
            innsendingOppgave.tilstand() shouldBe KlarTilBehandling

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = innsendingOppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            oppgaveMediator
                .finnOppgaverForPerson(ident = testPerson.ident)
                .single { oppgave ->
                    oppgave.behandling.utløstAv == Intern.Innsending
                }.tilstand() shouldBe UnderBehandling

            oppgaveMediator.ferdigstillOppgave(
                InnsendingFerdigstiltHendelse(
                    innsendingId = innsendingOppgave.behandling.behandlingId,
                    aksjonType = Aksjon.Type.OPPRETT_KLAGE,
                    opprettetBehandlingId = UUIDv7.ny(),
                    utførtAv = saksbehandler,
                ),
            )
            oppgaveMediator
                .finnOppgaverForPerson(ident = testPerson.ident)
                .single { oppgave ->
                    oppgave.behandling.utløstAv == Intern.Innsending
                }.tilstand() shouldBe FerdigBehandlet
        }
    }

    private fun DataSource.lagTestoppgave(
        tilstand: Type = KLAR_TIL_BEHANDLING,
        behandlingId: UUID = UUIDv7.ny(),
        søknadId: UUID = UUIDv7.ny(),
    ): Oppgave {
        val personRepository = PostgresPersonRepository(DatabaseSession(this))
        val sakMediator =
            SakMediator(
                personMediator =
                    PersonMediator(
                        personRepository = personRepository,
                        oppslag = oppslagMock,
                    ),
                sakRepository = PostgresSakRepository(DatabaseSession(dataSource)),
                rapidsConnection = testRapid,
                behandlingKlient = mockk(),
            )

        val oppgaveMediator =
            OppgaveMediator(
                personMediator = mockk(relaxed = true),
                oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(this)),
                behandlingKlient = behandlingKlientMock,
                utsendingMediator = mockk(),
                sakMediator = sakMediator,
                utboks = TestUtboks(testRapid),
                transaksjoner = Transaksjoner(DatabaseSession(this)),
                dpMeldekortKlient = mockk(relaxed = true),
            )

        val hendelse =
            SøknadsbehandlingOpprettetHendelse(
                søknadId = søknadId,
                behandlingId = behandlingId,
                ident = testIdent,
                opprettet = LocalDateTime.now(),
                behandlingskjedeId = UUIDv7.ny(),
            )
        sakMediator.opprettEllerKnyttTilSak(hendelse = hendelse)
        val oppgave =
            oppgaveMediator.opprettEllerOppdaterOppgave(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = behandlingId,
                    emneknagger = emneknagger,
                ),
            ) ?: throw IllegalStateException("Kunne ikke opprette oppgave")

        if (tilstand == KLAR_TIL_BEHANDLING) {
            return oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
        }

        oppgaveMediator.tildelOppgave(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = saksbehandler.navIdent,
                utførtAv = saksbehandler,
            ),
        )

        if (tilstand == UNDER_BEHANDLING) {
            return oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
        }

        runBlocking {
            oppgaveMediator.sendTilKontroll(
                SendTilKontrollHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    utførtAv = saksbehandler,
                ),
                saksbehandlerToken = "testtoken",
            )
        }

        if (tilstand == KLAR_TIL_KONTROLL) {
            return oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
        }

        oppgaveMediator.tildelOppgave(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = beslutter.navIdent,
                utførtAv = beslutter,
            ),
        )

        if (tilstand == UNDER_KONTROLL) {
            return oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
        }

        return oppgaveMediator.hentOppgave(oppgave.oppgaveId, testInspektør)
    }

    @Test
    fun `Livssyklus for tilbakekreving - fra opprettet til ferdig behandlet`() {
        val søknadBehandlingId = UUIDv7.ny()
        val søknadHendelse =
            SøknadsbehandlingOpprettetHendelse(
                søknadId = UUIDv7.ny(),
                behandlingId = søknadBehandlingId,
                ident = testIdent,
                opprettet = LocalDateTime.now(),
                behandlingskjedeId = UUIDv7.ny(),
            )

        settOppOppgaveMediator(hendelse = søknadHendelse) { datasource, oppgaveMediator ->
            val tilbakekrevingBehandlingId = UUIDv7.ny()

            // TIL_FORHÅNDSVARSEL -> KlarTilBehandling
            val tilForhåndsvarsel =
                lagTilbakekrevingHendelse(
                    eksternBehandlingId = søknadBehandlingId,
                    tilbakekrevingBehandlingId = tilbakekrevingBehandlingId,
                    status = BehandlingStatus.TIL_FORHÅNDSVARSEL,
                )
            oppgaveMediator.håndter(tilForhåndsvarsel)
            val oppgave =
                oppgaveMediator
                    .hentOppgaveForBehandling(
                        behandlingId = tilbakekrevingBehandlingId,
                        saksbehandler = testInspektør,
                    ).also { oppgave ->
                        oppgave.tilstand().type shouldBe KLAR_TIL_BEHANDLING
                        oppgave.tilstandslogg.first().hendelse shouldBe tilForhåndsvarsel
                    }

            val tilbakeKrevingOppgaveId = oppgave.oppgaveId

            // Saksbehandler tar oppgaven -> UnderBehandling
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = tilbakeKrevingOppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe UNDER_BEHANDLING
                oppgave.behandlerIdent shouldBe saksbehandler.navIdent
            }

            // TIL_BEHANDLING med uttalelsesfrist fram i tid -> PåVent
            val venterPåUttalelse =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.TIL_BEHANDLING,
                    avventBehandlingTilDato = LocalDate.now().plusWeeks(3),
                )
            oppgaveMediator.håndter(venterPåUttalelse)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe PAA_VENT
                oppgave.tilstandslogg.first().hendelse shouldBe venterPåUttalelse
            }

            // TIL_BEHANDLING uten frist -> tilbake til UnderBehandling, frist-emneknagg settes
            val fristUtgått =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.TIL_BEHANDLING,
                )
            oppgaveMediator.håndter(fristUtgått)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe UNDER_BEHANDLING
                oppgave.behandlerIdent shouldBe saksbehandler.navIdent
                oppgave.emneknagger shouldContain FORHÅNDSVARSEL_FRIST_UTGÅTT.visningsnavn
            }

            // TIL_GODKJENNING uten tidligere beslutter -> KlarTilKontroll
            val tilGodkjenning =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.TIL_GODKJENNING,
                )
            oppgaveMediator.håndter(tilGodkjenning)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe KLAR_TIL_KONTROLL
                oppgave.behandlerIdent shouldBe null
                oppgave.tilstandslogg.first().hendelse shouldBe tilGodkjenning
            }

            // Beslutter tar oppgaven -> UnderKontroll
            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = tilbakeKrevingOppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe UNDER_KONTROLL
                oppgave.behandlerIdent shouldBe beslutter.navIdent
            }

            // Underkjent (TIL_BEHANDLING) -> UnderBehandling hos opprinnelig saksbehandler
            val underkjent =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.TIL_BEHANDLING,
                )
            oppgaveMediator.håndter(underkjent)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe UNDER_BEHANDLING
                oppgave.behandlerIdent shouldBe saksbehandler.navIdent
                oppgave.emneknagger shouldContain RETUR_FRA_KONTROLL.visningsnavn
                oppgave.emneknagger shouldNotContain FORHÅNDSVARSEL_FRIST_UTGÅTT.visningsnavn
                oppgave.tilstandslogg.first().hendelse shouldBe underkjent
            }

            // TIL_GODKJENNING på nytt -> rett til UnderKontroll hos samme beslutter
            val tilGodkjenningIgjen =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.TIL_GODKJENNING,
                )
            oppgaveMediator.håndter(tilGodkjenningIgjen)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe UNDER_KONTROLL
                oppgave.behandlerIdent shouldBe beslutter.navIdent
                oppgave.emneknagger shouldContain TIDLIGERE_KONTROLLERT.visningsnavn
                oppgave.emneknagger shouldNotContain RETUR_FRA_KONTROLL.visningsnavn
            }

            // AVSLUTTET -> FerdigBehandlet
            val avsluttet =
                lagTilbakekrevingHendelse(
                    søknadBehandlingId,
                    tilbakekrevingBehandlingId,
                    BehandlingStatus.AVSLUTTET,
                )
            oppgaveMediator.håndter(avsluttet)
            oppgaveMediator.hentOppgave(tilbakeKrevingOppgaveId, testInspektør).let { oppgave ->
                oppgave.tilstand().type shouldBe FERDIG_BEHANDLET
                oppgave.tilstandslogg.first().hendelse shouldBe avsluttet
            }
        }
    }

    private fun lagTilbakekrevingHendelse(
        eksternBehandlingId: UUID,
        tilbakekrevingBehandlingId: UUID,
        status: BehandlingStatus,
        avventBehandlingTilDato: LocalDate? = null,
    ) = TilbakekrevingHendelse(
        eksternBehandlingId = eksternBehandlingId,
        hendelseOpprettet = LocalDateTime.now(),
        tilbakekreving =
            Tilbakekreving(
                behandlingId = tilbakekrevingBehandlingId,
                opprettet = LocalDateTime.now(),
                avventBehandlingTilDato = avventBehandlingTilDato,
                varselSendt = LocalDate.now(),
                behandlingsstatus = status,
                forrigeBehandlingsstatus = null,
                totaltFeilutbetaltBeløp = BigDecimal("25000"),
                saksbehandlingURL = "https://tilbakekreving.intern.nav.no/behandling/$tilbakekrevingBehandlingId",
                fullstendigPeriode =
                    Tilbakekreving.Periode(
                        fom = LocalDate.of(2025, 1, 1),
                        tom = LocalDate.of(2025, 6, 30),
                    ),
            ),
    )

    private fun settOppOppgaveMediator(
        hendelse: Hendelse = TomHendelse,
        behandlingKlient: BehandlingKlient = behandlingKlientMock,
        dpMeldekortKlient: DpMeldekortKlient = dpMeldekortKlientMock,
        test: (datasource: DataSource, oppgaveMediator: OppgaveMediator) -> Unit,
    ) {
        withMigratedDb { datasource ->
            val personMediator =
                PersonMediator(
                    personRepository = PostgresPersonRepository(DatabaseSession(dataSource)),
                    oppslag = oppslagMock,
                )
            val sakMediator =
                SakMediator(
                    personMediator = personMediator,
                    sakRepository = PostgresSakRepository(DatabaseSession(dataSource)),
                    rapidsConnection = testRapid,
                    behandlingKlient = mockk(),
                )

            val oppgaveMediator =
                OppgaveMediator(
                    personMediator = personMediator,
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(datasource)),
                    behandlingKlient = behandlingKlient,
                    utsendingMediator =
                        UtsendingMediator(
                            utsendingRepository = PostgresUtsendingRepository(DatabaseSession(datasource)),
                            brevProdusent = mockk(),
                            utboks = TestUtboks(testRapid),
                            transaksjoner = Transaksjoner(DatabaseSession(datasource)),
                        ),
                    sakMediator = sakMediator,
                    utboks = TestUtboks(testRapid),
                    transaksjoner = Transaksjoner(DatabaseSession(datasource)),
                    dpMeldekortKlient = dpMeldekortKlient,
                )

            if (hendelse is SøknadsbehandlingOpprettetHendelse) {
                sakMediator.opprettEllerKnyttTilSak(hendelse = hendelse)
                val sakId = sakMediator.hentSakIdForBehandlingId(behandlingId = hendelse.behandlingId)
                sakMediator.knyttTilSak(
                    behandlingOpprettetHendelse =
                        BehandlingOpprettetHendelse(
                            behandlingId = hendelse.behandlingId,
                            ident = hendelse.ident,
                            sakId = sakId,
                            opprettet = hendelse.opprettet,
                            type = DpBehandling.Søknad,
                        ),
                )
            }
            if (hendelse is DpBehandlingOpprettetHendelse) {
                sakMediator.opprettEllerKnyttTilSak(hendelse = hendelse)
                val sakId = sakMediator.hentSakIdForBehandlingId(behandlingId = hendelse.behandlingId)
                sakMediator.knyttTilSak(
                    behandlingOpprettetHendelse =
                        BehandlingOpprettetHendelse(
                            behandlingId = hendelse.behandlingId,
                            ident = hendelse.ident,
                            sakId = sakId,
                            opprettet = hendelse.opprettet,
                            type = hendelse.type,
                        ),
                )
            }

            test(dataSource, oppgaveMediator)
        }
    }

    private fun OppgaveMediator.hentAlleOppgaverMedTilstand(tilstandType: Type): List<OppgaveOversikt> =
        this
            .søk(
                søkefilter =
                    Søkefilter(
                        periode = Periode.UBEGRENSET_PERIODE,
                        tilstander = setOf(tilstandType),
                    ),
            ).oppgaver
}
