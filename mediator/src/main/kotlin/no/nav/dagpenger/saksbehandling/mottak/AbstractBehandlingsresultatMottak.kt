package no.nav.dagpenger.saksbehandling.mottak

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers.River
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import io.micrometer.core.instrument.MeterRegistry
import no.nav.dagpenger.saksbehandling.Applikasjon
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.UtsendingSak
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.serder.asUUID
import no.nav.dagpenger.saksbehandling.serder.uuidOrNull
import java.util.UUID

private val logger = KotlinLogging.logger {}
private val sikkerlogg = KotlinLogging.logger("tjenestekall")

internal abstract class AbstractBehandlingsresultatMottak(
    rapidsConnection: RapidsConnection,
) : River.PacketListener {
    init {
        logger.info { "Starter $mottakNavn" }
        River(rapidsConnection).apply(rapidFilter()).register(this)
    }

    fun rapidFilter(): River.() -> Unit =
        {
            precondition {
                it.requireAny("@event_name", requiredEventNames())
                val typer = requiredBehandletHendelseType()
                if (typer.isNotEmpty()) {
                    it.requireAny("behandletHendelse.type", typer)
                }
            }
            validate {
                it.requireKey("ident", "behandlingId", "behandletHendelse", "automatisk", "førteTil")
                it.interestedIn("rettighetsperioder", "behandletAv", "basertPå", "opplysninger")
                it.valideringsregler()
            }
        }

    protected open fun requiredEventNames(): List<String> = listOf("behandlingsresultat")

    protected open fun JsonMessage.valideringsregler() {
    }

    protected open fun requiredBehandletHendelseType(): List<String> = emptyList()

    protected abstract val mottakNavn: String

    protected abstract fun håndter(
        behandlingsresultat: Behandlingsresultat,
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry,
    )

    protected fun JsonMessage.vedtakFattetHendelse(
        sak: UtsendingSak?,
        behandlingsresultat: Behandlingsresultat,
    ): VedtakFattetHendelse {
        val ident = this["ident"].stringValue()

        return VedtakFattetHendelse(
            behandlingId = behandlingsresultat.behandlingId,
            behandletHendelseId = behandlingsresultat.behandletHendelseId,
            behandletHendelseType = behandlingsresultat.behandletHendelseType,
            ident = ident,
            sak = sak,
            automatiskBehandlet = behandlingsresultat.automatiskBehandlet,
            saksbehandlerIdent = behandlingsresultat.saksbehandlerIdent,
            beslutterIdent = behandlingsresultat.beslutterIdent,
            utførtAv =
                (behandlingsresultat.beslutterIdent ?: behandlingsresultat.saksbehandlerIdent)
                    ?.let { ident ->
                        Saksbehandler(
                            navIdent = ident,
                            grupper = emptySet(),
                            tilganger = emptySet(),
                        )
                    } ?: Applikasjon.DpBehandling,
        ).also { sikkerlogg.info { "VedtakFattetHendelse: $it" } }
    }

    override fun onPacket(
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry,
    ) {
        val behandlingsresultat = Behandlingsresultat(packet)
        withLoggingContext(
            "behandletHendelseId" to behandlingsresultat.behandletHendelseId,
            "behandlingId" to "${behandlingsresultat.behandlingId}",
        ) {
            logger.info { "Mottok behandlingsresultat hendelse i $mottakNavn" }
            sikkerlogg.info { "Mottok behandlingsresultat hendelse i $mottakNavn: $behandlingsresultat" }
            håndter(behandlingsresultat, packet, context, metadata, meterRegistry)
        }
    }
}

// todo flytt til en egen klasse
internal data class Behandlingsresultat(
    val behandlingId: UUID,
    val basertPåBehandlingId: UUID? = null,
    val behandletHendelseType: String,
    val behandletHendelseId: String,
    val rettighetsperioder: List<Rettighetsperiode>,
    val automatiskBehandlet: Boolean,
    val saksbehandlerIdent: String?,
    val beslutterIdent: String?,
    val førteTil: String,
    val satsForBarnetilleggEndret: Boolean = false,
) {
    constructor(packet: JsonMessage) : this(
        behandlingId = packet["behandlingId"].asUUID(),
        basertPåBehandlingId = packet["basertPå"].uuidOrNull(),
        behandletHendelseType = packet["behandletHendelse"]["type"].stringValue(),
        behandletHendelseId = packet["behandletHendelse"]["id"].stringValue(),
        automatiskBehandlet = packet["automatisk"].asBoolean(),
        saksbehandlerIdent =
            packet["behandletAv"]
                .takeIf { it.isArray }
                ?.values()
                ?.firstOrNull { entry ->
                    entry["rolle"].takeIf { !it.isMissingNode() && !it.isNull }?.stringValue() == "saksbehandler"
                }?.get("behandler")
                ?.get("ident")
                ?.takeIf { !it.isMissingNode() && !it.isNull }
                ?.stringValue(),
        beslutterIdent =
            packet["behandletAv"]
                .takeIf { it.isArray }
                ?.values()
                ?.firstOrNull { entry ->
                    entry["rolle"].takeIf { !it.isMissingNode() && !it.isNull }?.stringValue() == "beslutter"
                }?.get("behandler")
                ?.get("ident")
                ?.takeIf { !it.isMissingNode() && !it.isNull }
                ?.stringValue(),
        førteTil = packet["førteTil"].stringValue(),
        rettighetsperioder =
            packet["rettighetsperioder"]
                .takeIf { it.isArray }
                ?.values()
                ?.map {
                    Rettighetsperiode(
                        harRett = it["harRett"].asBoolean(),
                    )
                } ?: emptyList(),
        satsForBarnetilleggEndret =
            packet["opplysninger"]
                .find { opplysning ->
                    opplysning["opplysningTypeId"].asUUID() == UUID.fromString("0194881f-9428-74d5-b160-f63a4c61a23d")
                }?.let { opplysningNode ->
                    opplysningNode["perioder"].find { periode ->
                        periode["opprinnelse"].stringValue() == "Ny"
                    } != null
                } ?: false,
    )

    fun vedtakFattetINySak(): Boolean = behandletHendelseType == "Søknad" && basertPåBehandlingId == null && rettighetsperioder.isNotEmpty()

    data class Rettighetsperiode(
        val harRett: Boolean,
    )
}
