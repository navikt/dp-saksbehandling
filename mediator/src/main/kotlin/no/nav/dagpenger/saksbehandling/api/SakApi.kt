package no.nav.dagpenger.saksbehandling.api

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandler
import no.nav.dagpenger.saksbehandling.api.auth.authenticateSaksbehandlerEllerLes
import no.nav.dagpenger.saksbehandling.api.models.PersonIdentDTO
import no.nav.dagpenger.saksbehandling.api.models.TynnSakDTO
import no.nav.dagpenger.saksbehandling.audit.Auditlogg
import no.nav.dagpenger.saksbehandling.jwt.ApplicationCallParser
import no.nav.dagpenger.saksbehandling.jwt.jwt
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import java.util.UUID

private val logger = KotlinLogging.logger { }

fun Route.sakApi(
    mediator: SakMediator,
    applicationCallParser: ApplicationCallParser,
    auditlogg: Auditlogg,
) {
    authenticate("azureAd-maskin") {
        route("behandling/{behandlingId}/sakId") {
            get {
                val behandlingId = call.behandlingId()
                mediator.hentDagpengerSakIdForBehandlingId(behandlingId)
                call.respondText { mediator.hentDagpengerSakIdForBehandlingId(behandlingId).toString() }
            }
        }
        post("person/siste-dagpenger-sak") {
            val personIdent = call.receive<PersonIdentDTO>()
            val sakId = mediator.finnSisteDagpengeSakId(personIdent.ident)
            if (sakId != null) {
                call.respondText { sakId.toString() }
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }
    authenticateSaksbehandlerEllerLes {
        post("person/sak-liste") {
            val personIdent = call.receive<PersonIdentDTO>()
            val tynnSakDTOS =
                mediator.finnSakHistorikk(ident = personIdent.ident)?.alleSaker()?.map {
                    TynnSakDTO(
                        sakId = it.sakId,
                        opprettetDato = it.opprettet,
                    )
                }
            if (tynnSakDTOS != null) {
                call.respond(HttpStatusCode.OK, tynnSakDTOS)
            } else {
                call.respond(HttpStatusCode.NotFound)
            }
        }
    }

    authenticateSaksbehandler {
        route("behandling/{behandlingId}/flytt-til-ny-sak") {
            post {
                val personIdent = call.receive<PersonIdentDTO>()
                val behandlingId = call.behandlingId()
                val saksbehandlerToken = call.request.jwt()
                val saksbehandler = applicationCallParser.saksbehandler(call)
                mediator.flyttBehandlingTilNySak(
                    behandlingId = behandlingId,
                    saksbehandlerToken = saksbehandlerToken,
                )
                auditlogg.oppdater(
                    melding = "Flyttet behandling $behandlingId til ny sak",
                    ident = personIdent.ident,
                    saksbehandler = saksbehandler.navIdent,
                )
                call.respond(HttpStatusCode.Created)
            }
        }
    }
}

private fun ApplicationCall.behandlingId(): UUID =
    this.parameters["behandlingId"]?.let {
        runCatching {
            UUID.fromString(it)
        }.onFailure { t ->
            logger.error(t) { "Kunne ikke parse behandlingId: $it" }
        }.getOrThrow()
    } ?: throw IllegalArgumentException("BehandlingId mangler i path")
