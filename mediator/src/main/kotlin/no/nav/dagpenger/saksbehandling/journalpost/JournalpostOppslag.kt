package no.nav.dagpenger.saksbehandling.journalpost

import io.github.oshai.kotlinlogging.withLoggingContext
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import java.time.LocalDateTime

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
                    ).let {
                        Journalpost.fromJson(it)
                    }

            val identer =
                pdlKlient.identer(ident).getOrThrow().map {
                    it.ident
                }

            if (!identer.contains(journalpost.bruker?.id)) {
                throw UlovligJournalpost("Journalpostens ugyldig eier av journalpost. Se sikkerlogg for detaljer.")
            } else {
                journalpost
            }
        }
}

class UlovligJournalpost(
    msg: String,
) : RuntimeException(msg)

data class Journalpost(
    val journalpostId: String,
    val journalposttype: String,
    val tema: String,
    val datoOpprettet: String,
    val relevanteDatoer: List<RelevantDato>,
    val bruker: Bruker,
    val dokumenter: List<Dokument>,
) {
    val mottattTidspunkt: LocalDateTime =
        relevanteDatoer.single { it.datotype == "DATO_REGISTRERT" }.let {
            LocalDateTime.parse(it.dato)
        }

    companion object {
        fun fromJson(json: String): Journalpost =
            try {
                objectMapper.readValue(json, Journalpost::class.java)
            } catch (e: Exception) {
                throw SafException("Kunne ikke parse json", e)
            }
    }

    init {
        if (this.tema != "DAG") throw UlovligJournalpost("Ugyldig tema ${this.tema}")
        if (this.journalposttype != "I") throw UlovligJournalpost("Ugyldig type: ${this.journalposttype}.")
    }

    data class RelevantDato(
        val dato: String,
        val datotype: String,
    )

    data class Bruker(
        val id: String?,
        val type: String?,
    ) {
        override fun toString(): String = "Bruker(type=$type, id=<REDACTED>)"
    }

    data class Dokument(
        val dokumentInfoId: String,
        val brevkode: String?,
    )
}
