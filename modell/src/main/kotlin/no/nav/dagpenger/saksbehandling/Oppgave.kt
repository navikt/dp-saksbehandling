package no.nav.dagpenger.saksbehandling

import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import no.nav.dagpenger.saksbehandling.Emneknagg.Kontroll.RETUR_FRA_KONTROLL
import no.nav.dagpenger.saksbehandling.Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT
import no.nav.dagpenger.saksbehandling.Emneknagg.PåVent.FORHÅNDSVARSEL_FRIST_UTGÅTT
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.IKKE_RELEVANT
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.JA
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.NEI
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.GOSYS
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
import no.nav.dagpenger.saksbehandling.TilgangType.BESLUTTER
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingAvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingTilGodkjenningHendelse
import no.nav.dagpenger.saksbehandling.hendelser.EndreMeldingOmVedtakKildeHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.GodkjentBehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Hendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.LagreBrevKvitteringHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OppfølgingFerdigstiltHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OpprettOppfølgingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.PåVentFristUtgåttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TilbakekrevingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TomHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.klage.UtfallType
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus.AVSLUTTET
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus.TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus.TIL_FORHÅNDSVARSEL
import no.nav.dagpenger.saksbehandling.tilbakekreving.Tilbakekreving.BehandlingStatus.TIL_GODKJENNING
import no.nav.dagpenger.saksbehandling.tilgangsstyring.ManglendeTilgang
import no.nav.dagpenger.saksbehandling.tilgangsstyring.SaksbehandlerErIkkeEier
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}
private val sikkerlogg = KotlinLogging.logger("tjenestekall")

