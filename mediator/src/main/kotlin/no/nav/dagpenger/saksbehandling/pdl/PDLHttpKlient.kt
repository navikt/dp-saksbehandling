package no.nav.dagpenger.saksbehandling.pdl

import com.fasterxml.jackson.annotation.JsonInclude
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.serialization.jackson3.jackson
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.coroutines.CancellationException
import no.nav.dagpenger.ktor.client.metrics.PrometheusMetricsPlugin
import no.nav.dagpenger.pdl.PDLIdent
import no.nav.dagpenger.pdl.PDLPerson
import no.nav.dagpenger.pdl.PDLPerson.AdressebeskyttelseGradering.FORTROLIG
import no.nav.dagpenger.pdl.PDLPerson.AdressebeskyttelseGradering.STRENGT_FORTROLIG
import no.nav.dagpenger.pdl.PDLPerson.AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND
import no.nav.dagpenger.pdl.PDLPerson.AdressebeskyttelseGradering.UGRADERT
import no.nav.dagpenger.pdl.createPersonOppslag
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering
import no.nav.dagpenger.saksbehandling.SikkerhetstiltakIntern
import no.nav.dagpenger.saksbehandling.serder.applyDefault

private val logger = KotlinLogging.logger { }
private val sikkerLogg = KotlinLogging.logger("tjenestekall")

internal class PDLHttpKlient(
    url: String,
    private val tokenSupplier: () -> String,
    httpClient: HttpClient = defaultHttpClient(),
) : PDLKlient {
    private val hentPersonClient =
        createPersonOppslag(
            url = "$url/graphql",
            httpClient = httpClient,
        )

    override suspend fun erAdressebeskyttet(ident: String): Result<Boolean> =
        hentPerson(ident)
            .map {
                when (it.adresseBeskyttelse) {
                    FORTROLIG -> true
                    STRENGT_FORTROLIG -> true
                    STRENGT_FORTROLIG_UTLAND -> true
                    UGRADERT -> false
                }
            }

    override suspend fun person(ident: String): Result<PDLPersonIntern> =
        hentPerson(ident)
            .map { pdlPerson ->
                PDLPersonIntern(
                    ident = pdlPerson.fodselnummer,
                    fornavn = pdlPerson.fornavn,
                    etternavn = pdlPerson.etternavn,
                    mellomnavn = pdlPerson.mellomnavn,
                    alder = pdlPerson.alder.toInt(),
                    statsborgerskap = pdlPerson.statsborgerskap,
                    kjønn = pdlPerson.kjonn,
                    fødselsdato = pdlPerson.fodselsdato,
                    adresseBeskyttelseGradering = pdlPerson.adresseBeskyttelseGradering(),
                    sikkerhetstiltak =
                        pdlPerson.sikkerhetstiltak.map { sikkerhetstiltakDto ->
                            SikkerhetstiltakIntern(
                                type = sikkerhetstiltakDto.tiltakstype,
                                beskrivelse = sikkerhetstiltakDto.tiltaksbeskrivelse,
                                gyldigFom = sikkerhetstiltakDto.gyldigFraOgMed,
                                gyldigTom = sikkerhetstiltakDto.gyldigTilOgMed,
                            )
                        },
                )
            }

    override suspend fun identer(ident: String): Result<List<PDLIdent>> =
        runCatching {
            hentPersonClient
                .hentIdenter(
                    ident = ident,
                    grupper =
                        listOf(
                            "AKTORID",
                            "FOLKEREGISTERIDENT",
                            "NPID",
                        ),
                    historikk = false,
                    headersMap = headersMap(),
                ).identer
        }

    private fun PDLPerson.adresseBeskyttelseGradering() =
        when (this.adresseBeskyttelse) {
            FORTROLIG -> AdressebeskyttelseGradering.FORTROLIG
            STRENGT_FORTROLIG -> AdressebeskyttelseGradering.STRENGT_FORTROLIG
            STRENGT_FORTROLIG_UTLAND -> AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND
            UGRADERT -> AdressebeskyttelseGradering.UGRADERT
        }

    private fun headersMap() =
        mapOf(
            HttpHeaders.Authorization to "Bearer ${tokenSupplier.invoke()}",
            // https://behandlingskatalog.intern.nav.no/process/purpose/DAGPENGER/486f1672-52ed-46fb-8d64-bda906ec1bc9
            "behandlingsnummer" to "B286",
            "TEMA" to "DAG",
        )

    private suspend fun hentPerson(ident: String): Result<PDLPerson> =
        kotlin
            .runCatching {
                hentPersonClient.hentPerson(
                    ident,
                    mapOf(
                        HttpHeaders.Authorization to "Bearer ${tokenSupplier.invoke()}",
                        // https://behandlingskatalog.intern.nav.no/process/purpose/DAGPENGER/486f1672-52ed-46fb-8d64-bda906ec1bc9
                        "behandlingsnummer" to "B286",
                        "TEMA" to "DAG",
                    ),
                )
            }.onFailure { e ->
                when (e) {
                    is CancellationException -> throw e
                    else -> {
                        logger.error { "Feil ved henting av personopplysninger fra PDL. Se sikkerlogg" }
                        sikkerLogg.error(e) { "Feil ved henting av personopplysninger for ident $ident" }
                    }
                }
            }
}

internal fun defaultHttpClient(
    collectorRegistry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
    engine: HttpClientEngine = CIO.create {},
) = HttpClient(engine) {
    expectSuccess = true
    install(PrometheusMetricsPlugin) {
        this.baseName = "dp_saksbehandling_pdl_http_klient"
        this.registry = collectorRegistry
    }

    install(ContentNegotiation) {
        jackson {
            applyDefault()
            changeDefaultPropertyInclusion {
                JsonInclude.Value.construct(
                    JsonInclude.Include.NON_NULL,
                    JsonInclude.Include.USE_DEFAULTS,
                )
            }
        }
    }

    install(HttpRequestRetry) {
        retryOnException(maxRetries = 5)
        this.constantDelay(
            millis = 100,
            randomizationMs = 0,
        )
    }
}
