package no.nav.dagpenger.saksbehandling

enum class ReturnerTilSaksbehandlingÅrsak {
    FEIL_PRØVINGSDATO,
    FEIL_FASTSATT_VANLIG_ARBEIDSTID,
    MANGELFULL_VURDERING_AV_SANKSJON,
    IKKE_REGISTRERT_SOM_ARBEIDSSØKER,
    IKKE_OPPRETTHOLDT_MELDEPLIKT,
    MANGEL_FEIL_LOVVALGSVURDERING,
    MANGEL_FEIL_VURDERING_AV_MELDEKORT,
    FEIL_BRUK_AV_FAGSYSTEM,
    MANGLENDE_BEGRUNNET_AVKLARING,
    MANGEL_FEIL_I_TEKST,
    FEIL_UTFALL,
    MANGEL_FEIL_HJEMMEL_RIKTIG_UTFALL,

    // FEIL_HJEMMEL er deprecated, men må eksistere for historiske data
    FEIL_HJEMMEL,

    // HAR_MANGLER er deprecated, men må eksistere for historiske data
    HAR_MANGLER,
    ANNET,
}

enum class FjernOppgaveAnsvarÅrsak(
    val visningsnavn: String,
) {
    MANGLER_KOMPETANSE("Mangler kompetanse"),
    INHABILITET("Inhabilitet"),
    FRAVÆR("Fravær"),
    KONTROLL_AV_KLAGE("Kontroll av klage"),
    ANNET("Annet"),
}

enum class KvalitetskontrollÅrsak(
    val visningsnavn: String,
) {
    OPPLÆRING("Opplæring"),
    INNGRIPENDE_FOR_BRUKER("Inngripende for bruker"),
    KOMPLISERT_VURDERING("Komplisert vurdering"),
    SKJØNNSMESSIG_VURDERING("Skjønnsmessig vurdering"),
    ANNET("Annet"),
    TOTRINNSKONTROLL("Totrinnskontroll"),
}
