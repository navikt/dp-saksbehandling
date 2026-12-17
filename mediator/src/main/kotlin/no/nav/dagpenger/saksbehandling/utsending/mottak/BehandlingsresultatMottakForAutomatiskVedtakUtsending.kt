package no.nav.dagpenger.saksbehandling.utsending.mottak

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageContext
import com.github.navikt.tbd_libs.rapids_and_rivers_api.MessageMetadata
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.withLoggingContext
import io.micrometer.core.instrument.MeterRegistry
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.UtsendingSak
import no.nav.dagpenger.saksbehandling.db.sak.SakRepository
import no.nav.dagpenger.saksbehandling.mottak.AbstractBehandlingsresultatMottak
import no.nav.dagpenger.saksbehandling.mottak.Behandlingsresultat
import no.nav.dagpenger.saksbehandling.utsending.UtsendingMediator
import java.util.UUID

private val logger = KotlinLogging.logger {}

internal class BehandlingsresultatMottakForAutomatiskVedtakUtsending(
    rapidsConnection: RapidsConnection,
    private val utsendingMediator: UtsendingMediator,
    private val sakRepository: SakRepository,
) : AbstractBehandlingsresultatMottak(rapidsConnection) {
    override val mottakNavn: String = "BehandlingsresultatMottakForAutomatiskVedtakUtsending"

    override fun requiredBehandletHendelseType(): List<String> = listOf("Søknad", "Arbeidssøkerperiode", "Meldekort")

    override fun requiredEventNames(): List<String> = listOf("behandlingsresultat", "dp_saksbehandling_behandlingsresultat_utsending_retry")

    override fun JsonMessage.valideringsregler() {
        this.requireValue("automatisk", true)
    }

    override fun håndter(
        behandlingsresultat: Behandlingsresultat,
        packet: JsonMessage,
        context: MessageContext,
        metadata: MessageMetadata,
        meterRegistry: MeterRegistry,
    ) {
        val skipSet = setOf<UUID>(UUID.fromString("01a24fc3-c508-756c-8ea4-83605a53ec69"))
        if (behandlingsresultat.behandlingId in skipSet) {
            logger.info {
                "Skipper behandlingId: ${behandlingsresultat.behandlingId} fra BehandlingsresultatMottakForAutomatiskVedtakUtsending"
            }
            return
        }

        val hendelseType =
            HendelseBehandler.DpBehandling.fraBehandletHendelseType(behandlingsresultat.behandletHendelseType)

        when (hendelseType) {
            HendelseBehandler.DpBehandling.Søknad -> {
                startUtsending(packet, behandlingsresultat)
            }

            HendelseBehandler.DpBehandling.Arbeidssøkerperiode -> {
                if (behandlingsresultat.førteTil == "Stans") {
//                    startUtsending(packet, behandlingsresultat)
                    loggUventetAutomatisVedtak(behandlingsresultat)
                }
            }

            HendelseBehandler.DpBehandling.Meldekort -> {
                when (behandlingsresultat.førteTil) {
                    "Stans" -> {
//                        startUtsending(packet, behandlingsresultat)
                        loggUventetAutomatisVedtak(behandlingsresultat)
                    }

                    "Endring" -> {
                        if (behandlingsresultat.satsForBarnetilleggEndret) {
//                            startUtsending(packet, behandlingsresultat)
                            loggUventetAutomatisVedtak(behandlingsresultat)
                        }
                    }
                }
            }

            else -> {
                logger.error { "Støtter ikke $hendelseType, men har gått igjennom filter" }
                throw IllegalStateException("Støtter ikke $hendelseType, men har gått igjennom filter")
            }
        }
    }

    private fun loggUventetAutomatisVedtak(behandlingsresultat: Behandlingsresultat) {
        withLoggingContext(
            "behandlingId" to behandlingsresultat.behandlingId.toString(),
        ) {
            logger.warn {
                "Uventet automatisk vedtak for ${behandlingsresultat.behandlingId}  og førteTil: ${behandlingsresultat.førteTil}fra BehandlingsresultatMottakForAutomatiskVedtakUtsending"
            }
        }
    }

    private fun startUtsending(
        packet: JsonMessage,
        behandlingsresultat: Behandlingsresultat,
    ) {
        val sakId = sakRepository.hentSakIdForBehandlingId(behandlingsresultat.behandlingId).toString()
        val vedtakFattetHendelse =
            packet.vedtakFattetHendelse(
                sak =
                    UtsendingSak(
                        id = sakId,
                        kontekst = "Dagpenger",
                    ),
                behandlingsresultat = behandlingsresultat,
            )
        utsendingMediator.startUtsendingForAutomatiskVedtakFattet(vedtakFattetHendelse = vedtakFattetHendelse)
    }
}
