package no.nav.dagpenger.saksbehandling.api

import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.ContentConvertException
import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.ContentTransformationException
import io.ktor.server.request.path
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import no.nav.dagpenger.saksbehandling.Arbeidsnotat
import no.nav.dagpenger.saksbehandling.Arbeidsnotatversjon
import no.nav.dagpenger.saksbehandling.Emneknagg.AvbrytBehandling
import no.nav.dagpenger.saksbehandling.Emneknagg.PåVent
import no.nav.dagpenger.saksbehandling.FjernOppgaveAnsvarÅrsak
import no.nav.dagpenger.saksbehandling.KvalitetskontrollÅrsak
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.IKKE_RELEVANT
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.JA
import no.nav.dagpenger.saksbehandling.Oppgave.KontrollertBrev.NEI
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.DP_SAK
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.GOSYS
import no.nav.dagpenger.saksbehandling.Oppgave.MeldingOmVedtakKilde.INGEN
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.ReturnerTilSaksbehandlingÅrsak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandler
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandlerEllerLes
import no.nav.dagpenger.saksbehandling.api.models.ArbeidsnotatDTO
import no.nav.dagpenger.saksbehandling.api.models.ArbeidsnotatRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.ArbeidsnotatversjonDTO
import no.nav.dagpenger.saksbehandling.api.models.AvbrytOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.AvbrytOppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.HttpProblemDTO
import no.nav.dagpenger.saksbehandling.api.models.KontrollertBrevDTO
import no.nav.dagpenger.saksbehandling.api.models.KontrollertBrevRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.KvalitetskontrollAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.KvalitetskontrollDTO
import no.nav.dagpenger.saksbehandling.api.models.LagreNotatResponseDTO
import no.nav.dagpenger.saksbehandling.api.models.LeggTilbakeAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.LeggTilbakeOppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.MeldingOmVedtakKildeDTO
import no.nav.dagpenger.saksbehandling.api.models.MeldingOmVedtakKildeRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.NesteOppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.NotatRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveIdDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktResultatDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonIdDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonIdentDTO
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.ANNET
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.AVVIK_I_HJEMMEL_RIKTIG_UTFALL
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.FASTSATT_VANLIG_ARBEIDSTID
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.FEIL_BRUK_AV_FAGSYSTEM
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.FEIL_UTFALL
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.IKKE_OPPRETTHOLDT_MELDEPLIKT
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.IKKE_REGISTRERT_SOM_ARBEIDSSØKER
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.LOVVALGSVURDERING
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.MANGEL_ELLER_UKORREKT_TEKST
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.MANGLENDE_BEGRUNNET_AVKLARING
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.PRØVINGSDATO
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.SANKSJONSVURDERING
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingAarsakDTO.VURDERING_AV_REGISTRERTE_MELDEKORT
import no.nav.dagpenger.saksbehandling.api.models.ReturnerTilSaksbehandlingDTO
import no.nav.dagpenger.saksbehandling.api.models.TildeltOppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.UtsettOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.UtsettOppgaveDTO
import no.nav.dagpenger.saksbehandling.audit.Auditlogg
import no.nav.dagpenger.saksbehandling.db.oppgave.Søkefilter
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NesteOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.jwt.ApplicationCallParser
import no.nav.dagpenger.saksbehandling.jwt.jwt
import no.nav.dagpenger.saksbehandling.jwt.navIdent
import java.net.URI
import java.util.UUID

private val logger = KotlinLogging.logger { }
private val sikkerlogger = KotlinLogging.logger("tjenestekall")

