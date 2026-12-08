package no.nav.dagpenger.saksbehandling.meldekort

import com.github.navikt.tbd_libs.rapids_and_rivers.JsonMessage
import java.util.UUID

fun meldekortPeriodeBehov(
    ident: String,
    meldekortId: String,
    behandlingId: UUID,
    oppgaveId: UUID,
): String =
    JsonMessage
        .newNeed(
            behov = setOf("MeldekortPeriode"),
            map =
                mapOf(
                    "meldekortId" to meldekortId,
                    "ident" to ident,
                    "behandlingId" to behandlingId,
                    "oppgaveId" to oppgaveId,
                ),
        ).toJson()
