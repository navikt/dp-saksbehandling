package no.nav.dagpenger.saksbehandling.innsending

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import io.kotest.assertions.fail
import io.kotest.assertions.json.shouldEqualSpecifiedJsonIgnoringOrder
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.KlageMediator
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT_MASKINELT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.OPPRETTET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.Person
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TestHelper
import no.nav.dagpenger.saksbehandling.TestHelper.finnOppgaverForPerson
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.UtsendingSak
import no.nav.dagpenger.saksbehandling.behandling.BehandlingKlient
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.innsending.InnsendingRepository
import no.nav.dagpenger.saksbehandling.db.innsending.PostgresInnsendingRepository
import no.nav.dagpenger.saksbehandling.db.klage.PostgresKlageRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.Periode
import no.nav.dagpenger.saksbehandling.db.oppgave.PostgresOppgaveRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.Søkefilter
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.db.sak.PostgresSakRepository
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetForSøknadHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FerdigstillInnsendingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KLAGE_SKJEMAKODE
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SøknadsbehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.journalpost.Journalpost
import no.nav.dagpenger.saksbehandling.journalpost.JournalpostOppslag
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class InnsendingMediatorTest {
    private val rapidsConnection = TestRapid()
    private val testPerson = DBTestHelper.dbTestPerson
    private val saksbehandler =
        Saksbehandler(
            navIdent = "saksbehandler",
            grupper = emptySet(),
        )
    private val søkefilterTestperson =
        Søkefilter(
            periode = Periode.UBEGRENSET_PERIODE,
            personIdent = testPerson.ident,
            tilstander =
                Oppgave.Tilstand.Type.entries
                    .toSet(),
        )
    private val sakId = UUIDv7.ny()
    private val søknadId = UUIDv7.ny()
    private val behandlingIdSøknad = UUIDv7.ny()
    private val journalpostId = "journalpostId123"
    private val søknadIdSomErFerdigBehandlet = UUIDv7.ny()
    private val søknadIdSomIkkeErFerdigBehandlet = UUIDv7.ny()
    private val registrertTidspunkt = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
    private val personMedSak =
        Person(
            id = UUIDv7.ny(),
            ident = "44444422222",
            skjermesSomEgneAnsatte = false,
            adressebeskyttelseGradering = AdressebeskyttelseGradering.UGRADERT,
            inhabileNavIdenter = emptyList(),
        )
    private val personUtenSak =
        Person(
            id = UUIDv7.ny(),
            ident = "11111122222",
            skjermesSomEgneAnsatte = false,
            adressebeskyttelseGradering = AdressebeskyttelseGradering.UGRADERT,
            inhabileNavIdenter = emptyList(),
        )
    private val skjemaKode = "XY"
    private val sakMediatorMock: SakMediator =
        mockk<SakMediator>(relaxed = true).also {
            coEvery { it.finnSisteDagpengeSakId(personMedSak.ident) } returns sakId
            coEvery { it.finnSisteDagpengeSakId(personUtenSak.ident) } returns null
        }
    private val oppgaveMediatorMock =
        mockk<OppgaveMediator>().also {
            every { it.settEmneknaggEttersending(any()) } just Runs
            coEvery { it.oppgaveTilstandForSøknad(søknadIdSomErFerdigBehandlet, any()) } returns FERDIG_BEHANDLET
            coEvery { it.oppgaveTilstandForSøknad(søknadIdSomIkkeErFerdigBehandlet, any()) } returns UNDER_BEHANDLING
            coEvery { it.lagOppgaveForInnsendingBehandling(any(), any(), any()) } just Runs
        }

    private val personMediatorMock: PersonMediator =
        mockk<PersonMediator>().also {
            every { it.finnEllerOpprettPerson(personMedSak.ident) } returns personMedSak
            every { it.finnEllerOpprettPerson(personUtenSak.ident) } returns personUtenSak
            every { it.finnEllerOpprettPerson(testPerson.ident) } returns testPerson
            every { it.erNødbremset(testPerson.ident) } returns false
            every { it.hentPerson(testPerson.ident, saksbehandler) } returns testPerson
        }

    @BeforeEach
    fun setup() {
        rapidsConnection.reset()
    }

    @Test
    fun `Skal opprette innsending manuelt og avvise duplikat uten en ny oppgave`() {
        DBTestHelper.withSak {
            val tidspunkt = LocalDateTime.parse(LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES).toString()).plusSeconds(1)
            val valgtSakId = DBTestHelper.dbSakId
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
            val journalpost =
                Journalpost(
                    journalpostId = "12345",
                    tema = "DAG",
                    journalposttype = "I",
                    ident = testPerson.ident,
                    mottattTidspunkt = tidspunkt,
                    skjemaKode = "NAV 04-01.04",
                )
            val journalpostOppslag: JournalpostOppslag =
                mockk<JournalpostOppslag>(relaxed = true).also {
                    coEvery { it.hentInnkommendeDagpengerJournalpostForIdent(any(), any(), any()) } returns journalpost
                }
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
                    rapidsConnection = rapidsConnection,
                    journalpostOppslag = journalpostOppslag,
                )

            suspend fun opprettInnsending() =
                innsendingMediator.opprettManuelt(
                    journalpostId = journalpost.journalpostId,
                    ident = testPerson.ident,
                    sakId = valgtSakId,
                    kategori = Kategori.NY_SØKNAD,
                    saksbehandler = saksbehandler,
                    saksbehandlerToken = "token",
                )

            runBlocking {
                val innsending = opprettInnsending()
                innsending.journalpostId shouldBe journalpost.journalpostId
                innsending.valgtSakId() shouldBe valgtSakId
                innsending.kategori shouldBe Kategori.NY_SØKNAD
                innsending.mottatt shouldBe journalpost.mottattTidspunkt
                innsending.person.ident shouldBe testPerson.ident
                innsending.skjemaKode shouldBe journalpost.skjemaKode

                shouldThrow<IllegalStateException> { opprettInnsending() }

                innsendingRepository.finnInnsendingerForPerson(testPerson.ident) shouldBe listOf(innsending)
                val oppgave = oppgaveMediator.finnOppgaverForPerson(testPerson.ident).single()
                oppgave.behandling.behandlingId shouldBe innsending.innsendingId
                sakMediator
                    .hentSakHistorikk(testPerson.ident)
                    .finnSak { it.sakId == valgtSakId }
                    ?.behandlinger()
                    ?.map { it.behandlingId } shouldBe listOf(innsending.innsendingId)
            }
        }
    }

    @Test
    fun `Skal lage én innsending med behandling og oppgave på siste sak og avvise duplikat`() {
        val sak =
            Sak(
                sakId = sakId,
                opprettet = DBTestHelper.dbOpprettetNå,
                behandlinger =
                    mutableSetOf(
                        Behandling(
                            behandlingId = behandlingIdSøknad,
                            opprettet = DBTestHelper.dbOpprettetNå,
                            hendelse =
                                SøknadsbehandlingOpprettetHendelse(
                                    søknadId = søknadId,
                                    behandlingId = behandlingIdSøknad,
                                    ident = testPerson.ident,
                                    opprettet = DBTestHelper.dbOpprettetNå,
                                ),
                            utløstAv = HendelseBehandler.DpBehandling.Søknad,
                        ),
                    ),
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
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
                    innsendingBehandler =
                        mockk<InnsendingBehandler>().also {
                            coEvery {
                                it.utførAksjon(any(), any())
                            } returns
                                InnsendingFerdigstiltHendelse(
                                    innsendingId = UUIDv7.ny(),
                                    aksjonType = Aksjon.Type.AVSLUTT,
                                    opprettetBehandlingId = null,
                                    utførtAv = saksbehandler,
                                )
                        },
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    rapidsConnection = rapidsConnection,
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
            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = null,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.KLAGE,
                )
            innsendingMediator.taImotInnsending(innsendingMottattHendelse)
            shouldThrow<IllegalStateException> {
                innsendingMediator.taImotInnsending(innsendingMottattHendelse)
            }
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Innsending
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).size shouldBe 2
            val innsendingOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single {
                    it.behandling.utløstAv == HendelseBehandler.Intern.Innsending
                }
            innsendingOppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
            innsendingOppgave.emneknagger shouldBe setOf("Faguttalelse")
            val innsending =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).let { innsendinger ->
                    innsendinger.size shouldBe 1
                    innsendinger.first()
                }

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = innsendingOppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )

            runBlocking {
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler =
                        mockk<InnsendingBehandler>().also {
                            coEvery { it.utførAksjon(any(), any()) } returns
                                InnsendingFerdigstiltHendelse(
                                    innsendingId = innsending.innsendingId,
                                    aksjonType = Aksjon.Type.AVSLUTT,
                                    opprettetBehandlingId = null,
                                    utførtAv = saksbehandler,
                                )
                        },
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    rapidsConnection = rapidsConnection,
                    journalpostOppslag = mockk(relaxed = true),
                ).ferdigstill(
                    hendelse =
                        FerdigstillInnsendingHendelse(
                            innsendingId = innsendingOppgave.behandling.behandlingId,
                            aksjon = Aksjon.Avslutt(null),
                            vurdering = "Vurderingstekst",
                            utførtAv = saksbehandler,
                        ),
                )
            }

            oppgaveMediator
                .hentOppgave(innsendingOppgave.oppgaveId, saksbehandler)
                .tilstand() shouldBe Oppgave.FerdigBehandlet

            innsendingMediator.hentInnsending(innsending.innsendingId, saksbehandler).let { innsending ->
                innsending.innsendingResultat() shouldBe Innsending.InnsendingResultat.Ingen
                innsending.valgtSakId() shouldBe null
            }

            rapidsConnection.inspektør.size shouldBe 0
        }
    }

    @Test
    fun `Skal lage oppgave og klagebehandling knyttet til siste sak vi eier`() {
        val sak =
            Sak(
                sakId = sakId,
                opprettet = DBTestHelper.dbOpprettetNå,
                behandlinger =
                    mutableSetOf(
                        Behandling(
                            behandlingId = behandlingIdSøknad,
                            opprettet = DBTestHelper.dbOpprettetNå,
                            hendelse =
                                SøknadsbehandlingOpprettetHendelse(
                                    søknadId = søknadId,
                                    behandlingId = behandlingIdSøknad,
                                    ident = testPerson.ident,
                                    opprettet = DBTestHelper.dbOpprettetNå,
                                ),
                            utløstAv = HendelseBehandler.DpBehandling.Søknad,
                        ),
                    ),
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
            )
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(DatabaseSession(it)),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val transaksjoner = Transaksjoner(DatabaseSession(it))
            val oppgaveMediator =
                OppgaveMediator(
                    personMediator = personMediatorMock,
                    oppgaveRepository = PostgresOppgaveRepository(DatabaseSession(it)),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = sakMediator,
                    utboks = mockk(relaxed = true),
                    transaksjoner = transaksjoner,
                    dpMeldekortKlient = mockk(relaxed = true),
                )
            val innsendingRepository = PostgresInnsendingRepository(DatabaseSession(it))
            val klageMediator =
                KlageMediator(
                    transaksjoner = transaksjoner,
                    klageRepository = PostgresKlageRepository(DatabaseSession(it)),
                    oppgaveMediator = oppgaveMediator,
                    utsendingMediator = mockk(relaxed = true),
                    oppslag = mockk(relaxed = true),
                    meldingOmVedtakKlient = mockk(relaxed = true),
                    sakMediator = sakMediator,
                    utboks = mockk(relaxed = true),
                )
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = klageMediator,
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler =
                        mockk<InnsendingBehandler>().also {
                            coEvery {
                                it.utførAksjon(any(), any())
                            } returns
                                InnsendingFerdigstiltHendelse(
                                    innsendingId = UUIDv7.ny(),
                                    aksjonType = Aksjon.Type.AVSLUTT,
                                    opprettetBehandlingId = null,
                                    utførtAv = saksbehandler,
                                )
                        },
                    transaksjoner = transaksjoner,
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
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
                    skjemaKode = KLAGE_SKJEMAKODE,
                    kategori = Kategori.KLAGE,
                ),
            )
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Klage
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            oppgaveMediator.søk(søkefilter = søkefilterTestperson).oppgaver.size shouldBe 2
            val klageOppgave =
                oppgaveMediator.søk(søkefilter = søkefilterTestperson).oppgaver.single {
                    it.utlostAv == HendelseBehandler.Intern.Klage
                }
            klageOppgave.tilstand shouldBe KLAR_TIL_BEHANDLING
        }
    }

    @Test
    fun `Skal lage én innsendingsoppgave for ettersending til ferdigbehandlet søknad og avvise duplikat`() {
        val sak =
            Sak(
                sakId = sakId,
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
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
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )

            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = søknadId,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.ETTERSENDING,
                )

            innsendingMediator.taImotInnsending(innsendingMottattHendelse)
            shouldThrow<IllegalStateException> {
                innsendingMediator.taImotInnsending(innsendingMottattHendelse)
            }
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Innsending
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            oppgaveMediator.søk(søkefilter = søkefilterTestperson).oppgaver.size shouldBe 2
            val innsendingOppgave =
                oppgaveMediator.søk(søkefilter = søkefilterTestperson).oppgaver.single {
                    it.utlostAv == HendelseBehandler.Intern.Innsending
                }
            innsendingOppgave.tilstand shouldBe KLAR_TIL_BEHANDLING
            innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).size shouldBe 1
        }
    }

    @Test
    fun `Skal ikke lage innsendingsoppgave ved mottak av ettersending til ikke-ferdigbehandlet søknad`() {
        val sak =
            Sak(
                sakId = sakId,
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.KlarTilBehandling,
                    ),
                merkSomEgenSak = true,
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
            val innsendingRepository = mockk<InnsendingRepository>()
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler = mockk(),
                    transaksjoner = mockk(relaxed = true),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )

            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = søknadId,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.ETTERSENDING,
                )

            innsendingMediator.taImotInnsending(
                innsendingMottattHendelse,
            )
            verify(exactly = 0) {
                innsendingRepository.opprett(any(), any())
            }
            verify(exactly = 0) {
                sakMediatorMock.knyttBehandlingTilSak(any(), any(), any(), any())
            }
            verify(exactly = 0) {
                oppgaveMediatorMock.lagOppgaveForInnsendingBehandling(any(), any(), any(), any())
            }
        }
    }

    @Test
    fun `Skal ikke opprette innsending, behandling og oppgave dersom vi ikke eier saken`() {
        val innsendingRepository = mockk<InnsendingRepository>(relaxed = false)
        val innsendingBehandler = mockk<InnsendingBehandler>()
        val mediator =
            InnsendingMediator(
                sakMediator = sakMediatorMock,
                oppgaveMediator = oppgaveMediatorMock,
                personMediator = personMediatorMock,
                klageMediator = mockk(),
                innsendingRepository = innsendingRepository,
                innsendingBehandler = innsendingBehandler,
                transaksjoner = mockk(relaxed = true),
                journalpostOppslag = mockk(relaxed = true),
                rapidsConnection = rapidsConnection,
            )

        val innsendingMottattHendelse =
            InnsendingMottattHendelse(
                ident = personUtenSak.ident,
                journalpostId = journalpostId,
                registrertTidspunkt = registrertTidspunkt,
                søknadId = null,
                skjemaKode = skjemaKode,
                kategori = Kategori.KLAGE,
            )

        mediator.taImotInnsending(
            innsendingMottattHendelse,
        ) shouldBe HåndterInnsendingResultat.UhåndtertInnsending

        verify(exactly = 1) {
            oppgaveMediatorMock.settEmneknaggEttersending(innsendingMottattHendelse)
        }

        verify(exactly = 0) {
            innsendingRepository.opprett(any(), any())
        }
        coVerify(exactly = 0) {
            innsendingBehandler.utførAksjon(any(), any())
        }
        verify(exactly = 0) {
            sakMediatorMock.knyttBehandlingTilSak(any(), any(), any(), any())
        }
        verify(exactly = 0) {
            oppgaveMediatorMock.lagOppgaveForInnsendingBehandling(any(), any(), any(), any())
        }
    }

    @Test
    fun `Ettersending til søknad som ikke er ferdigbehandlet skal registreres på eksisterende oppgave uten ny innsending`() {
        val innsendingRepository = mockk<InnsendingRepository>(relaxed = false)
        val innsendingBehandler = mockk<InnsendingBehandler>()
        val mediator =
            InnsendingMediator(
                sakMediator = sakMediatorMock,
                oppgaveMediator = oppgaveMediatorMock,
                personMediator = personMediatorMock,
                klageMediator = mockk(),
                innsendingRepository = innsendingRepository,
                innsendingBehandler = innsendingBehandler,
                transaksjoner = mockk(relaxed = true),
                journalpostOppslag = mockk(relaxed = true),
                rapidsConnection = rapidsConnection,
            )

        val innsendingMottattHendelse =
            InnsendingMottattHendelse(
                ident = personMedSak.ident,
                journalpostId = journalpostId,
                registrertTidspunkt = registrertTidspunkt,
                søknadId = søknadIdSomIkkeErFerdigBehandlet,
                skjemaKode = skjemaKode,
                kategori = Kategori.ETTERSENDING,
            )

        mediator.taImotInnsending(
            innsendingMottattHendelse,
        ) shouldBe HåndterInnsendingResultat.HåndtertInnsending(sakId)

        verify(exactly = 1) {
            oppgaveMediatorMock.settEmneknaggEttersending(innsendingMottattHendelse)
        }
        verify(exactly = 0) {
            innsendingRepository.opprett(any(), any())
        }
        verify(exactly = 0) {
            oppgaveMediatorMock.lagOppgaveForInnsendingBehandling(any(), any(), any(), any())
        }
    }

    @Test
    fun `Avbryt innsending hvis behandling opprettes for søknad`() {
        val søknadIdGjenopptak = UUIDv7.ny()
        val sak =
            Sak(
                sakId = UUIDv7.ny(),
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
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
                    utsendingMediator = mockk { every { avbrytUtsendingForBehandling(any(), any()) } just Runs },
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
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )
            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = søknadIdGjenopptak,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.GJENOPPTAK,
                )

            innsendingMediator.taImotInnsending(
                innsendingMottattHendelse,
            )
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Innsending
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            val oppgaveFørAvbryt =
                oppgaveMediator.søk(søkefilter = søkefilterTestperson).oppgaver.single {
                    it.utlostAv == HendelseBehandler.Intern.Innsending
                }
            oppgaveFørAvbryt.tilstand shouldBe OPPRETTET
            innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).size shouldBe 1

            innsendingMediator.automatiskFerdigstill(
                hendelse =
                    BehandlingOpprettetForSøknadHendelse(
                        ident = testPerson.ident,
                        søknadId = søknadIdGjenopptak,
                        behandlingId = behandlingIdSøknad,
                    ),
            )
            val oppgaveEtterAvbryt =
                oppgaveMediator
                    .søk(søkefilter = søkefilterTestperson)
                    .oppgaver
                    .single {
                        it.utlostAv == HendelseBehandler.Intern.Innsending
                    }
            oppgaveEtterAvbryt.tilstand shouldBe AVBRUTT_MASKINELT
            val innsendingEtterAvbryt =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            innsendingEtterAvbryt.innsendingResultat() shouldBe
                Innsending.InnsendingResultat.RettTilDagpenger(
                    behandlingIdSøknad,
                )
            innsendingEtterAvbryt.tilstand() shouldBe "FERDIGSTILT"
        }
    }

    @Test
    fun `Skal ferdigstille en innsending med å opprette en revurdering`() {
        val behandlingIdRevurdering = UUIDv7.ny()
        val sak =
            Sak(
                sakId = UUIDv7.ny(),
                opprettet = DBTestHelper.dbOpprettetNå,
                behandlinger = mutableSetOf(),
            )

        val valgtSakId = sak.sakId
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
            )
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(DatabaseSession(it)),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val behandlingKlientMock =
                mockk<BehandlingKlient>().also { behandlingKlientMock ->
                    coEvery { behandlingKlientMock.opprettBehandling(any(), any()) } returns
                        Result.success(behandlingIdRevurdering)
                }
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
                    innsendingBehandler =
                        InnsendingBehandler(
                            klageMediator = mockk(),
                            behandlingKlient = behandlingKlientMock,
                            oppfølgingMediator = mockk(),
                        ),
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )
            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = null,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.GENERELL,
                )

            innsendingMediator.taImotInnsending(
                innsendingMottattHendelse,
            )
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Innsending
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            val innsendingOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single {
                    it.behandling.utløstAv == HendelseBehandler.Intern.Innsending
                }
            innsendingOppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
            val innsending = innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            innsending.tilstand() shouldBe "BEHANDLES"

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = innsendingOppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            runBlocking {
                innsendingMediator.ferdigstill(
                    hendelse =
                        FerdigstillInnsendingHendelse(
                            innsendingId = innsendingOppgave.behandling.behandlingId,
                            aksjon =
                                Aksjon.OpprettRevurderingBehandling(
                                    valgtSakId = valgtSakId,
                                    saksbehandlerToken = "token",
                                ),
                            vurdering = "Vurderingstekst",
                            utførtAv = saksbehandler,
                        ),
                )
            }
            val ferdigstiltInnsending =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            ferdigstiltInnsending.innsendingResultat() shouldBe
                Innsending.InnsendingResultat.RettTilDagpenger(
                    behandlingIdRevurdering,
                )
            ferdigstiltInnsending.tilstand() shouldBe "FERDIGSTILT"

            val ferdigbehandletOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single {
                    it.behandling.utløstAv == HendelseBehandler.Intern.Innsending
                }
            ferdigbehandletOppgave.tilstand() shouldBe Oppgave.FerdigBehandlet
            ferdigbehandletOppgave.tilstandslogg.size shouldBe 4
            ferdigbehandletOppgave.tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
            ferdigbehandletOppgave.tilstandslogg.first().hendelse shouldBe
                InnsendingFerdigstiltHendelse(
                    innsendingId = innsending.innsendingId,
                    aksjonType = Aksjon.Type.OPPRETT_REVURDERING_BEHANDLING,
                    opprettetBehandlingId = behandlingIdRevurdering,
                    utførtAv = saksbehandler,
                )
            rapidsConnection.inspektør.size shouldBe 1
            //language=Json
            rapidsConnection.inspektør.message(0).toString() shouldEqualSpecifiedJsonIgnoringOrder
                """
                {
                        "@event_name": "valgt_sak_id_for_innsending",
                        "behandlingId": "${innsending.innsendingId}",
                        "journalpostId": "${innsending.journalpostId}",
                        "valgtSakId": "$valgtSakId",
                        "ident": "${innsending.person.ident}"
                   
                }
                """.trimIndent()
        }
    }

    @Test
    fun `Skal ferdigstille en innsending med å opprette en manuell behandling`() {
        val behandlingIdManuell = UUIDv7.ny()
        val sak =
            Sak(
                sakId = UUIDv7.ny(),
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
            )
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(DatabaseSession(it)),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val behandlingKlientMock =
                mockk<BehandlingKlient>().also { behandlingKlientMock ->
                    coEvery { behandlingKlientMock.opprettBehandling(any(), any()) } returns
                        Result.success(behandlingIdManuell)
                }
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
                    innsendingBehandler =
                        InnsendingBehandler(
                            klageMediator = mockk(),
                            behandlingKlient = behandlingKlientMock,
                            oppfølgingMediator = mockk(),
                        ),
                    transaksjoner = Transaksjoner(DatabaseSession(it)),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )
            val innsendingMottattHendelse =
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = null,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.GENERELL,
                )

            innsendingMediator.taImotInnsending(
                innsendingMottattHendelse,
            )
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }?.let { sak ->
                sak.behandlinger().size shouldBe 2
                sak.behandlinger().first().utløstAv shouldBe HendelseBehandler.Intern.Innsending
            } ?: fail("Sak med id ${sak.sakId} ikke funnet")

            val innsendingOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single {
                    it.behandling.utløstAv == HendelseBehandler.Intern.Innsending
                }
            innsendingOppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
            val innsending = innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            innsending.tilstand() shouldBe "BEHANDLES"

            oppgaveMediator.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = innsendingOppgave.oppgaveId,
                    ansvarligIdent = saksbehandler.navIdent,
                    utførtAv = saksbehandler,
                ),
            )
            runBlocking {
                innsendingMediator.ferdigstill(
                    hendelse =
                        FerdigstillInnsendingHendelse(
                            innsendingId = innsendingOppgave.behandling.behandlingId,
                            aksjon =
                                Aksjon.OpprettManuellBehandling(
                                    valgtSakId = sak.sakId,
                                    saksbehandlerToken = "token",
                                ),
                            vurdering = "Vurderingstekst",
                            utførtAv = saksbehandler,
                        ),
                )
            }
            val ferdigstiltInnsending =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            ferdigstiltInnsending.innsendingResultat() shouldBe
                Innsending.InnsendingResultat.RettTilDagpenger(
                    behandlingIdManuell,
                )
            ferdigstiltInnsending.tilstand() shouldBe "FERDIGSTILT"

            val ferdigbehandletOppgave =
                oppgaveMediator.finnOppgaverForPerson(ident = testPerson.ident).single {
                    it.behandling.utløstAv == HendelseBehandler.Intern.Innsending
                }
            ferdigbehandletOppgave.tilstand() shouldBe Oppgave.FerdigBehandlet
            ferdigbehandletOppgave.tilstandslogg.size shouldBe 4
            ferdigbehandletOppgave.tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
            ferdigbehandletOppgave.tilstandslogg.first().hendelse shouldBe
                InnsendingFerdigstiltHendelse(
                    innsendingId = innsending.innsendingId,
                    aksjonType = Aksjon.Type.OPPRETT_MANUELL_BEHANDLING,
                    opprettetBehandlingId = behandlingIdManuell,
                    utførtAv = saksbehandler,
                )
            rapidsConnection.inspektør.size shouldBe 1
            //language=Json
            rapidsConnection.inspektør.message(0).toString() shouldEqualSpecifiedJsonIgnoringOrder
                """
                {
                        "@event_name": "valgt_sak_id_for_innsending",
                        "behandlingId": "${innsending.innsendingId}",
                        "journalpostId": "${innsending.journalpostId}",
                        "valgtSakId": "${sak.sakId}",
                        "ident": "${innsending.person.ident}"
                   
                }
                """.trimIndent()
        }
    }

    @Test
    fun `taImotInnsendingPåSisteSak ruller tilbake alle DB-endringer hvis oppgave-lagring feiler`() {
        val sak =
            Sak(
                sakId = sakId,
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
            )
            val databaseSession = DatabaseSession(it)
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(databaseSession),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val oppgaveMediator =
                mockk<OppgaveMediator>().also { mock ->
                    every { mock.lagOppgaveForInnsendingBehandling(any(), any(), any(), any()) } throws
                        RuntimeException("DB-feil ved lagring av oppgave")
                }
            val innsendingRepository = PostgresInnsendingRepository(databaseSession)
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler = mockk(),
                    transaksjoner = Transaksjoner(databaseSession),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )

            runCatching {
                innsendingMediator.taImotInnsending(
                    InnsendingMottattHendelse(
                        ident = testPerson.ident,
                        journalpostId = journalpostId,
                        registrertTidspunkt = registrertTidspunkt,
                        søknadId = null,
                        skjemaKode = skjemaKode,
                        kategori = Kategori.KLAGE,
                    ),
                )
            }.isFailure shouldBe true

            // Verifiser at innsending IKKE ble lagret (rollback)
            innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident) shouldBe emptyList()

            // Verifiser at saken fortsatt bare har 1 behandling (rollback)
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }!!.behandlinger().size shouldBe 1
        }
    }

    @Test
    fun `taImotEttersendingTilSøknad ruller tilbake alle DB-endringer hvis oppgave-lagring feiler`() {
        val sak =
            Sak(
                sakId = sakId,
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
            )
            val databaseSession = DatabaseSession(it)
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(databaseSession),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val oppgaveMediator =
                mockk<OppgaveMediator>().also { mock ->
                    every { mock.oppgaveTilstandForSøknad(søknadId, any()) } returns FERDIG_BEHANDLET
                    every { mock.settEmneknaggEttersending(any(), any()) } just Runs
                    every { mock.lagOppgaveForInnsendingBehandling(any(), any(), any(), any()) } throws
                        RuntimeException("DB-feil ved lagring av oppgave")
                }
            val innsendingRepository = PostgresInnsendingRepository(databaseSession)
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = oppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler = mockk(),
                    transaksjoner = Transaksjoner(databaseSession),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )

            runCatching {
                innsendingMediator.taImotInnsending(
                    InnsendingMottattHendelse(
                        ident = testPerson.ident,
                        journalpostId = journalpostId,
                        registrertTidspunkt = registrertTidspunkt,
                        søknadId = søknadId,
                        skjemaKode = skjemaKode,
                        kategori = Kategori.ETTERSENDING,
                    ),
                )
            }.isFailure shouldBe true

            // Verifiser at innsending IKKE ble lagret (rollback)
            innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident) shouldBe emptyList()

            // Verifiser at saken fortsatt bare har 1 behandling (rollback)
            val sakHistorikk = sakMediator.hentSakHistorikk(ident = testPerson.ident)
            sakHistorikk.finnSak { it.sakId == sak.sakId }!!.behandlinger().size shouldBe 1
        }
    }

    @Test
    fun `automatiskFerdigstill ruller tilbake innsending hvis avbryt av oppgave feiler`() {
        val søknadIdGjenopptak = UUIDv7.ny()
        val sak =
            Sak(
                sakId = UUIDv7.ny(),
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
                        ),
                    utløstAv = HendelseBehandler.DpBehandling.Søknad,
                )
            opprettSakMedBehandlingOgOppgave(
                person = testPerson,
                sak = sak,
                behandling = behandling,
                oppgave =
                    TestHelper.lagOppgave(
                        person = testPerson,
                        behandling = behandling,
                        tilstand = Oppgave.FerdigBehandlet,
                    ),
                merkSomEgenSak = true,
            )
            val databaseSession = DatabaseSession(it)
            val sakMediator =
                SakMediator(
                    personMediator = personMediatorMock,
                    sakRepository = PostgresSakRepository(databaseSession),
                    rapidsConnection = mockk(relaxed = true),
                    behandlingKlient = mockk(),
                )
            val innsendingRepository = PostgresInnsendingRepository(databaseSession)

            // Oppretter innsending med ekte oppgaveMediator
            val ekteOppgaveMediator =
                OppgaveMediator(
                    personMediator = personMediatorMock,
                    oppgaveRepository = PostgresOppgaveRepository(databaseSession),
                    behandlingKlient = mockk(),
                    utsendingMediator = mockk(),
                    sakMediator = sakMediator,
                    utboks = mockk(relaxed = true),
                    transaksjoner = Transaksjoner(databaseSession),
                    dpMeldekortKlient = mockk(relaxed = true),
                )
            InnsendingMediator(
                sakMediator = sakMediator,
                oppgaveMediator = ekteOppgaveMediator,
                personMediator = personMediatorMock,
                klageMediator = mockk(),
                innsendingRepository = innsendingRepository,
                innsendingBehandler = mockk(),
                transaksjoner = Transaksjoner(databaseSession),
                journalpostOppslag = mockk(relaxed = true),
                rapidsConnection = rapidsConnection,
            ).taImotInnsending(
                InnsendingMottattHendelse(
                    ident = testPerson.ident,
                    journalpostId = journalpostId,
                    registrertTidspunkt = registrertTidspunkt,
                    søknadId = søknadIdGjenopptak,
                    skjemaKode = skjemaKode,
                    kategori = Kategori.GJENOPPTAK,
                ),
            )
            val tilstandFør =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single().tilstand()

            // Ferdigstill automatisk med oppgaveMediator som feiler på avbryt
            val feilendeOppgaveMediator =
                mockk<OppgaveMediator>().also { mock ->
                    every { mock.avbrytOppgave(any(), any()) } throws
                        RuntimeException("DB-feil ved avbryt av oppgave")
                }
            val innsendingMediator =
                InnsendingMediator(
                    sakMediator = sakMediator,
                    oppgaveMediator = feilendeOppgaveMediator,
                    personMediator = personMediatorMock,
                    klageMediator = mockk(),
                    innsendingRepository = innsendingRepository,
                    innsendingBehandler = mockk(),
                    transaksjoner = Transaksjoner(databaseSession),
                    journalpostOppslag = mockk(relaxed = true),
                    rapidsConnection = rapidsConnection,
                )

            runCatching {
                innsendingMediator.automatiskFerdigstill(
                    hendelse =
                        BehandlingOpprettetForSøknadHendelse(
                            ident = testPerson.ident,
                            søknadId = søknadIdGjenopptak,
                            behandlingId = behandlingIdSøknad,
                        ),
                )
            }.isFailure shouldBe true

            // Verifiser at innsending IKKE ble ferdigstilt (rollback)
            val innsendingEtter =
                innsendingRepository.finnInnsendingerForPerson(ident = testPerson.ident).single()
            innsendingEtter.tilstand() shouldBe tilstandFør
            innsendingEtter.tilstand() shouldNotBe "FERDIGSTILT"
        }
    }
}
