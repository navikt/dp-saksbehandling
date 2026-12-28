package no.nav.dagpenger.saksbehandling.api

import no.nav.dagpenger.saksbehandling.Applikasjon
import no.nav.dagpenger.saksbehandling.Oppgave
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
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTORolleDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTOBehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTOTypeDTO
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveRepository
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Hendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SkriptHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslag

internal class OppgaveHistorikkDTOMapper(
    private val repository: OppgaveRepository,
    private val saksbehandlerOppslag: SaksbehandlerOppslag,
) {
    suspend fun lagOppgaveHistorikk(tilstandslogg: OppgaveTilstandslogg): List<OppgaveHistorikkDTO> {
        val historikk = mutableListOf<OppgaveHistorikkDTO>()
        tilstandslogg.forEach { tilstandsendring ->
            val overføring = (tilstandsendring.hendelse as? SettOppgaveAnsvarHendelse)?.takeIf { it.erOverføring() }
            if (tilstandsendring.tilstand == UNDER_KONTROLL) {
                repository.finnNotat(tilstandsendring.id)?.let { notat ->
                    historikk.add(
                        OppgaveHistorikkDTO(
                            type = OppgaveHistorikkDTOTypeDTO.NOTAT,
                            tidspunkt = notat.sistEndretTidspunkt,
                            tittel = "Notat",
                            behandler = hentOppgavehistorikkBehandler(hendelse = tilstandsendring.hendelse),
                            body = notat.hentTekst(),
                        ),
                    )
                }
            }

            historikk.add(
                OppgaveHistorikkDTO(
                    type = OppgaveHistorikkDTOTypeDTO.STATUSENDRING,
                    tidspunkt = tilstandsendring.tidspunkt,
                    tittel = if (overføring != null) "Oppgaven er overført" else tilstandsendringTittel(tilstandsendring),
                    behandler = hentOppgavehistorikkBehandler(hendelse = tilstandsendring.hendelse),
                    body =
                        when (tilstandsendring.hendelse) {
                            is SettOppgaveAnsvarHendelse ->
                                overføring?.let { "Overført til ${it.ansvarligIdent}. Årsak: ${it.årsak?.visningsnavn}." }
                            is FjernOppgaveAnsvarHendelse -> (tilstandsendring.hendelse as FjernOppgaveAnsvarHendelse).årsak.visningsnavn
                            is AvbrytOppgaveHendelse -> (tilstandsendring.hendelse as AvbrytOppgaveHendelse).årsak.visningsnavn
                            is AvbrytKlageHendelse -> {
                                val hendelse = tilstandsendring.hendelse as AvbrytKlageHendelse
                                listOfNotNull(hendelse.årsak.visningsnavn, hendelse.notat?.takeIf { it.isNotBlank() })
                                    .joinToString("\n")
                            }
                            is UtsettOppgaveHendelse -> (tilstandsendring.hendelse as UtsettOppgaveHendelse).årsak.visningsnavn
                            else -> null
                        },
                ),
            )
        }
        return historikk
    }

    private fun tilstandsendringTittel(tilstandsendring: Tilstandsendring<Oppgave.Tilstand.Type>): String {
        if (tilstandsendring.hendelse is InnsendingMottattHendelse) {
            val innsendingMottattHendelse = tilstandsendring.hendelse as InnsendingMottattHendelse
            return "Innsending mottatt: ${innsendingMottattHendelse.kategori.visningsnavn}"
        } else {
            return when (tilstandsendring.tilstand) {
                OPPRETTET -> "Opprettet"
                KLAR_TIL_BEHANDLING -> "Klar til behandling"
                UNDER_BEHANDLING -> "Under behandling"
                FERDIG_BEHANDLET ->
                    when (tilstandsendring.hendelse is KlageinstansVedtakHendelse) {
                        true -> "Ferdig behandlet hos klageinstans"
                        false -> "Ferdig behandlet"
                    }
                PAA_VENT -> "På vent"
                KLAR_TIL_KONTROLL -> "Klar til kontroll"
                UNDER_KONTROLL -> "Under kontroll"
                AVVENTER_LÅS_AV_BEHANDLING -> "Sendt til kontroll"
                AVVENTER_OPPLÅSING_AV_BEHANDLING -> "Returnert til saksbehandling"
                AVBRUTT -> "Avbrutt"
                AVBRUTT_MASKINELT -> "Avbrutt maskinelt"
            }
        }
    }

    private suspend fun hentOppgavehistorikkBehandler(hendelse: Hendelse): OppgaveHistorikkDTOBehandlerDTO {
        val behandler = hendelse.utførtAv
        return when (behandler) {
            is Saksbehandler ->
                OppgaveHistorikkDTOBehandlerDTO(
                    navn = hentNavn(behandler.navIdent),
                    rolle = BehandlerDTORolleDTO.SAKSBEHANDLER,
                )

            is Applikasjon ->
                OppgaveHistorikkDTOBehandlerDTO(
                    navn =
                        when (hendelse is SkriptHendelse) {
                            true -> "Skript"
                            false -> behandler.navn
                        },
                    rolle = BehandlerDTORolleDTO.SYSTEM,
                )
        }
    }

    private suspend fun hentNavn(ident: String): String =
        saksbehandlerOppslag.hentSaksbehandlerprofilEllerUkjent(ident).let {
            "${it.fornavn} ${it.etternavn}"
        }
}
