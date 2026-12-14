package no.nav.dagpenger.saksbehandling.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import no.nav.dagpenger.saksbehandling.Emneknagg
import no.nav.dagpenger.saksbehandling.KlageMediator
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandler
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandlerEllerLes
import no.nav.dagpenger.saksbehandling.api.models.AvbrytKlageAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.AvbrytKlageDTO
import no.nav.dagpenger.saksbehandling.api.models.FlyttKlageTilAnnenSakDTO
import no.nav.dagpenger.saksbehandling.api.models.OppdaterKlageOpplysningDTO
import no.nav.dagpenger.saksbehandling.api.models.OpprettKlageDTO
import no.nav.dagpenger.saksbehandling.audit.Auditlogg
import no.nav.dagpenger.saksbehandling.hendelser.AvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingFerdigstilt
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.ManuellKlageMottattHendelse
import no.nav.dagpenger.saksbehandling.jwt.ApplicationCallParser
import no.nav.dagpenger.saksbehandling.jwt.jwt

fun Route.klageApi(
    mediator: KlageMediator,
    klageDtoMapper: KlageDTOMapper,
    applicationCallParser: ApplicationCallParser,
    auditlogg: Auditlogg,
) {
    route("klage") {
        authenticateSaksbehandler {
            route("opprett-manuelt") {
                post {
                    val klage: OpprettKlageDTO =
                        call.receive<OpprettKlageDTO>().also {
                            it.valider()
                        }

                    val saksbehandler = applicationCallParser.saksbehandler(this.call)
                    mediator
                        .opprettManuellKlage(
                            manuellKlageMottattHendelse =
                                ManuellKlageMottattHendelse(
                                    ident = klage.personIdent.ident,
                                    sakId = klage.sakId,
                                    opprettet = klage.opprettet,
                                    journalpostId = klage.journalpostId,
                                    utførtAv = saksbehandler,
                                ),
                        ).let { oppgave ->
                            auditlogg.opprett(
                                melding = "Opprettet en klage manuelt i sak med id ${klage.sakId}",
                                ident = klage.personIdent.ident,
                                saksbehandler = saksbehandler.navIdent,
                            )
                            call.respond(HttpStatusCode.Created, oppgave.tilOppgaveOversiktDTO())
                        }
                }
            }
            route("{behandlingId}") {
                post("avbryt") {
                    val avbrytKlageDTO = call.receive<AvbrytKlageDTO>()
                    val avbruttHendelse =
                        AvbruttHendelse(
                            behandlingId = call.finnUUID("behandlingId"),
                            årsak = avbrytKlageDTO.tilAvbrytKlageÅrsak(),
                            utførtAv = applicationCallParser.saksbehandler(call),
                            notat = avbrytKlageDTO.notat,
                        )
                    val klageBehandling = mediator.avbrytKlage(avbruttHendelse)
                    auditlogg.oppdater(
                        melding =
                            "Avbrøt klagebehandling med id ${avbruttHendelse.behandlingId}, " +
                                "årsak ${avbruttHendelse.årsak}",
                        ident = klageBehandling.personIdent(),
                        saksbehandler = avbruttHendelse.utførtAv.navIdent,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
                put("flytt-til-annen-sak") {
                    val behandlingId = call.finnUUID("behandlingId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val valgtSakId = call.receive<FlyttKlageTilAnnenSakDTO>().sakId
                    mediator.flyttTilAnnenSak(
                        behandlingId = behandlingId,
                        valgtSakId = valgtSakId,
                        saksbehandler = saksbehandler,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
                put("ferdigstill") {
                    val behandlingId = call.finnUUID("behandlingId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val klageBehandling =
                        mediator.behandlingUtført(
                            klageBehandlingUtført =
                                KlageBehandlingUtført(
                                    behandlingId = behandlingId,
                                    utførtAv = saksbehandler,
                                ),
                            saksbehandlerToken = call.request.jwt(),
                        )
                    auditlogg.oppdater(
                        melding = "Ferdigstilte klagebehandling med id $behandlingId",
                        ident = klageBehandling.personIdent(),
                        saksbehandler = saksbehandler.navIdent,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
                put("ferdigstill-behandling") {
                    val behandlingId = call.finnUUID("behandlingId")
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val klageBehandling =
                        mediator.ferdigstillBehandling(
                            hendelse =
                                KlageBehandlingFerdigstilt(
                                    behandlingId = behandlingId,
                                    utførtAv = saksbehandler,
                                ),
                        )
                    auditlogg.oppdater(
                        melding = "Ferdigstilte klagebehandling med id $behandlingId (medhold/delvis medhold)",
                        ident = klageBehandling.personIdent(),
                        saksbehandler = saksbehandler.navIdent,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
                put("opplysning/{opplysningId}") {
                    val behandlingId = call.finnUUID("behandlingId")
                    val opplysningId = call.finnUUID("opplysningId")
                    val oppdaterKlageOpplysningDTO = call.receive<OppdaterKlageOpplysningDTO>()
                    val saksbehandler = applicationCallParser.saksbehandler(call)
                    val klageBehandling =
                        mediator.oppdaterKlageOpplysning(
                            behandlingId = behandlingId,
                            opplysningId = opplysningId,
                            verdi = klageDtoMapper.tilVerdi(oppdaterKlageOpplysningDTO),
                            saksbehandler = saksbehandler,
                        )
                    auditlogg.oppdater(
                        melding = "Oppdaterte klageopplysning med id $opplysningId",
                        ident = klageBehandling.personIdent(),
                        saksbehandler = saksbehandler.navIdent,
                    )
                    call.respond(HttpStatusCode.NoContent)
                }
            }
        }
        authenticateSaksbehandlerEllerLes {
            get("{behandlingId}") {
                val behandlingId = call.finnUUID("behandlingId")
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val klageBehandling =
                    mediator.hentKlageBehandling(
                        behandlingId = behandlingId,
                        saksbehandler = saksbehandler,
                    )
                auditlogg.les(
                    melding = "Så på klagebehandling med id ${klageBehandling.behandlingId}",
                    ident = klageBehandling.personIdent(),
                    saksbehandler = saksbehandler.navIdent,
                )
                val klageDTO =
                    klageDtoMapper.tilDto(
                        klageBehandling = klageBehandling,
                        saksbehandler = saksbehandler,
                    )
                call.respond(HttpStatusCode.OK, klageDTO)
            }
        }
    }
}

private fun OpprettKlageDTO.valider() {
    runCatching {
        this.journalpostId.toInt()
    }.onFailure {
        throw IllegalArgumentException("journalpostId:  ${this.journalpostId} er ikke en gyldig journalpostId. Må være et heltall")
    }
}

private fun AvbrytKlageDTO.tilAvbrytKlageÅrsak() =
    when (this.aarsak) {
        AvbrytKlageAarsakDTO.FLERE_KLAGER -> Emneknagg.AvbrytKlage.AVBRUTT_FLERE_KLAGER
        AvbrytKlageAarsakDTO.TRUKKET_KLAGE -> Emneknagg.AvbrytKlage.AVBRUTT_TRUKKET_KLAGE
        AvbrytKlageAarsakDTO.ANNET -> Emneknagg.AvbrytKlage.AVBRUTT_ANNET
    }
