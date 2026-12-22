package no.nav.dagpenger.saksbehandling.db.oppgave

import io.ktor.http.Parameters
import io.ktor.http.parseQueryString
import io.ktor.util.StringValues
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.EmneknaggKategori
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.Companion.søkbareTilstander
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TilgangType
import no.nav.dagpenger.saksbehandling.adressebeskyttelseTilganger
import no.nav.dagpenger.saksbehandling.api.models.EmneknaggKategoriDTO
import java.time.LocalDate
import java.util.UUID

data class Søkefilter(
    val periode: Periode,
    val tilstander: Set<Tilstand.Type>,
    val behandlerIdent: String? = null,
    val kunTildelteOppgaver: Boolean = false,
    val utenBehandler: Boolean = false,
    val harDpSak: Boolean = false,
    val personIdent: String? = null,
    val oppgaveId: UUID? = null,
    val behandlingId: UUID? = null,
    val emneknaggGruppertPerKategori: Map<EmneknaggKategori, Set<String>> = emptyMap(),
    val ekskluderEmneknagger: Set<String> = emptySet(),
    val utløstAvTyper: Set<HendelseBehandler> = emptySet(),
    val paginering: Paginering? = Paginering.DEFAULT,
    val sorteringsfelt: Sorteringsfelt = Sorteringsfelt.OPPRETTET,
    val sortering: Sortering = Sortering.ASC,
) {
    enum class Sorteringsfelt {
        OPPRETTET,
        PERSONIDENT,
        UTLOST_AV,
        STATUS,
        SAKSBEHANDLER,
        BESLUTTER,
        UTSATT_TIL,
        TOTALT_FEILUTBETALT_BELOP,
        SENDT_TIL_KONTROLL,
        ;

        companion object {
            fun fra(verdi: String?): Sorteringsfelt =
                when (verdi?.trim()?.lowercase()) {
                    "personident" -> PERSONIDENT
                    "utlostav" -> UTLOST_AV
                    "status" -> STATUS
                    "saksbehandler" -> SAKSBEHANDLER
                    "beslutter" -> BESLUTTER
                    "utsatttil" -> UTSATT_TIL
                    "totaltfeilutbetaltbelop" -> TOTALT_FEILUTBETALT_BELOP
                    "sendttilkontroll" -> SENDT_TIL_KONTROLL
                    else -> OPPRETTET
                }
        }
    }

    enum class Sortering {
        ASC,
        DESC,
        ;

        companion object {
            fun fra(verdi: String?): Sortering =
                when (verdi?.trim()?.uppercase()) {
                    "DESC" -> DESC
                    else -> ASC
                }
        }
    }

    data class Paginering(
        val antallOppgaver: Int,
        val side: Int,
    ) {
        init {
            require(antallOppgaver > 0) { "antallOppgaver må være større enn 0" }
            require(side >= 0) { "side må være større eller lik 0" }
        }

        companion object {
            val DEFAULT = Paginering(20, 0)
        }
    }

    companion object {
        fun fra(
            queryParameters: Parameters,
            saksbehandlerIdent: String,
        ): Søkefilter {
            val builder = FilterBuilder(queryParameters)
            val mineOppgaver = builder.mineOppgaver() ?: false
            val eksplisittBehandlerIdent = builder.behandlerIdent()
            val utenBehandler = builder.utenBehandler()

            return Søkefilter(
                periode = Periode.fra(queryParameters),
                tilstander = builder.tilstander() ?: søkbareTilstander,
                kunTildelteOppgaver = builder.kunTildelteOppgaver() ?: false,
                behandlerIdent =
                    when {
                        utenBehandler -> null
                        eksplisittBehandlerIdent != null -> eksplisittBehandlerIdent
                        mineOppgaver -> saksbehandlerIdent
                        else -> null
                    },
                utenBehandler = utenBehandler,
                harDpSak = builder.harDpSak(),
                emneknaggGruppertPerKategori = builder.emneknaggGruppertPerKategori(),
                ekskluderEmneknagger = builder.ekskluderEmneknagger(),
                utløstAvTyper = builder.utløstAvTyper() ?: emptySet(),
                paginering = builder.paginering(),
                sorteringsfelt = builder.sorteringsfelt(),
                sortering = builder.sortering(),
            )
        }
    }
}

