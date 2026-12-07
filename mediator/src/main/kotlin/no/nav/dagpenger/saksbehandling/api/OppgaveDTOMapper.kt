package no.nav.dagpenger.saksbehandling.api

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import no.nav.dagpenger.pdl.PDLPerson
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.EmneknaggKategori
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.IKKE_RELEVANT
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.JA
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.NEI
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.DP_SAK
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.GOSYS
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.INGEN
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_KONTROLL
import no.nav.dagpenger.saksbehandling.Person
import no.nav.dagpenger.saksbehandling.SakHistorikk
import no.nav.dagpenger.saksbehandling.SikkerhetstiltakIntern
import no.nav.dagpenger.saksbehandling.api.models.AdressebeskyttelseGraderingDTO
import no.nav.dagpenger.saksbehandling.api.models.AvbrytOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlingTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.EmneknaggDTO
import no.nav.dagpenger.saksbehandling.api.models.EmneknaggKategoriDTO
import no.nav.dagpenger.saksbehandling.api.models.KjonnDTO
import no.nav.dagpenger.saksbehandling.api.models.KontrollertBrevDTO
import no.nav.dagpenger.saksbehandling.api.models.KvalitetskontrollAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.LeggTilbakeAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.LovligeEndringerDTO
import no.nav.dagpenger.saksbehandling.api.models.MeldingOmVedtakKildeDTO
import no.nav.dagpenger.saksbehandling.api.models.NotatDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktResultatDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveTilstandDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonOversiktDTO
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.SakDTO
import no.nav.dagpenger.saksbehandling.api.models.SikkerhetstiltakDTO
import no.nav.dagpenger.saksbehandling.api.models.TildeltOppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.UtlostAvTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.UtsettOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversikt
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversiktResultat
import no.nav.dagpenger.saksbehandling.hentEmneknaggKategori
import no.nav.dagpenger.saksbehandling.pdl.PDLPersonIntern
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import java.time.LocalDate
import java.util.UUID

