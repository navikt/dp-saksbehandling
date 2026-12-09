package no.nav.dagpenger.saksbehandling.mottak

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers.asLocalDate
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import io.micrometer.core.instrument.MeterRegistry
import no.nav.dagpenger.saksbehandling.Emneknagg
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.serder.asUUID

internal class MeldekortPeriodeLøsningMottak(
    rapidsConnection: RapidsConnection,
    private val oppgaveMediator: OppgaveMediator,
) : River.PacketListener {
    companion object {
        const val BEHOV_NAME = "MeldekortPeriode"
        private val logger = KotlinLogging.logger {}
        private val sikkerlogger = KotlinLogging.logger("tjenestekall")
        private val behov = listOf(BEHOV_NAME)
        val rapidFilter: River.() -> Unit = {
            precondition {
                it.requireValue("@event_name", "behov")
                it.requireAllOrAny(key = "@behov", values = behov)
                it.requireValue("@final", true)
            }
            validate { it.requireKey("@løsning") }
            validate { it.requireKey("oppgaveId") }
            validate { it.requireKey("behandlingId") }
            validate { it.requireKey("meldekortId") }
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
        runCatching {
            val oppgaveId = packet["oppgaveId"].asUUID()
            val behandlingId = packet["behandlingId"].asUUID()
            val meldekortId = packet["meldekortId"].asString()

            withLoggingContext(
                "oppgaveId" to oppgaveId.toString(),
                "behandlingId" to behandlingId.toString(),
                "meldekortId" to meldekortId,
            ) {
                val fraOgMed = packet["@løsning"][BEHOV_NAME]["periode"]["fraOgMed"].asLocalDate()
                val emneknagg = Emneknagg.Meldeperiode(fraOgMed).visningsnavn
                oppgaveMediator.leggTilEmneknagger(oppgaveId, setOf(emneknagg)).also {
                    logger.info { "Legger til emneknagg: $emneknagg" }
                }
            }
        }.onFailure {
            logger.error(it) { "Feil ved mottak av meldekortperiode melding. Se sikkerlogg for pakke detaljer." }
            sikkerlogger.error(it) { "Feil ved mottak av meldekortperiode melding. Message: ${packet.toJson()}" }
        }
    }
}
