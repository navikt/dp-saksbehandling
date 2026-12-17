package no.nav.dagpenger.saksbehandling.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandler
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandlerEllerLes
import no.nav.dagpenger.saksbehandling.api.models.BehandlingTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlingVariantDTO
import no.nav.dagpenger.saksbehandling.api.models.FerdigstillInnsendingRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.InnsendingDTO
import no.nav.dagpenger.saksbehandling.api.models.InnsendingOpprettetResponseDTO
import no.nav.dagpenger.saksbehandling.api.models.OpprettInnsendingRequestDTO
import no.nav.dagpenger.saksbehandling.api.models.TynnBehandlingDTO
import no.nav.dagpenger.saksbehandling.api.models.TynnSakDTO
import no.nav.dagpenger.saksbehandling.audit.Auditlogg
import no.nav.dagpenger.saksbehandling.hendelser.FerdigstillInnsendingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.innsending.Aksjon
import no.nav.dagpenger.saksbehandling.innsending.Aksjon.Avslutt
import no.nav.dagpenger.saksbehandling.innsending.Innsending
import no.nav.dagpenger.saksbehandling.innsending.InnsendingMediator
import no.nav.dagpenger.saksbehandling.jwt.ApplicationCallParser
import no.nav.dagpenger.saksbehandling.jwt.jwt
import java.util.UUID

fun Route.innsendingApi(
    mediator: InnsendingMediator,
    applicationCallParser: ApplicationCallParser,
    auditlogg: Auditlogg,
) {
    route("/innsending/opprett") {
        authenticateSaksbehandler {
            post {
                val saksbehandler = applicationCallParser.saksbehandler(call)
                val request = call.receive<OpprettInnsendingRequestDTO>()
                val saksbehandlerToken = call.request.jwt()
                val innsending =
                    mediator
                        .opprettManuelt(
                            journalpostId = request.journalpostId,
                            ident = request.ident,
                            sakId = request.sakId,
                            kategori = Kategori.valueOf(request.kategori.name),
                            saksbehandler = saksbehandler,
                            saksbehandlerToken = saksbehandlerToken,
                        )

                auditlogg.opprett(
                    melding = "Opprettet innsending manuelt med id ${innsending.innsendingId}",
                    ident = innsending.person.ident,
                    saksbehandler = saksbehandler.navIdent,
                )
                call.respond(
                    status = HttpStatusCode.Created,
                    message =
                        InnsendingOpprettetResponseDTO(
                            innsendingId = innsending.innsendingId,
                        ),
                )
            }
        }
    }
    route("innsending/{behandlingId}") {
        authenticateSaksbehandlerEllerLes {
            get {
                val saksbehandler = applicationCallParser.saksbehandler(call)
                mediator
                    .hentInnsending(
                        innsendingId = call.behandlingId(),
                        saksbehandler = saksbehandler,
                    ).let {
                        auditlogg.les(
                            melding = "Så på innsending med id ${it.innsendingId}",
                            ident = it.person.ident,
                            saksbehandler = saksbehandler.navIdent,
                        )
                        call.respond(
                            HttpStatusCode.OK,
                            it.tilInnsendingDTO(
                                mediator.hentAlleSaker(it.person.ident),
                            ),
                        )
                    }
            }
        }
        authenticateSaksbehandler {
            put("ferdigstill") {
                val behandlingId = call.behandlingId()

                call.receive<FerdigstillInnsendingRequestDTO>().let { requestDTO ->
                    val saksBehandlerToken = call.request.jwt()
                    val aksjon =
                        when (requestDTO.behandlingsvariant) {
                            null -> {
                                Avslutt(requestDTO.sakId)
                            }

                            BehandlingVariantDTO.RETT_TIL_DAGPENGER_MANUELL -> {
                                val valgtSakId = requestDTO.sakId
                                requireNotNull(valgtSakId)
                                Aksjon.OpprettManuellBehandling(
                                    saksbehandlerToken = saksBehandlerToken,
                                    valgtSakId = valgtSakId,
                                )
                            }

                            BehandlingVariantDTO.RETT_TIL_DAGPENGER_REVURDERING -> {
                                val valgtSakId = requestDTO.sakId
                                requireNotNull(valgtSakId)
                                Aksjon.OpprettRevurderingBehandling(
                                    saksbehandlerToken = saksBehandlerToken,
                                    valgtSakId = valgtSakId,
                                )
                            }

                            BehandlingVariantDTO.RETT_TIL_DAGPENGER_REVURDERING_ETTER_KLAGE -> {
                                throw IllegalArgumentException(
                                    "Behandlingsvariant RETT_TIL_DAGPENGER_REVURDERING_ETTER_KLAGE er ikke gyldig for innsending",
                                )
                            }

                            BehandlingVariantDTO.KLAGE -> {
                                val valgtSakId = requestDTO.sakId
                                requireNotNull(valgtSakId)
                                Aksjon.OpprettKlage(valgtSakId)
                            }

                            BehandlingVariantDTO.OPPFOLGING -> {
                                val nyOppgave =
                                    requireNotNull(requestDTO.nyOppgave) {
                                        "nyOppgave må være satt ved behandlingsvariant OPPFOLGING"
                                    }
                                Aksjon.OpprettOppfølging(
                                    valgtSakId = requestDTO.sakId,
                                    tittel = nyOppgave.tittel,
                                    beskrivelse = nyOppgave.beskrivelse ?: "",
                                    aarsak = nyOppgave.aarsak,
                                    frist = nyOppgave.frist,
                                    beholdOppgaven = nyOppgave.beholdOppgaven,
                                )
                            }
                        }
                    mediator.ferdigstill(
                        hendelse =
                            FerdigstillInnsendingHendelse(
                                innsendingId = behandlingId,
                                aksjon = aksjon,
                                vurdering = requestDTO.vurdering,
                                utførtAv = applicationCallParser.saksbehandler(call),
                            ),
                    )
                    call.respond(status = HttpStatusCode.NoContent, message = "Innsending ferdigstilt")
                }
            }
        }
    }
}

private fun Innsending.tilInnsendingDTO(lovligeSaker: List<Sak>): InnsendingDTO =
    InnsendingDTO(
        behandlingId = this.innsendingId,
        journalpostId = this.journalpostId,
        lovligeSaker =
            lovligeSaker.map {
                TynnSakDTO(
                    sakId = it.sakId,
                    opprettetDato = it.opprettet,
                )
            },
        sakId = this.valgtSakId(),
        vurdering = this.vurdering(),
        nyBehandling = this.toBehandling(),
    )

private fun Innsending.toBehandling(): TynnBehandlingDTO? =
    when (val resultat = this.innsendingResultat()) {
        is Innsending.InnsendingResultat.Klage -> {
            TynnBehandlingDTO(
                behandlingId = resultat.behandlingId,
                behandlingType = BehandlingTypeDTO.KLAGE,
            )
        }

        is Innsending.InnsendingResultat.RettTilDagpenger -> {
            TynnBehandlingDTO(
                behandlingId = resultat.behandlingId,
                behandlingType = BehandlingTypeDTO.RETT_TIL_DAGPENGER,
            )
        }

        is Innsending.InnsendingResultat.Oppfølging -> {
            TynnBehandlingDTO(
                behandlingId = resultat.behandlingId,
                behandlingType = BehandlingTypeDTO.OPPFØLGING,
            )
        }

        else -> {
            null
        }
    }

private fun ApplicationCall.behandlingId(): UUID = this.finnUUID("behandlingId")