internal class OppgaveDTOMapper(
    private val oppslag: Oppslag,
    private val oppgaveHistorikkDTOMapper: OppgaveHistorikkDTOMapper,
    private val sakMediator: SakMediator,
) {
    private fun SakHistorikk?.tilSakDTOListe(oppgaver: List<OppgaveOversiktDTO>): List<SakDTO> =
        when (this) {
            null -> {
                emptyList()
            }

            else -> {
                this
                    .dagpengeSaker()
                    .map { sak ->
                        val behandlingIder = sak.behandlinger().map { it.behandlingId }.toSet()
                        SakDTO(
                            id = sak.sakId,
                            oppgaver = oppgaver.filter { it.behandlingId in behandlingIder },
                        )
                    }
            }
        }

    private fun SakHistorikk?.tilFerietilleggsakDTOListe(oppgaver: List<OppgaveOversiktDTO>): List<SakDTO> =
        when (this) {
            null -> {
                emptyList()
            }

            else -> {
                this
                    .ferietilleggSaker()
                    .map { sak ->
                        val behandlingIder = sak.behandlinger().map { it.behandlingId }.toSet()
                        SakDTO(
                            id = sak.sakId,
                            oppgaver = oppgaver.filter { it.behandlingId in behandlingIder },
                        )
                    }
            }
        }

    suspend fun lagPersonDTO(person: Person): PersonDTO {
        val pdlPerson = oppslag.hentPerson(person.ident)
        return lagPersonDTO(person, pdlPerson)
    }

    suspend fun lagPersonOversiktDTO(
        person: Person,
        oppgaver: List<OppgaveOversikt>,
    ): PersonOversiktDTO {
        val sakHistorikk = sakMediator.finnSakHistorikk(ident = person.ident)
        val oppgaveOversiktDTOS = oppgaver.tilOppgaveOversiktDTOListe()
        return PersonOversiktDTO(
            person = lagPersonDTO(person = person),
            saker = sakHistorikk.tilSakDTOListe(oppgaveOversiktDTOS),
            oppgaver = oppgaveOversiktDTOS,
            ferietilleggSaker = sakHistorikk.tilFerietilleggsakDTOListe(oppgaveOversiktDTOS),
        )
    }

    suspend fun lagOppgaveDTO(oppgave: Oppgave): OppgaveDTO =
        coroutineScope {
            val person = async { oppslag.hentPerson(oppgave.personIdent()) }
            val journalpostIder = async { oppslag.hentJournalpostIder(oppgave) }
            val sisteSaksbehandlerDTO =
                oppgave.sisteSaksbehandlerIdent?.let { saksbehandlerIdent ->
                    async { oppslag.hentBehandlerMedDefault(saksbehandlerIdent) }
                }
            val sisteBeslutterDTO =
                oppgave.sisteBeslutterIdent?.let { beslutterIdent ->
                    async { oppslag.hentBehandlerMedDefault(beslutterIdent) }
                }

            val oppgaveHistorikk =
                async {
                    oppgaveHistorikkDTOMapper.lagOppgaveHistorikk(oppgave.tilstandslogg)
                }
            lagOppgaveDTO(
                oppgave = oppgave,
                person = person.await(),
                journalpostIder = journalpostIder.await(),
                sisteSaksbehandlerDTO = sisteSaksbehandlerDTO?.await(),
                sisteBeslutterDTO = sisteBeslutterDTO?.await(),
                oppgaveHistorikk = oppgaveHistorikk.await(),
                soknadId = oppgave.søknadId(),
            )
        }

    private fun lagOppgaveDTO(
        oppgave: Oppgave,
        person: PDLPersonIntern,
        journalpostIder: Set<String>,
        sisteSaksbehandlerDTO: BehandlerDTO? = null,
        sisteBeslutterDTO: BehandlerDTO? = null,
        oppgaveHistorikk: List<OppgaveHistorikkDTO> = emptyList(),
        soknadId: UUID? = null,
    ): OppgaveDTO =

        OppgaveDTO(
            oppgaveId = oppgave.oppgaveId,
            behandlingId = oppgave.behandling.behandlingId,
            person = lagPersonDTO(oppgave.person, person),
            tidspunktOpprettet = oppgave.opprettet,
            behandlingType = oppgave.tilBehandlingTypeDTO(),
            utlostAv = oppgave.tilUtlostAvTypeDTO(),
            emneknagger = oppgave.emneknagger.tilOppgaveEmneknaggerDTOListe(),
            tilstand = oppgave.tilstand().type.tilOppgaveTilstandDTO(),
            journalpostIder = journalpostIder.toList(),
            utsattTilDato = oppgave.utsattTil(),
            saksbehandler = sisteSaksbehandlerDTO,
            historikk = oppgaveHistorikk,
            beslutter = sisteBeslutterDTO,
            notat =
                oppgave.tilstand().notat()?.let {
                    NotatDTO(
                        tekst = it.hentTekst(),
                        sistEndretTidspunkt = it.sistEndretTidspunkt,
                    )
                },
            lovligeEndringer = oppgave.tilstand().type.tilLovligeEndringerDTO(),
            soknadId = soknadId,
            meldingOmVedtakKilde =
                when (oppgave.meldingOmVedtakKilde()) {
                    DP_SAK -> MeldingOmVedtakKildeDTO.DP_SAK
                    GOSYS -> MeldingOmVedtakKildeDTO.GOSYS
                    INGEN -> MeldingOmVedtakKildeDTO.INGEN
                },
            kontrollertBrev =
                when (oppgave.kontrollertBrev()) {
                    JA -> KontrollertBrevDTO.JA
                    NEI -> KontrollertBrevDTO.NEI
                    IKKE_RELEVANT -> KontrollertBrevDTO.IKKE_RELEVANT
                },
        )

    private fun mapGyldigeSikkerhetstiltak(person: PDLPersonIntern): List<SikkerhetstiltakDTO> =
        person.sikkerhetstiltak
            .map { sikkerhetstiltakDto ->
                SikkerhetstiltakIntern(
                    type = sikkerhetstiltakDto.type,
                    beskrivelse = sikkerhetstiltakDto.beskrivelse,
                    gyldigFom = sikkerhetstiltakDto.gyldigFom,
                    gyldigTom = sikkerhetstiltakDto.gyldigTom,
                )
            }.filter { sikkerhetstiltakIntern -> sikkerhetstiltakIntern.erGyldig(LocalDate.now()) }
            .map {
                SikkerhetstiltakDTO(beskrivelse = it.beskrivelse, gyldigTom = it.gyldigTom)
            }

    private fun lagPersonDTO(
        person: Person,
        pdlPersonIntern: PDLPersonIntern,
    ): PersonDTO =
        PersonDTO(
            ident = person.ident,
            id = person.id,
            fornavn = pdlPersonIntern.fornavn,
            etternavn = pdlPersonIntern.etternavn,
            mellomnavn = pdlPersonIntern.mellomnavn,
            fodselsdato = pdlPersonIntern.fødselsdato,
            alder = pdlPersonIntern.alder,
            kjonn =
                when (pdlPersonIntern.kjønn) {
                    PDLPerson.Kjonn.MANN -> KjonnDTO.MANN
                    PDLPerson.Kjonn.KVINNE -> KjonnDTO.KVINNE
                    PDLPerson.Kjonn.UKJENT -> KjonnDTO.UKJENT
                },
            statsborgerskap = pdlPersonIntern.statsborgerskap,
            skjermesSomEgneAnsatte = person.skjermesSomEgneAnsatte,
            sikkerhetstiltak = mapGyldigeSikkerhetstiltak(pdlPersonIntern),
            adressebeskyttelseGradering =
                when (person.adressebeskyttelseGradering) {
                    AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG_UTLAND
                    AdressebeskyttelseGradering.STRENGT_FORTROLIG -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG
                    AdressebeskyttelseGradering.FORTROLIG -> AdressebeskyttelseGraderingDTO.FORTROLIG
                    AdressebeskyttelseGradering.UGRADERT -> AdressebeskyttelseGraderingDTO.UGRADERT
                },
            erNodbremset = oppslag.erNødbremset(person.ident),
        )
}

