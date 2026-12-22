package no.nav.dagpenger.saksbehandling

import java.time.LocalDateTime

class Arbeidsnotatversjon(
    val versjon: Int,
    val tekst: String,
    val opprettetAv: String,
    val opprettet: LocalDateTime,
)

internal class Arbeidsnotat(
    val kanRedigeres: Boolean,
    val gjeldendeVersjon: Arbeidsnotatversjon?,
)

internal data class OppgaveMedArbeidsnotat(
    val oppgave: Oppgave,
    val arbeidsnotat: Arbeidsnotat?,
)

internal class Arbeidsnotatkonflikt(
    melding: String,
) : RuntimeException(melding)
