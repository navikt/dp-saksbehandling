package no.nav.dagpenger.saksbehandling

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.coroutines.withLoggingContextAsync
import io.github.oshai.kotlinlogging.withLoggingContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.slf4j.MDCContext
import kotlinx.coroutines.withContext
import no.nav.dagpenger.saksbehandling.AlertManager.OppgaveAlertType.BEHANDLING_IKKE_FUNNET
import no.nav.dagpenger.saksbehandling.Oppgave.Handling
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.IKKE_RELEVANT
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.DP_SAK
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.GOSYS
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.INGEN
import no.nav.dagpenger.saksbehandling.behandling.BehandlingException
import no.nav.dagpenger.saksbehandling.behandling.BehandlingKlient
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversikt
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversiktResultat
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveRepository
import no.nav.dagpenger.saksbehandling.db.oppgave.Søkefilter
import no.nav.dagpenger.saksbehandling.db.oppgave.TildelNesteOppgaveFilter
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingAvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingTilGodkjenningHendelse
import no.nav.dagpenger.saksbehandling.hendelser.EndreMeldingOmVedtakKildeHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.GodkjentBehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.LagreBrevKvitteringHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NesteOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OppfølgingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OpprettOppfølgingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.PåVentFristUtgåttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TilbakekrevingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.innsending.emneknaggForSkjemaKode
import no.nav.dagpenger.saksbehandling.klage.UtfallType
import no.nav.dagpenger.saksbehandling.meldekort.BrukerHarEndretMeldesyklusException
import no.nav.dagpenger.saksbehandling.meldekort.DpMeldekortKlient
import no.nav.dagpenger.saksbehandling.meldekort.meldekortPeriodeBehov
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerTilgangsoppslagFeilet
import no.nav.dagpenger.saksbehandling.utboks.Utboks
import no.nav.dagpenger.saksbehandling.utsending.UtsendingMediator
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

private val logger = KotlinLogging.logger {}
private val sikkerlogger = KotlinLogging.logger("tjenestekall")