data class TildelNesteOppgaveFilter(
    val periode: Periode,
    val emneknaggGruppertPerKategori: Map<EmneknaggKategori, Set<String>> = emptyMap(),
    val ekskluderEmneknagger: Set<String> = emptySet(),
    val tilstander: Set<Tilstand.Type> = emptySet(),
    val utløstAvTyper: Set<HendelseBehandler> = emptySet(),
    val egneAnsatteTilgang: Boolean = false,
    val adressebeskyttelseTilganger: Set<AdressebeskyttelseGradering>,
    val harDpSak: Boolean = false,
    val harBeslutterRolle: Boolean = false,
    val navIdent: String,
    val sorteringsfelt: Sorteringsfelt = Sorteringsfelt.OPPRETTET,
    val sortering: Sortering = Sortering.ASC,
) {
    companion object {
        fun fra(
            queryString: String,
            saksbehandler: Saksbehandler,
        ): TildelNesteOppgaveFilter {
            val builder = FilterBuilder(queryString)

            return TildelNesteOppgaveFilter(
                periode = Periode.fra(queryString),
                emneknaggGruppertPerKategori = builder.emneknaggGruppertPerKategori(),
                ekskluderEmneknagger = builder.ekskluderEmneknagger(),
                tilstander = builder.tilstander() ?: emptySet(),
                utløstAvTyper = builder.utløstAvTyper() ?: emptySet(),
                egneAnsatteTilgang = saksbehandler.tilganger.contains(TilgangType.EGNE_ANSATTE),
                adressebeskyttelseTilganger = saksbehandler.adressebeskyttelseTilganger(),
                harDpSak = builder.harDpSak(),
                harBeslutterRolle = saksbehandler.tilganger.contains(TilgangType.BESLUTTER),
                navIdent = saksbehandler.navIdent,
                sorteringsfelt = builder.sorteringsfeltTildelNeste(),
                sortering = builder.sorteringTildelNeste(),
            )
        }
    }

    enum class Sorteringsfelt {
        OPPRETTET,
        PERSONIDENT,
        UTLOST_AV,
        STATUS,
        SAKSBEHANDLER,
        BESLUTTER,
        UTSATT_TIL,
        TOTALT_FEILUTBETALT_BELOP,
        SENDT_TIL_KONTROLL,
        ;

        companion object {
            fun fra(verdi: String?): Sorteringsfelt =
                when (verdi?.trim()?.lowercase()) {
                    "personident" -> PERSONIDENT
                    "utlostav" -> UTLOST_AV
                    "status" -> STATUS
                    "saksbehandler" -> SAKSBEHANDLER
                    "beslutter" -> BESLUTTER
                    "utsatttil" -> UTSATT_TIL
                    "totaltfeilutbetaltbelop" -> TOTALT_FEILUTBETALT_BELOP
                    "sendttilkontroll" -> SENDT_TIL_KONTROLL
                    else -> OPPRETTET
                }
        }
    }

    enum class Sortering {
        ASC,
        DESC,
        ;

        companion object {
            fun fra(verdi: String?): Sortering =
                when (verdi?.trim()?.uppercase()) {
                    "DESC" -> DESC
                    else -> ASC
                }
        }
    }
}

data class Periode(
    val fom: LocalDate,
    val tom: LocalDate,
) {
    init {
        require(fom.isBefore(tom) || fom == tom) { "Fom må være før eller lik tom" }
    }

    companion object {
        val MIN: LocalDate = LocalDate.of(1000, 1, 1)
        val MAX: LocalDate = LocalDate.of(3000, 1, 1)
        val UBEGRENSET_PERIODE =
            Periode(
                fom = MIN,
                tom = MAX,
            )

        private fun fra(builder: FilterBuilder): Periode =
            Periode(
                fom = builder.fom() ?: MIN,
                tom = builder.tom() ?: MAX,
            )

        fun fra(queryString: String): Periode = fra(FilterBuilder(queryString))

        fun fra(queryParamaters: StringValues): Periode = fra(FilterBuilder(queryParamaters))
    }
}

class FilterBuilder {
    private val stringValues: StringValues

    constructor(queryString: String) {
        stringValues = parseQueryString(queryString)
    }

    constructor(stringValues: StringValues) {
        this.stringValues = stringValues
    }

    fun fom(): LocalDate? = stringValues["fom"]?.let { LocalDate.parse(it) }

    fun tom(): LocalDate? = stringValues["tom"]?.let { LocalDate.parse(it) }

