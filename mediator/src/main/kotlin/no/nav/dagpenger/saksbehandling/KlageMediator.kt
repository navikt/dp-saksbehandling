package no.nav.dagpenger.saksbehandling

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import no.nav.dagpenger.saksbehandling.api.Oppslag
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.klage.KlageRepository
import no.nav.dagpenger.saksbehandling.hendelser.AvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingFerdigstilt
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.KlageMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ManuellKlageMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OpprettOppfølgingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OversendtKlageinstansHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsendingDistribuert
import no.nav.dagpenger.saksbehandling.klage.KlageAksjon
import no.nav.dagpenger.saksbehandling.klage.KlageBehandling
import no.nav.dagpenger.saksbehandling.klage.KlageBehandling.KlageTilstand.Type.BEHANDLES
import no.nav.dagpenger.saksbehandling.klage.KlageTilstandslogg
import no.nav.dagpenger.saksbehandling.klage.UtfallType
import no.nav.dagpenger.saksbehandling.klage.Verdi
import no.nav.dagpenger.saksbehandling.oppfolging.OppfølgingMediator
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import no.nav.dagpenger.saksbehandling.utboks.Utboks
import no.nav.dagpenger.saksbehandling.utsending.UtsendingMediator
import no.nav.dagpenger.saksbehandling.utsending.UtsendingType
import no.nav.dagpenger.saksbehandling.utsending.hendelser.StartUtsendingHendelse
import no.nav.dagpenger.saksbehandling.vedtaksmelding.MeldingOmVedtakKlient
import java.util.UUID

private val logger = KotlinLogging.logger {}