class OppgaveMediator(
    private val oppgaveRepository: OppgaveRepository,
    private val personMediator: PersonMediator,
    private val behandlingKlient: BehandlingKlient,
    private val utsendingMediator: UtsendingMediator,
    private val sakMediator: SakMediator,
    private val utboks: Utboks,
    private val transaksjoner: Transaksjoner,
    private val dpMeldekortKlient: DpMeldekortKlient,
    private val finnMottaker: suspend (String) -> Saksbehandler? = { throw SaksbehandlerTilgangsoppslagFeilet() },
) {
    fun lagOppgaveForInnsendingBehandling(
        innsendingMottattHendelse: InnsendingMottattHendelse,
        behandling: Behandling,
        person: Person,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ) {
        val forventerBehandlingOpprettet =
            innsendingMottattHendelse.søknadId != null &&
                innsendingMottattHendelse.kategori in setOf(Kategori.NY_SØKNAD, Kategori.GJENOPPTAK)

        val oppgave =
            Oppgave(
                emneknagger = innsendingMottattHendelse.emneknaggForSkjemaKode(),
                opprettet = innsendingMottattHendelse.registrertTidspunkt,
                behandling = behandling,
                person = person,
                meldingOmVedtak =
                    Oppgave.MeldingOmVedtak(
                        kilde = DP_SAK,
                        kontrollertGosysBrev = IKKE_RELEVANT,
                    ),
            ).also {
                if (!forventerBehandlingOpprettet) {
                    it.settKlarTilBehandling(innsendingMottattHendelse)
                }
            }

        oppgaveRepository.lagre(oppgave, ctx)
    }

    fun lagOppgaveForOppfølging(
        hendelse: OpprettOppfølgingHendelse,
        behandling: Behandling,
        person: Person,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ): Oppgave {
        val oppgave =
            Oppgave(
                emneknagger = setOf(hendelse.aarsak),
                opprettet = hendelse.registrertTidspunkt,
                behandling = behandling,
                hendelse = hendelse,
                person = person,
                meldingOmVedtak =
                    Oppgave.MeldingOmVedtak(
                        kilde = DP_SAK,
                        kontrollertGosysBrev = IKKE_RELEVANT,
                    ),
            )

        oppgave.klargjørForBehandling(hendelse)
        oppgaveRepository.lagre(oppgave, ctx)
        return oppgave
    }

    fun lagOppgaveForKlage(
        hendelse: BehandlingOpprettetHendelse,
        sakHistorikk: SakHistorikk,
        saksbehandler: Saksbehandler? = null,
        ctx: Transaksjonskontekst.Aktiv,
    ): Oppgave {
        val behandling =
            sakHistorikk.finnBehandling(hendelse.behandlingId)
                ?: throw IllegalStateException(
                    "Fant ikke behandling ${hendelse.behandlingId} i sakHistorikk for klageopprettelse",
                )

        val oppgave =
            Oppgave(
                emneknagger = emptySet(),
                opprettet = behandling.opprettet,
                person = sakHistorikk.person,
                behandling = behandling,
                meldingOmVedtak =
                    Oppgave.MeldingOmVedtak(
                        kilde = DP_SAK,
                        kontrollertGosysBrev = IKKE_RELEVANT,
                    ),
            )

        oppgave.settKlarTilBehandling(hendelse)
        saksbehandler?.let {
            oppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = it.navIdent,
                    utførtAv = it,
                ),
            )
        }
        oppgaveRepository.lagre(oppgave, ctx)
        return oppgave
    }

    fun settEmneknaggEttersending(
        hendelse: InnsendingMottattHendelse,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ) {
        if (!hendelse.erEttersendingMedSøknadId()) {
            return
        }

        val søknadId: UUID =
            requireNotNull(hendelse.søknadId) { "SøknadId må være satt for å kunne finne ettersending" }
        oppgaveRepository
            .finnOppgaveForSøknad(
                ident = hendelse.ident,
                søknadId = søknadId,
            )?.let { oppgave ->
                oppgave.settEmneknagg(hendelse)
                oppgaveRepository.lagre(oppgave, ctx)
            } ?: logger.warn {
            "Fant ingen oppgave for søknad med id $søknadId. Kunne ikke legge til ettersending."
        }
    }

    fun hentOppgave(
        oppgaveId: UUID,
        saksbehandler: Saksbehandler,
    ): Oppgave =
        oppgaveRepository.hentOppgave(oppgaveId).also { oppgave ->
            oppgave.tilgangskontrollPerson(saksbehandler)
        }

    fun hentOppgaveForBehandling(
        behandlingId: UUID,
        saksbehandler: Saksbehandler,
    ): Oppgave =
        oppgaveRepository.hentOppgaveForBehandling(behandlingId).also { oppgave ->
            oppgave.tilgangskontrollPerson(saksbehandler)
        }

    fun opprettEllerOppdaterOppgave(forslagTilVedtakHendelse: ForslagTilVedtakHendelse): Oppgave? {
        var oppgave: Oppgave? = null
        val sakHistorikk = sakMediator.finnSakHistorikk(forslagTilVedtakHendelse.ident)
        val behandling =
            sakHistorikk
                ?.finnBehandling(forslagTilVedtakHendelse.behandlingId)

        if (behandling == null) {
            loggOgAlertBehandlingIkkeFunnet(forslagTilVedtakHendelse)
        } else {
            oppgave = oppgaveRepository.finnOppgaveForBehandling(forslagTilVedtakHendelse.behandlingId)
            when (oppgave == null) {
                true -> {
                    oppgave =
                        Oppgave(
                            emneknagger = forslagTilVedtakHendelse.emneknagger,
                            opprettet = behandling.opprettet,
                            person = sakHistorikk.person,
                            behandling = behandling,
                            meldingOmVedtak =
                                Oppgave.MeldingOmVedtak(
                                    kilde = DP_SAK,
                                    kontrollertGosysBrev = IKKE_RELEVANT,
                                ),
                        ).also {
                            it.settKlarTilBehandling(forslagTilVedtakHendelse)
                        }
                    transaksjoner.transaksjon { ctx ->
                        if (forslagTilVedtakHendelse.ident.first().digitToInt() in 4..7) {
                            oppgave.leggTilEmneknagger(setOf(Emneknagg.Søknadsavklaring.D_NUMMER.visningsnavn))
                        }
                        oppgaveRepository.lagre(oppgave, ctx)
                        if (forslagTilVedtakHendelse.behandletHendelseType == "Søknad") {
                            sendSøknadsavklaringBehov(oppgave, forslagTilVedtakHendelse, ctx)
                        }
                        if (forslagTilVedtakHendelse.behandletHendelseType == "Meldekort") {
                            sendMeldekortPeriodeBehov(
                                oppgave = oppgave,
                                ident = forslagTilVedtakHendelse.ident,
                                meldekortId = forslagTilVedtakHendelse.behandletHendelseId,
                                ctx = ctx,
                            )
                        }
                    }
                }

                false -> {
                    oppgave.oppgaveKlarTilBehandling(forslagTilVedtakHendelse).let { handling ->
                        when (handling) {
                            Handling.LAGRE_OPPGAVE -> {
                                oppgaveRepository.lagre(oppgave)
                                logger.info {
                                    "Behandlet forslag til vedtak. Oppgavens tilstand er" +
                                        " ${oppgave.tilstand().type} etter behandling."
                                }
                            }

                            Handling.INGEN -> {
                                logger.info {
                                    "Mottatt forslag til vedtak. Oppgavens tilstand er uendret." +
                                        " ${oppgave.tilstand().type}"
                                }
                            }
                        }
                    }
                }
            }
        }
        return oppgave
    }

    fun fristillOppgave(fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse) {
        oppgaveRepository
            .hentOppgave(fjernOppgaveAnsvarHendelse.oppgaveId)
            .let { oppgave ->
                oppgave.fjernAnsvar(fjernOppgaveAnsvarHendelse)
                transaksjoner.transaksjon { aktiv ->
                    oppgaveRepository.lagre(oppgave, aktiv)
                    if (fjernOppgaveAnsvarHendelse.årsak == FjernOppgaveAnsvarÅrsak.INHABILITET) {
                        personMediator.registrerInhabilitet(
                            person = oppgave.person,
                            navIdent = fjernOppgaveAnsvarHendelse.utførtAv.navIdent,
                            ctx = aktiv,
                        )
                    }
                }
            }
    }

    suspend fun overførOppgave(
        hendelse: FjernOppgaveAnsvarHendelse,
        mottakerIdent: String,
    ) {
        require(mottakerIdent.matches(Regex("[A-Za-z][0-9]{6}"))) { "Ugyldig mottakerident" }
        val ident = mottakerIdent.uppercase()
        require(!ident.equals(hendelse.utførtAv.navIdent, ignoreCase = true)) { "Oppgi en annen mottaker enn deg selv" }
        require(hendelse.årsak != FjernOppgaveAnsvarÅrsak.INHABILITET) { "Oppgaven kan ikke overføres ved inhabilitet" }

        oppgaveRepository.hentOppgave(hendelse.oppgaveId).sjekkAvsenderKanOverføre(hendelse.utførtAv)
        val mottaker = finnMottaker(ident) ?: throw DataNotFoundException("Fant ikke mottakeren")
        transaksjoner.transaksjon { aktiv ->
            val oppgave = oppgaveRepository.hentOppgaveForOppdatering(hendelse.oppgaveId, aktiv, lockTimeout = 2.seconds)
            oppgave.overfør(
                hendelse =
                    SettOppgaveAnsvarHendelse(
                        oppgaveId = hendelse.oppgaveId,
                        ansvarligIdent = ident,
                        utførtAv = hendelse.utførtAv,
                        årsak = hendelse.årsak,
                    ),
                mottaker = mottaker,
            )
            oppgaveRepository.lagre(oppgave, aktiv)
        }
    }

    fun tildelOppgave(settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse): Oppgave =
        oppgaveRepository.hentOppgave(settOppgaveAnsvarHendelse.oppgaveId).also { oppgave ->
            oppgave.tildel(settOppgaveAnsvarHendelse)
            oppgaveRepository.lagre(oppgave)
        }

    suspend fun sendTilKontroll(
        sendTilKontrollHendelse: SendTilKontrollHendelse,
        saksbehandlerToken: String,
    ) {
        oppgaveRepository.hentOppgave(sendTilKontrollHendelse.oppgaveId).also { oppgave ->
            withLoggingContextAsync(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                logger.info {
                    "Mottatt SendTilKontrollHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                }
                val kreverToTrinnsKontroll =
                    behandlingKlient
                        .kreverTotrinnskontroll(
                            oppgave.behandling.behandlingId,
                            saksbehandlerToken = saksbehandlerToken,
                        ).onFailure {
                            logger.error {
                                "Feil ved sjekk om behandling krever totrinns av behandling med id ${oppgave.behandling.behandlingId}: ${it.message}"
                            }
                        }.getOrThrow()

                oppgave.sendTilKontroll(sendTilKontrollHendelse)
                when (kreverToTrinnsKontroll) {
                    true -> {
                        behandlingKlient
                            .godkjenn(
                                behandlingId = oppgave.behandling.behandlingId,
                                ident = oppgave.personIdent(),
                                saksbehandlerToken = saksbehandlerToken,
                            ).let { håndterMuligKonflikt(it) }
                    }

                    false -> {
                        logger.info {
                            "Behandling med id: ${oppgave.behandling.behandlingId} krever ikke totrinnskontroll. Oppgaven settes til kvalitetskontroll."
                        }
                    }
                }
                oppgaveRepository.lagre(oppgave)
                logger.info {
                    "Behandlet SendTilKontrollHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                }
            }
        }
    }

    private fun håndterMuligKonflikt(it: Result<Unit>) {
        it.exceptionOrNull()?.let {
            if (!(it is BehandlingException && it.status == 409 && it.tilAlleredeTilBeslutning() == AlleredeTilBeslutning)) {
                throw it
            }
        }
    }

    suspend fun returnerTilSaksbehandling(
        returnerTilSaksbehandlingHendelse: ReturnerTilSaksbehandlingHendelse,
        beslutterToken: String,
    ) {
        withContext(Dispatchers.IO + MDCContext()) {
            val oppgaveId = returnerTilSaksbehandlingHendelse.oppgaveId
            val behandlingId = oppgaveRepository.hentBehandlingIdFor(oppgaveId = oppgaveId)
            withLoggingContextAsync(
                "oppgaveId" to oppgaveId.toString(),
                "behandlingId" to behandlingId.toString(),
            ) {
                val kreverToTrinnsKontroll =
                    behandlingKlient
                        .kreverTotrinnskontroll(
                            behandlingId = behandlingId,
                            saksbehandlerToken = beslutterToken,
                        ).onFailure {
                            logger.error {
                                "Feil ved henting av behandling med id $behandlingId: ${it.message}"
                            }
                        }.getOrThrow()
                transaksjoner.transaksjon { ctx ->
                    val oppgave =
                        oppgaveRepository.hentOppgaveForOppdatering(
                            oppgaveId = oppgaveId,
                            ctx = ctx,
                            lockTimeout = 10.seconds,
                        )
                    oppgave.returnerTilSaksbehandling(returnerTilSaksbehandlingHendelse)
                    when (kreverToTrinnsKontroll) {
                        true -> {
                            runBlocking {
                                behandlingKlient
                                    .sendTilbake(
                                        behandlingId = oppgave.behandling.behandlingId,
                                        ident = oppgave.personIdent(),
                                        saksbehandlerToken = beslutterToken,
                                    ).onSuccess {
                                        logger.info {
                                            "Sendt behandling med id ${oppgave.behandling.behandlingId} tilbake til saksbehandling"
                                        }
                                    }.onFailure {
                                        val feil =
                                            "Feil ved sending av behandling med id ${oppgave.behandling.behandlingId} " +
                                                "tilbake til saksbehandling: ${it.message}"
                                        logger.error { feil }
                                        throw it
                                    }
                            }
                        }

                        false -> {
                            logger.info {
                                "Behandling med id: $behandlingId krever ikke totrinnskontroll. Oppgaven settes til under behandling"
                            }
                        }
                    }
                    oppgaveRepository.lagre(oppgave, ctx)
                    logger.info {
                        "Behandlet ReturnerTilSaksbehandlingHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                    }
                }
            }
        }
    }

    fun behandlingTilGodkjenning(hendelse: BehandlingTilGodkjenningHendelse) {
        transaksjoner.transaksjon { ctx ->
            val oppgave =
                oppgaveRepository.finnOppgaveForOppdateringMedBehandlingId(
                    behandlingId = hendelse.behandlingId,
                    ctx = ctx,
                    lockTimeout = 20.seconds,
                )
            if (oppgave == null) {
                logger.info {
                    "Mottatt BehandlingTilGodkjenningHendelse for behandling ${hendelse.behandlingId}, " +
                        "men fant ingen oppgave. Dette er forventet ved førstegangs TilGodkjenning, hvor " +
                        "oppgaven opprettes av forslag_til_behandlingsresultat. Ignorerer hendelsen."
                }
            } else {
                withLoggingContext(
                    "oppgaveId" to oppgave.oppgaveId.toString(),
                    "behandlingId" to oppgave.behandling.behandlingId.toString(),
                ) {
                    logger.info {
                        "Mottatt BehandlingTilGodkjenningHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                    }
                    when (oppgave.behandlingTilGodkjenning(hendelse)) {
                        Handling.LAGRE_OPPGAVE -> {
                            oppgaveRepository.lagre(oppgave, ctx)
                            logger.info {
                                "Behandlet BehandlingTilGodkjenningHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                            }
                        }

                        Handling.INGEN -> {
                            logger.info {
                                "BehandlingTilGodkjenningHendelse ga ingen tilstandsendring. Tilstand: ${oppgave.tilstand().type}"
                            }
                        }
                    }
                }
            }
        }
    }

    fun lagreKontrollertBrev(
        oppgaveId: UUID,
        kontrollertBrev: Oppgave.KontrollertBrev,
        saksbehandler: Saksbehandler,
    ) {
        oppgaveRepository.hentOppgave(oppgaveId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                oppgave.lagreBrevKvittering(
                    LagreBrevKvitteringHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        kontrollertBrev = kontrollertBrev,
                        utførtAv = saksbehandler,
                    ),
                )
                oppgaveRepository.lagre(oppgave)
            }
        }
    }

    fun endreMeldingOmVedtakKilde(
        oppgaveId: UUID,
        meldingOmVedtakKilde: Oppgave.MeldingOmVedtakKilde,
        saksbehandler: Saksbehandler,
    ) {
        oppgaveRepository.hentOppgave(oppgaveId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                oppgave.endreMeldingOmVedtakKilde(
                    EndreMeldingOmVedtakKildeHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        meldingOmVedtakKilde = meldingOmVedtakKilde,
                        utførtAv = saksbehandler,
                    ),
                )
                transaksjoner.transaksjon { ctx ->
                    oppgaveRepository.lagre(oppgave, ctx)
                    if (meldingOmVedtakKilde != DP_SAK) {
                        utsendingMediator.slettUtsendingForBehandling(oppgave.behandling.behandlingId, ctx)
                    }
                }
            }
        }
    }

    fun lagreNotat(notatHendelse: NotatHendelse): LocalDateTime =
        oppgaveRepository.hentOppgave(notatHendelse.oppgaveId).let { oppgave ->
            oppgave.lagreNotat(notatHendelse)
            oppgaveRepository.lagreNotatFor(oppgave)
        }

    internal fun hentOppgaveMedArbeidsnotat(
        oppgaveId: UUID,
        saksbehandler: Saksbehandler,
    ): OppgaveMedArbeidsnotat = hentOppgave(oppgaveId, saksbehandler).medArbeidsnotat(saksbehandler)

    internal fun hentOppgaveMedArbeidsnotatForBehandling(
        behandlingId: UUID,
        saksbehandler: Saksbehandler,
    ): OppgaveMedArbeidsnotat = hentOppgaveForBehandling(behandlingId, saksbehandler).medArbeidsnotat(saksbehandler)

    private fun Oppgave.medArbeidsnotat(saksbehandler: Saksbehandler): OppgaveMedArbeidsnotat {
        val arbeidsnotat =
            if (TilgangType.SAKSBEHANDLER in saksbehandler.tilganger) {
                Arbeidsnotat(
                    kanRedigeres = kanRedigereArbeidsnotat(),
                    gjeldendeVersjon = oppgaveRepository.hentGjeldendeArbeidsnotatversjon(oppgaveId),
                )
            } else {
                null
            }
        return OppgaveMedArbeidsnotat(this, arbeidsnotat)
    }

    internal fun lagreArbeidsnotat(
        oppgaveId: UUID,
        saksbehandler: Saksbehandler,
        forventetVersjon: Int,
        tekst: String,
    ): Arbeidsnotatversjon {
        require(forventetVersjon in 0 until Int.MAX_VALUE) { "Ugyldig versjon av arbeidsnotatet" }
        require(tekst.isNotBlank() && '\u0000' !in tekst) {
            "Arbeidsnotatet kan ikke være tomt eller inneholde nulltegn"
        }

        return transaksjoner.transaksjon { ctx ->
            val oppgave = oppgaveRepository.hentOppgaveForOppdatering(oppgaveId, ctx, lockTimeout = 5.seconds)
            oppgave.tilgangskontrollPerson(saksbehandler)
            if (oppgave.kanRedigereArbeidsnotat()) {
                oppgaveRepository.leggTilArbeidsnotatversjon(oppgaveId, forventetVersjon, tekst, saksbehandler.navIdent, ctx)
            } else {
                throw Arbeidsnotatkonflikt("Oppgaven er ikke aktiv")
            }
        } ?: throw Arbeidsnotatkonflikt("Arbeidsnotatet er endret siden du åpnet det")
    }

    private fun Oppgave.kanRedigereArbeidsnotat(): Boolean =
        when (tilstand().type) {
            Oppgave.Tilstand.Type.OPPRETTET,
            Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING,
            Oppgave.Tilstand.Type.UNDER_BEHANDLING,
            Oppgave.Tilstand.Type.PAA_VENT,
            Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL,
            Oppgave.Tilstand.Type.UNDER_KONTROLL,
            Oppgave.Tilstand.Type.AVVENTER_LÅS_AV_BEHANDLING,
            Oppgave.Tilstand.Type.AVVENTER_OPPLÅSING_AV_BEHANDLING,
            -> true

            Oppgave.Tilstand.Type.FERDIG_BEHANDLET,
            Oppgave.Tilstand.Type.AVBRUTT,
            Oppgave.Tilstand.Type.AVBRUTT_MASKINELT,
            -> false
        }

    fun slettNotat(slettNotatHendelse: SlettNotatHendelse): LocalDateTime {
        oppgaveRepository.hentOppgave(slettNotatHendelse.oppgaveId).let { oppgave ->
            oppgave.slettNotat(slettNotatHendelse)
            oppgaveRepository.slettNotatFor(oppgave)
        }
        return LocalDateTime.now()
    }

    fun avbryt(avbrytOppgaveHendelse: AvbrytOppgaveHendelse) {
        oppgaveRepository.hentOppgave(avbrytOppgaveHendelse.oppgaveId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                oppgave.avbryt(avbrytOppgaveHendelse = avbrytOppgaveHendelse)
                transaksjoner.transaksjon { ctx ->
                    oppgaveRepository.lagre(oppgave, ctx)
                    utsendingMediator.avbrytUtsendingForBehandling(oppgave.behandling.behandlingId, ctx)
                    if (oppgave.behandling.utløstAv is HendelseBehandler.DpBehandling) {
                        utboks.send(
                            key = oppgave.personIdent(),
                            message =
                                JsonMessage
                                    .newMessage(
                                        eventName = "avbryt_behandling",
                                        map =
                                            mapOf(
                                                "behandlingId" to oppgave.behandling.behandlingId,
                                                "ident" to oppgave.personIdent(),
                                                "årsak" to avbrytOppgaveHendelse.årsak.visningsnavn,
                                            ),
                                    ).toJson(),
                            ctx = ctx,
                        )
                    }
                }
            }
        }
    }

    fun avbryt(
        avbrytKlageHendelse: AvbrytKlageHendelse,
        ctx: Transaksjonskontekst.Aktiv,
    ) {
        oppgaveRepository.hentOppgave(avbrytKlageHendelse.oppgaveId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                oppgave.avbryt(avbrytKlageHendelse = avbrytKlageHendelse)
                oppgaveRepository.lagre(oppgave, ctx)
                utsendingMediator.avbrytUtsendingForBehandling(oppgave.behandling.behandlingId, ctx)
            }
        }
    }

    fun håndterUtfallFraKlageinstans(klageinstansVedtakHendelse: KlageinstansVedtakHendelse) {
        oppgaveRepository
            .hentOppgaveForBehandling(behandlingId = klageinstansVedtakHendelse.klageId)
            .let { oppgave ->
                withLoggingContext(
                    "oppgaveId" to oppgave.oppgaveId.toString(),
                    "behandlingId" to oppgave.behandling.behandlingId.toString(),
                ) {
                    logger.info {
                        "Mottatt KlageinstansVedtakHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                    }
                    oppgave.håndterUtfallFraKlageinstans(
                        klageinstansVedtakHendelse = klageinstansVedtakHendelse,
                    )
                    oppgaveRepository.lagre(oppgave)
                    logger.info {
                        "Behandlet KlageinstansVedtakHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                    }
                }
            }
    }

    fun ferdigstillOppgave(innsendingFerdigstiltHendelse: InnsendingFerdigstiltHendelse) {
        oppgaveRepository.hentOppgaveForBehandling(innsendingFerdigstiltHendelse.innsendingId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                logger.info {
                    "Mottatt InnsendingFerdigstiltHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                }
                oppgave.ferdigstill(innsendingFerdigstiltHendelse)
                oppgaveRepository.lagre(oppgave)
                logger.info {
                    "Behandlet InnsendingFerdigstiltHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                }
            }
        }
    }

    fun ferdigstillOppgave(
        oppfølgingFerdigstiltHendelse: OppfølgingFerdigstiltHendelse,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ) {
        oppgaveRepository.hentOppgaveForBehandling(oppfølgingFerdigstiltHendelse.oppfølgingId).let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                logger.info {
                    "Mottatt OppfølgingFerdigstiltHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                }
                oppgave.ferdigstill(oppfølgingFerdigstiltHendelse)
                oppgaveRepository.lagre(oppgave, ctx)
                logger.info {
                    "Behandlet OppfølgingFerdigstiltHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                }
            }
        }
    }

    fun ferdigstillKlageOppgave(
        klageBehandlingUtført: KlageBehandlingUtført,
        klageUtfall: UtfallType,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ): Result<UUID> =
        runCatching {
            oppgaveRepository
                .hentOppgaveForBehandling(behandlingId = klageBehandlingUtført.behandlingId)
                .let { oppgave ->
                    oppgave.ferdigstill(
                        klageBehandlingUtført = klageBehandlingUtført,
                        klageUtfall = klageUtfall,
                    )
                    oppgaveRepository.lagre(oppgave, ctx)
                    oppgave.oppgaveId
                }
        }

    suspend fun ferdigstillOppgave(
        oppgaveId: UUID,
        saksbehandler: Saksbehandler,
        saksbehandlerToken: String,
    ) {
        oppgaveRepository.hentOppgave(oppgaveId).let { oppgave ->
            withLoggingContextAsync(
                "oppgaveId" to oppgave.oppgaveId.toString(),
                "behandlingId" to oppgave.behandling.behandlingId.toString(),
            ) {
                oppgave.ferdigstill(
                    godkjentBehandlingHendelse =
                        GodkjentBehandlingHendelse(
                            oppgaveId = oppgaveId,
                            meldingOmVedtak = null,
                            utførtAv = saksbehandler,
                        ),
                )
                when (val meldingOmVedtakKilde = oppgave.meldingOmVedtakKilde()) {
                    DP_SAK -> {
                        logger.info { "Oppgave ferdigstilles med melding om vedtak i DP-Sak" }
                        ferdigstillOppgaveMedUtsending(
                            oppgave = oppgave,
                            saksbehandlerToken = saksbehandlerToken,
                        )
                    }

                    GOSYS, INGEN -> {
                        logger.info { "Oppgave ferdigstilles med melding om vedtak. Melding om vedtak kilde = $meldingOmVedtakKilde" }
                        ferdigstillOppgaveUtenUtsending(
                            oppgave = oppgave,
                            saksbehandlerToken = saksbehandlerToken,
                        )
                    }
                }
            }
        }
    }

    private suspend fun ferdigstillOppgaveMedUtsending(
        oppgave: Oppgave,
        saksbehandlerToken: String,
    ) {
        utsendingMediator
            .hentEllerOpprettUtsending(
                behandlingId = oppgave.behandling.behandlingId,
                brev = null,
                ident = oppgave.personIdent(),
            )

        godkjennEllerBeslutt(
            oppgave = oppgave,
            saksbehandlerToken = saksbehandlerToken,
        ).onSuccess {
            oppgaveRepository.lagre(oppgave)
        }.getOrThrow()
    }

    private suspend fun ferdigstillOppgaveUtenUtsending(
        oppgave: Oppgave,
        saksbehandlerToken: String,
    ) {
        godkjennEllerBeslutt(
            oppgave = oppgave,
            saksbehandlerToken = saksbehandlerToken,
        ).onSuccess {
            oppgaveRepository.lagre(oppgave)
        }.getOrThrow()
    }

    fun avbrytOppgave(
        hendelse: BehandlingAvbruttHendelse,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ) {
        oppgaveRepository.finnOppgaveForBehandling(behandlingId = hendelse.behandlingId)?.let { oppgave ->
            withLoggingContext(
                "oppgaveId" to oppgave.oppgaveId.toString(),
            ) {
                logger.info { "Mottatt BehandlingAvbruttHendelse for oppgave i tilstand ${oppgave.tilstand().type}" }
                oppgave.avbryt(hendelse)
                oppgaveRepository.lagre(oppgave, ctx)
                utsendingMediator.avbrytUtsendingForBehandling(oppgave.behandling.behandlingId, ctx)
                logger.info { "Tilstand etter BehandlingAvbruttHendelse: ${oppgave.tilstand().type}" }
            }
        }
    }

    fun utsettOppgave(utsettOppgaveHendelse: UtsettOppgaveHendelse) {
        oppgaveRepository.hentOppgave(utsettOppgaveHendelse.oppgaveId).let { oppgave ->
            oppgave.utsett(utsettOppgaveHendelse)
            oppgaveRepository.lagre(oppgave)
        }
    }

    fun finnOppgaverPåVentMedUtgåttFrist(frist: LocalDate): List<UUID> = oppgaveRepository.finnOppgaverPåVentMedUtgåttFrist(frist)

    fun håndterPåVentFristUtgått(påVentFristUtgåttHendelse: PåVentFristUtgåttHendelse) {
        oppgaveRepository.hentOppgave(påVentFristUtgåttHendelse.oppgaveId).let { oppgave ->
            oppgave.oppgaverPåVentMedUtgåttFrist(påVentFristUtgåttHendelse)
            oppgaveRepository.lagre(oppgave)
        }
    }

    fun hentOppgaveIdFor(behandlingId: UUID): UUID? = oppgaveRepository.hentOppgaveIdFor(behandlingId)

    fun finnOppgaverFor(
        ident: String,
        antall: Int? = 50,
    ): List<OppgaveOversikt> = oppgaveRepository.finnOppgaverFor(ident, antall)

    fun søk(søkefilter: Søkefilter): OppgaveOversiktResultat = oppgaveRepository.søk(søkefilter)

    fun hentDistinkteEmneknagger(): Set<String> = oppgaveRepository.hentDistinkteEmneknagger()

    fun tildelOgHentNesteOppgave(
        nesteOppgaveHendelse: NesteOppgaveHendelse,
        queryString: String,
    ): Oppgave? {
        val tildelNesteOppgaveFilter =
            TildelNesteOppgaveFilter.fra(
                queryString = queryString,
                saksbehandler = nesteOppgaveHendelse.utførtAv,
            )
        return oppgaveRepository.tildelOgHentNesteOppgave(nesteOppgaveHendelse, tildelNesteOppgaveFilter)
    }

    fun oppgaveTilstandForSøknad(
        søknadId: UUID,
        ident: String,
    ) = oppgaveRepository.oppgaveTilstandForSøknad(søknadId = søknadId, ident = ident)

    fun håndter(
        vedtakFattetHendelse: VedtakFattetHendelse,
        emneknagger: Set<String> = emptySet(),
    ) {
        withLoggingContext("behandlingId" to vedtakFattetHendelse.behandlingId.toString()) {
            logger.info { "Mottatt VedtakFattetHendelse for behandlingId ${vedtakFattetHendelse.behandlingId}" }
            val eksisterendeOppgave = oppgaveRepository.finnOppgaveForBehandling(vedtakFattetHendelse.behandlingId)
            val oppgave: Oppgave =
                eksisterendeOppgave ?: oppretteOppgaveForAutomatiskFattetVedtak(vedtakFattetHendelse, emneknagger)
            withLoggingContext("oppgaveId" to oppgave.oppgaveId.toString()) {
                logger.info {
                    "Mottatt VedtakFattetHendelse for oppgave i tilstand ${oppgave.tilstand().type}"
                }
                val handling = oppgave.ferdigstill(vedtakFattetHendelse)
                if (eksisterendeOppgave == null && vedtakFattetHendelse.behandletHendelseType == "Meldekort") {
                    transaksjoner.transaksjon { ctx ->
                        oppgaveRepository.lagre(oppgave, ctx)
                        sendMeldekortPeriodeBehov(
                            oppgave = oppgave,
                            ident = vedtakFattetHendelse.ident,
                            meldekortId = vedtakFattetHendelse.behandletHendelseId,
                            ctx = ctx,
                        )
                    }
                } else {
                    when (handling) {
                        Handling.LAGRE_OPPGAVE -> {
                            oppgaveRepository.lagre(oppgave)
                        }

                        Handling.INGEN -> {}
                    }
                }
                logger.info {
                    "Behandlet VedtakFattetHendelse. Tilstand etter behandling: ${oppgave.tilstand().type}"
                }
            }
        }
    }

    fun håndter(
        tilbakekrevingHendelse: TilbakekrevingHendelse,
        ctx: Transaksjonskontekst = Transaksjonskontekst.IkkeAktiv,
    ) {
        logger.info { "Mottatt TilbakekrevingHendelse med status ${tilbakekrevingHendelse.tilbakekreving.behandlingsstatus}" }
        val oppgaveId = oppgaveRepository.hentOppgaveIdFor(tilbakekrevingHendelse.tilbakekreving.behandlingId)
        if (oppgaveId == null) {
            val sakHistorikk = sakMediator.knyttTilSak(tilbakekrevingHendelse, ctx)
            val behandling =
                requireNotNull(sakHistorikk.finnBehandling(tilbakekrevingHendelse.tilbakekreving.behandlingId))
            val oppgave =
                Oppgave(
                    opprettet = behandling.opprettet,
                    person = sakHistorikk.person,
                    behandling = behandling,
                    meldingOmVedtak =
                        Oppgave.MeldingOmVedtak(
                            kilde = INGEN,
                            kontrollertGosysBrev = IKKE_RELEVANT,
                        ),
                ).also {
                    it.settKlarTilBehandling(tilbakekrevingHendelse)
                }
            oppgaveRepository.lagre(oppgave, ctx)
        } else {
            val oppgave = oppgaveRepository.hentOppgave(oppgaveId)
            oppgave.håndter(tilbakekrevingHendelse)
            oppgaveRepository.lagre(oppgave)
        }
    }

    private fun oppretteOppgaveForAutomatiskFattetVedtak(
        vedtakFattetHendelse: VedtakFattetHendelse,
        emneknagger: Set<String>,
    ): Oppgave {
        require(vedtakFattetHendelse.automatiskBehandlet == true) {
            "Mottatt manuell VedtakFattetHendelse uten tilhørende oppgave for " +
                "behandlingId ${vedtakFattetHendelse.behandlingId}. " +
                "Oppgave skal alltid eksistere for manuelle vedtak."
        }

        val sakHistorikk =
            requireNotNull(sakMediator.finnSakHistorikk(vedtakFattetHendelse.ident)) {
                sikkerlogger.error {
                    "Mottatt VedtakFattetHendelse for behandlingId ${vedtakFattetHendelse.behandlingId}, " +
                        "men fant ingen sakshistorikk for ident ${vedtakFattetHendelse.ident}"
                }
                logger.error {
                    "Mottatt VedtakFattetHendelse for behandlingId ${vedtakFattetHendelse.behandlingId}, " +
                        "men fant ingen sakshistorikk. Se sikkerlogg for ident "
                }
            }

        val behandling =
            requireNotNull(sakHistorikk.finnBehandling(vedtakFattetHendelse.behandlingId)) {
                logger.error {
                    "Mottatt VedtakFattetHendelse for behandlingId ${vedtakFattetHendelse.behandlingId}, " +
                        "men fant ingen behandling i sakshistorikken"
                }
            }

        return Oppgave(
            emneknagger = emneknagger,
            opprettet = behandling.opprettet,
            person = sakHistorikk.person,
            behandling = behandling,
            meldingOmVedtak =
                Oppgave.MeldingOmVedtak(
                    kilde = DP_SAK,
                    kontrollertGosysBrev = IKKE_RELEVANT,
                ),
        ).also {
            logger.info {
                "Opprettet oppgave(${it.oppgaveId}) for behandlingId " +
                    "${vedtakFattetHendelse.behandlingId} ved mottak av VedtakFattetHendelse"
            }
        }
    }

    fun leggTilEmneknagger(
        oppgaveId: UUID,
        emneknagger: Set<String>,
    ) {
        runCatching {
            oppgaveRepository.hentOppgave(oppgaveId).also { oppgave ->
                oppgave.leggTilEmneknagger(emneknagger)
                oppgaveRepository.lagre(oppgave)
            }
        }.onFailure {
            logger.error { "Feil ved legging av emneknagger $emneknagger til oppgave $oppgaveId: ${it.message}" }
        }
    }

    private fun sendMeldekortPeriodeBehov(
        oppgave: Oppgave,
        ident: String,
        meldekortId: String,
        ctx: Transaksjonskontekst.Aktiv,
    ) {
        logger.info {
            "Publiserer behov for meldekortperiode, behandling ${oppgave.behandling.behandlingId}, oppgave ${oppgave.oppgaveId}"
        }
        utboks.send(
            key = ident,
            message =
                meldekortPeriodeBehov(
                    ident = ident,
                    meldekortId = meldekortId,
                    behandlingId = oppgave.behandling.behandlingId,
                    oppgaveId = oppgave.oppgaveId,
                ),
            ctx = ctx,
        )
    }

    private fun sendSøknadsavklaringBehov(
        oppgave: Oppgave,
        forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ctx: Transaksjonskontekst.Aktiv,
    ) {
        logger.info {
            "Publiserer behov for søknadsinformasjon, behandling ${oppgave.behandling.behandlingId}, oppgave ${oppgave.oppgaveId}"
        }
        utboks.send(
            key = forslagTilVedtakHendelse.ident,
            message =
                JsonMessage
                    .newNeed(
                        setOf(
                            "EØSArbeid",
                            "BostedslandErNorge",
                            "PermittertGrensearbeider",
                            "Sanksjon",
                            "BarnOver16",
                            "PlanleggerUtdanning",
                            "EØSPengestøtte",
                        ),
                        mapOf(
                            "ident" to forslagTilVedtakHendelse.ident,
                            "søknadId" to forslagTilVedtakHendelse.behandletHendelseId,
                            "behandlingId" to oppgave.behandling.behandlingId,
                            "oppgaveId" to oppgave.oppgaveId,
                        ),
                    ).toJson(),
            ctx = ctx,
        )
    }

    private fun loggOgAlertBehandlingIkkeFunnet(forslagTilVedtakHendelse: ForslagTilVedtakHendelse) {
        val feilmelding =
            "Mottatt forslag til vedtak for behandling med id ${forslagTilVedtakHendelse.behandlingId}. " +
                "Fant ikke behandlingen. Gjør derfor ingenting med hendelsen."
        logger.error { feilmelding }
        transaksjoner.transaksjon {
            utboks.send(
                key = forslagTilVedtakHendelse.ident,
                message =
                    AlertManager.alertMessage(
                        feilType = BEHANDLING_IKKE_FUNNET,
                        utvidetFeilMelding = feilmelding,
                    ),
                it,
            )
        }
    }

    private suspend fun feilVedAvvikendeMeldesyklus(oppgave: Oppgave) {
        oppgave.søknadId()?.let { søknadId ->
            if (dpMeldekortKlient
                    .harMeldekortMedEndretMeldesyklus(
                        ident = oppgave.personIdent(),
                        søknadId = søknadId,
                    ).getOrThrow()
            ) {
                throw BrukerHarEndretMeldesyklusException(oppgave.behandling.behandlingId)
            }
        }
    }

    private suspend fun godkjennEllerBeslutt(
        oppgave: Oppgave,
        saksbehandlerToken: String,
    ): Result<Unit> {
        val behandlingId = oppgave.behandling.behandlingId
        val ident = oppgave.personIdent()
        return behandlingKlient
            .kreverTotrinnskontroll(
                behandlingId = behandlingId,
                saksbehandlerToken = saksbehandlerToken,
            ).mapCatching {
                when (it) {
                    true -> {
                        feilVedAvvikendeMeldesyklus(oppgave)
                        behandlingKlient
                            .beslutt(
                                behandlingId = behandlingId,
                                ident = ident,
                                saksbehandlerToken = saksbehandlerToken,
                            ).getOrThrow()
                    }

                    false -> {
                        behandlingKlient
                            .godkjenn(
                                behandlingId = behandlingId,
                                ident = ident,
                                saksbehandlerToken = saksbehandlerToken,
                            ).getOrThrow()
                    }
                }
            }
    }
}