    fun emneknaggGruppertPerKategori(): Map<EmneknaggKategori, Set<String>> {
        val map = mutableMapOf<EmneknaggKategori, Set<String>>()
        EmneknaggKategoriDTO.entries.forEach { emneknaggKategori ->
            stringValues.getAll(emneknaggKategori.name.lowercase()).let { emneknagger ->
                if (!emneknagger.isNullOrEmpty()) {
                    when (emneknaggKategori) {
                        EmneknaggKategoriDTO.RETTIGHET -> map[EmneknaggKategori.RETTIGHET] = emneknagger.toSet()
                        EmneknaggKategoriDTO.GJENOPPTAK -> map[EmneknaggKategori.GJENOPPTAK] = emneknagger.toSet()
                        EmneknaggKategoriDTO.SOKNADSRESULTAT ->
                            map[EmneknaggKategori.SØKNADSRESULTAT] =
                                emneknagger.toSet()

                        EmneknaggKategoriDTO.AVSLAGSGRUNN -> map[EmneknaggKategori.AVSLAGSGRUNN] = emneknagger.toSet()
                        EmneknaggKategoriDTO.AVBRUTT_GRUNN -> map[EmneknaggKategori.AVBRUTT_GRUNN] = emneknagger.toSet()
                        EmneknaggKategoriDTO.PAA_VENT -> map[EmneknaggKategori.PÅ_VENT] = emneknagger.toSet()
                        EmneknaggKategoriDTO.ETTERSENDING -> map[EmneknaggKategori.ETTERSENDING] = emneknagger.toSet()
                        EmneknaggKategoriDTO.MELDEPERIODE -> map[EmneknaggKategori.MELDEPERIODE] = emneknagger.toSet()
                        EmneknaggKategoriDTO.OPPFOLGING_ARSAK -> map[EmneknaggKategori.OPPFØLGING_ÅRSAK] = emneknagger.toSet()
                        EmneknaggKategoriDTO.BEHANDLET_HENDELSE_TYPE -> map[EmneknaggKategori.BEHANDLET_HENDELSE_TYPE] = emneknagger.toSet()
                        EmneknaggKategoriDTO.UDEFINERT -> map[EmneknaggKategori.UDEFINERT] = emneknagger.toSet()
                    }
                }
            }
        }
        return map
    }

    fun mineOppgaver(): Boolean? = stringValues["mineOppgaver"]?.toBoolean()

    fun kunTildelteOppgaver(): Boolean? = stringValues["kunTildelteOppgaver"]?.toBoolean()

    fun behandlerIdent(): String? = stringValues["saksbehandlerIdent"]?.trim()?.takeIf { it.isNotBlank() }

    fun utenBehandler(): Boolean = stringValues["utenSaksbehandler"]?.toBoolean() ?: false

    fun harDpSak(): Boolean = stringValues["harDpSak"]?.toBoolean() ?: false

    fun paginering(): Søkefilter.Paginering {
        val antallOppgaver = stringValues["antallOppgaver"]
        val side = stringValues["side"]?.toInt()?.minus(1)
        return if (antallOppgaver == null || side == null) {
            Søkefilter.Paginering.DEFAULT
        } else {
            Søkefilter.Paginering(
                antallOppgaver.toInt(),
                side,
            )
        }
    }

    fun tilstander(): Set<Tilstand.Type>? = stringValues.getAll("tilstand")?.map { Tilstand.Type.valueOf(it) }?.toSet()

    fun ekskluderEmneknagger(): Set<String> = stringValues.getAll("ekskluderEmneknagg")?.toSet() ?: emptySet()

    fun utløstAvTyper(): Set<HendelseBehandler>? = stringValues.getAll("utlostAv")?.map { HendelseBehandler.valueOf(it) }?.toSet()

    fun sorteringsfelt(): Søkefilter.Sorteringsfelt = Søkefilter.Sorteringsfelt.fra(stringValues["sorteringsfelt"])

    fun sortering(): Søkefilter.Sortering = Søkefilter.Sortering.fra(stringValues["sortering"])

    fun sorteringsfeltTildelNeste(): TildelNesteOppgaveFilter.Sorteringsfelt =
        TildelNesteOppgaveFilter.Sorteringsfelt.fra(stringValues["sorteringsfelt"])

    fun sorteringTildelNeste(): TildelNesteOppgaveFilter.Sortering = TildelNesteOppgaveFilter.Sortering.fra(stringValues["sortering"])
}
