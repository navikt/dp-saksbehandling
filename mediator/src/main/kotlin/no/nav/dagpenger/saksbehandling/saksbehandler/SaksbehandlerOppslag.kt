package no.nav.dagpenger.saksbehandling.saksbehandler

import com.fasterxml.jackson.annotation.JsonProperty
import com.github.benmanes.caffeine.cache.Caffeine
import dev.hsbrysk.caffeine.CoroutineCache
import dev.hsbrysk.caffeine.buildCoroutine
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.Url
import io.ktor.serialization.jackson3.jackson
import io.prometheus.metrics.core.metrics.Counter
import io.prometheus.metrics.core.metrics.Histogram
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import no.nav.dagpenger.saksbehandling.Configuration
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TilgangMapper
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslag.Profilresultat
import no.nav.dagpenger.saksbehandling.serder.applyDefault
import java.util.UUID
import java.util.concurrent.TimeUnit

interface SaksbehandlerOppslag {
    suspend fun finnSaksbehandlerprofil(navIdent: String): Profilresultat

    suspend fun finnSaksbehandlerMedTilganger(navIdent: String): Saksbehandler?

    suspend fun hentSaksbehandlerprofil(navIdent: String): BehandlerDTO =
        when (val resultat = finnSaksbehandlerprofil(navIdent)) {
            is Profilresultat.Funnet -> resultat.behandler
            Profilresultat.IkkeFunnet -> throw NoSuchElementException("Fant ikke saksbehandler")
        }

    suspend fun hentSaksbehandlerprofilEllerUkjent(navIdent: String): BehandlerDTO =
        when (val resultat = finnSaksbehandlerprofil(navIdent)) {
            is Profilresultat.Funnet -> resultat.behandler
            Profilresultat.IkkeFunnet -> ukjentBehandlerprofil(navIdent)
        }

    private fun ukjentBehandlerprofil(navIdent: String): BehandlerDTO =
        BehandlerDTO(
            ident = navIdent,
            fornavn = "UKJENT($navIdent)",
            etternavn = "UKJENT",
            enhet =
                BehandlerDTOEnhetDTO(
                    navn = "UKJENT",
                    enhetNr = "UKJENT",
                    postadresse = "UKJENT",
                ),
        )

    sealed interface Profilresultat {
        data class Funnet(
            val behandler: BehandlerDTO,
        ) : Profilresultat

        data object IkkeFunnet : Profilresultat
    }
}

internal class CachedSaksbehandlerOppslag(
    private val saksbehandlerOppslag: SaksbehandlerOppslag,
    registry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
) : SaksbehandlerOppslag {
    private val profilcache: CoroutineCache<String, Profilresultat> =
        Caffeine
            .newBuilder()
            .maximumSize(500)
            .expireAfterWrite(1, TimeUnit.DAYS)
            .buildCoroutine()

    private val counter = registry.lagCounter()

    override suspend fun finnSaksbehandlerprofil(navIdent: String): Profilresultat {
        var treff = true
        val resultat =
            profilcache.get(navIdent) {
                treff = false
                saksbehandlerOppslag.finnSaksbehandlerprofil(navIdent)
            }
        when (treff) {
            true -> counter.hit()
            false -> counter.miss()
        }
        return resultat
    }

    override suspend fun finnSaksbehandlerMedTilganger(navIdent: String): Saksbehandler? =
        saksbehandlerOppslag.finnSaksbehandlerMedTilganger(navIdent)

    private fun Counter.hit() = this.labelValues("hit").inc()

    private fun Counter.miss() = this.labelValues("miss").inc()

    private fun PrometheusRegistry.lagCounter(): Counter =
        Counter
            .builder()
            .name("dp_saksbehandling_saksbehandler_oppslag_cache")
            .labelNames("treff")
            .help("Cache treff på saksbehandler oppslag")
            .register(this)
}

