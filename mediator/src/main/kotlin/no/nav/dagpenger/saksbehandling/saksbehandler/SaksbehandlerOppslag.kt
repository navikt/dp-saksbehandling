package no.nav.dagpenger.saksbehandling.saksbehandler

import com.github.benmanes.caffeine.cache.Caffeine
import dev.hsbrysk.caffeine.CoroutineCache
import dev.hsbrysk.caffeine.buildCoroutine
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.serialization.jackson3.jackson
import io.prometheus.metrics.core.metrics.Counter
import io.prometheus.metrics.core.metrics.Histogram
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import no.nav.dagpenger.saksbehandling.Configuration
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslag.Resultat
import no.nav.dagpenger.saksbehandling.serder.applyDefault
import java.util.concurrent.TimeUnit

private val sikkerlogg = KotlinLogging.logger("tjenestekall")
private val logger = KotlinLogging.logger { }

interface SaksbehandlerOppslag {
    suspend fun finnSaksbehandler(navIdent: String): Resultat

    suspend fun hentSaksbehandler(navIdent: String): BehandlerDTO =
        when (val resultat = finnSaksbehandler(navIdent)) {
            is Resultat.Funnet -> resultat.behandler
            Resultat.IkkeFunnet -> throw NoSuchElementException("Fant ikke saksbehandler")
        }

    suspend fun hentSaksbehandlerEllerDefault(navIdent: String): BehandlerDTO =
        when (val resultat = finnSaksbehandler(navIdent)) {
            is Resultat.Funnet -> resultat.behandler
            Resultat.IkkeFunnet -> defaultBehandler(navIdent)
        }

    private fun defaultBehandler(navIdent: String): BehandlerDTO =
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

    sealed interface Resultat {
        data class Funnet(
            val behandler: BehandlerDTO,
        ) : Resultat

        data object IkkeFunnet : Resultat
    }
}

internal class CachedSaksbehandlerOppslag(
    private val saksbehandlerOppslag: SaksbehandlerOppslag,
    registry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
) : SaksbehandlerOppslag {
    private val cache: CoroutineCache<String, Resultat> =
        Caffeine
            .newBuilder()
            .maximumSize(500)
            .expireAfterWrite(1, TimeUnit.DAYS)
            .buildCoroutine()

    private val counter = registry.lagCounter()

    override suspend fun finnSaksbehandler(navIdent: String): Resultat {
        var treff = true
        val resultat =
            cache.get(navIdent) {
                treff = false
                saksbehandlerOppslag.finnSaksbehandler(navIdent)
            }
        when (treff) {
            true -> counter.hit()
            false -> counter.miss()
        }
        if (resultat is Resultat.Funnet) {
            sikkerlogg.info { "Hentet saksbehandler: ${resultat.behandler}" }
        }
        return resultat
    }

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
    private val msGraphBaseUrl: String = Configuration.msGraphBaseUrl,
    private val tokenProvider: () -> String,
    prometheusRegistry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
    engine: HttpClientEngine = CIO.create { },
) : SaksbehandlerOppslag {
    private val httpClient =
        HttpClient(engine = engine) {
            expectSuccess = true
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

    override suspend fun finnSaksbehandler(navIdent: String): Resultat =
        coroutineScope {
            sikkerlogg.info { "Henter saksbehandler for navIdent: $navIdent" }
            val timer = histogram.startTimer()
            val users =
                httpClient
                    .get(urlString = "$msGraphBaseUrl/v1.0/users") {
                        parameter("\$count", true)
                        parameter("\$filter", "onPremisesSamAccountName eq '$navIdent'")
                        parameter("\$select", "streetAddress,givenName,surname")
                        header("Authorization", "Bearer ${tokenProvider.invoke()}")
                        header("ConsistencyLevel", "eventual")
                    }.body<UserResponse>()
                    .value

            if (users.isEmpty()) return@coroutineScope Resultat.IkkeFunnet
            val user = users.single()

            val enhetsNr = user.streetAddress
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
                fornavn = user.givenName,
                etternavn = user.surname,
                enhet =
                    BehandlerDTOEnhetDTO(
                        navn = enhet.await().navn,
                        enhetNr = enhetsNr,
                        postadresse = kontaktInformasjon.await().formatertPostAdresse(),
                    ),
            ).also {
                logger.info { "Hentet saksbehandler $it på ${timer.observeDuration()} nanosekunder" }
            }.let { Resultat.Funnet(it) }
        }

    private data class Enhet(
        val navn: String,
    )

    private data class UserResponse(
        val value: List<User>,
    )

    private data class User(
        val givenName: String,
        val surname: String,
        val streetAddress: String,
    )
}
