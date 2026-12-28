package no.nav.dagpenger.saksbehandling.hendelser

import no.nav.dagpenger.saksbehandling.FjernOppgaveAnsvarÅrsak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import java.util.UUID

data class SettOppgaveAnsvarHendelse(
    val oppgaveId: UUID,
    override val ansvarligIdent: String,
    override val utførtAv: Saksbehandler,
    val årsak: FjernOppgaveAnsvarÅrsak? = null,
) : AnsvarHendelse(utførtAv, ansvarligIdent) {
    fun erOverføring(): Boolean = årsak != null && !ansvarligIdent.equals(utførtAv.navIdent, ignoreCase = true)
}
