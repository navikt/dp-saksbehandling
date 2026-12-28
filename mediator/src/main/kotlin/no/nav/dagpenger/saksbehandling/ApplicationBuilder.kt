package no.nav.dagpenger.saksbehandling

import com.github.navikt.tbd_libs.rapids_and_rivers.KafkaRapid
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.install
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import no.nav.dagpenger.saksbehandling.adressebeskyttelse.AdressebeskyttelseConsumer
import no.nav.dagpenger.saksbehandling.api.KlageDTOMapper
import no.nav.dagpenger.saksbehandling.api.OppgaveDTOMapper
import no.nav.dagpenger.saksbehandling.api.OppgaveHistorikkDTOMapper
import no.nav.dagpenger.saksbehandling.api.Oppslag
import no.nav.dagpenger.saksbehandling.api.RelevanteJournalpostIdOppslag
import no.nav.dagpenger.saksbehandling.api.installerApis
import no.nav.dagpenger.saksbehandling.audit.ApiAuditlogg
import no.nav.dagpenger.saksbehandling.behandling.BehandlingHttpKlient
import no.nav.dagpenger.saksbehandling.db.PostgresDataSourceBuilder.dataSource
import no.nav.dagpenger.saksbehandling.db.PostgresDataSourceBuilder.databaseSession
import no.nav.dagpenger.saksbehandling.db.PostgresDataSourceBuilder.runMigration
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.innsending.PostgresInnsendingRepository
import no.nav.dagpenger.saksbehandling.db.klage.PostgresKlageRepository
import no.nav.dagpenger.saksbehandling.db.oppfolging.PostgresOppfølgingRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.PostgresOppgaveRepository
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.db.person.PostgresPersonRepository
import no.nav.dagpenger.saksbehandling.db.sak.PostgresSakRepository
import no.nav.dagpenger.saksbehandling.frist.OppgaveFristUtgåttJob
import no.nav.dagpenger.saksbehandling.identendring.IdentendringConsumer
import no.nav.dagpenger.saksbehandling.innsending.InnsendingAlarmJob
import no.nav.dagpenger.saksbehandling.innsending.InnsendingAlarmRepository
import no.nav.dagpenger.saksbehandling.innsending.InnsendingBehandler
import no.nav.dagpenger.saksbehandling.innsending.InnsendingMediator
import no.nav.dagpenger.saksbehandling.job.Job
import no.nav.dagpenger.saksbehandling.job.Job.Companion.Dag
import no.nav.dagpenger.saksbehandling.job.Job.Companion.Minutt
import no.nav.dagpenger.saksbehandling.job.Job.Companion.Sekund
import no.nav.dagpenger.saksbehandling.job.Job.Companion.getNextOccurrence
import no.nav.dagpenger.saksbehandling.job.Job.Companion.now
import no.nav.dagpenger.saksbehandling.journalpost.JournalpostOppslag
import no.nav.dagpenger.saksbehandling.journalpost.SafKlient
import no.nav.dagpenger.saksbehandling.journalpostid.MottakHttpKlient
import no.nav.dagpenger.saksbehandling.klage.KlageAlarmJob
import no.nav.dagpenger.saksbehandling.klage.KlageinstansVedtakMottak
import no.nav.dagpenger.saksbehandling.klage.KlageinstansVedtakMottakForOppgave
import no.nav.dagpenger.saksbehandling.klage.OversendKlageinstansAlarmJob
import no.nav.dagpenger.saksbehandling.klage.OversendKlageinstansAlarmRepository
import no.nav.dagpenger.saksbehandling.klage.OversendtKlageinstansMottak
import no.nav.dagpenger.saksbehandling.klage.UtsendingDistribuertMottakForKlage
import no.nav.dagpenger.saksbehandling.meldekort.DpMeldekortKlient
import no.nav.dagpenger.saksbehandling.metrikker.MetrikkJob
import no.nav.dagpenger.saksbehandling.mottak.BehandlingAvbruttMottak
import no.nav.dagpenger.saksbehandling.mottak.BehandlingOpprettetMottak
import no.nav.dagpenger.saksbehandling.mottak.BehandlingTilGodkjenningMottak
import no.nav.dagpenger.saksbehandling.mottak.BehandlingsresultatMottak
import no.nav.dagpenger.saksbehandling.mottak.ForslagTilBehandlingsresultatMottak
import no.nav.dagpenger.saksbehandling.mottak.InnsendingBehovløser
import no.nav.dagpenger.saksbehandling.mottak.MeldekortPeriodeLøsningMottak
import no.nav.dagpenger.saksbehandling.mottak.SøknadBehandlingOpprettetMottak
import no.nav.dagpenger.saksbehandling.mottak.SøknadsavklaringLøsningMottak
import no.nav.dagpenger.saksbehandling.oppfolging.OppfølgingAlarmJob
import no.nav.dagpenger.saksbehandling.oppfolging.OppfølgingAlarmRepository
import no.nav.dagpenger.saksbehandling.oppfolging.OppfølgingBehandler
import no.nav.dagpenger.saksbehandling.oppfolging.OppfølgingMediator
import no.nav.dagpenger.saksbehandling.oppfolging.OpprettOppgaveMottak
import no.nav.dagpenger.saksbehandling.oppgave.OppgaveTilAlertRepository
import no.nav.dagpenger.saksbehandling.oppgave.OppgaveTilstandAlertJob
import no.nav.dagpenger.saksbehandling.pdl.PDLHttpKlient
import no.nav.dagpenger.saksbehandling.sak.BehandlingsresultatMottakForSak
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import no.nav.dagpenger.saksbehandling.saksbehandler.CachedSaksbehandlerOppslag
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslagImpl
import no.nav.dagpenger.saksbehandling.skjerming.SkjermingConsumer
import no.nav.dagpenger.saksbehandling.skjerming.SkjermingHttpKlient
import no.nav.dagpenger.saksbehandling.statistikk.StatistikkJob
import no.nav.dagpenger.saksbehandling.statistikk.db.PostgresProduksjonsstatistikkRepository
import no.nav.dagpenger.saksbehandling.statistikk.db.PostgresSaksbehandlingsstatistikkRepository
import no.nav.dagpenger.saksbehandling.streams.aktor.identendringStream
import no.nav.dagpenger.saksbehandling.streams.kafka.KafkaStreamsPlugin
import no.nav.dagpenger.saksbehandling.streams.kafka.kafkaStreams
import no.nav.dagpenger.saksbehandling.streams.leesah.adressebeskyttetStream
import no.nav.dagpenger.saksbehandling.streams.skjerming.skjermetPersonStatus
import no.nav.dagpenger.saksbehandling.tilbakekreving.PostgresTilbakekrevingRepository
import no.nav.dagpenger.saksbehandling.tilbakekreving.TilbakekrevingMediator
import no.nav.dagpenger.saksbehandling.tilbakekreving.TilbakekrevingMottak
import no.nav.dagpenger.saksbehandling.utboks.PostgresRapidUtboks
import no.nav.dagpenger.saksbehandling.utboks.PostgresUtboksRepository
import no.nav.dagpenger.saksbehandling.utboks.UtboksOppryddingJob
import no.nav.dagpenger.saksbehandling.utboks.UtboksPubliseringJob
import no.nav.dagpenger.saksbehandling.utsending.UtsendingAlarmJob
import no.nav.dagpenger.saksbehandling.utsending.UtsendingAlarmRepository
import no.nav.dagpenger.saksbehandling.utsending.UtsendingMediator
import no.nav.dagpenger.saksbehandling.utsending.db.PostgresUtsendingRepository
import no.nav.dagpenger.saksbehandling.utsending.mottak.BehandlingsresultatMottakForAutomatiskVedtakUtsending
import no.nav.dagpenger.saksbehandling.utsending.mottak.BehandlingsresultatMottakForUtsending
import no.nav.dagpenger.saksbehandling.utsending.mottak.UtsendingBehovLøsningMottak
import no.nav.dagpenger.saksbehandling.vedtaksmelding.MeldingOmVedtakKlient
import no.nav.helse.rapids_rivers.RapidApplication

