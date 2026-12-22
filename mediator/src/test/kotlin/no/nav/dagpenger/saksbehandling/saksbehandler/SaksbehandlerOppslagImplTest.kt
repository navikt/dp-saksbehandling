package no.nav.dagpenger.saksbehandling.saksbehandler

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.ServerResponseException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.prometheus.metrics.model.registry.PrometheusRegistry
import io.prometheus.metrics.model.snapshots.HistogramSnapshot
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.getSnapShot
import org.junit.jupiter.api.Test

class SaksbehandlerOppslagImplTest {
    val enhet =
        BehandlerDTOEnhetDTO(
            navn = "Test Enhet",
            enhetNr = "1234",
            postadresse = "Postboks 5678, Test, 1234 Oslo",
        )
    private val saksbehandler =
        BehandlerDTO(
            ident = "navIdent",
            fornavn = "sonet",
            etternavn = "electram",
            enhet = enhet,
        )

    private val mockTokenProvider = { "mockToken" }

    private val mockEngine =
        MockEngine { request ->
            when (request.url.encodedPath) {
                "/v1.0/users" ->
                    respond(
                        content =
                            """
                            {
                                "value": [
                                    {
                                        "givenName": "${saksbehandler.fornavn}",
                                        "surname": "${saksbehandler.etternavn}",
                                        "streetAddress": "${enhet.enhetNr}"
                                    }
                                ]
                            }
                            """.trimIndent(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )

                "/api/v1/enhet/${enhet.enhetNr}" ->
                    respond(
                        content = """{"navn": "${enhet.navn}"}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )

                "/api/v1/enhet/1234/kontaktinformasjon" ->
                    respond(
                        content =
                            """{"postadresse": {"postnummer": "1234", "poststed": "Oslo", "type": "postboksadresse",
                            | "postboksnummer": "5678", "postboksanlegg": "Test"}}
                            """.trimMargin(),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )

                else -> respondError(HttpStatusCode.NotFound)
            }
        }

    private fun lagOppslag(
        engine: MockEngine,
        registry: PrometheusRegistry = PrometheusRegistry(),
    ) = SaksbehandlerOppslagImpl(
        norgBaseUrl = "http://localhost",
        msGraphBaseUrl = "http://localhost",
        tokenProvider = mockTokenProvider,
        prometheusRegistry = registry,
        engine = engine,
    )

    @Test
    fun `test hentSaksbehandler happy days `(): Unit =
        runBlocking {
            val registry = PrometheusRegistry()
            val result = lagOppslag(mockEngine, registry).hentSaksbehandler(saksbehandler.ident)
            result shouldBe saksbehandler
            registry
                .getSnapShot<HistogramSnapshot> {
                    it == "dp_saksbehandling_saksbehandler_oppslag_duration"
                }.dataPoints.size shouldBe 1
        }

    @Test
    fun `Cachet nulltreff gir bare ukjent behandler ved oppslag med fallback`(): Unit =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        content = """{"value": []}""",
                        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                    )
                }
            val oppslag = CachedSaksbehandlerOppslag(lagOppslag(engine), PrometheusRegistry())

            val fallback = oppslag.hentSaksbehandlerEllerDefault(saksbehandler.ident)
            fallback.fornavn shouldBe "UKJENT(${saksbehandler.ident})"
            shouldThrow<NoSuchElementException> {
                oppslag.hentSaksbehandler(saksbehandler.ident)
            }
            engine.requestHistory.size shouldBe 1
        }

    @Test
    fun `Teknisk feil fra Graph gir ikke fallback`(): Unit =
        runBlocking {
            val oppslag = lagOppslag(MockEngine { respondError(HttpStatusCode.ServiceUnavailable) })

            shouldThrow<ServerResponseException> {
                oppslag.hentSaksbehandlerEllerDefault(saksbehandler.ident)
            }
        }
}
