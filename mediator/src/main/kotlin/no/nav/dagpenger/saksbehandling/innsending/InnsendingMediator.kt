package no.nav.dagpenger.saksbehandling.innsending

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.KlageMediator
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.db.Transaksjoner
import no.nav.dagpenger.saksbehandling.db.innsending.InnsendingRepository
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingAvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingOpprettetForSøknadHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FerdigstillInnsendingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.KlageMottattHendelse
import no.nav.dagpenger.saksbehandling.journalpost.JournalpostOppslag
import no.nav.dagpenger.saksbehandling.journalpost.SafJournalpostOppslag
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import java.time.LocalDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}

sealed class HåndterInnsendingResultat {
    data class HåndtertInnsending(
        val sakId: UUID,
    ) : HåndterInnsendingResultat()

    object UhåndtertInnsending : HåndterInnsendingResultat()
}

class InnsendingMediator(
    private val sakMediator: SakMediator,
    private val oppgaveMediator: OppgaveMediator,
    private val personMediator: PersonMediator,
    private val klageMediator: KlageMediator,
    private val innsendingRepository: InnsendingRepository,
    private val innsendingBehandler: InnsendingBehandler,
    private val transaksjoner: Transaksjoner,
    private val rapidsConnection: RapidsConnection,
    private val journalpostOppslag: JournalpostOppslag = SafJournalpostOppslag("asdf", { "" }),
) {
    fun taImotInnsending(hendelse: InnsendingMottattHendelse): HåndterInnsendingResultat {
        val sisteSakId = sakMediator.finnSisteDagpengeSakId(hendelse.ident)
        if (sisteSakId != null) {
            if (hendelse.erEttersendingMedSøknadId()) {
                taImotEttersendingTilSøknad(hendelse)
            } else if (hendelse.erKlage()) {
                taImotKlage(hendelse, sisteSakId)
            } else {
                taImotInnsendingPåSisteSak(hendelse, sisteSakId)
            }
        } else {
            oppgaveMediator.settEmneknaggEttersending(hendelse)
        }

        return when (sisteSakId) {
            null -> HåndterInnsendingResultat.UhåndtertInnsending
            else -> HåndterInnsendingResultat.HåndtertInnsending(sisteSakId)
        }
    }

    suspend fun opprettManuelt(
        sakId: UUID,
        saksbehandlerToken: String,
        innsendingMottattHendelse: InnsendingMottattHendelse,
    ) {
        // Hent person. Hvis den ikke finnes eller ikke tilgang, kast exception
        val saksbehandler =
            if (innsendingMottattHendelse.utførtAv is Saksbehandler) {
                innsendingMottattHendelse.utførtAv as Saksbehandler
            } else {
                throw IllegalArgumentException("Utført av må være en Saksbehandler")
            }
        val person = personMediator.hentPerson(ident = innsendingMottattHendelse.ident, saksbehandler = saksbehandler)

        // Kall SAF for å sjekke at journalpostId eksisterer og er på dagpengetema og ident. Hvis ikke, kast exception
        // Hent skjemakode fra journalposten via SAF??
        val journalpost =
            journalpostOppslag.hentJournalpost(
                journalpostId = innsendingMottattHendelse.journalpostId,
                ident = innsendingMottattHendelse.ident,
                saksbehandlerToken = saksbehandlerToken,
            )
        // TODO sett mottatt fra journalposten
        val innsending =
            Innsending(
                person = person,
                journalpostId = innsendingMottattHendelse.journalpostId,
                mottatt = LocalDateTime.now(),
                skjemaKode = journalpost.skjemaKode,
                kategori = innsendingMottattHendelse.kategori,
                valgtSakId = sakId,
            )
        val behandling =
            Behandling(
                behandlingId = innsending.innsendingId,
                opprettet = innsending.mottatt,
                hendelse = innsendingMottattHendelse,
                utløstAv = HendelseBehandler.Intern.Innsending,
            )

        transaksjoner.transaksjon { ctx ->
            innsendingRepository.lagre(innsending, ctx)
            sakMediator.knyttBehandlingTilSak(
                behandling = behandling,
                hendelse = innsendingMottattHendelse,
                sakId = sakId,
                ctx = ctx,
            )
            oppgaveMediator.lagOppgaveForInnsendingBehandling(
                innsendingMottattHendelse = innsendingMottattHendelse,
                behandling = behandling,
                person = person,
                ctx = ctx,
            )
        }

//        val sak = sakMediator.knyttBehandlingTilSak()
    }

    private fun søknadErFerdigBehandlet(hendelse: InnsendingMottattHendelse): Boolean =
        oppgaveMediator.oppgaveTilstandForSøknad(
            hendelse.søknadId!!,
            hendelse.ident,
        ) == Oppgave.Tilstand.Type.FERDIG_BEHANDLET

    private fun taImotEttersendingTilSøknad(hendelse: InnsendingMottattHendelse) {
        if (søknadErFerdigBehandlet(hendelse)) {
            val person = personMediator.finnEllerOpprettPerson(hendelse.ident)
            val innsending = Innsending.opprett(hendelse = hendelse) { ident -> person }
            val behandling =
                Behandling(
                    behandlingId = innsending.innsendingId,
                    opprettet = innsending.mottatt,
                    hendelse = hendelse,
                    utløstAv = HendelseBehandler.Intern.Innsending,
                )
            transaksjoner.transaksjon { ctx ->
                innsendingRepository.lagre(innsending, ctx)
                sakMediator.knyttEttersendingTilSammeSakSomSøknad(
                    behandling = behandling,
                    hendelse = hendelse,
                    ctx = ctx,
                )
                oppgaveMediator.lagOppgaveForInnsendingBehandling(hendelse, behandling, person, ctx)
            }
        } else {
            oppgaveMediator.settEmneknaggEttersending(hendelse)
        }
    }

    private fun taImotKlage(
        hendelse: InnsendingMottattHendelse,
        sisteSakId: UUID,
    ) {
        klageMediator.opprettKlage(
            KlageMottattHendelse(
                ident = hendelse.ident,
                opprettet = hendelse.registrertTidspunkt,
                journalpostId = hendelse.journalpostId,
                sakId = sisteSakId,
                utførtAv = hendelse.utførtAv,
            ),
        )
    }

    private fun taImotInnsendingPåSisteSak(
        hendelse: InnsendingMottattHendelse,
        sisteSakId: UUID,
    ) {
        val person = personMediator.finnEllerOpprettPerson(hendelse.ident)
        val innsending =
            Innsending.opprett(hendelse = hendelse) { ident -> person }
        val behandling =
            Behandling(
                behandlingId = innsending.innsendingId,
                opprettet = innsending.mottatt,
                hendelse = hendelse,
                utløstAv = HendelseBehandler.Intern.Innsending,
            )

        transaksjoner.transaksjon { ctx ->
            innsendingRepository.lagre(innsending, ctx)
            sakMediator.knyttBehandlingTilSak(
                behandling = behandling,
                hendelse = hendelse,
                sakId = sisteSakId,
                ctx = ctx,
            )
            oppgaveMediator.lagOppgaveForInnsendingBehandling(
                innsendingMottattHendelse = hendelse,
                behandling = behandling,
                person = person,
                ctx = ctx,
            )
        }
    }

    suspend fun ferdigstill(hendelse: FerdigstillInnsendingHendelse) {
        val innsending = hentInnsending(innsendingId = hendelse.innsendingId, saksbehandler = hendelse.utførtAv)
        innsending.startFerdigstilling(hendelse)
        innsendingRepository.lagre(innsending)

        val innsendingFerdigstiltHendelse =
            innsendingBehandler.utførAksjon(innsending = innsending, hendelse = hendelse)
        logger.info { "Ferdigstiller innsending med id=${innsending.innsendingId} med aksjon=${hendelse.aksjon}" }

        innsending.ferdigstill(innsendingFerdigstiltHendelse)
        oppgaveMediator.ferdigstillOppgave(innsendingFerdigstiltHendelse)
        hendelse.valgtSakId()?.let { valgtSakId ->
            sakMediator.flyttBehandlingTilValgtSakHvisEndret(
                behandlingId = hendelse.innsendingId,
                valgtSakId = valgtSakId,
            )
        }
        innsendingRepository.lagre(innsending)
        publiserInnsendingFerdigstiltHendelse(hendelse, innsending)
    }

    private fun publiserInnsendingFerdigstiltHendelse(
        hendelse: FerdigstillInnsendingHendelse,
        innsending: Innsending,
    ) {
        val valgtSakId = hendelse.valgtSakId()
        if (valgtSakId != null) {
            rapidsConnection.publish(
                innsending.person.ident,
                JsonMessage
                    .newMessage(
                        mapOf(
                            "@event_name" to "valgt_sak_id_for_innsending",
                            "behandlingId" to innsending.innsendingId,
                            "journalpostId" to innsending.journalpostId,
                            "valgtSakId" to valgtSakId,
                            "ident" to innsending.person.ident,
                        ),
                    ).toJson(),
            )
        }
    }

    fun automatiskFerdigstill(hendelse: BehandlingOpprettetForSøknadHendelse) {
        val innsendinger = innsendingRepository.finnInnsendingerForPerson(ident = hendelse.ident)
        innsendinger
            .singleOrNull {
                it.gjelderSøknadMedId(søknadId = hendelse.søknadId)
            }?.let { innsending ->
                innsending.automatiskFerdigstill(hendelse)
                transaksjoner.transaksjon { ctx ->
                    innsendingRepository.lagre(innsending, ctx)
                    oppgaveMediator.avbrytOppgave(
                        hendelse =
                            BehandlingAvbruttHendelse(
                                behandlingId = innsending.innsendingId,
                                behandletHendelseId = hendelse.søknadId.toString(),
                                behandletHendelseType = "Søknad",
                                ident = hendelse.ident,
                                utførtAv = hendelse.utførtAv,
                            ),
                        ctx = ctx,
                    )
                }
            }
    }

    fun hentInnsending(
        innsendingId: UUID,
        saksbehandler: Saksbehandler,
    ): Innsending =
        innsendingRepository.hent(innsendingId = innsendingId).let { innsending ->
            innsending.harTilgang(saksbehandler)
            innsending
        }

    fun hentAlleSaker(ident: String): List<Sak> = sakMediator.finnSakHistorikk(ident)?.alleSaker() ?: emptyList()

    fun opprettInnsending(
        sakId: UUID,
        journalpostId: String,
        mottattDato: LocalDateTime,
        saksbehandlerToken: String,
    ) {
        TODO("Not yet implemented")
    }
}
