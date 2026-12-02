package no.nav.dagpenger.saksbehandling.sak

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.dagpenger.saksbehandling.AlertManager
import no.nav.dagpenger.saksbehandling.AlertManager.sendAlertTilRapid
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.KnyttTilSakResultat
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.SakHistorikk
import no.nav.dagpenger.saksbehandling.behandling.BehandlingKlient
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst.IkkeAktiv
import no.nav.dagpenger.saksbehandling.db.person.AdresseBeeskyttetPersonException
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.db.person.SkjermetPersonException
import no.nav.dagpenger.saksbehandling.db.sak.SakRepository
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.DpBehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SøknadsbehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TilbakekrevingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import java.util.UUID

private val logger = KotlinLogging.logger {}

class SakMediator(
    private val personMediator: PersonMediator,
    private val sakRepository: SakRepository,
    private val rapidsConnection: RapidsConnection,
    private val behandlingKlient: BehandlingKlient,
) {
    fun hentSakHistorikk(ident: String): SakHistorikk = sakRepository.hentSakHistorikk(ident)

    fun finnSakHistorikk(ident: String): SakHistorikk? = sakRepository.finnSakHistorikk(ident)

    fun opprettEllerKnyttTilSak(hendelse: DpBehandlingOpprettetHendelse) {
        if (avbrytVedNødbremsetPerson(
                ident = hendelse.ident,
                behandlingId = hendelse.behandlingId,
            )
        ) {
            return
        }

        if (hendelse.basertPåBehandling == null) {
            opprettSak(
                ident = hendelse.ident,
                behandlingskjedeId = hendelse.behandlingskjedeId,
                behandling =
                    Behandling(
                        behandlingId = hendelse.behandlingId,
                        utløstAv = hendelse.type,
                        opprettet = hendelse.opprettet,
                        hendelse = hendelse,
                    ),
            )
        } else {
            knyttTilSak(hendelse)
        }
    }

    fun flyttBehandlingTilValgtSakHvisEndret(
        behandlingId: UUID,
        valgtSakId: UUID,
    ) {
        val nåværendeSakId = hentSakIdForBehandlingId(behandlingId = behandlingId)
        if (nåværendeSakId != valgtSakId) {
            logger.info { "Flytter behandling: $behandlingId fra sak: $nåværendeSakId til sak: $valgtSakId " }
            sakRepository.flyttBehandling(
                behandlingId = behandlingId,
                gammelSakId = nåværendeSakId,
                nySakId = valgtSakId,
            )
        }
    }

    fun flyttBehandlingTilValgtSakOgPubliserValgtSakForInnsending(
        behandlingId: UUID,
        valgtSakId: UUID,
        ident: String,
        journalpostId: String,
    ) {
        flyttBehandlingTilValgtSakHvisEndret(
            behandlingId = behandlingId,
            valgtSakId = valgtSakId,
        )
        rapidsConnection.publish(
            key = ident,
            message =
                JsonMessage
                    .newMessage(
                        mapOf(
                            "@event_name" to "valgt_sak_id_for_innsending",
                            "behandlingId" to behandlingId,
                            "journalpostId" to journalpostId,
                            "valgtSakId" to valgtSakId,
                            "ident" to ident,
                        ),
                    ).toJson(),
        )
    }

    fun opprettEllerKnyttTilSak(hendelse: SøknadsbehandlingOpprettetHendelse) {
        if (avbrytVedNødbremsetPerson(
                ident = hendelse.ident,
                behandlingId = hendelse.behandlingId,
            )
        ) {
            return
        }

        if (hendelse.basertPåBehandling == null) {
            val behandlingskjedeId =
                requireNotNull(hendelse.behandlingskjedeId) {
                    logger.error {
                        "Mottok SøknadsbehandlingOpprettetHendelse uten behandlingskjedeId for " +
                            "behandlingId ${hendelse.behandlingId}"
                    }
                }
            opprettSak(
                ident = hendelse.ident,
                behandlingskjedeId = behandlingskjedeId,
                behandling =
                    Behandling(
                        behandlingId = hendelse.behandlingId,
                        utløstAv = HendelseBehandler.DpBehandling.Søknad,
                        opprettet = hendelse.opprettet,
                        hendelse = hendelse,
                    ),
            )
        } else {
            knyttTilSak(hendelse)
        }
    }

    private fun opprettSak(
        ident: String,
        behandlingskjedeId: UUID,
        behandling: Behandling,
    ): Sak? =
        runCatching {
            personMediator.finnEllerOpprettPerson(ident)
        }.onFailure { e ->
            when (e is AdresseBeeskyttetPersonException || e is SkjermetPersonException) {
                true -> {
                    sendAvbrytBehandling(
                        behandlingId = behandling.behandlingId,
                        ident = ident,
                        årsak = "Skjermet eller adressebeskyttet person",
                    )
                }

                else -> {
                    throw e
                }
            }
        }.map { person ->
            val sak =
                Sak(
                    sakId = behandlingskjedeId,
                    opprettet = behandling.opprettet,
                ).also {
                    it.leggTilBehandling(behandling)
                }

            val sakHistorikk =
                sakRepository.finnSakHistorikk(ident) ?: SakHistorikk(
                    person = person,
                )

            sakHistorikk.leggTilSak(sak)
            sakRepository.lagre(sakHistorikk)
            sak
        }.getOrNull()

    fun knyttTilSak(
        behandlingOpprettetHendelse: BehandlingOpprettetHendelse,
        ctx: Transaksjonskontekst = IkkeAktiv,
    ): SakHistorikk {
        if (personMediator.erNødbremset(behandlingOpprettetHendelse.ident)) {
            throw NødbremsetPersonException(behandlingOpprettetHendelse.ident)
        }
        val sakHistorikk = sakRepository.hentSakHistorikk(behandlingOpprettetHendelse.ident)
        sakHistorikk.knyttTilSak(behandlingOpprettetHendelse = behandlingOpprettetHendelse).also { resultat ->
            sjekkResultat(
                behandlingId = behandlingOpprettetHendelse.behandlingId,
                hendelseType = behandlingOpprettetHendelse.javaClass.simpleName,
                resultat = resultat,
            )
        }
        sakRepository.lagre(sakHistorikk, ctx)
        return sakHistorikk
    }

    private fun knyttTilSak(søknadsbehandlingOpprettetHendelse: SøknadsbehandlingOpprettetHendelse) {
        sakRepository.hentSakHistorikk(søknadsbehandlingOpprettetHendelse.ident).also {
            it.knyttTilSak(søknadsbehandlingOpprettetHendelse).also { resultat ->
                sjekkResultat(
                    behandlingId = søknadsbehandlingOpprettetHendelse.behandlingId,
                    hendelseType = søknadsbehandlingOpprettetHendelse.javaClass.simpleName,
                    resultat = resultat,
                )
            }
            sakRepository.lagre(it)
        }
    }

    private fun knyttTilSak(hendelse: DpBehandlingOpprettetHendelse) {
        sakRepository.hentSakHistorikk(hendelse.ident).also {
            it.knyttTilSak(hendelse).also { resultat ->
                sjekkResultat(
                    behandlingId = hendelse.behandlingId,
                    hendelseType = hendelse.javaClass.simpleName,
                    resultat = resultat,
                )
            }
            sakRepository.lagre(it)
        }
    }

    fun knyttTilSak(
        tilbakekrevingHendelse: TilbakekrevingHendelse,
        ctx: Transaksjonskontekst,
    ): SakHistorikk =
        sakRepository.hentSakHistorikk(tilbakekrevingHendelse.eksternBehandlingId).also {
            it.knyttTilSak(tilbakekrevingHendelse).also { resultat ->
                sjekkResultat(
                    tilbakekrevingHendelse.eksternBehandlingId,
                    tilbakekrevingHendelse.javaClass.simpleName,
                    resultat,
                )
            }
            sakRepository.lagre(it, ctx)
        }

    fun merkSakenSomDpSak(vedtakFattetHendelse: VedtakFattetHendelse) {
        sakRepository.hentSakIdForBehandlingId(vedtakFattetHendelse.behandlingId).let { sakId ->
            sakRepository.merkSakenSomDpSak(
                sakId = sakId,
                erDpSak = true,
            )
        }
    }

    fun finnSisteDagpengeSakId(ident: String): UUID? = sakRepository.finnSisteDagpengeSakId(ident)

    fun finnSakIdForSøknad(
        søknadId: UUID,
        ident: String,
    ): UUID? = sakRepository.finnSakIdForSøknad(søknadId = søknadId, ident = ident)

    fun hentSakIdForBehandlingId(behandlingId: UUID): UUID = sakRepository.hentSakIdForBehandlingId(behandlingId)

    fun hentDagpengerSakIdForBehandlingId(behandlingId: UUID): UUID = sakRepository.hentDagpengerSakIdForBehandlingId(behandlingId)

    private fun sendAvbrytBehandling(
        behandlingId: UUID,
        ident: String,
        årsak: String,
    ) {
        rapidsConnection.publish(
            key = ident,
            message =
                JsonMessage
                    .newMessage(
                        eventName = "avbryt_behandling",
                        map =
                            mapOf(
                                "behandlingId" to behandlingId,
                                "ident" to ident,
                                "årsak" to årsak,
                            ),
                    ).toJson(),
        )
        logger.info { "Publiserte avbryt_behandling hendelse" }
    }

    private fun SakMediator.sjekkResultat(
        behandlingId: UUID,
        hendelseType: String,
        resultat: KnyttTilSakResultat,
    ) {
        when (resultat) {
            is KnyttTilSakResultat.KnyttetTilSak -> {
                logger.info { "Knyttet behandlingId: $behandlingId til sakId: ${resultat.sak.sakId}" }
            }

            else -> {
                logger.warn { "Klarte ikke å knytte behandlingId: $behandlingId av type $hendelseType til noen sak" }
                rapidsConnection.sendAlertTilRapid(
                    feilType =
                        AlertManager.KnytningTilSakFeil(
                            behandlingId = behandlingId,
                            hendelseType = hendelseType,
                            knyttTilSakResultat = resultat,
                        ),
                    utvidetFeilMelding = null,
                )
            }
        }
    }

    fun knyttEttersendingTilSammeSakSomSøknad(
        behandling: Behandling,
        hendelse: InnsendingMottattHendelse,
        ctx: Transaksjonskontekst = IkkeAktiv,
    ) {
        requireNotNull(hendelse.søknadId) { "Ettersending må ha søknadId for å knyttes til samme sak som søknaden" }
        val sakId =
            finnSakIdForSøknad(søknadId = hendelse.søknadId!!, ident = hendelse.ident)
                ?: throw IllegalStateException("Fant ingen sak for søknadId: ${hendelse.søknadId}")
        sakRepository.finnSakHistorikk(ident = hendelse.ident).let { sakHistorikk ->
            sakHistorikk?.dagpengeSaker()?.find { sak -> sak.sakId == sakId }?.let { sak ->
                sak.leggTilBehandling(behandling)
                sakRepository.lagre(sakHistorikk, ctx)
            } ?: throw IllegalStateException("Fant ingen sak for søknadId: ${hendelse.søknadId}")
        }
    }

    fun knyttBehandlingTilSak(
        behandling: Behandling,
        hendelse: InnsendingMottattHendelse,
        sakId: UUID,
        ctx: Transaksjonskontekst = IkkeAktiv,
    ) {
        sakRepository.finnSakHistorikk(ident = hendelse.ident).let { sakHistorikk ->
            sakHistorikk
                ?.alleSaker()
                ?.find { sak ->
                    sak.sakId == sakId
                }?.let { sak ->
                    sak.leggTilBehandling(
                        behandling = behandling,
                    )
                    sakRepository.lagre(sakHistorikk, ctx)
                } ?: throw IllegalStateException("Fant ikke sak med id: $sakId")
        }
    }

    fun lagreBehandling(
        personId: UUID,
        behandling: Behandling,
        ctx: Transaksjonskontekst = IkkeAktiv,
    ) {
        sakRepository.lagreBehandling(
            personId = personId,
            sakId = null,
            behandling = behandling,
            ctx = ctx,
        )
    }

    private fun avbrytVedNødbremsetPerson(
        ident: String,
        behandlingId: UUID,
    ): Boolean {
        val erNødbremset = personMediator.erNødbremset(ident)
        if (erNødbremset) {
            logger.info { "Avbryter behandling $behandlingId for person som er nødbremset" }
            sendAvbrytBehandling(
                behandlingId = behandlingId,
                ident = ident,
                årsak = "Person er nødbremset",
            )
        }
        return erNødbremset
    }

    suspend fun flyttBehandlingTilNySak(
        behandlingId: UUID,
        saksbehandlerToken: String,
    ) {
        behandlingKlient
            .flytt(
                behandlingId = behandlingId,
                nyBasertPå = null,
                saksbehandlerToken = saksbehandlerToken,
            ).getOrThrow()
    }

    fun behandlingerSomKanPåklages(sakId: UUID): Set<UUID> = sakRepository.behandlingIderSomKanPåklages(sakId)
}
