package no.nav.dagpenger.saksbehandling.journalpost

import io.github.oshai.kotlinlogging.withLoggingContext
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient

class JournalpostOppslag(
    private val safKlient: SafKlient,
    private val pdlKlient: PDLKlient,
) {
    suspend fun hentInnkommendeDagpengerJournalpostForIdent(
        journalpostId: String,
        ident: String,
        saksbehandlerToken: String,
    ): Journalpost =
        withLoggingContext(
            "journalpostId" to journalpostId,
        ) {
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
                throw UlovligJournalpost("Journalpostens ugyldig eier av journalpost. Se sikkerlogg for detaljer.")
            } else {
                journalpost
            }
        }
}