data class Oppgave private constructor(
    val oppgaveId: UUID,
    val opprettet: LocalDateTime,
    var behandlerIdent: String? = null,
    var sisteSaksbehandlerIdent: String? = null,
    var sisteBeslutterIdent: String? = null,
    private val _emneknagger: MutableSet<String>,
    private var tilstand: Tilstand = KlarTilBehandling,
    private var utsattTil: LocalDate? = null,
    private val _tilstandslogg: OppgaveTilstandslogg = OppgaveTilstandslogg(),
    val person: Person,
    val behandling: Behandling,
    private var meldingOmVedtak: MeldingOmVedtak,
) {
    constructor(
        emneknagger: Set<String> = emptySet(),
        opprettet: LocalDateTime,
        behandlerIdent: String? = null,
        sisteSaksbehandlerIdent: String? = null,
        sisteBeslutterIdent: String? = null,
        person: Person,
        behandling: Behandling,
        hendelse: Hendelse = TomHendelse,
        meldingOmVedtak: MeldingOmVedtak,
    ) : this(
        oppgaveId = UUIDv7.ny(),
        behandlerIdent = behandlerIdent,
        sisteSaksbehandlerIdent = sisteSaksbehandlerIdent,
        sisteBeslutterIdent = sisteBeslutterIdent,
        opprettet = opprettet,
        _emneknagger = emneknagger.toMutableSet(),
        tilstand = Opprettet,
        _tilstandslogg =
            OppgaveTilstandslogg(
                Tilstandsendring(
                    tilstand = OPPRETTET,
                    tidspunkt = behandling.opprettet,
                    hendelse = hendelse,
                ),
            ),
        person = person,
        behandling = behandling,
        meldingOmVedtak = meldingOmVedtak,
    )

    companion object {
        private val regelEmneknagger: Set<String> =
            Emneknagg.Regelknagg.entries
                .map { it.visningsnavn }
                .toSet()

        fun rehydrer(
            oppgaveId: UUID,
            behandlerIdent: String?,
            sisteSaksbehandlerIdent: String?,
            sisteBeslutterIdent: String?,
            opprettet: LocalDateTime,
            emneknagger: Set<String>,
            tilstand: Tilstand,
            utsattTil: LocalDate?,
            tilstandslogg: OppgaveTilstandslogg = OppgaveTilstandslogg(),
            person: Person,
            behandling: Behandling,
            meldingOmVedtak: MeldingOmVedtak,
        ): Oppgave =
            Oppgave(
                oppgaveId = oppgaveId,
                opprettet = opprettet,
                behandlerIdent = behandlerIdent,
                sisteSaksbehandlerIdent = sisteSaksbehandlerIdent,
                sisteBeslutterIdent = sisteBeslutterIdent,
                _emneknagger = emneknagger.toMutableSet(),
                tilstand = tilstand,
                utsattTil = utsattTil,
                _tilstandslogg = tilstandslogg,
                person = person,
                behandling = behandling,
                meldingOmVedtak = meldingOmVedtak,
            )

        private fun requireEierskapTilOppgave(
            oppgave: Oppgave,
            saksbehandler: Saksbehandler,
            hendelseNavn: String,
        ) {
            require(oppgave.erEierAvOppgave(saksbehandler)) {
                throw SaksbehandlerErIkkeEier(
                    "Ulovlig hendelse $hendelseNavn på oppgave i tilstand ${oppgave.tilstand.type} uten å eie oppgaven. " +
                        "Oppgave eies av ${oppgave.behandlerIdent} og ikke ${saksbehandler.navIdent}",
                )
            }
        }

        private fun requireBeslutterTilgang(
            saksbehandler: Saksbehandler,
            tilstandType: Type,
            hendelseNavn: String,
        ) {
            require(saksbehandler.tilganger.contains(BESLUTTER)) {
                throw Tilstand.ManglendeBeslutterTilgang("Kan ikke behandle $hendelseNavn i tilstand $tilstandType uten beslutter-tilgang")
            }
        }

        private fun requireBeslutterUlikSaksbehandler(
            oppgave: Oppgave,
            beslutter: Saksbehandler,
            hendelseNavn: String,
        ) {
            require(oppgave.sisteSaksbehandlerIdent != beslutter.navIdent) {
                throw Tilstand.KanIkkeBeslutteEgenSaksbehandling(
                    "Ulovlig hendelse $hendelseNavn på oppgave i tilstand ${oppgave.tilstand.type}. " +
                        "Oppgave kan ikke behandles og kontrolleres av samme person. Saksbehandler på oppgaven er " +
                        "${oppgave.sisteSaksbehandlerIdent} og kan derfor ikke kontrolleres av ${beslutter.navIdent}",
                )
            }
        }

        private fun requireSammeSaksbehandler(
            oppgave: Oppgave,
            saksbehandler: Saksbehandler,
            hendelseNavn: String,
        ) {
            require(oppgave.sisteSaksbehandlerIdent == saksbehandler.navIdent) {
                throw Tilstand.MåVæreSisteSaksbehandler(
                    "Ulovlig hendelse $hendelseNavn på oppgave i tilstand ${oppgave.tilstand.type}. " +
                        "Må være siste saksbehandler for å utføre hendelsen. Siste saksbehandler på oppgaven er " +
                        "${oppgave.sisteSaksbehandlerIdent} og kan derfor ikke utføres av ${saksbehandler.navIdent}",
                )
            }
        }

        private fun requireKvittertGosysBrev(
            oppgave: Oppgave,
            hendelseNavn: String,
        ) {
            if (oppgave.meldingOmVedtak.kilde == GOSYS) {
                require(oppgave.meldingOmVedtak.kontrollertGosysBrev == JA) {
                    throw Tilstand.KreverKontrollAvGosysBrev(
                        "Brev i Gosys må være kontrollert av beslutter for å kunne behandle $hendelseNavn i " +
                            "tilstand ${oppgave.tilstand.type}. Brevkilde: ${oppgave.meldingOmVedtak.kilde}, " +
                            "KontrollertGosysBrev: ${oppgave.meldingOmVedtak.kontrollertGosysBrev}",
                    )
                }
            }
        }
    }

    val emneknagger: Set<String>
        get() = _emneknagger.toSet()
    val tilstandslogg: OppgaveTilstandslogg
        get() = _tilstandslogg

    fun leggTilEmneknagger(emneknagger: Set<String>) {
        _emneknagger.addAll(emneknagger)
    }

    fun personIdent() = person.ident

    fun tilstand() = this.tilstand

    fun meldingOmVedtakKilde() = this.meldingOmVedtak.kilde

    fun kontrollertBrev() = this.meldingOmVedtak.kontrollertGosysBrev

    fun tilgangskontrollPerson(saksbehandler: Saksbehandler) = this.person.harTilgang(saksbehandler)

    fun utsattTil() = this.utsattTil

    fun oppgaveKlarTilBehandling(forslagTilVedtakHendelse: ForslagTilVedtakHendelse): Handling {
        this._emneknagger.removeAll(regelEmneknagger)
        this._emneknagger.addAll(forslagTilVedtakHendelse.emneknagger)
        return tilstand.håndterForslagTilVedtak(this, forslagTilVedtakHendelse)
    }

    fun håndterUtfallFraKlageinstans(klageinstansVedtakHendelse: KlageinstansVedtakHendelse) {
        tilstand.håndterUtfallFraKlageinstans(
            oppgave = this,
            klageinstansVedtakHendelse = klageinstansVedtakHendelse,
        )
    }

    fun avbryt(avbrytOppgaveHendelse: AvbrytOppgaveHendelse) {
        tilgangskontrollPerson(avbrytOppgaveHendelse.utførtAv)
        this._emneknagger.add(avbrytOppgaveHendelse.årsak.visningsnavn)
        tilstand.avbryt(this, avbrytOppgaveHendelse)
    }

    fun avbryt(avbrytKlageHendelse: AvbrytKlageHendelse) {
        tilgangskontrollPerson(avbrytKlageHendelse.utførtAv)
        this._emneknagger.add(avbrytKlageHendelse.årsak.visningsnavn)
        tilstand.avbryt(this, avbrytKlageHendelse)
    }

    fun ferdigstill(vedtakFattetHendelse: VedtakFattetHendelse): Handling = tilstand.ferdigstill(this, vedtakFattetHendelse)

    fun ferdigstill(godkjentBehandlingHendelse: GodkjentBehandlingHendelse) {
        tilgangskontrollPerson(godkjentBehandlingHendelse.utførtAv)
        return tilstand.ferdigstill(this, godkjentBehandlingHendelse)
    }

    fun ferdigstill(
        klageBehandlingUtført: KlageBehandlingUtført,
        klageUtfall: UtfallType,
    ) {
        tilgangskontrollPerson(klageBehandlingUtført.utførtAv)
        val emneknagg = Emneknagg.Klage.fromUtfallType(klageUtfall)
        this._emneknagger.add(emneknagg.visningsnavn)
        return tilstand.ferdigstill(this, klageBehandlingUtført)
    }

    fun ferdigstill(innsendingFerdigstiltHendelse: InnsendingFerdigstiltHendelse) {
        tilgangskontrollPerson(innsendingFerdigstiltHendelse.utførtAv)
        tilstand.ferdigstill(this, innsendingFerdigstiltHendelse)
    }

    fun ferdigstill(oppfølgingFerdigstiltHendelse: OppfølgingFerdigstiltHendelse) {
        tilgangskontrollPerson(oppfølgingFerdigstiltHendelse.utførtAv)
        tilstand.ferdigstill(this, oppfølgingFerdigstiltHendelse)
    }

    fun fjernAnsvar(fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse) {
        tilstand.fjernAnsvar(this, fjernOppgaveAnsvarHendelse)
    }

    fun tildel(settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse) {
        tilgangskontrollPerson(settOppgaveAnsvarHendelse.utførtAv)
        tilstand.tildel(this, settOppgaveAnsvarHendelse)
    }

    fun utsett(utsettOppgaveHendelse: UtsettOppgaveHendelse) {
        tilgangskontrollPerson(utsettOppgaveHendelse.utførtAv)
        tilstand.utsett(this, utsettOppgaveHendelse)
    }

    fun sjekkAvsenderKanOverføre(avsender: Saksbehandler) {
        try {
            tilgangskontrollPerson(avsender)
        } catch (_: ManglendeTilgang) {
            throw ManglendeTilgang("Du har ikke tilgang til å overføre oppgaven")
        }
        if (!erEierAvOppgave(avsender)) {
            throw SaksbehandlerErIkkeEier("Du må ha ansvar for oppgaven for å overføre den")
        }
    }

    fun overfør(
        hendelse: SettOppgaveAnsvarHendelse,
        mottaker: Saksbehandler,
    ) {
        require(hendelse.oppgaveId == oppgaveId && hendelse.ansvarligIdent == mottaker.navIdent) { "Ugyldig oppgaveoverføring" }
        require(hendelse.erOverføring()) { "Oppgi en annen mottaker og en årsak" }
        require(hendelse.årsak != FjernOppgaveAnsvarÅrsak.INHABILITET) { "Oppgaven kan ikke overføres ved inhabilitet" }
        sjekkAvsenderKanOverføre(hendelse.utførtAv)
        if (TilgangType.SAKSBEHANDLER !in mottaker.tilganger) {
            throw ManglendeTilgang("Mottakeren kan ikke overta oppgaven")
        }
        try {
            tilgangskontrollPerson(mottaker)
        } catch (_: ManglendeTilgang) {
            throw ManglendeTilgang("Mottakeren kan ikke overta oppgaven")
        }
        tilstand.overfør(this, hendelse, mottaker)
    }

    private fun overførTil(
        mottaker: Saksbehandler,
        hendelse: SettOppgaveAnsvarHendelse,
    ) {
        behandlerIdent = mottaker.navIdent
        sisteSaksbehandlerIdent = mottaker.navIdent
        if (sisteBeslutterIdent == mottaker.navIdent) sisteBeslutterIdent = null
        endreTilstand(tilstand, hendelse)
    }

    fun sendTilKontroll(sendTilKontrollHendelse: SendTilKontrollHendelse) {
        tilgangskontrollPerson(sendTilKontrollHendelse.utførtAv)
        tilstand.sendTilKontroll(this, sendTilKontrollHendelse)
    }

    fun klargjørForBehandling(hendelse: OpprettOppfølgingHendelse) {
        val saksbehandler = hendelse.utførtAv as? Saksbehandler
        saksbehandler?.let {
            tilgangskontrollPerson(it)
        }

        tilstand.klargjørForBehandling(this, hendelse)
    }

    fun avbryt(behandlingAvbruttHendelse: BehandlingAvbruttHendelse) {
        behandlingAvbruttHendelse.årsak?.let { this._emneknagger.add(it) }
        tilstand.avbryt(this, behandlingAvbruttHendelse)
    }

    fun endreMeldingOmVedtakKilde(endreMeldingOmVedtakKildeHendelse: EndreMeldingOmVedtakKildeHendelse) {
        tilgangskontrollPerson(endreMeldingOmVedtakKildeHendelse.utførtAv)
        tilstand.endreMeldingOmVedtakKilde(this, endreMeldingOmVedtakKildeHendelse)
    }

    fun lagreBrevKvittering(lagreBrevKvitteringHendelse: LagreBrevKvitteringHendelse) {
        tilgangskontrollPerson(lagreBrevKvitteringHendelse.utførtAv)
        tilstand.lagreBrevKvittering(this, lagreBrevKvitteringHendelse)
    }

    fun lagreNotat(notatHendelse: NotatHendelse) {
        tilgangskontrollPerson(notatHendelse.utførtAv)
        tilstand.lagreNotat(this, notatHendelse)
    }

    fun slettNotat(slettNotatHendelse: SlettNotatHendelse) {
        tilgangskontrollPerson(slettNotatHendelse.utførtAv)
        tilstand.slettNotat(this, slettNotatHendelse)
    }

    fun returnerTilSaksbehandling(returnerTilSaksbehandlingHendelse: ReturnerTilSaksbehandlingHendelse) {
        tilstand.returnerTilSaksbehandling(this, returnerTilSaksbehandlingHendelse)
    }

    fun behandlingTilGodkjenning(hendelse: BehandlingTilGodkjenningHendelse): Handling = tilstand.behandlingTilGodkjenning(this, hendelse)

    private fun returnerTilSaksbehandling(hendelse: BehandlingTilGodkjenningHendelse): Handling {
        when (sisteSaksbehandlerIdent) {
            null -> {
                logger.error {
                    "Oppgave $oppgaveId i tilstand ${tilstand.type} for behandling ${hendelse.behandlingId} " +
                        "mangler saksbehandler. En oppgave til kontroll skal " +
                        "alltid ha en registrert saksbehandler. Ruter til KlarTilBehandling."
                }
                endreTilstand(KlarTilBehandling, hendelse)
                behandlerIdent = null
            }

            else -> {
                endreTilstand(UnderBehandling, hendelse)
                behandlerIdent = sisteSaksbehandlerIdent
            }
        }
        _emneknagger.add(Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn)
        return Handling.LAGRE_OPPGAVE
    }

    fun oppgaverPåVentMedUtgåttFrist(hendelse: PåVentFristUtgåttHendelse) {
        tilstand.oppgavePåVentMedUtgåttFrist(this, hendelse)
    }

    fun erEierAvOppgave(saksbehandler: Saksbehandler): Boolean = this.behandlerIdent == saksbehandler.navIdent

    private fun endreTilstand(
        nyTilstand: Tilstand,
        hendelse: Hendelse,
    ) {
        logger.info {
            "Endrer tilstand fra ${this.tilstand.type} til ${nyTilstand.type} for oppgaveId: ${this.oppgaveId} " +
                "basert på hendelse: ${hendelse.javaClass.simpleName} "
        }
        this.tilstand = nyTilstand
        this._tilstandslogg.leggTil(nyTilstand.type, hendelse)
    }

    fun søknadId(): UUID? =
        runCatching {
            _tilstandslogg.firstOrNull { it.hendelse is ForslagTilVedtakHendelse }?.let {
                val hendelse = it.hendelse as ForslagTilVedtakHendelse
                when (hendelse.behandletHendelseType) {
                    "Søknad" -> {
                        UUID.fromString(hendelse.behandletHendelseId)
                    }

                    else -> {
                        logger.info {
                            "behandletHendelseType er ${hendelse.behandletHendelseType} " +
                                "for oppgave: ${this.oppgaveId}, søknadId eksisterer derfor ikke."
                        }
                        null
                    }
                }
            }
        }.onFailure { e ->
            logger.error(e) { "Feil ved henting av ForslagTilVedtakHendelse og dermed søknadId for oppgave:  ${this.oppgaveId}" }
        }.getOrThrow()

    fun settEmneknagg(hendelse: InnsendingMottattHendelse) {
        tilstand.settEmneknagg(this, hendelse)
    }

    fun settKlarTilBehandling(hendelse: Hendelse) {
        tilstand.settKlarTilBehandling(
            oppgave = this,
            hendelse = hendelse,
        )
    }

    fun håndter(hendelse: TilbakekrevingHendelse) {
        require(this.behandling.utløstAv == HendelseBehandler.Intern.Tilbakekreving) {
            "Kan bare behandle tilbakekrevinghendelser for oppgaver som er utløst av tilbakekreving. " +
                "OppgaveId: ${this.oppgaveId}, " +
                "BehandlingId: ${this.behandling.behandlingId}, " +
                "UtløstAv: ${this.behandling.utløstAv}"
        }
        tilstand.håndter(this, hendelse)
    }

    object Opprettet : Tilstand {
        override val type: Type = OPPRETTET

        override fun settKlarTilBehandling(
            oppgave: Oppgave,
            hendelse: Hendelse,
        ) {
            oppgave.endreTilstand(KlarTilBehandling, hendelse)
        }

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(AvbruttMaskinelt, behandlingAvbruttHendelse)
        }

        // TODO: Bør kunne slettes. Bare innsendingsoppgaver skal være i tilstand OPPRETTET.
        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            oppgave.endreTilstand(KlarTilBehandling, forslagTilVedtakHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            oppgave.endreTilstand(FerdigBehandlet, vedtakFattetHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun klargjørForBehandling(
            oppgave: Oppgave,
            hendelse: OpprettOppfølgingHendelse,
        ) {
            if (hendelse.beholdOppgaven) {
                requireNotNull(hendelse.ansvarligIdent) {
                    "ansvarligIdent må være satt for å kunne beholde oppgaven ved opprettelse av oppfølging"
                }
                require(hendelse.utførtAv is Saksbehandler) {
                    "Oppgave kan kun beholdes av utførende saksbehandler"
                }
                oppgave.behandlerIdent = hendelse.ansvarligIdent
                oppgave.sisteSaksbehandlerIdent = hendelse.ansvarligIdent
                if (hendelse.frist != null) {
                    oppgave.utsattTil = hendelse.frist
                    oppgave.endreTilstand(nyTilstand = PåVent, hendelse = hendelse)
                } else {
                    oppgave.endreTilstand(nyTilstand = UnderBehandling, hendelse = hendelse)
                }
            } else {
                if (hendelse.frist != null) {
                    oppgave.utsattTil = hendelse.frist
                    oppgave.endreTilstand(nyTilstand = PåVent, hendelse = hendelse)
                } else {
                    oppgave.endreTilstand(nyTilstand = KlarTilBehandling, hendelse = hendelse)
                }
            }
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            require(hendelse.tilbakekreving.behandlingsstatus == TIL_FORHÅNDSVARSEL) {
                "Oppgave i tilstand OPPRETTET kan kun håndtere tilbakekrevinghendelser med status TIL_FORHÅNDSVARSEL"
            }
            oppgave.endreTilstand(KlarTilBehandling, hendelse)
        }
    }

    object KlarTilBehandling : Tilstand {
        override val type: Type = KLAR_TIL_BEHANDLING

        override fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
            oppgave._emneknagger.add(Emneknagg.Ettersending().visningsnavn)
            oppgave.endreTilstand(oppgave.tilstand, hendelse)
        }

        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            logger.info { "Nytt forslag til vedtak mottatt for oppgaveId: ${oppgave.oppgaveId} i tilstand $type" }
            return Handling.LAGRE_OPPGAVE
        }

        override fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            oppgave.endreTilstand(UnderBehandling, settOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = settOppgaveAnsvarHendelse.ansvarligIdent
            oppgave.sisteSaksbehandlerIdent = settOppgaveAnsvarHendelse.ansvarligIdent
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            oppgave.endreTilstand(FerdigBehandlet, vedtakFattetHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(Avbrutt, behandlingAvbruttHendelse)
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            when (hendelse.tilbakekreving.behandlingsstatus) {
                // Vi må ta høyde for at saksbehandler kan ha lagt oppgaven tilbake i lista, men likevel utfører
                // behandling i Tilbake-løsningen
                TIL_BEHANDLING -> {
                    val avventBehandlingTilDato = hendelse.tilbakekreving.avventBehandlingTilDato
                    if (avventBehandlingTilDato != null && avventBehandlingTilDato > LocalDate.now()) {
                        oppgave.utsattTil = avventBehandlingTilDato
                        oppgave.endreTilstand(PåVent, hendelse)
                    } else {
                        logger.info {
                            "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                                "i tilstand $type. Venter.gjenopptas = " +
                                "$avventBehandlingTilDato. Ignorerer meldingen."
                        }
                    }
                }

                TIL_FORHÅNDSVARSEL -> {
                    // Forventer hendelse med oppdatert URL.
                    logger.info {
                        "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus}. " +
                            "i tilstand $type. Ignorerer meldingen."
                    }
                }

                AVSLUTTET -> {
                    avbrytTilbakekrevingOppgave(oppgave, hendelse)
                }

                else -> {
                    logger.warn {
                        "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus}. " +
                            "i tilstand $type. Ignorerer meldingen."
                    }
                }
            }
        }
    }

    object UnderBehandling : Tilstand {
        override val type: Type = UNDER_BEHANDLING

        override fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
            oppgave._emneknagger.add(Emneknagg.Ettersending().visningsnavn)
            oppgave.endreTilstand(oppgave.tilstand, hendelse)
        }

        override fun sendTilKontroll(
            oppgave: Oppgave,
            sendTilKontrollHendelse: SendTilKontrollHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave,
                sendTilKontrollHendelse.utførtAv,
                sendTilKontrollHendelse.javaClass.simpleName,
            )

            if (oppgave.meldingOmVedtak.kilde == GOSYS) {
                oppgave.meldingOmVedtak.kontrollertGosysBrev = NEI
            }
            if (oppgave.sisteBeslutterIdent == null ||
                oppgave.sisteBeslutterIdent == sendTilKontrollHendelse.utførtAv.navIdent
            ) {
                oppgave.behandlerIdent = null
                oppgave.sisteBeslutterIdent = null
                oppgave.endreTilstand(KlarTilKontroll, sendTilKontrollHendelse)
            } else {
                oppgave.behandlerIdent = oppgave.sisteBeslutterIdent
                oppgave.endreTilstand(UnderKontroll(), sendTilKontrollHendelse)
                oppgave._emneknagger.add(TIDLIGERE_KONTROLLERT.visningsnavn)
                oppgave._emneknagger.remove(RETUR_FRA_KONTROLL.visningsnavn)
            }
        }

        override fun fjernAnsvar(
            oppgave: Oppgave,
            fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse,
        ) {
            oppgave.endreTilstand(KlarTilBehandling, fjernOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = null
            oppgave.sisteSaksbehandlerIdent = null
        }

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(Avbrutt, behandlingAvbruttHendelse)
        }

        override fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling {
            logger.info {
                "Oppgave ${oppgave.oppgaveId} er allerede UnderBehandling ved behandling til godkjenning " +
                    "for behandling ${hendelse.behandlingId}. Ingen tilstandsendring."
            }
            return Handling.INGEN
        }

        override fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            if (oppgave.behandlerIdent != settOppgaveAnsvarHendelse.ansvarligIdent) {
                sikkerlogg.warn {
                    "Kan ikke tildele oppgave med id ${oppgave.oppgaveId} til ${settOppgaveAnsvarHendelse.ansvarligIdent}. " +
                        "Oppgave er allerede tildelt ${oppgave.behandlerIdent}."
                }
                throw AlleredeTildeltException(
                    "Kan ikke tildele oppgave til annen saksbehandler. Oppgaven er allerede tildelt.",
                )
            }
        }

        override fun overfør(
            oppgave: Oppgave,
            hendelse: SettOppgaveAnsvarHendelse,
            mottaker: Saksbehandler,
        ) {
            oppgave.overførTil(mottaker, hendelse)
        }

        override fun utsett(
            oppgave: Oppgave,
            utsettOppgaveHendelse: UtsettOppgaveHendelse,
        ) {
            oppgave._emneknagger.add(utsettOppgaveHendelse.årsak.visningsnavn)
            oppgave.endreTilstand(PåVent, utsettOppgaveHendelse)
            oppgave.behandlerIdent =
                when (utsettOppgaveHendelse.beholdOppgave) {
                    true -> utsettOppgaveHendelse.navIdent
                    false -> null
                }
            oppgave.sisteSaksbehandlerIdent = oppgave.behandlerIdent
            oppgave.utsattTil = utsettOppgaveHendelse.utsattTil
        }

        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            logger.info { "Nytt forslag til vedtak mottatt for oppgaveId: ${oppgave.oppgaveId} i tilstand ${type.name}" }
            return Handling.LAGRE_OPPGAVE
        }

        override fun endreMeldingOmVedtakKilde(
            oppgave: Oppgave,
            endreMeldingOmVedtakKildeHendelse: EndreMeldingOmVedtakKildeHendelse,
        ) {
            logger.info {
                "Endrer kilde for melding om vedtak fra ${oppgave.meldingOmVedtak.kilde.name} til " +
                    endreMeldingOmVedtakKildeHendelse.meldingOmVedtakKilde.name
            }
            oppgave.meldingOmVedtak.kilde = endreMeldingOmVedtakKildeHendelse.meldingOmVedtakKilde
            oppgave.meldingOmVedtak.kontrollertGosysBrev = IKKE_RELEVANT
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            logger.info {
                "Mottok vedtak fattet hendelse i tilstand $type. Automatisk = ${vedtakFattetHendelse.automatiskBehandlet}. Ferdigstiller oppgave."
            }
            oppgave.behandlerIdent = vedtakFattetHendelse.saksbehandlerIdent
            oppgave.sisteSaksbehandlerIdent = vedtakFattetHendelse.saksbehandlerIdent
            oppgave.endreTilstand(FerdigBehandlet, vedtakFattetHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            godkjentBehandlingHendelse: GodkjentBehandlingHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = godkjentBehandlingHendelse.utførtAv,
                hendelseNavn = godkjentBehandlingHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(FerdigBehandlet, godkjentBehandlingHendelse)
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            klageBehandlingUtført: KlageBehandlingUtført,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = klageBehandlingUtført.utførtAv,
                hendelseNavn = klageBehandlingUtført.javaClass.simpleName,
            )
            oppgave.endreTilstand(FerdigBehandlet, klageBehandlingUtført)
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            innsendingFerdigstiltHendelse: InnsendingFerdigstiltHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = innsendingFerdigstiltHendelse.utførtAv,
                hendelseNavn = innsendingFerdigstiltHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(FerdigBehandlet, innsendingFerdigstiltHendelse)
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            oppfølgingFerdigstiltHendelse: OppfølgingFerdigstiltHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = oppfølgingFerdigstiltHendelse.utførtAv,
                hendelseNavn = oppfølgingFerdigstiltHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(FerdigBehandlet, oppfølgingFerdigstiltHendelse)
        }

        override fun avbryt(
            oppgave: Oppgave,
            avbrytOppgaveHendelse: AvbrytOppgaveHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = avbrytOppgaveHendelse.utførtAv,
                hendelseNavn = avbrytOppgaveHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(Avbrutt, avbrytOppgaveHendelse)
        }

        override fun avbryt(
            oppgave: Oppgave,
            avbrytKlageHendelse: AvbrytKlageHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = avbrytKlageHendelse.utførtAv,
                hendelseNavn = avbrytKlageHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(Avbrutt, avbrytKlageHendelse)
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            when (hendelse.tilbakekreving.behandlingsstatus) {
                TIL_BEHANDLING -> {
                    val avventBehandlingTilDato = hendelse.tilbakekreving.avventBehandlingTilDato
                    if (avventBehandlingTilDato != null && avventBehandlingTilDato > LocalDate.now()) {
                        oppgave.utsattTil = avventBehandlingTilDato
                        oppgave.endreTilstand(PåVent, hendelse)
                    } else {
                        logger.info {
                            "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                                "i tilstand $type. Venter.gjenopptas = " +
                                "$avventBehandlingTilDato. Ignorerer meldingen."
                        }
                    }
                }

                TIL_GODKJENNING -> {
                    if (oppgave.sisteBeslutterIdent == null || oppgave.sisteBeslutterIdent == oppgave.sisteSaksbehandlerIdent) {
                        oppgave.behandlerIdent = null
                        oppgave.sisteBeslutterIdent = null
                        oppgave.endreTilstand(KlarTilKontroll, hendelse)
                    } else {
                        oppgave.behandlerIdent = oppgave.sisteBeslutterIdent
                        oppgave.endreTilstand(UnderKontroll(), hendelse)
                        oppgave._emneknagger.add(TIDLIGERE_KONTROLLERT.visningsnavn)
                        oppgave._emneknagger.remove(RETUR_FRA_KONTROLL.visningsnavn)
                    }
                }

                AVSLUTTET -> {
                    avbrytTilbakekrevingOppgave(oppgave, hendelse)
                }

                else -> {
                    logger.warn {
                        logger.info {
                            "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                                "i tilstand $type. Ignorerer meldingen."
                        }
                    }
                }
            }
        }
    }

    object FerdigBehandlet : Tilstand {
        override val type: Type = FERDIG_BEHANDLET

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            logger.warn { "Mottok vedtak fattet i tilstand $type. Ignorerer meldingen." }
            return Handling.INGEN
        }

        override fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling {
            logger.warn { "Mottok BehandlingTilGodkjenningHendelse i tilstand $type. Ignorerer meldingen." }
            return Handling.INGEN
        }

        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            logger.warn { "Mottok forslagTilVedtakHendelse i tilstand $type. Ignorerer meldingen." }
            return Handling.INGEN
        }

        override fun håndterUtfallFraKlageinstans(
            oppgave: Oppgave,
            klageinstansVedtakHendelse: KlageinstansVedtakHendelse,
        ) {
            Emneknagg.utfallKlageinstansTilEmneknagg(klageinstansVedtakHendelse.utfall).let { emneknagg ->
                oppgave._tilstandslogg.leggTil(
                    nyTilstand = oppgave.tilstand.type,
                    hendelse = klageinstansVedtakHendelse,
                )
                oppgave._emneknagger.remove(Emneknagg.Klage.KLAGE_OVERSENDT_KLAGEINSTANS.visningsnavn)
                oppgave._emneknagger.add(emneknagg.visningsnavn)
            }
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            logger.warn {
                "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                    "i tilstand $type. Ignorerer meldingen."
            }
        }
    }

    object Avbrutt : Tilstand {
        override val type: Type = AVBRUTT

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            logger.info { "Behandling ${behandlingAvbruttHendelse.behandlingId} er allerede avbrutt." }
        }

        override fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling {
            logger.warn { "Mottok BehandlingTilGodkjenningHendelse i tilstand $type. Ignorerer meldingen." }
            return Handling.INGEN
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            logger.warn {
                "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                    "i tilstand $type. Ignorerer meldingen."
            }
        }
    }

    object AvbruttMaskinelt : Tilstand {
        override val type: Type = AVBRUTT_MASKINELT

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            logger.info { "Behandling ${behandlingAvbruttHendelse.behandlingId} er allerede avbrutt." }
        }
    }

    object PåVent : Tilstand {
        override val type: Type = PAA_VENT

        override fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
            if (oppgave.behandlerIdent != null) {
                oppgave.endreTilstand(
                    nyTilstand = oppgave.tilstand,
                    hendelse = hendelse,
                )
                oppgave.endreTilstand(
                    nyTilstand = UnderBehandling,
                    hendelse = PåVentFristUtgåttHendelse(oppgaveId = oppgave.oppgaveId),
                )
            } else {
                oppgave.endreTilstand(
                    nyTilstand = oppgave.tilstand,
                    hendelse = hendelse,
                )
                oppgave.endreTilstand(
                    nyTilstand = KlarTilBehandling,
                    hendelse = PåVentFristUtgåttHendelse(oppgaveId = oppgave.oppgaveId),
                )
            }
            oppgave._emneknagger.add(Emneknagg.PåVent.TIDLIGERE_UTSATT.visningsnavn)
            oppgave._emneknagger.add(Emneknagg.Ettersending().visningsnavn)
            oppgave.utsattTil = null
        }

        override fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            oppgave.endreTilstand(UnderBehandling, settOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = settOppgaveAnsvarHendelse.ansvarligIdent
            oppgave.sisteSaksbehandlerIdent = settOppgaveAnsvarHendelse.ansvarligIdent
            oppgave.utsattTil = null
        }

        override fun overfør(
            oppgave: Oppgave,
            hendelse: SettOppgaveAnsvarHendelse,
            mottaker: Saksbehandler,
        ) {
            oppgave.overførTil(mottaker, hendelse)
        }

        override fun fjernAnsvar(
            oppgave: Oppgave,
            fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse,
        ) {
            oppgave.endreTilstand(KlarTilBehandling, fjernOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = null
            oppgave.sisteSaksbehandlerIdent = null
            oppgave.utsattTil = null
        }

        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            logger.info { "Nytt forslag til vedtak mottatt for oppgaveId: ${oppgave.oppgaveId} i tilstand ${type.name}" }
            return Handling.LAGRE_OPPGAVE
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            oppgave.endreTilstand(FerdigBehandlet, vedtakFattetHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(Avbrutt, behandlingAvbruttHendelse)
        }

        override fun oppgavePåVentMedUtgåttFrist(
            oppgave: Oppgave,
            hendelse: PåVentFristUtgåttHendelse,
        ) {
            val nyTilstand =
                if (oppgave.behandlerIdent == null) {
                    KlarTilBehandling
                } else {
                    UnderBehandling
                }
            oppgave.endreTilstand(nyTilstand, hendelse)
            oppgave.utsattTil = null
            oppgave._emneknagger.add(Emneknagg.PåVent.TIDLIGERE_UTSATT.visningsnavn)
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            when (hendelse.tilbakekreving.behandlingsstatus) {
                TIL_BEHANDLING -> {
                    val avventBehandlingTilDato = hendelse.tilbakekreving.avventBehandlingTilDato
                    if (avventBehandlingTilDato == null || avventBehandlingTilDato <= LocalDate.now()) {
                        val nyTilstand =
                            if (oppgave.behandlerIdent == null) {
                                KlarTilBehandling
                            } else {
                                UnderBehandling
                            }
                        oppgave.endreTilstand(nyTilstand, hendelse)
                        oppgave.utsattTil = null
                        oppgave._emneknagger.add(FORHÅNDSVARSEL_FRIST_UTGÅTT.visningsnavn)
                    } else if (avventBehandlingTilDato != oppgave.utsattTil) {
                        oppgave.utsattTil = avventBehandlingTilDato
                    }
                }

                AVSLUTTET -> {
                    avbrytTilbakekrevingOppgave(oppgave, hendelse)
                }

                else -> {
                    logger.warn {
                        "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                            "i tilstand $type. Ignorerer meldingen."
                    }
                }
            }
        }
    }

    object KlarTilKontroll : Tilstand {
        override val type: Type = KLAR_TIL_KONTROLL

        override fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
            oppgave._emneknagger.add(Emneknagg.Ettersending().visningsnavn)
            oppgave.endreTilstand(oppgave.tilstand, hendelse)
        }

        override fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            requireBeslutterTilgang(
                saksbehandler = settOppgaveAnsvarHendelse.utførtAv,
                tilstandType = type,
                hendelseNavn = settOppgaveAnsvarHendelse.javaClass.simpleName,
            )
            requireBeslutterUlikSaksbehandler(
                oppgave = oppgave,
                beslutter = settOppgaveAnsvarHendelse.utførtAv,
                hendelseNavn = settOppgaveAnsvarHendelse.javaClass.simpleName,
            )

            oppgave.endreTilstand(UnderKontroll(), settOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = settOppgaveAnsvarHendelse.ansvarligIdent
            oppgave.sisteBeslutterIdent = settOppgaveAnsvarHendelse.ansvarligIdent
        }

        override fun returnerTilSaksbehandling(
            oppgave: Oppgave,
            returnerTilSaksbehandlingHendelse: ReturnerTilSaksbehandlingHendelse,
        ) {
            requireSammeSaksbehandler(
                oppgave = oppgave,
                saksbehandler = returnerTilSaksbehandlingHendelse.utførtAv,
                hendelseNavn = returnerTilSaksbehandlingHendelse.javaClass.simpleName,
            )

            oppgave.endreTilstand(
                nyTilstand = UnderBehandling,
                hendelse =
                    SettOppgaveAnsvarHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        ansvarligIdent = returnerTilSaksbehandlingHendelse.utførtAv.navIdent,
                        utførtAv = returnerTilSaksbehandlingHendelse.utførtAv,
                    ),
            )
            oppgave.behandlerIdent = returnerTilSaksbehandlingHendelse.utførtAv.navIdent
            oppgave.sisteSaksbehandlerIdent = returnerTilSaksbehandlingHendelse.utførtAv.navIdent
        }

        override fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling = oppgave.returnerTilSaksbehandling(hendelse)

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(Avbrutt, behandlingAvbruttHendelse)
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            val tilbakekrevingHendelse = hendelse.tilbakekreving

            when (tilbakekrevingHendelse.behandlingsstatus) {
                TIL_GODKJENNING -> {
                    // Oppgaven er allerede i tilstand KlarTilKontroll, så ingen endring nødvendig
                }

                TIL_BEHANDLING -> {
                    if (hendelse.tilbakekreving.forrigeBehandlingsstatus == TIL_GODKJENNING) {
                        oppgave.behandlerIdent = oppgave.sisteSaksbehandlerIdent
                        oppgave.endreTilstand(UnderBehandling, hendelse)
                    } else {
                        logger.warn {
                            "Mottok TilbakekrevingHendelse med status ${tilbakekrevingHendelse.behandlingsstatus} " +
                                "i tilstand $type. Forrige behandlingsstatus = " +
                                "${tilbakekrevingHendelse.forrigeBehandlingsstatus}. Ignorerer meldingen."
                        }
                    }
                }

                AVSLUTTET -> {
                    logger.warn {
                        "Mottok TilbakekrevingHendelse med status ${tilbakekrevingHendelse.behandlingsstatus} " +
                            "i tilstand $type. Forrige behandlingsstatus = " +
                            "${tilbakekrevingHendelse.forrigeBehandlingsstatus}. Ferdigstiller oppgave."
                    }
                    oppgave.endreTilstand(FerdigBehandlet, hendelse)
                }

                else -> {
                    logger.warn {
                        "Mottok TilbakekrevingHendelse med status ${tilbakekrevingHendelse.behandlingsstatus} " +
                            "i tilstand $type. Ignorerer meldingen."
                    }
                }
            }
        }
    }

    object AvventerLåsAvBehandling : Tilstand {
        override val type: Type = AVVENTER_LÅS_AV_BEHANDLING
    }

    object AvventerOpplåsingAvBehandling : Tilstand {
        override val type: Type = AVVENTER_OPPLÅSING_AV_BEHANDLING
    }

    data class UnderKontroll(
        private var notat: Notat? = null,
    ) : Tilstand {
        override val type: Type = UNDER_KONTROLL

        override fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
            oppgave._emneknagger.add(Emneknagg.Ettersending().visningsnavn)
            oppgave.endreTilstand(oppgave.tilstand, hendelse)
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            logger.info {
                "Mottok vedtak fattet hendelse i tilstand $type. Automatisk = ${vedtakFattetHendelse.automatiskBehandlet}. Ferdigstiller oppgave."
            }
            oppgave.behandlerIdent = vedtakFattetHendelse.beslutterIdent
            oppgave.sisteBeslutterIdent = vedtakFattetHendelse.beslutterIdent
            oppgave.endreTilstand(FerdigBehandlet, vedtakFattetHendelse)
            return Handling.LAGRE_OPPGAVE
        }

        override fun ferdigstill(
            oppgave: Oppgave,
            godkjentBehandlingHendelse: GodkjentBehandlingHendelse,
        ) {
            requireBeslutterTilgang(
                saksbehandler = godkjentBehandlingHendelse.utførtAv,
                tilstandType = type,
                hendelseNavn = godkjentBehandlingHendelse.javaClass.simpleName,
            )
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = godkjentBehandlingHendelse.utførtAv,
                hendelseNavn = godkjentBehandlingHendelse.javaClass.simpleName,
            )
            requireBeslutterUlikSaksbehandler(
                oppgave = oppgave,
                beslutter = godkjentBehandlingHendelse.utførtAv,
                hendelseNavn = godkjentBehandlingHendelse.javaClass.simpleName,
            )
            requireKvittertGosysBrev(
                oppgave = oppgave,
                hendelseNavn = godkjentBehandlingHendelse.javaClass.simpleName,
            )
            oppgave.endreTilstand(FerdigBehandlet, godkjentBehandlingHendelse)
        }

        override fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            logger.warn { "Mottok forslagTilVedtakHendelse i tilstand $type. Ignorerer meldingen." }
            return Handling.INGEN
        }

        override fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = settOppgaveAnsvarHendelse.utførtAv,
                hendelseNavn = settOppgaveAnsvarHendelse.javaClass.simpleName,
            )
            requireBeslutterUlikSaksbehandler(
                oppgave = oppgave,
                beslutter = settOppgaveAnsvarHendelse.utførtAv,
                hendelseNavn = settOppgaveAnsvarHendelse.javaClass.simpleName,
            )
        }

        override fun lagreBrevKvittering(
            oppgave: Oppgave,
            lagreBrevKvitteringHendelse: LagreBrevKvitteringHendelse,
        ) {
            requireBeslutterTilgang(
                saksbehandler = lagreBrevKvitteringHendelse.utførtAv,
                tilstandType = type,
                hendelseNavn = lagreBrevKvitteringHendelse.javaClass.simpleName,
            )
            requireBeslutterUlikSaksbehandler(
                oppgave = oppgave,
                beslutter = lagreBrevKvitteringHendelse.utførtAv,
                hendelseNavn = lagreBrevKvitteringHendelse.javaClass.simpleName,
            )
            if (oppgave.meldingOmVedtak.kilde == GOSYS) {
                require(lagreBrevKvitteringHendelse.kontrollertBrev != IKKE_RELEVANT)
            }
            oppgave.meldingOmVedtak.kontrollertGosysBrev = lagreBrevKvitteringHendelse.kontrollertBrev
        }

        override fun returnerTilSaksbehandling(
            oppgave: Oppgave,
            returnerTilSaksbehandlingHendelse: ReturnerTilSaksbehandlingHendelse,
        ) {
            requireBeslutterTilgang(
                saksbehandler = returnerTilSaksbehandlingHendelse.utførtAv,
                tilstandType = type,
                hendelseNavn = returnerTilSaksbehandlingHendelse.javaClass.simpleName,
            )
            requireEierskapTilOppgave(
                oppgave = oppgave,
                saksbehandler = returnerTilSaksbehandlingHendelse.utførtAv,
                hendelseNavn = returnerTilSaksbehandlingHendelse.javaClass.simpleName,
            )
            requireBeslutterUlikSaksbehandler(
                oppgave = oppgave,
                beslutter = returnerTilSaksbehandlingHendelse.utførtAv,
                hendelseNavn = returnerTilSaksbehandlingHendelse.javaClass.simpleName,
            )

            oppgave.endreTilstand(UnderBehandling, returnerTilSaksbehandlingHendelse)
            oppgave.behandlerIdent = oppgave.sisteSaksbehandlerIdent
            oppgave._emneknagger.add(RETUR_FRA_KONTROLL.visningsnavn)
            oppgave._emneknagger.remove(TIDLIGERE_KONTROLLERT.visningsnavn)
            if (oppgave.meldingOmVedtak.kilde == GOSYS) {
                oppgave.meldingOmVedtak.kontrollertGosysBrev = NEI
            }
        }

        override fun fjernAnsvar(
            oppgave: Oppgave,
            fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse,
        ) {
            oppgave.endreTilstand(KlarTilKontroll, fjernOppgaveAnsvarHendelse)
            oppgave.behandlerIdent = null
            oppgave.sisteBeslutterIdent = null
        }

        override fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling = oppgave.returnerTilSaksbehandling(hendelse)

        override fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            oppgave.endreTilstand(Avbrutt, behandlingAvbruttHendelse)
        }

        override fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            when (hendelse.tilbakekreving.behandlingsstatus) {
                AVSLUTTET -> {
                    oppgave.endreTilstand(FerdigBehandlet, hendelse)
                }

                TIL_BEHANDLING -> {
                    oppgave.endreTilstand(UnderBehandling, hendelse)
                    oppgave._emneknagger.add(RETUR_FRA_KONTROLL.visningsnavn)
                    oppgave._emneknagger.remove(TIDLIGERE_KONTROLLERT.visningsnavn)
                    oppgave._emneknagger.remove(FORHÅNDSVARSEL_FRIST_UTGÅTT.visningsnavn)
                    oppgave.behandlerIdent = oppgave.sisteSaksbehandlerIdent
                }

                else -> {
                    logger.warn {
                        "Mottok TilbakekrevingHendelse med status ${hendelse.tilbakekreving.behandlingsstatus} " +
                            "i tilstand $type. Ignorerer meldingen."
                    }
                }
            }
        }

        override fun lagreNotat(
            oppgave: Oppgave,
            notatHendelse: NotatHendelse,
        ) {
            requireEierskapTilOppgave(oppgave, notatHendelse.utførtAv, notatHendelse.javaClass.simpleName)
            when (notat) {
                null -> {
                    notat =
                        Notat(
                            notatId = UUIDv7.ny(),
                            tekst = notatHendelse.tekst,
                            sistEndretTidspunkt = LocalDateTime.now(),
                            skrevetAv = notatHendelse.utførtAv.navIdent,
                        )
                }

                else -> {
                    notat?.endreTekst(notatHendelse.tekst)
                }
            }
        }

        override fun slettNotat(
            oppgave: Oppgave,
            slettNotatHendelse: SlettNotatHendelse,
        ) {
            requireEierskapTilOppgave(oppgave, slettNotatHendelse.utførtAv, slettNotatHendelse.javaClass.simpleName)
            notat = null
        }

        override fun notat(): Notat? = notat
    }

    class AlleredeTildeltException(
        message: String,
    ) : RuntimeException(message)

    enum class Handling {
        LAGRE_OPPGAVE,
        INGEN,
    }

    enum class KontrollertBrev {
        JA,
        NEI,
        IKKE_RELEVANT,
    }

    data class MeldingOmVedtak(
        var kilde: MeldingOmVedtakKilde,
        var kontrollertGosysBrev: KontrollertBrev,
    )

    enum class MeldingOmVedtakKilde {
        DP_SAK,
        GOSYS,
        INGEN,
    }

    sealed interface Tilstand {
        val type: Type

        enum class Type {
            OPPRETTET,
            KLAR_TIL_BEHANDLING,
            UNDER_BEHANDLING,
            FERDIG_BEHANDLET,
            PAA_VENT,
            KLAR_TIL_KONTROLL,
            UNDER_KONTROLL,
            AVVENTER_LÅS_AV_BEHANDLING,
            AVVENTER_OPPLÅSING_AV_BEHANDLING,
            AVBRUTT,
            AVBRUTT_MASKINELT,
            ;

            companion object {
                val values
                    get() = entries.toSet()

                val utgåtteTilstander =
                    setOf(
                        AVVENTER_LÅS_AV_BEHANDLING,
                        AVVENTER_OPPLÅSING_AV_BEHANDLING,
                    )

                val maskinelleTilstander =
                    setOf(
                        OPPRETTET,
                        AVBRUTT_MASKINELT,
                    )

                // Tilstander som ikke lenger er i bruk, skal ikke ikke være søkbare.
                // Tilstander som håndteres maskinelt, skal ikke være søkbare.
                val søkbareTilstander =
                    entries
                        .toSet()
                        .minus(maskinelleTilstander)
                        .minus(utgåtteTilstander)
            }
        }

        fun avbrytTilbakekrevingOppgave(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            oppgave.sisteSaksbehandlerIdent = null
            oppgave.behandlerIdent = null
            oppgave.utsattTil = null
            oppgave.endreTilstand(AvbruttMaskinelt, hendelse)
        }

        fun notat(): Notat? = null

        fun behov() = emptySet<String>()

        fun håndterForslagTilVedtak(
            oppgave: Oppgave,
            forslagTilVedtakHendelse: ForslagTilVedtakHendelse,
        ): Handling {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om forslag til vedtak i tilstand $type",
            )
        }

        fun håndterUtfallFraKlageinstans(
            oppgave: Oppgave,
            klageinstansVedtakHendelse: KlageinstansVedtakHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om utfall fra klageinstans i tilstand $type",
            )
        }

        fun avbryt(
            oppgave: Oppgave,
            avbrytOppgaveHendelse: AvbrytOppgaveHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke avbryte oppgave i tilstand $type for " +
                        "${avbrytOppgaveHendelse.javaClass.simpleName}",
            )
        }

        fun avbryt(
            oppgave: Oppgave,
            avbrytKlageHendelse: AvbrytKlageHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke avbryte klageoppgave i tilstand $type for " +
                        "${avbrytKlageHendelse.javaClass.simpleName}",
            )
        }

        fun ferdigstill(
            oppgave: Oppgave,
            vedtakFattetHendelse: VedtakFattetHendelse,
        ): Handling {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke ferdigstille oppgave i tilstand $type for " +
                        "${vedtakFattetHendelse.javaClass.simpleName}",
            )
        }

        fun ferdigstill(
            oppgave: Oppgave,
            godkjentBehandlingHendelse: GodkjentBehandlingHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke ferdigstille oppgave i tilstand $type for " +
                        "${godkjentBehandlingHendelse.javaClass.simpleName}",
            )
        }

        fun ferdigstill(
            oppgave: Oppgave,
            klageBehandlingUtført: KlageBehandlingUtført,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke ferdigstille oppgave i tilstand $type for " +
                        "${klageBehandlingUtført.javaClass.simpleName}",
            )
        }

        fun ferdigstill(
            oppgave: Oppgave,
            innsendingFerdigstiltHendelse: InnsendingFerdigstiltHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke ferdigstille oppgave i tilstand $type for " +
                        "${innsendingFerdigstiltHendelse.javaClass.simpleName}",
            )
        }

        fun ferdigstill(
            oppgave: Oppgave,
            oppfølgingFerdigstiltHendelse: OppfølgingFerdigstiltHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message =
                    "Kan ikke ferdigstille oppgave i tilstand $type for " +
                        "${oppfølgingFerdigstiltHendelse.javaClass.simpleName}",
            )
        }

        fun fjernAnsvar(
            oppgave: Oppgave,
            fjernOppgaveAnsvarHendelse: FjernOppgaveAnsvarHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om fjerne oppgaveansvar i tilstand $type",
            )
        }

        fun tildel(
            oppgave: Oppgave,
            settOppgaveAnsvarHendelse: SettOppgaveAnsvarHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om å tildele oppgave i tilstand $type",
            )
        }

        fun overfør(
            oppgave: Oppgave,
            hendelse: SettOppgaveAnsvarHendelse,
            mottaker: Saksbehandler,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke overføre oppgave i tilstand $type",
            )
        }

        fun utsett(
            oppgave: Oppgave,
            utsettOppgaveHendelse: UtsettOppgaveHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om å utsette oppgave i tilstand $type",
            )
        }

        fun sendTilKontroll(
            oppgave: Oppgave,
            sendTilKontrollHendelse: SendTilKontrollHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om å sende til kontroll i tilstand $type",
            )
        }

        fun avbryt(
            oppgave: Oppgave,
            behandlingAvbruttHendelse: BehandlingAvbruttHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om behandling avbrutt i tilstand $type",
            )
        }

        fun returnerTilSaksbehandling(
            oppgave: Oppgave,
            returnerTilSaksbehandlingHendelse: ReturnerTilSaksbehandlingHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om å returnere til saksbehandling fra kontroll i tilstand $type",
            )
        }

        fun behandlingTilGodkjenning(
            oppgave: Oppgave,
            hendelse: BehandlingTilGodkjenningHendelse,
        ): Handling =
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om behandling til godkjenning i tilstand $type",
            )

        fun lagreBrevKvittering(
            oppgave: Oppgave,
            lagreBrevKvitteringHendelse: LagreBrevKvitteringHendelse,
        ): Unit = throw UlovligKvitteringAvKontrollertBrev("Lagring av brevkvittering er ikke tillat i tilstand $type")

        fun endreMeldingOmVedtakKilde(
            oppgave: Oppgave,
            endreMeldingOmVedtakKildeHendelse: EndreMeldingOmVedtakKildeHendelse,
        ): Unit = throw UlovligEndringAvKildeForMeldingOmVedtak("Endring av kilde for melding om vedtak er ikke tillatt i tilstand $type")

        fun lagreNotat(
            oppgave: Oppgave,
            notatHendelse: NotatHendelse,
        ): Unit = throw RuntimeException("Notat er ikke tillatt i tilstand $type")

        fun slettNotat(
            oppgave: Oppgave,
            slettNotatHendelse: SlettNotatHendelse,
        ): Unit = throw RuntimeException("Kan ikke slette notat i tilstand $type")

        fun oppgavePåVentMedUtgåttFrist(
            oppgave: Oppgave,
            hendelse: PåVentFristUtgåttHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse om å sette utgått frist for oppgave på vent i tilstand $type",
            )
        }

        fun settEmneknagg(
            oppgave: Oppgave,
            hendelse: InnsendingMottattHendelse,
        ) {
        }

        private fun ulovligTilstandsendring(
            oppgaveId: UUID,
            message: String,
        ): Nothing {
            withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                logger.error { message }
            }
            throw UlovligTilstandsendringException(message)
        }

        fun settKlarTilBehandling(
            oppgave: Oppgave,
            hendelse: Hendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse $hendelse for oppgave i tilstand $type",
            )
        }

        fun klargjørForBehandling(
            oppgave: Oppgave,
            hendelse: OpprettOppfølgingHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere hendelse $hendelse for oppgave i tilstand $type",
            )
        }

        fun håndter(
            oppgave: Oppgave,
            hendelse: TilbakekrevingHendelse,
        ) {
            ulovligTilstandsendring(
                oppgaveId = oppgave.oppgaveId,
                message = "Kan ikke håndtere tilbakekrevinghendelse i tilstand $type. Hendelse: $hendelse",
            )
        }

        class ManglendeBeslutterTilgang(
            message: String,
        ) : ManglendeTilgang(message)

        class MåVæreSisteSaksbehandler(
            message: String,
        ) : ManglendeTilgang(message)

        class KanIkkeBeslutteEgenSaksbehandling(
            message: String,
        ) : ManglendeTilgang(message)

        class UlovligTilstandsendringException(
            message: String,
        ) : RuntimeException(message)

        class KreverKontrollAvGosysBrev(
            message: String,
        ) : RuntimeException(message)

        class UlovligEndringAvKildeForMeldingOmVedtak(
            message: String,
        ) : RuntimeException(message)

        class UlovligKvitteringAvKontrollertBrev(
            message: String,
        ) : RuntimeException(message)

        class UgyldigTilstandException(
            message: String,
        ) : RuntimeException(message)
    }
}
