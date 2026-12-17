package no.nav.dagpenger.saksbehandling.journalpost

import io.github.oshai.kotlinlogging.KotlinLogging
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient

private val sikkerlogg = KotlinLogging.logger("tjenestekall")

class JournalpostOppslag(
    private val safKlient: SafKlient,
    private val pdlKlient: PDLKlient,
) {
    suspend fun hentInnkommendeDagpengerJournalpostForIdent(
        journalpostId: String,
        ident: String,
        saksbehandlerToken: String,
    ): Journalpost {
        val journalpost =
            safKlient
                .hentJournalpost(
                    journalpostId = journalpostId,
                    saksbehandlerToken = saksbehandlerToken,
                ).tilJournalpost()

        val identer =
            pdlKlient.identer(ident).getOrThrow().map {
                it.ident
            }

        if (!journalpost.tilhører(identer)) {
            sikkerlogg.warn { "Avviste manuell innsending fordi journalposten ikke tilhører personen" }
            throw UlovligJournalpost("Journalposten tilhører ikke personen")
        }
        return journalpost
    }
}
