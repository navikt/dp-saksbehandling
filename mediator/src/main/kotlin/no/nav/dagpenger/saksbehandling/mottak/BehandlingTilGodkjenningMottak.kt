package no.nav.dagpenger.saksbehandling.mottak

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import io.micrometer.core.instrument.MeterRegistry
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingTilGodkjenningHendelse
import no.nav.dagpenger.saksbehandling.serder.asUUID

internal class BehandlingTilGodkjenningMottak(
    rapidsConnection: RapidsConnection,
    private val oppgaveMediator: OppgaveMediator,
) : River.PacketListener {
    companion object {
        private val logger = KotlinLogging.logger {}
        val rapidFilter: River.() -> Unit = {
            precondition {
                it.requireValue("@event_name", "behandling_endret_tilstand")
                it.requireValue("gjeldendeTilstand", "TilGodkjenning")
            }
            validate {
                it.requireKey("ident", "behandlingId")
            }
        }
    }

    init {
        River(rapidsConnection).apply(rapidFilter).register(this)
    }

    override fun onPacket(
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry,
    ) {
        val behandlingId = packet["behandlingId"].asUUID()
        val ident = packet["ident"].stringValue()

        if (behandlingId.toString() in setOf("019ce207-0a3a-7607-9cb1-64515f4b4a77", "01a1a042-314e-773b-a773-919dc85e594f")) {
            logger.info { "Skipper behandlingId $behandlingId fra BehandlingTilGodkjenningMottak" }
            return
        }

        withLoggingContext("behandlingId" to "$behandlingId") {
            logger.info { "Mottok behandling_endret_tilstand TilGodkjenning hendelse" }
            oppgaveMediator.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = behandlingId,
                    ident = ident,
                ),
            )
        }
    }
}