fun Set<String>.tilOppgaveEmneknaggerDTOListe(): List<EmneknaggDTO> =
    this.map { visningsnavn ->
        val kategori = hentEmneknaggKategori(visningsnavn)
        EmneknaggDTO(
            visningsnavn = visningsnavn,
            kategori = kategori.tilDTO(),
        )
    }

internal fun EmneknaggKategori.tilDTO(): EmneknaggKategoriDTO =
    when (this) {
        EmneknaggKategori.RETTIGHET -> EmneknaggKategoriDTO.RETTIGHET
        EmneknaggKategori.GJENOPPTAK -> EmneknaggKategoriDTO.GJENOPPTAK
        EmneknaggKategori.SØKNADSRESULTAT -> EmneknaggKategoriDTO.SOKNADSRESULTAT
        EmneknaggKategori.AVSLAGSGRUNN -> EmneknaggKategoriDTO.AVSLAGSGRUNN
        EmneknaggKategori.AVBRUTT_GRUNN -> EmneknaggKategoriDTO.AVBRUTT_GRUNN
        EmneknaggKategori.PÅ_VENT -> EmneknaggKategoriDTO.PAA_VENT
        EmneknaggKategori.ETTERSENDING -> EmneknaggKategoriDTO.ETTERSENDING
        EmneknaggKategori.MELDEPERIODE -> EmneknaggKategoriDTO.MELDEPERIODE
        EmneknaggKategori.OPPFØLGING_ÅRSAK -> EmneknaggKategoriDTO.OPPFOLGING_ARSAK
        EmneknaggKategori.UDEFINERT -> EmneknaggKategoriDTO.UDEFINERT
        EmneknaggKategori.BEHANDLET_HENDELSE_TYPE -> EmneknaggKategoriDTO.BEHANDLET_HENDELSE_TYPE
    }

internal fun Oppgave.tilOppgaveOversiktDTO() =
    OppgaveOversiktDTO(
        oppgaveId = this.oppgaveId,
        behandlingId = this.behandling.behandlingId,
        personIdent = this.personIdent(),
        tidspunktOpprettet = this.opprettet,
        behandlingType = this.tilBehandlingTypeDTO(),
        utlostAv = this.tilUtlostAvTypeDTO(),
        emneknagger = this.emneknagger.tilOppgaveEmneknaggerDTOListe(),
        skjermesSomEgneAnsatte = this.person.skjermesSomEgneAnsatte,
        adressebeskyttelseGradering =
            when (this.person.adressebeskyttelseGradering) {
                AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG_UTLAND
                AdressebeskyttelseGradering.STRENGT_FORTROLIG -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG
                AdressebeskyttelseGradering.FORTROLIG -> AdressebeskyttelseGraderingDTO.FORTROLIG
                AdressebeskyttelseGradering.UGRADERT -> AdressebeskyttelseGraderingDTO.UGRADERT
            },
        tilstand = this.tilstand().type.tilOppgaveTilstandDTO(),
        lovligeEndringer = this.tilstand().type.tilLovligeEndringerDTO(),
        behandlerIdent = this.behandlerIdent,
        saksbehandlerIdent = this.sisteSaksbehandlerIdent,
        beslutterIdent = this.sisteBeslutterIdent,
        utsattTilDato = this.utsattTil(),
    )