internal class ApplicationBuilder(
    configuration: Map<String, String>,
) : RapidsConnection.StatusListener {
    private val personRepository = PostgresPersonRepository(databaseSession)
    private val pdlKlient =
        PDLHttpKlient(
            url = Configuration.pdlUrl,
            tokenSupplier = Configuration.pdlTokenProvider,
        )

    private val utboksRepository = PostgresUtboksRepository(databaseSession)

    private val rapidsConnection: RapidsConnection =
        RapidApplication
            .create(
                env = configuration,
            ) { server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>, rapid: KafkaRapid ->
                val oppgaveRepository = PostgresOppgaveRepository(databaseSession)
                val sakRepository = PostgresSakRepository(databaseSession)
                val utsendingRepository = PostgresUtsendingRepository(databaseSession)
                val innsendingRepository = PostgresInnsendingRepository(databaseSession)
                val klageRepository = PostgresKlageRepository(databaseSession)

                val utboks =
                    PostgresRapidUtboks(
                        repository = utboksRepository,
                        rapidsConnection = rapid,
                        levetidSendte = Configuration.utboksLevetidSendte,
                    )

                val behandlingKlient =
                    BehandlingHttpKlient(
                        dpBehandlingApiUrl = Configuration.dbBehandlingApiUrl,
                        tokenProvider = Configuration.dpBehandlingOboExchanger,
                    )
                val dpMeldekortKlient =
                    DpMeldekortKlient(
                        dpMeldekortApiUrl = Configuration.dpMeldekortApiUrl,
                        tokenProvider = Configuration.dpMeldekortTokenProvider,
                    )
                val meldingOmVedtakKlient =
                    MeldingOmVedtakKlient(
                        dpMeldingOmVedtakUrl = Configuration.dpMeldingOmVedtakBaseUrl,
                        tokenProvider = Configuration.dpMeldingOmVedtakOboExchanger,
                    )
                val saksbehandlerOppslag =
                    CachedSaksbehandlerOppslag(
                        SaksbehandlerOppslagImpl(
                            tokenProvider = Configuration.entraTokenProvider,
                            tilgangMapper = Configuration.tilgangMapper,
                        ),
                    )
                val oppslag =
                    Oppslag(
                        pdlKlient = pdlKlient,
                        relevanteJournalpostIdOppslag =
                            RelevanteJournalpostIdOppslag(
                                journalpostIdKlient =
                                    MottakHttpKlient(
                                        dpMottakApiUrl = Configuration.dpMottakApiUrl,
                                        tokenProvider = Configuration.journalpostTokenProvider,
                                    ),
                                utsendingRepository = utsendingRepository,
                                klageRepository = klageRepository,
                                innsendingRepository = innsendingRepository,
                            ),
                        saksbehandlerOppslag = saksbehandlerOppslag,
                        skjermingKlient =
                            SkjermingHttpKlient(
                                skjermingApiUrl = Configuration.skjermingApiUrl,
                                tokenProvider = Configuration.skjermingTokenProvider,
                            ),
                        personRepository = personRepository,
                    )
                val personMediator =
                    PersonMediator(
                        personRepository = personRepository,
                        oppslag = oppslag,
                    )

                val sakMediator =
                    SakMediator(
                        personMediator = personMediator,
                        sakRepository = sakRepository,
                        rapidsConnection = rapid,
                        behandlingKlient = behandlingKlient,
                    )
                val utsendingMediator =
                    UtsendingMediator(
                        utsendingRepository = utsendingRepository,
                        brevProdusent =
                            UtsendingMediator.BrevProdusent(
                                oppslag = oppslag,
                                meldingOmVedtakKlient = meldingOmVedtakKlient,
                                oppgaveRepository = oppgaveRepository,
                                tokenProvider = Configuration.meldingOmVedtakMaskinTokenProvider,
                            ),
                        utboks = utboks,
                        transaksjoner = Transaksjoner(databaseSession),
                    )
                val oppgaveMediator =
                    OppgaveMediator(
                        oppgaveRepository = oppgaveRepository,
                        personMediator = personMediator,
                        behandlingKlient = behandlingKlient,
                        utsendingMediator = utsendingMediator,
                        sakMediator = sakMediator,
                        utboks = utboks,
                        transaksjoner = Transaksjoner(databaseSession),
                        dpMeldekortKlient = dpMeldekortKlient,
                        finnMottaker = saksbehandlerOppslag::finnSaksbehandlerMedTilganger,
                    )
                val tilbakekrevingMediator =
                    TilbakekrevingMediator(
                        oppgaveMediator = oppgaveMediator,
                        personMediator = personMediator,
                        tilbakekrevingRepository = PostgresTilbakekrevingRepository(databaseSession),
                        transaksjoner = Transaksjoner(databaseSession),
                    )
                val klageMediator =
                    KlageMediator(
                        transaksjoner = Transaksjoner(databaseSession),
                        klageRepository = klageRepository,
                        oppgaveMediator = oppgaveMediator,
                        utsendingMediator = utsendingMediator,
                        oppslag = oppslag,
                        meldingOmVedtakKlient = meldingOmVedtakKlient,
                        sakMediator = sakMediator,
                        utboks = utboks,
                    )
                val oppfølgingMediator =
                    OppfølgingMediator(
                        transaksjoner = Transaksjoner(databaseSession),
                        oppfølgingRepository = PostgresOppfølgingRepository(databaseSession),
                        oppfølgingBehandler =
                            OppfølgingBehandler(
                                klageMediator = klageMediator,
                                behandlingKlient = behandlingKlient,
                            ),
                        personMediator = personMediator,
                        sakMediator = sakMediator,
                        oppgaveMediator = oppgaveMediator,
                    ).also { klageMediator.oppfølgingMediator = it }
                val innsendingMediator =
                    InnsendingMediator(
                        sakMediator = sakMediator,
                        oppgaveMediator = oppgaveMediator,
                        personMediator = personMediator,
                        klageMediator = klageMediator,
                        innsendingRepository = innsendingRepository,
                        innsendingBehandler =
                            InnsendingBehandler(
                                klageMediator = klageMediator,
                                behandlingKlient = behandlingKlient,
                                oppfølgingMediator = oppfølgingMediator,
                            ),
                        transaksjoner = Transaksjoner(databaseSession),
                        journalpostOppslag =
                            JournalpostOppslag(
                                safKlient =
                                    SafKlient(
                                        url = Configuration.safUrl,
                                        tokenProvider = Configuration.safTokenProvider,
                                    ),
                                pdlKlient = pdlKlient,
                            ),
                        rapidsConnection = rapid,
                    )

                server.application.installerApis(
                    oppgaveMediator = oppgaveMediator,
                    oppgaveDTOMapper =
                        OppgaveDTOMapper(
                            oppslag = oppslag,
                            oppgaveHistorikkDTOMapper =
                                OppgaveHistorikkDTOMapper(
                                    oppgaveRepository,
                                    saksbehandlerOppslag,
                                ),
                            sakMediator = sakMediator,
                        ),
                    produksjonsstatistikkRepository = PostgresProduksjonsstatistikkRepository(databaseSession),
                    klageMediator = klageMediator,
                    klageDTOMapper = KlageDTOMapper(oppslag),
                    personMediator = personMediator,
                    sakMediator = sakMediator,
                    innsendingMediator = innsendingMediator,
                    meldingOmVedtakMediator =
                        MeldingOmVedtakMediator(
                            oppgaveMediator = oppgaveMediator,
                            meldingOmVedtakKlient = meldingOmVedtakKlient,
                            oppslag = oppslag,
                            sakMediator = sakMediator,
                        ),
                    oppfølgingMediator = oppfølgingMediator,
                    tilbakekrevingMediator = tilbakekrevingMediator,
                    auditlogg = ApiAuditlogg(AktivitetsloggMediator(), rapid),
                )

                server.application.install(KafkaStreamsPlugin) {
                    name = "personhendelser"
                    kafkaStreams =
                        kafkaStreams(Configuration.kafkaStreamProperties) {
                            skjermetPersonStatus(
                                Configuration.skjermingPersonStatusTopic,
                                SkjermingConsumer(personRepository)::oppdaterSkjermetStatus,
                            )
                            adressebeskyttetStream(
                                Configuration.leesahTopic,
                                AdressebeskyttelseConsumer(
                                    personRepository,
                                    pdlKlient,
                                )::oppdaterAdressebeskyttelseGradering,
                            )
                            identendringStream(
                                Configuration.pdlAktorTopic,
                                IdentendringConsumer(sakRepository, rapid)::håndter,
                            )
                        }
                }

                BehandlingOpprettetMottak(rapid, sakMediator)
                SøknadBehandlingOpprettetMottak(rapid, innsendingMediator)
                BehandlingAvbruttMottak(rapid, oppgaveMediator)
                BehandlingTilGodkjenningMottak(rapid, oppgaveMediator)
                BehandlingsresultatMottak(rapid, oppgaveMediator)
                ForslagTilBehandlingsresultatMottak(rapid, oppgaveMediator)
                SøknadsavklaringLøsningMottak(rapid, oppgaveMediator)
                MeldekortPeriodeLøsningMottak(rapid, oppgaveMediator)
                TilbakekrevingMottak(rapid, tilbakekrevingMediator)
                UtsendingBehovLøsningMottak(rapid, utsendingMediator)
                InnsendingBehovløser(
                    rapidsConnection = rapid,
                    innsendingMediator = innsendingMediator,
                )
                BehandlingsresultatMottakForUtsending(
                    rapidsConnection = rapid,
                    utsendingMediator = utsendingMediator,
                    sakRepository = sakRepository,
                )
                BehandlingsresultatMottakForAutomatiskVedtakUtsending(
                    rapidsConnection = rapid,
                    utsendingMediator = utsendingMediator,
                    sakRepository = sakRepository,
                )
                BehandlingsresultatMottakForSak(
                    rapidsConnection = rapid,
                    sakRepository = sakRepository,
                    sakMediator = sakMediator,
                )
                OversendtKlageinstansMottak(
                    rapidsConnection = rapid,
                    klageMediator = klageMediator,
                )
                KlageinstansVedtakMottak(
                    rapidsConnection = rapid,
                    klageMediator = klageMediator,
                )
                KlageinstansVedtakMottakForOppgave(
                    rapidsConnection = rapid,
                    oppgaveMediator = oppgaveMediator,
                )
                UtsendingDistribuertMottakForKlage(
                    rapidsConnection = rapid,
                    klageMediator = klageMediator,
                )
                OpprettOppgaveMottak(
                    rapidsConnection = rapid,
                    oppfølgingMediator = oppfølgingMediator,
                )

                UtsendingAlarmJob(
                    rapidsConnection = rapid,
                    utsendingAlarmRepository = UtsendingAlarmRepository(dataSource),
                ).startJob(
                    period = 60.Minutt,
                )
                InnsendingAlarmJob(
                    rapidsConnection = rapid,
                    innsendingAlarmRepository = InnsendingAlarmRepository(dataSource),
                ).startJob(
                    period = 1.Dag,
                )
                OppfølgingAlarmJob(
                    rapidsConnection = rapid,
                    oppfølgingAlarmRepository = OppfølgingAlarmRepository(dataSource),
                ).startJob(
                    period = 1.Dag,
                )
                OppgaveTilstandAlertJob(
                    rapidsConnection = rapid,
                    oppgaveTilAlertRepository = OppgaveTilAlertRepository(databaseSession),
                ).startJob(
                    period = 1.Dag,
                )
                OversendKlageinstansAlarmJob(
                    rapidsConnection = rapid,
                    repository = OversendKlageinstansAlarmRepository(dataSource),
                ).startJob(
                    period = 60.Minutt,
                )
                KlageAlarmJob(
                    rapidsConnection = rapid,
                    klageRepository = klageRepository,
                ).startJob(
                    period = 1.Dag,
                )
                OppgaveFristUtgåttJob(oppgaveMediator).startJob(
                    startAt = getNextOccurrence(3, 0),
                    period = 1.Dag,
                )
                StatistikkJob(
                    rapidsConnection = rapid,
                    saksbehandlingsstatistikkRepository =
                        PostgresSaksbehandlingsstatistikkRepository(
                            databaseSession,
                        ),
                ).startJob(
                    startAt = now,
                    period = 5.Minutt,
                )
                MetrikkJob().startJob(
                    startAt = now,
                    period = 5.Minutt,
                )
                UtboksPubliseringJob(
                    vedlikehold = utboks,
                ).startJob(
                    startAt = now,
                    period = 5.Sekund,
                )
                UtboksOppryddingJob(utboks = utboks).startJob(
                    startAt = getNextOccurrence(3, 30),
                    period = 1.Dag,
                )
            }

    init {
        rapidsConnection.register(this)
    }

    fun start() {
        rapidsConnection.start()
    }

    override fun onStartup(rapidsConnection: RapidsConnection) {
        runMigration()
        logger.info { "Starter appen ${Configuration.APP_NAME}" }
        logger.info { "Jobber startet: ${Job.registrerteJobber()}" }
    }

    override fun onShutdown(rapidsConnection: RapidsConnection) {
        Job.cancelAllJobs()
        logger.info { "Skrur av applikasjonen" }
    }

    private companion object {
        private val logger = KotlinLogging.logger {}
    }
}