class KlageMediator(
    private val transaksjoner: Transaksjoner,
    private val klageRepository: KlageRepository,
    private val oppgaveMediator: OppgaveMediator,
    private val utsendingMediator: UtsendingMediator,
    private val oppslag: Oppslag,
    private val meldingOmVedtakKlient: MeldingOmVedtakKlient,
    private val sakMediator: SakMediator,
    private val utboks: Utboks,
) {
    // Satt av ApplicationBuilder etter konstruksjon for å unngå sirkulær avhengighet:
    // OppfølgingMediator sin OppfølgingBehandler trenger selv en referanse til KlageMediator.
    lateinit var oppfølgingMediator: OppfølgingMediator

    fun hentKlageBehandling(
        behandlingId: UUID,
        saksbehandler: Saksbehandler,
    ): KlageBehandling {
        oppgaveMediator.hentOppgaveForBehandling(
            behandlingId = behandlingId,
            saksbehandler = saksbehandler,
        )
        return klageRepository.hentKlageBehandling(behandlingId)
    }

    // Brukes av OppfølgingBehandler for å slå opp klagebehandlingen en oppfølgingsoppgave er
    // basert på (jf. mottaKlageinstansVedtak). Dette er et internt mediator-til-mediator-kall
    // uten en saksbehandler i konteksten, og gjør derfor ingen tilgangssjekk mot en oppgave.
    fun hentKlageBehandlingUtenTilgangssjekk(behandlingId: UUID): KlageBehandling = klageRepository.hentKlageBehandling(behandlingId)

    fun opprettKlage(
        klageMottattHendelse: KlageMottattHendelse,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ): Oppgave {
        val klageBehandling =
            KlageBehandling(
                journalpostId = klageMottattHendelse.journalpostId,
                opprettet = klageMottattHendelse.opprettet,
                tilstandslogg =
                    KlageTilstandslogg(
                        Tilstandsendring(
                            tilstand = BEHANDLES,
                            hendelse = klageMottattHendelse,
                        ),
                    ),
                behandlingIderSomKanPåklages = sakMediator.behandlingerSomKanPåklages(klageMottattHendelse.sakId),
            )

        val behandlingOpprettetHendelse =
            BehandlingOpprettetHendelse(
                behandlingId = klageBehandling.behandlingId,
                ident = klageMottattHendelse.ident,
                sakId = klageMottattHendelse.sakId,
                opprettet = klageMottattHendelse.opprettet,
                type = HendelseBehandler.Intern.Klage,
                utførtAv = klageMottattHendelse.utførtAv,
            )

        return transaksjoner.transaksjon(ctx) { aktiv ->
            klageRepository.lagre(klageBehandling, aktiv)
            val sakHistorikk = sakMediator.knyttTilSak(behandlingOpprettetHendelse, aktiv)
            utboks.send(
                key = klageMottattHendelse.ident,
                message =
                    JsonMessage
                        .newMessage(
                            mapOf(
                                "@event_name" to "klage_behandling_opprettet",
                                "behandlingId" to klageBehandling.behandlingId,
                                "sakId" to klageMottattHendelse.sakId,
                                "ident" to klageMottattHendelse.ident,
                                "mottatt" to klageMottattHendelse.opprettet,
                            ).let { base ->
                                klageMottattHendelse.journalpostId?.let { journalpostId ->
                                    base + ("journalpostId" to journalpostId)
                                } ?: base
                            },
                        ).toJson(),
                ctx = aktiv,
            )
            oppgaveMediator
                .lagOppgaveForKlage(
                    hendelse = behandlingOpprettetHendelse,
                    sakHistorikk = sakHistorikk,
                    ctx = aktiv,
                ).also {
                    logger.info { "Klagebehandling ${klageBehandling.behandlingId} opprettet med oppgave ${it.oppgaveId}" }
                }
        }
    }

    fun opprettManuellKlage(manuellKlageMottattHendelse: ManuellKlageMottattHendelse): Oppgave {
        val klageBehandling =
            KlageBehandling(
                journalpostId = manuellKlageMottattHendelse.journalpostId,
                opprettet = manuellKlageMottattHendelse.opprettet,
                tilstandslogg =
                    KlageTilstandslogg(
                        Tilstandsendring(
                            tilstand = BEHANDLES,
                            hendelse = manuellKlageMottattHendelse,
                        ),
                    ),
                behandlingIderSomKanPåklages = sakMediator.behandlingerSomKanPåklages(manuellKlageMottattHendelse.sakId),
            )

        val utførtAv = manuellKlageMottattHendelse.utførtAv
        val behandlingOpprettetHendelse =
            BehandlingOpprettetHendelse(
                behandlingId = klageBehandling.behandlingId,
                ident = manuellKlageMottattHendelse.ident,
                sakId = manuellKlageMottattHendelse.sakId,
                opprettet = manuellKlageMottattHendelse.opprettet,
                type = HendelseBehandler.Intern.Klage,
                utførtAv = utførtAv,
            )

        return transaksjoner.transaksjon { ctx ->
            klageRepository.lagre(klageBehandling, ctx)
            val sakHistorikk = sakMediator.knyttTilSak(behandlingOpprettetHendelse, ctx)
            oppgaveMediator.lagOppgaveForKlage(
                hendelse = behandlingOpprettetHendelse,
                sakHistorikk = sakHistorikk,
                saksbehandler = utførtAv,
                ctx = ctx,
            )
        }
    }

    fun oppdaterKlageOpplysning(
        behandlingId: UUID,
        opplysningId: UUID,
        verdi: Verdi,
        saksbehandler: Saksbehandler,
    ): KlageBehandling {
        oppgaveMediator.hentOppgaveForBehandling(behandlingId = behandlingId, saksbehandler = saksbehandler)
        return klageRepository.hentKlageBehandling(behandlingId).also { klageBehandling ->
            klageBehandling.svar(opplysningId, verdi)
            klageRepository.lagre(klageBehandling = klageBehandling)
        }
    }

    suspend fun behandlingUtført(
        klageBehandlingUtført: KlageBehandlingUtført,
        saksbehandlerToken: String,
    ): KlageBehandling =
        coroutineScope {
            val saksbehandlerDeferred =
                async(Dispatchers.IO) {
                    oppslag.hentBehandler(
                        ident = klageBehandlingUtført.utførtAv.navIdent,
                    )
                }
            val klageBehandling =
                klageRepository.hentKlageBehandling(klageBehandlingUtført.behandlingId).also { klageBehandling ->
                    klageBehandling.behandlingUtført(
                        behandlendeEnhet = saksbehandlerDeferred.await().enhet.enhetNr,
                        hendelse = klageBehandlingUtført,
                    )
                }
            val utfallType = requireNotNull(klageBehandling.utfall())
            when (utfallType) {
                UtfallType.OPPRETTHOLDELSE, UtfallType.AVVIST -> {
                    val oppgave =
                        oppgaveMediator.hentOppgaveForBehandling(
                            behandlingId = klageBehandlingUtført.behandlingId,
                            saksbehandler = klageBehandlingUtført.utførtAv,
                        )

                    val personDeferred =
                        async(Dispatchers.IO) {
                            oppslag.hentPerson(oppgave.personIdent())
                        }
                    val sakId = sakMediator.hentSakIdForBehandlingId(behandlingId = klageBehandling.behandlingId)

                    val utsendingType =
                        when (utfallType) {
                            UtfallType.OPPRETTHOLDELSE -> UtsendingType.KLAGE_OVERSENDELSE
                            UtfallType.AVVIST -> UtsendingType.KLAGE_AVVIST
                        }

                    val html =
                        async(Dispatchers.IO) {
                            meldingOmVedtakKlient.lagOgHentMeldingOmVedtak(
                                person = personDeferred.await(),
                                saksbehandler = saksbehandlerDeferred.await(),
                                beslutter = null,
                                behandlingId = oppgave.behandling.behandlingId,
                                saksbehandlerToken = saksbehandlerToken,
                                utløstAvType = HendelseBehandler.Intern.Klage,
                                sakId = sakId.toString(),
                            )
                        }.await().getOrThrow()

                    transaksjoner.transaksjon { ctx ->
                        utsendingMediator.opprettUtsending(
                            behandlingId = oppgave.behandling.behandlingId,
                            brev = html,
                            ident = oppgave.personIdent(),
                            type = utsendingType,
                            ctx = ctx,
                        )
                        klageRepository.lagre(klageBehandling, ctx)
                        oppgaveMediator.ferdigstillKlageOppgave(
                            klageBehandlingUtført = klageBehandlingUtført,
                            klageUtfall = utfallType,
                            ctx = ctx,
                        )
                    }
                    logger.info {
                        "Klagebehandling ${klageBehandling.behandlingId} utført — utsending, klage og oppgave lagret i transaksjon"
                    }
                    utsendingMediator.mottaStartUtsending(
                        StartUtsendingHendelse(
                            behandlingId = oppgave.behandling.behandlingId,
                            utsendingSak =
                                UtsendingSak(
                                    id = sakId.toString(),
                                    kontekst = "Dagpenger",
                                ),
                            ident = oppgave.personIdent(),
                        ),
                    )
                }

                UtfallType.MEDHOLD, UtfallType.DELVIS_MEDHOLD -> {
                    // Ingen eierskapskontroll — enhver saksbehandler kan ferdigstille en klage
                    // med (delvis) medhold. Dette er andre kall i to-stegs medhold-flyten:
                    // steg 1 (ferdigstill-behandling): BEHANDLES → BEHANDLING_UTFORT
                    // steg 2 (ferdigstill):            BEHANDLING_UTFORT → FERDIGSTILT
                    transaksjoner.transaksjon { ctx ->
                        klageRepository.lagre(klageBehandling, ctx)
                        oppgaveMediator.ferdigstillKlageOppgave(
                            klageBehandlingUtført = klageBehandlingUtført,
                            klageUtfall = utfallType,
                            ctx = ctx,
                        )
                    }
                    logger.info { "Klagebehandling ${klageBehandling.behandlingId} utført — klage og oppgave lagret i transaksjon" }
                }
            }
            klageBehandling
        }

    suspend fun ferdigstillBehandling(hendelse: KlageBehandlingFerdigstilt): KlageBehandling {
        oppgaveMediator.hentOppgaveForBehandling(
            behandlingId = hendelse.behandlingId,
            saksbehandler = hendelse.utførtAv,
        )
        return coroutineScope {
            val saksbehandler =
                async(Dispatchers.IO) {
                    oppslag.hentBehandler(ident = hendelse.utførtAv.navIdent)
                }
            val klageBehandling =
                klageRepository.hentKlageBehandling(hendelse.behandlingId).also {
                    // Domenet validerer at utfall er MEDHOLD — kaster ellers
                    it.ferdigstillBehandling(
                        behandlendeEnhet = saksbehandler.await().enhet.enhetNr,
                        hendelse = hendelse,
                    )
                }
            klageRepository.lagre(klageBehandling)
            logger.info { "Klagebehandling ${klageBehandling.behandlingId} — behandling ferdigstilt (MEDHOLD), klar for revurdering" }
            klageBehandling
        }
    }

    fun avbrytKlage(hendelse: AvbruttHendelse): KlageBehandling {
        oppgaveMediator.hentOppgaveForBehandling(
            behandlingId = hendelse.behandlingId,
            saksbehandler = hendelse.utførtAv,
        )
        val klageBehandling =
            klageRepository
                .hentKlageBehandling(
                    behandlingId = hendelse.behandlingId,
                ).also { klageBehandling ->
                    klageBehandling.avbryt(hendelse = hendelse)
                }

        transaksjoner.transaksjon { ctx ->
            klageRepository.lagre(klageBehandling, ctx)
            oppgaveMediator.hentOppgaveIdFor(behandlingId = hendelse.behandlingId)?.let { oppgaveId ->
                oppgaveMediator.avbryt(
                    avbrytKlageHendelse =
                        AvbrytKlageHendelse(
                            oppgaveId = oppgaveId,
                            navIdent = hendelse.utførtAv.navIdent,
                            årsak = hendelse.årsak,
                            utførtAv = hendelse.utførtAv,
                            notat = hendelse.notat,
                        ),
                    ctx = ctx,
                )
            }
        }
        logger.info { "Klagebehandling ${klageBehandling.behandlingId} avbrutt — klage og oppgave lagret i transaksjon" }
        return klageBehandling
    }

    fun oversendtTilKlageinstans(hendelse: OversendtKlageinstansHendelse) {
        klageRepository.hentKlageBehandling(behandlingId = hendelse.behandlingId).let { klageBehandling ->
            klageBehandling.oversendtTilKlageinstans(hendelse)
            klageRepository.lagre(klageBehandling)
        }
    }

    fun vedtakDistribuert(hendelse: UtsendingDistribuert) {
        val klageBehandling = klageRepository.hentKlageBehandling(behandlingId = hendelse.behandlingId)
        val sakId = sakMediator.hentSakIdForBehandlingId(behandlingId = klageBehandling.behandlingId)
        val finnJournalpostIdForBehandling: (UUID?) -> String? = { behandlingId ->
            when (behandlingId == null) {
                true -> null
                false -> utsendingMediator.finnUtsendingForBehandlingId(behandlingId)?.journalpostId()
            }
        }

        val aksjon =
            klageBehandling.vedtakDistribuert(
                hendelse = hendelse,
            )

        transaksjoner.transaksjon { ctx ->
            klageRepository.lagre(klageBehandling, ctx)
            when (aksjon) {
                is KlageAksjon.OversendKlageinstans -> {
                    utboks.send(
                        key = hendelse.ident,
                        message =
                            BehovbyggerKlageinstans(
                                klageBehandling = klageBehandling,
                                sakId = sakId,
                                hendelse = hendelse,
                                finnJournalpostIdForBehandling = finnJournalpostIdForBehandling,
                            ).behov,
                        ctx = ctx,
                    )
                }

                is KlageAksjon.IngenAksjon -> {
                    // Ingen handling nødvendig
                }

                is KlageAksjon.StartRevurdering -> {
                    error("Uventet aksjon StartRevurdering ved distribusjon av vedtak: $aksjon")
                }
            }
        }
    }

    fun mottaKlageinstansVedtak(klageinstansVedtakHendelse: KlageinstansVedtakHendelse) {
        val klageBehandling = klageRepository.hentKlageBehandling(behandlingId = klageinstansVedtakHendelse.klageId)
        val aksjon = klageBehandling.mottaKlageinstansVedtak(klageinstansVedtakHendelse)

        transaksjoner.transaksjon { ctx ->
            klageRepository.lagre(klageBehandling, ctx)

            when (aksjon) {
                is KlageAksjon.StartRevurdering -> {
                    oppfølgingMediator.taImot(
                        hendelse =
                            OpprettOppfølgingHendelse(
                                ident = klageBehandling.personIdent(),
                                aarsak = Emneknagg.Oppfølging.VEDTAK_FRA_KLAGEINSTANSEN.visningsnavn,
                                tittel = "Vurder revurdering etter klageinstansvedtak",
                                beskrivelse =
                                    "Klageinstansen (Kabal) har fattet vedtak med utfall " +
                                        "${klageBehandling.klageinstansVedtak()?.utfall()} i klagebehandling " +
                                        "${klageBehandling.behandlingId}. Vurder om det skal opprettes en " +
                                        "revurdering av vedtaket.",
                                strukturertData =
                                    mapOf(
                                        "kabalReferanse" to aksjon.kabalReferanse.toString(),
                                        "kabalUtfall" to (klageBehandling.klageinstansVedtak()?.utfall() ?: ""),
                                        "basertPåBehandling" to klageBehandling.behandlingId.toString(),
                                    ),
                                utførtAv = Applikasjon.DpSaksbehandling,
                            ),
                        ctx = ctx,
                    )
                    logger.info {
                        "Opprettet oppfølgingsoppgave for revurdering etter klageinstansvedtak, " +
                            "klagebehandling ${klageBehandling.behandlingId}"
                    }
                }

                is KlageAksjon.IngenAksjon -> {
                    // Ingen handling nødvendig
                }

                else -> {
                    error("Uventet aksjon $aksjon ved mottak av klageinstansvedtak")
                }
            }
        }
    }

    fun flyttTilAnnenSak(
        behandlingId: UUID,
        valgtSakId: UUID,
        saksbehandler: Saksbehandler,
    ) {
        val klageBehandling = hentKlageBehandling(behandlingId = behandlingId, saksbehandler = saksbehandler)
        val journalpostId = klageBehandling.journalpostId()
        if (journalpostId != null) {
            sakMediator.flyttBehandlingTilValgtSakOgPubliserValgtSakForInnsending(
                behandlingId = behandlingId,
                valgtSakId = valgtSakId,
                ident = klageBehandling.personIdent(),
                journalpostId = journalpostId,
            )
        } else {
            sakMediator.flyttBehandlingTilValgtSakHvisEndret(
                behandlingId = behandlingId,
                valgtSakId = valgtSakId,
            )
        }
    }
}