internal fun OppgaveOversiktResultat.tilOppgaveOversiktResultatDTO(): OppgaveOversiktResultatDTO =
    OppgaveOversiktResultatDTO(
        oppgaver = this.oppgaver.tilOppgaveOversiktDTOListe(),
        totaltAntallOppgaver = this.totaltAntallOppgaver,
    )

internal fun List<OppgaveOversikt>.tilOppgaveOversiktDTOListe(): List<OppgaveOversiktDTO> =
    this.map { oppgave -> oppgave.tilOppgaveOversiktDTO() }

internal fun OppgaveOversikt.tilOppgaveOversiktDTO(): OppgaveOversiktDTO =
    OppgaveOversiktDTO(
        oppgaveId = this.oppgaveId,
        behandlingId = this.behandlingId,
        personIdent = this.personIdent,
        behandlerIdent = this.behandlerIdent,
        saksbehandlerIdent = this.saksbehandlerIdent,
        beslutterIdent = this.beslutterIdent,
        tidspunktOpprettet = this.tidspunktOpprettet,
        behandlingType = this.utlostAv.tilBehandlingTypeDTO(),
        utlostAv = this.utlostAv.tilUtlostAvTypeDTO(),
        emneknagger = this.emneknagger.tilOppgaveEmneknaggerDTOListe(),
        skjermesSomEgneAnsatte = this.skjermesSomEgneAnsatte,
        adressebeskyttelseGradering = this.adressebeskyttelseGradering.tilAdressebeskyttelseGraderingDTO(),
        tilstand = this.tilstand.tilOppgaveTilstandDTO(),
        lovligeEndringer = this.tilstand.tilLovligeEndringerDTO(),
        utsattTilDato = this.utsattTilDato,
        totaltFeilutbetaltBelop = this.totaltFeilutbetaltBelop,
        sendtTilKontroll = this.sendtTilKontroll,
    )

internal fun Oppgave.Tilstand.Type.tilOppgaveTilstandDTO(): OppgaveTilstandDTO =
    when (this) {
        Oppgave.Tilstand.Type.OPPRETTET -> throw InternDataException("Ikke tillatt å eksponere oppgavetilstand Opprettet")
        Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING -> OppgaveTilstandDTO.KLAR_TIL_BEHANDLING
        Oppgave.Tilstand.Type.UNDER_BEHANDLING -> OppgaveTilstandDTO.UNDER_BEHANDLING
        Oppgave.Tilstand.Type.FERDIG_BEHANDLET -> OppgaveTilstandDTO.FERDIG_BEHANDLET
        Oppgave.Tilstand.Type.PAA_VENT -> OppgaveTilstandDTO.PAA_VENT
        Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL -> OppgaveTilstandDTO.KLAR_TIL_KONTROLL
        Oppgave.Tilstand.Type.UNDER_KONTROLL -> OppgaveTilstandDTO.UNDER_KONTROLL
        Oppgave.Tilstand.Type.AVVENTER_LÅS_AV_BEHANDLING -> OppgaveTilstandDTO.AVVENTER_LÅS_AV_BEHANDLING
        Oppgave.Tilstand.Type.AVVENTER_OPPLÅSING_AV_BEHANDLING -> OppgaveTilstandDTO.AVVENTER_OPPLÅSING_AV_BEHANDLING
        Oppgave.Tilstand.Type.AVBRUTT -> OppgaveTilstandDTO.AVBRUTT
        Oppgave.Tilstand.Type.AVBRUTT_MASKINELT -> OppgaveTilstandDTO.AVBRUTT_MASKINELT
    }

