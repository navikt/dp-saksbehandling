package no.nav.dagpenger.saksbehandling.db.sak

import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.SakHistorikk
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst.IkkeAktiv
import java.util.UUID

interface SakRepository {
    fun lagre(
        sakHistorikk: SakHistorikk,
        ctx: Transaksjonskontekst = IkkeAktiv,
    )

    fun hentSakHistorikk(ident: String): SakHistorikk

    fun hentSakHistorikk(behandlingId: UUID): SakHistorikk

    fun finnSakHistorikk(ident: String): SakHistorikk?

    fun finnSisteDagpengeSakId(ident: String): UUID?

    fun finnSakIdForSøknad(
        søknadId: UUID,
        ident: String,
    ): UUID?

    fun hentSakIdForBehandlingId(behandlingId: UUID): UUID

    fun hentDagpengerSakIdForBehandlingId(behandlingId: UUID): UUID

    fun lagreBehandling(
        personId: UUID,
        sakId: UUID?,
        behandling: Behandling,
        ctx: Transaksjonskontekst = IkkeAktiv,
    )

    fun merkSakenSomDpSak(
        sakId: UUID,
        erDpSak: Boolean,
    )

    fun behandlingIderSomKanPåklages(sakId: UUID): Set<UUID>

    fun flyttBehandling(
        behandlingId: UUID,
        gammelSakId: UUID,
        nySakId: UUID,
    ): Int
}