internal class SaksbehandlerOppslagImpl(
    private val norgBaseUrl: String = Configuration.norg2BaseUrl,
    msGraphBaseUrl: String = Configuration.msGraphBaseUrl,
    private val tokenProvider: () -> String,
    private val tilgangMapper: TilgangMapper,
    prometheusRegistry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
    engine: HttpClientEngine = CIO.create { },
) : SaksbehandlerOppslag {
    private val graphBrukereUrl = Url("${msGraphBaseUrl.trimEnd('/')}/v1.0/users")
    private val httpClient =
        HttpClient(engine = engine) {
            expectSuccess = true
            followRedirects = false
            install(HttpTimeout)
            install(ContentNegotiation) {
                jackson { applyDefault() }
            }
        }

    private val histogram =
        Histogram
            .builder()
            .name("dp_saksbehandling_saksbehandler_oppslag_duration")
            .help("Tid brukt på oppslag av saksbehandler")
            .register(prometheusRegistry)

    override suspend fun finnSaksbehandlerprofil(navIdent: String): Profilresultat =
        coroutineScope {
            val timer = histogram.startTimer()
            val profil =
                finnGraphBruker(navIdent, tokenProvider())
                    ?: return@coroutineScope Profilresultat.IkkeFunnet
            val enhetsNr = profil.streetAddress
            val enhet =
                async(Dispatchers.IO) {
                    httpClient
                        .get(urlString = "$norgBaseUrl/api/v1/enhet/$enhetsNr") {
                        }.body<Enhet>()
                }

            val kontaktInformasjon =
                async(Dispatchers.IO) {
                    httpClient
                        .get(urlString = "$norgBaseUrl/api/v1/enhet/$enhetsNr/kontaktinformasjon") {
                        }.body<KontaktInformasjon>()
                }

            BehandlerDTO(
                ident = navIdent,
                fornavn = profil.givenName,
                etternavn = profil.surname,
                enhet =
                    BehandlerDTOEnhetDTO(
                        navn = enhet.await().navn,
                        enhetNr = enhetsNr,
                        postadresse = kontaktInformasjon.await().formatertPostAdresse(),
                    ),
            ).also {
                timer.observeDuration()
            }.let { Profilresultat.Funnet(it) }
        }

    override suspend fun finnSaksbehandlerMedTilganger(navIdent: String): Saksbehandler? {
        try {
            val token = tokenProvider()
            val bruker =
                finnGraphBruker(navIdent, token, timeoutMillis = TILGANGSOPPSLAG_TIMEOUT_MILLIS)
                    ?: return null

            val medlemskap =
                httpClient
                    .get("$graphBrukereUrl/${bruker.id}/memberOf") {
                        parameter("\$select", "id")
                        bearerAuth(token)
                        timeout { requestTimeoutMillis = TILGANGSOPPSLAG_TIMEOUT_MILLIS }
                    }.body<GraphMedlemskapsside>()
            check(medlemskap.nesteSide == null)
            val grupper = medlemskap.value.map { it.id.toString() }
            return Saksbehandler(navIdent, grupper.toSet(), tilgangMapper.map(grupper))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw SaksbehandlerTilgangsoppslagFeilet()
        }
    }

    private suspend fun finnGraphBruker(
        navIdent: String,
        token: String,
        timeoutMillis: Long? = null,
    ): GraphBruker? {
        // I OData escapes ' som '' for at verdien ikke skal kunne endre filteret.
        val escapetNavIdent = navIdent.replace("'", "''")
        val brukere =
            httpClient
                .get(graphBrukereUrl) {
                    parameter("\$count", true)
                    parameter("\$filter", "onPremisesSamAccountName eq '$escapetNavIdent'")
                    parameter("\$select", "id,givenName,surname,streetAddress")
                    header("ConsistencyLevel", "eventual")
                    bearerAuth(token)
                    if (timeoutMillis != null) timeout { requestTimeoutMillis = timeoutMillis }
                }.body<GraphBrukersøk>()
                .value
        return if (brukere.isEmpty()) null else brukere.single()
    }

    private data class Enhet(
        val navn: String,
    )

    private data class GraphBrukersøk(
        val value: List<GraphBruker>,
    )

    private data class GraphMedlemskapsside(
        val value: List<GraphObjektId>,
        @JsonProperty("@odata.nextLink") val nesteSide: String? = null,
    )

    private data class GraphObjektId(
        val id: UUID,
    )

    private data class GraphBruker(
        val id: UUID,
        val givenName: String,
        val surname: String,
        val streetAddress: String,
    )

    private companion object {
        const val TILGANGSOPPSLAG_TIMEOUT_MILLIS = 5_000L
    }
}

internal class SaksbehandlerTilgangsoppslagFeilet : RuntimeException()