internal fun Oppgave.tilTildeltOppgaveDTO(): TildeltOppgaveDTO =
    TildeltOppgaveDTO(
        nyTilstand = this.tilstand().type.tilOppgaveTilstandDTO(),
        behandlingType = this.tilBehandlingTypeDTO(),
        utlostAv = this.tilUtlostAvTypeDTO(),
    )

internal fun Oppgave.tilBehandlingTypeDTO(): BehandlingTypeDTO = this.behandling.utløstAv.tilBehandlingTypeDTO()

private fun HendelseBehandler.tilBehandlingTypeDTO(): BehandlingTypeDTO =
    when (this) {
        is HendelseBehandler.DpBehandling -> BehandlingTypeDTO.RETT_TIL_DAGPENGER
        is HendelseBehandler.Intern.Klage -> BehandlingTypeDTO.KLAGE
        is HendelseBehandler.Intern.Innsending -> BehandlingTypeDTO.INNSENDING
        is HendelseBehandler.Intern.Oppfølging -> BehandlingTypeDTO.OPPFØLGING
        is HendelseBehandler.Intern.Tilbakekreving -> BehandlingTypeDTO.TILBAKEKREVING
    }

internal fun Oppgave.tilUtlostAvTypeDTO(): UtlostAvTypeDTO = this.behandling.utløstAv.tilUtlostAvTypeDTO()

private fun HendelseBehandler.tilUtlostAvTypeDTO(): UtlostAvTypeDTO = UtlostAvTypeDTO.valueOf(this.name)

internal fun Oppgave.Tilstand.Type.lovligePåVentÅrsaker(): List<UtsettOppgaveAarsakDTO> =
    when (this) {
        UNDER_BEHANDLING -> UtsettOppgaveAarsakDTO.entries
        else -> emptyList()
    }

internal fun Oppgave.Tilstand.Type.lovligeAvbrytÅrsaker(): List<AvbrytOppgaveAarsakDTO> =
    when (this) {
        UNDER_BEHANDLING -> AvbrytOppgaveAarsakDTO.entries
        else -> emptyList()
    }

internal fun Oppgave.Tilstand.Type.lovligeLeggTilbakeÅrsaker(): List<LeggTilbakeAarsakDTO> =
    when (this) {
        in setOf(UNDER_BEHANDLING, UNDER_KONTROLL) -> LeggTilbakeAarsakDTO.entries
        else -> emptyList()
    }

internal fun Oppgave.Tilstand.Type.lovligeReturnerTilSaksbehandlerÅrsaker(): List<ReturnerTilSaksbehandlingAarsakDTO> =
    when (this) {
        UNDER_KONTROLL -> ReturnerTilSaksbehandlingAarsakDTO.entries
        else -> emptyList()
    }

internal fun Oppgave.Tilstand.Type.lovligeKvalitetskontrollÅrsaker(): List<KvalitetskontrollAarsakDTO> =
    when (this) {
        UNDER_BEHANDLING -> KvalitetskontrollAarsakDTO.entries.minus(KvalitetskontrollAarsakDTO.TOTRINNSKONTROLL)
        else -> emptyList()
    }

internal fun Oppgave.Tilstand.Type.tilLovligeEndringerDTO(): LovligeEndringerDTO =
    LovligeEndringerDTO(
        paaVentAarsaker = this.lovligePåVentÅrsaker(),
        avbrytAarsaker = this.lovligeAvbrytÅrsaker(),
        leggTilbakeAarsaker = this.lovligeLeggTilbakeÅrsaker(),
        returnerTilSaksbehandlingAarsaker = this.lovligeReturnerTilSaksbehandlerÅrsaker(),
        kvalitetskontrollAarsaker = this.lovligeKvalitetskontrollÅrsaker(),
    )

internal fun AdressebeskyttelseGradering.tilAdressebeskyttelseGraderingDTO(): AdressebeskyttelseGraderingDTO =
    when (this) {
        AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG_UTLAND
        AdressebeskyttelseGradering.STRENGT_FORTROLIG -> AdressebeskyttelseGraderingDTO.STRENGT_FORTROLIG
        AdressebeskyttelseGradering.FORTROLIG -> AdressebeskyttelseGraderingDTO.FORTROLIG
        AdressebeskyttelseGradering.UGRADERT -> AdressebeskyttelseGraderingDTO.UGRADERT
    }
