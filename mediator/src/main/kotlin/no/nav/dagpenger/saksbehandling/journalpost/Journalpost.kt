package no.nav.dagpenger.saksbehandling.journalpost

import java.time.LocalDateTime

class Journalpost(
    val journalpostId: String,
    tema: String,
    journalposttype: String,
    private val ident: String,
    val mottattTidspunkt: LocalDateTime,
    val skjemaKode: String,
) {
    init {
        if (tema != "DAG") throw UlovligJournalpost("Ugyldig tema $tema")
        if (journalposttype != "I") throw UlovligJournalpost("Ugyldig type: $journalposttype.")
    }

    fun tilhører(identer: Collection<String>): Boolean = ident in identer
}

class UlovligJournalpost(
    msg: String,
) : RuntimeException(msg)