internal fun Route.oppgaveApi(
    oppgaveMediator: OppgaveMediator,
    personMediator: PersonMediator,
    oppgaveDTOMapper: OppgaveDTOMapper,
    applicationCallParser: ApplicationCallParser,
    auditlogg: Auditlogg,
) {
    route("person/") {
        authenticateSaksbehandlerEllerLes {
            post("personId") {
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val personIdentDTO: PersonIdentDTO = call.receive<PersonIdentDTO>()
                val personIdDTO =
                    PersonIdDTO(
                        id =
                            personMediator
                                .hentPerson(
                                    ident = personIdentDTO.ident,
                                    saksbehandler = saksbehandler,
                                ).id,
                    )
                call.respond(status = HttpStatusCode.OK, personIdDTO)
            }
            post("oppgaver") {
                val personIdentDTO: PersonIdentDTO = call.receive<PersonIdentDTO>()
                val oppgaveOversiktDTOS: List<OppgaveOversiktDTO> =
                    oppgaveMediator
                        .finnOppgaverFor(
                            personIdentDTO.ident,
                        ).tilOppgaveOversiktDTOListe()
                auditlogg.les("Søkte oppgaver for person", personIdentDTO.ident, call.navIdent())
                call.respond(status = HttpStatusCode.OK, oppgaveOversiktDTOS)
            }
            get("{personId}") {
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val personId: UUID = call.finnUUID("personId")
                sikkerlogger.info { "Søker etter person med UUID i url: $personId" }
                val person = personMediator.hentPerson(personId = personId, saksbehandler = saksbehandler)
                val oppgaver = oppgaveMediator.finnOppgaverFor(person.ident, antall = null)
                val personOversiktDTO = oppgaveDTOMapper.lagPersonOversiktDTO(person, oppgaver)
                auditlogg.les("Så personoversikt", person.ident, call.navIdent())
                call.respond(status = HttpStatusCode.OK, personOversiktDTO)
            }
        }
    }

    route("oppgave") {
        authenticateSaksbehandlerEllerLes {
            get {
                val søkefilter = Søkefilter.fra(call.request.queryParameters, call.navIdent())
                sikkerlogger.info {
                    "Henter alle oppgaver med følgende søkefilter: $søkefilter"
                }
                val oppgaveOversiktResultatDTO: OppgaveOversiktResultatDTO =
                    oppgaveMediator.søk(søkefilter).tilOppgaveOversiktResultatDTO()
                call.respond(status = HttpStatusCode.OK, oppgaveOversiktResultatDTO)
            }
            get("{oppgaveId}") {
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val oppgaveId = call.finnUUID("oppgaveId")
                withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                    val (oppgave, arbeidsnotat) = oppgaveMediator.hentOppgaveMedArbeidsnotat(oppgaveId, saksbehandler)
                    auditlogg.les(
                        melding = "Så på oppgave med id $oppgaveId",
                        ident = oppgave.personIdent(),
                        saksbehandler = saksbehandler.navIdent,
                    )
                    call.svarMedOppgave(oppgaveDTOMapper.lagOppgaveDTO(oppgave), arbeidsnotat)
                }
            }
        }
        authenticateSaksbehandler {
            put("neste") {
                val dto = call.receive<NesteOppgaveDTO>()
                val saksbehandler = applicationCallParser.saksbehandler(call = call)
                sikkerlogger.info {
                    "Henter neste oppgave for saksbehandler ${saksbehandler.navIdent} med " +
                        "queryparams: ${dto.queryParams}"
                }
                val oppgave =
                    oppgaveMediator.tildelOgHentNesteOppgave(
                        nesteOppgaveHendelse =
                            NesteOppgaveHendelse(
                                ansvarligIdent = saksbehandler.navIdent,
                                utførtAv = saksbehandler,
                            ),
                        queryString = dto.queryParams,
                    )
                when (oppgave) {
                    null -> {
                        call.respond(
                            status = HttpStatusCode.NotFound,
                            message =
                                HttpProblemDTO(
                                    title = "Ingen oppgave funnet",
                                    status = 404,
                                    instance = call.request.path(),
                                    detail = "Ingen oppgave funnet for søket",
                                    type =
                                        URI
                                            .create("dagpenger.nav.no/saksbehandling:problem:ingen-oppgave-funnet")
                                            .toString(),
                                ),
                        )
                    }

                    else -> {
                        auditlogg.les(
                            melding = "Hentet neste oppgave (id ${oppgave.oppgaveId})",
                            ident = oppgave.personIdent(),
                            saksbehandler = saksbehandler.navIdent,
                        )
                        call.respond(HttpStatusCode.OK, oppgaveDTOMapper.lagOppgaveDTO(oppgave))
                    }
                }
            }
            route("{oppgaveId}") {
                put("arbeidsnotat") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val request = call.mottaArbeidsnotat()
                    val versjon =
                        oppgaveMediator.lagreArbeidsnotat(
                            oppgaveId,
                            saksbehandler,
                            request.forventetVersjon,
                            request.tekst,
                        )
                    call.response.header(HttpHeaders.CacheControl, "no-store")
                    call.respond(versjon.tilDTO())
                }
                put("kontrollert-brev") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val saksbehandler = applicationCallParser.saksbehandler(call)

                        val kontrollert =
                            try {
                                call.receive<KontrollertBrevRequestDTO>().kontrollert
                            } catch (t: Throwable) {
                                logger.warn { "Kunne ikke lese om beslutter har kontrollert fra request body" }
                                sikkerlogger.warn {
                                    "Kunne ikke lese om beslutter har kontrollert fra request body. Feilmelding: ${t.message}"
                                }
                                throw IllegalArgumentException(t)
                            }
                        val kontrollertBrev =
                            when (kontrollert) {
                                KontrollertBrevDTO.JA -> JA
                                KontrollertBrevDTO.NEI -> NEI
                                KontrollertBrevDTO.IKKE_RELEVANT -> IKKE_RELEVANT
                            }
                        oppgaveMediator.lagreKontrollertBrev(
                            oppgaveId = oppgaveId,
                            kontrollertBrev = kontrollertBrev,
                            saksbehandler = saksbehandler,
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("melding-om-vedtak-kilde") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val saksbehandler = applicationCallParser.saksbehandler(call)

                        val meldingOmVedtakKildeRequestDTO =
                            try {
                                call.receive<MeldingOmVedtakKildeRequestDTO>().meldingOmVedtakKilde
                            } catch (t: Throwable) {
                                logger.warn {
                                    "Kunne ikke lese kilde for melding om vedtak fra request body, " +
                                        "bruker DP_SAK som default"
                                }
                                sikkerlogger.warn {
                                    "Kunne ikke lese kilde for melding om vedtak fra request body, " +
                                        "bruker DP_SAK som default. Feilmelding: ${t.message}"
                                }
                                MeldingOmVedtakKildeDTO.DP_SAK
                            }
                        val meldingOmVedtakKilde =
                            when (meldingOmVedtakKildeRequestDTO) {
                                MeldingOmVedtakKildeDTO.DP_SAK -> DP_SAK
                                MeldingOmVedtakKildeDTO.GOSYS -> GOSYS
                                MeldingOmVedtakKildeDTO.INGEN -> INGEN
                                null -> DP_SAK
                            }
                        oppgaveMediator.endreMeldingOmVedtakKilde(
                            oppgaveId = oppgaveId,
                            meldingOmVedtakKilde = meldingOmVedtakKilde,
                            saksbehandler = saksbehandler,
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("notat") {
                    val notat = call.receive<NotatRequestDTO>()
                    val oppgaveId = call.finnUUID("oppgaveId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val sistEndretTidspunkt =
                            oppgaveMediator.lagreNotat(
                                NotatHendelse(
                                    oppgaveId = oppgaveId,
                                    tekst = notat.tekst,
                                    utførtAv = saksbehandler,
                                ),
                            )
                        call.respond(
                            status = HttpStatusCode.OK,
                            message = LagreNotatResponseDTO(sistEndretTidspunkt = sistEndretTidspunkt),
                        )
                    }
                }
                delete("notat") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)

                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val sistEndretTidspunkt =
                            oppgaveMediator.slettNotat(
                                SlettNotatHendelse(
                                    oppgaveId = oppgaveId,
                                    utførtAv = saksbehandler,
                                ),
                            )

                        call.respond(
                            status = HttpStatusCode.OK,
                            message = LagreNotatResponseDTO(sistEndretTidspunkt = sistEndretTidspunkt),
                        )
                    }
                }
                put("tildel") {
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val oppgaveAnsvarHendelse = call.settOppgaveAnsvarHendelse(saksbehandler)
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val tildeltOppgave: TildeltOppgaveDTO =
                            oppgaveMediator
                                .tildelOppgave(
                                    oppgaveAnsvarHendelse,
                                ).tilTildeltOppgaveDTO()
                        call.respond(
                            status = HttpStatusCode.OK,
                            message = tildeltOppgave,
                        )
                    }
                }
                put("utsett") {
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val utsettOppgaveHendelse = call.utsettOppgaveHendelse(saksbehandler)
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        logger.info { "Utsetter oppgave: $utsettOppgaveHendelse" }
                        oppgaveMediator.utsettOppgave(utsettOppgaveHendelse)
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("legg-tilbake") {
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val oppgaveId = call.finnUUID("oppgaveId")
                    val leggTilbakeOppgave = call.receive<LeggTilbakeOppgaveDTO>()
                    val oppgaveAnsvarHendelse =
                        FjernOppgaveAnsvarHendelse(
                            oppgaveId = oppgaveId,
                            årsak = leggTilbakeOppgave.aarsak.tilFjernOppgaveAnsvarÅrsak(),
                            utførtAv = saksbehandler,
                        )
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val mottakerIdent = leggTilbakeOppgave.mottakerIdent
                        if (mottakerIdent == null) {
                            oppgaveMediator.fristillOppgave(oppgaveAnsvarHendelse)
                        } else {
                            oppgaveMediator.overførOppgave(oppgaveAnsvarHendelse, mottakerIdent)
                        }
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("send-til-kontroll") {
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val saksbehandlerToken = call.request.jwt()
                    val sendTilKontrollHendelse = call.sendTilKontrollHendelse(saksbehandler)
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        logger.info { "Sender oppgave til kontroll: $sendTilKontrollHendelse" }
                        oppgaveMediator.sendTilKontroll(sendTilKontrollHendelse, saksbehandlerToken)
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("returner-til-saksbehandler") {
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val saksbehandlerToken = call.request.jwt()
                    val oppgaveId = call.finnUUID("oppgaveId")
                    val årsak = call.receive<ReturnerTilSaksbehandlingDTO>().aarsak
                    val returnerTilSaksbehandlingHendelse =
                        ReturnerTilSaksbehandlingHendelse(
                            oppgaveId = oppgaveId,
                            årsak = årsak.tilReturnerTilSaksbehandlingÅrsak(),
                            utførtAv = saksbehandler,
                        )
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        logger.info { "Sender oppgave tilbake til saksbehandler: $returnerTilSaksbehandlingHendelse" }
                        oppgaveMediator.returnerTilSaksbehandling(
                            returnerTilSaksbehandlingHendelse,
                            saksbehandlerToken,
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("avbryt") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val saksbehandler = applicationCallParser.saksbehandler(call)
                        val avbrytOppgaveHendelse = call.avbrytOppgaveHendelse(saksbehandler = saksbehandler)
                        oppgaveMediator.avbryt(
                            avbrytOppgaveHendelse = avbrytOppgaveHendelse,
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
                put("ferdigstill") {
                    val oppgaveId = call.finnUUID("oppgaveId")
                    withLoggingContext("oppgaveId" to oppgaveId.toString()) {
                        val saksbehandler = applicationCallParser.saksbehandler(call)
                        val saksbehandlerToken = call.request.jwt()
                        oppgaveMediator.ferdigstillOppgave(
                            oppgaveId = oppgaveId,
                            saksbehandler = saksbehandler,
                            saksbehandlerToken = saksbehandlerToken,
                        )
                        call.respond(HttpStatusCode.NoContent)
                    }
                }
            }
        }
    }

    route("behandling/") {
        authenticateSaksbehandlerEllerLes {
            get("{behandlingId}/oppgave") {
                val behandlingId = call.finnUUID("behandlingId")
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val (oppgave, arbeidsnotat) =
                    oppgaveMediator.hentOppgaveMedArbeidsnotatForBehandling(behandlingId, saksbehandler)
                auditlogg.les(
                    melding = "Så på oppgave for behandlingId $behandlingId",
                    ident = oppgave.personIdent(),
                    saksbehandler = saksbehandler.navIdent,
                )
                call.svarMedOppgave(oppgaveDTOMapper.lagOppgaveDTO(oppgave), arbeidsnotat)
            }
            get("{behandlingId}/oppgaveId") {
                val behandlingId = call.finnUUID("behandlingId")
                when (val oppgaveId: UUID? = oppgaveMediator.hentOppgaveIdFor(behandlingId = behandlingId)) {
                    null -> {
                        call.respond(
                            status = HttpStatusCode.NotFound,
                            message =
                                HttpProblemDTO(
                                    title = "Ingen oppgaveId funnet",
                                    status = 404,
                                    instance = call.request.path(),
                                    detail = "Ingen oppgaveId funnet for behandlingId: $behandlingId",
                                    type =
                                        URI
                                            .create("dagpenger.nav.no/saksbehandling:problem:ingen-oppgaveId-funnet")
                                            .toString(),
                                ),
                        )
                    }

                    else -> {
                        call.respond(
                            status = HttpStatusCode.OK,
                            message = OppgaveIdDTO(oppgaveId = oppgaveId),
                        )
                    }
                }
            }
        }
    }
}

private suspend fun ApplicationCall.svarMedOppgave(
    oppgaveDTO: OppgaveDTO,
    arbeidsnotat: Arbeidsnotat?,
) {
    if (arbeidsnotat == null) {
        respond(HttpStatusCode.OK, oppgaveDTO)
        return
    }
    response.header(HttpHeaders.CacheControl, "no-store")
    respond(
        HttpStatusCode.OK,
        oppgaveDTO.copy(
            arbeidsnotat =
                ArbeidsnotatDTO(
                    kanRedigeres = arbeidsnotat.kanRedigeres,
                    gjeldendeVersjon = arbeidsnotat.gjeldendeVersjon?.tilDTO(),
                ),
        ),
    )
}

private fun LeggTilbakeAarsakDTO.tilFjernOppgaveAnsvarÅrsak(): FjernOppgaveAnsvarÅrsak =
    when (this) {
        LeggTilbakeAarsakDTO.MANGLER_KOMPETANSE -> FjernOppgaveAnsvarÅrsak.MANGLER_KOMPETANSE
        LeggTilbakeAarsakDTO.INHABILITET -> FjernOppgaveAnsvarÅrsak.INHABILITET
        LeggTilbakeAarsakDTO.FRAVÆR -> FjernOppgaveAnsvarÅrsak.FRAVÆR
        LeggTilbakeAarsakDTO.KONTROLL_AV_KLAGE -> FjernOppgaveAnsvarÅrsak.KONTROLL_AV_KLAGE
        LeggTilbakeAarsakDTO.ANNET -> FjernOppgaveAnsvarÅrsak.ANNET
    }

private suspend fun ApplicationCall.avbrytOppgaveHendelse(saksbehandler: Saksbehandler): AvbrytOppgaveHendelse {
    val avbrytOppgaveDTO = this.receive<AvbrytOppgaveDTO>()
    return AvbrytOppgaveHendelse(
        oppgaveId = this.finnUUID("oppgaveId"),
        navIdent = saksbehandler.navIdent,
        utførtAv = saksbehandler,
        årsak =
            when (avbrytOppgaveDTO.aarsak) {
                AvbrytOppgaveAarsakDTO.BEHANDLES_I_ARENA -> AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA
                AvbrytOppgaveAarsakDTO.FLERE_SØKNADER -> AvbrytBehandling.AVBRUTT_FLERE_SØKNADER
                AvbrytOppgaveAarsakDTO.TRUKKET_SØKNAD -> AvbrytBehandling.AVBRUTT_TRUKKET_SØKNAD
                AvbrytOppgaveAarsakDTO.INGEN_BEHANDLING -> AvbrytBehandling.AVBRUTT_INGEN_BEHANDLING
                AvbrytOppgaveAarsakDTO.ANNET -> AvbrytBehandling.AVBRUTT_ANNET
            },
    )
}

private suspend fun ApplicationCall.sendTilKontrollHendelse(saksbehandler: Saksbehandler): SendTilKontrollHendelse {
    val kvalitetskontrollDTO: KvalitetskontrollDTO = this.receive<KvalitetskontrollDTO>()
    return SendTilKontrollHendelse(
        oppgaveId = this.finnUUID("oppgaveId"),
        utførtAv = saksbehandler,
        årsak =
            when (kvalitetskontrollDTO.aarsak) {
                KvalitetskontrollAarsakDTO.OPPLÆRING -> KvalitetskontrollÅrsak.OPPLÆRING
                KvalitetskontrollAarsakDTO.INNGRIPENDE_FOR_BRUKER -> KvalitetskontrollÅrsak.INNGRIPENDE_FOR_BRUKER
                KvalitetskontrollAarsakDTO.KOMPLISERT_VURDERING -> KvalitetskontrollÅrsak.KOMPLISERT_VURDERING
                KvalitetskontrollAarsakDTO.SKJØNNSMESSIG_VURDERING -> KvalitetskontrollÅrsak.SKJØNNSMESSIG_VURDERING
                KvalitetskontrollAarsakDTO.ANNET -> KvalitetskontrollÅrsak.ANNET
                KvalitetskontrollAarsakDTO.TOTRINNSKONTROLL -> KvalitetskontrollÅrsak.TOTRINNSKONTROLL
            },
    )
}

private suspend fun ApplicationCall.utsettOppgaveHendelse(saksbehandler: Saksbehandler): UtsettOppgaveHendelse {
    val utsettOppgaveDto = this.receive<UtsettOppgaveDTO>()
    return UtsettOppgaveHendelse(
        oppgaveId = this.finnUUID("oppgaveId"),
        navIdent = saksbehandler.navIdent,
        utsattTil = utsettOppgaveDto.utsettTilDato,
        beholdOppgave = utsettOppgaveDto.beholdOppgave,
        utførtAv = saksbehandler,
        årsak =
            when (utsettOppgaveDto.aarsak) {
                UtsettOppgaveAarsakDTO.AVVENT_SVAR -> PåVent.AVVENT_SVAR
                UtsettOppgaveAarsakDTO.AVVENT_MELDEKORT -> PåVent.AVVENT_MELDEKORT
                UtsettOppgaveAarsakDTO.AVVENT_DOKUMENTASJON -> PåVent.AVVENT_DOKUMENTASJON
                UtsettOppgaveAarsakDTO.AVVENT_PERMITTERINGSÅRSAK -> PåVent.AVVENT_PERMITTERINGSÅRSAK
                UtsettOppgaveAarsakDTO.AVVENT_RAPPORTERINGSFRIST -> PåVent.AVVENT_RAPPORTERINGSFRIST
                UtsettOppgaveAarsakDTO.AVVENT_SVAR_PÅ_FORESPØRSEL -> PåVent.AVVENT_SVAR_PÅ_FORESPØRSEL
                UtsettOppgaveAarsakDTO.SØKT_FOR_TIDLIG -> PåVent.AVVENT_SØKT_FOR_TIDLIG
                UtsettOppgaveAarsakDTO.MANGLENDE_FUNKSJONALITET -> PåVent.MANGLENDE_FUNKSJONALITET
                UtsettOppgaveAarsakDTO.ANNET -> PåVent.AVVENT_ANNET
            },
    )
}

private fun ApplicationCall.settOppgaveAnsvarHendelse(saksbehandler: Saksbehandler): SettOppgaveAnsvarHendelse =
    SettOppgaveAnsvarHendelse(
        oppgaveId = this.finnUUID("oppgaveId"),
        ansvarligIdent = saksbehandler.navIdent,
        utførtAv = saksbehandler,
    )

private fun ReturnerTilSaksbehandlingAarsakDTO.tilReturnerTilSaksbehandlingÅrsak(): ReturnerTilSaksbehandlingÅrsak =
    when (this) {
        PRØVINGSDATO -> ReturnerTilSaksbehandlingÅrsak.PRØVINGSDATO
        FASTSATT_VANLIG_ARBEIDSTID -> ReturnerTilSaksbehandlingÅrsak.FASTSATT_VANLIG_ARBEIDSTID
        SANKSJONSVURDERING -> ReturnerTilSaksbehandlingÅrsak.SANKSJONSVURDERING
        IKKE_REGISTRERT_SOM_ARBEIDSSØKER -> ReturnerTilSaksbehandlingÅrsak.IKKE_REGISTRERT_SOM_ARBEIDSSØKER
        IKKE_OPPRETTHOLDT_MELDEPLIKT -> ReturnerTilSaksbehandlingÅrsak.IKKE_OPPRETTHOLDT_MELDEPLIKT
        LOVVALGSVURDERING -> ReturnerTilSaksbehandlingÅrsak.LOVVALGSVURDERING
        VURDERING_AV_REGISTRERTE_MELDEKORT -> ReturnerTilSaksbehandlingÅrsak.VURDERING_AV_REGISTRERTE_MELDEKORT
        FEIL_BRUK_AV_FAGSYSTEM -> ReturnerTilSaksbehandlingÅrsak.FEIL_BRUK_AV_FAGSYSTEM
        MANGLENDE_BEGRUNNET_AVKLARING -> ReturnerTilSaksbehandlingÅrsak.MANGLENDE_BEGRUNNET_AVKLARING
        MANGEL_ELLER_UKORREKT_TEKST -> ReturnerTilSaksbehandlingÅrsak.MANGEL_ELLER_UKORREKT_TEKST
        FEIL_UTFALL -> ReturnerTilSaksbehandlingÅrsak.FEIL_UTFALL
        AVVIK_I_HJEMMEL_RIKTIG_UTFALL -> ReturnerTilSaksbehandlingÅrsak.AVVIK_I_HJEMMEL_RIKTIG_UTFALL
        ANNET -> ReturnerTilSaksbehandlingÅrsak.ANNET
    }

class InternDataException(
    message: String,
) : RuntimeException(message)

internal fun ApplicationCall.finnUUID(pathParam: String): UUID =
    parameters[pathParam]?.let {
        UUID.fromString(it)
    } ?: throw IllegalArgumentException("Kunne ikke finne $pathParam i path")

private suspend fun ApplicationCall.mottaArbeidsnotat(): ArbeidsnotatRequestDTO =
    try {
        receive<ArbeidsnotatRequestDTO>()
    } catch (_: ContentConvertException) {
        throw IllegalArgumentException("Ugyldig forespørsel for arbeidsnotatet")
    } catch (_: ContentTransformationException) {
        throw IllegalArgumentException("Ugyldig forespørsel for arbeidsnotatet")
    } catch (_: BadRequestException) {
        throw IllegalArgumentException("Ugyldig forespørsel for arbeidsnotatet")
    }

private fun Arbeidsnotatversjon.tilDTO() =
    ArbeidsnotatversjonDTO(
        versjon = versjon,
        tekst = tekst,
        opprettetAv = opprettetAv,
        opprettet = opprettet,
    )
