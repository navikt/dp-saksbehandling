package no.nav.dagpenger.saksbehandling.saksbehandler

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.RedirectResponseException
import io.ktor.client.plugins.ServerResponseException
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.prometheus.metrics.model.registry.PrometheusRegistry
import io.prometheus.metrics.model.snapshots.HistogramSnapshot
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.TilgangMapper
import no.nav.dagpenger.saksbehandling.TilgangType
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.getSnapShot
import org.junit.jupiter.api.Test

class SaksbehandlerOppslagImplTest {
    @Test
    fun `Profiloppslaget følger ikke redirects fra Graph`(): Unit =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        content = "",
                        status = HttpStatusCode.Found,
                        headers = headersOf(HttpHeaders.Location, "/v1.0/annen"),
                    )
                }

            shouldThrow<RedirectResponseException> {
                lagOppslag(engine).finnSaksbehandlerprofil("A000001")
            }
            engine.requestHistory.map { it.url.encodedPath } shouldBe listOf("/v1.0/users")
        }

    @Test
    fun `Tilgangsoppslaget bruker gruppene fra ett svar og slår opp på nytt ved neste kall`(): Unit =
        runBlocking {
            val brukerId = "00000000-0000-0000-0000-000000000001"
            val saksbehandlergruppe = "00000000-0000-0000-0000-000000000002"
            val egenansattgruppe = "00000000-0000-0000-0000-000000000003"
            val gruppeSti = "/v1.0/users/$brukerId/memberOf"
            val engine =
                MockEngine { request ->
                    val json =
                        when {
                            request.url.encodedPath == "/v1.0/users" && request.url.parameters["side"] == null -> {
                                request.url.parameters["\$select"]
                                    ?.split(",")
                                    ?.toSet() shouldBe
                                    setOf("id", "givenName", "surname", "streetAddress")
                                """
                                {
                                  "value":[{"id":"$brukerId","givenName":"Test","surname":"Bruker","streetAddress":"1234"}],
                                  "@odata.nextLink":"https://graph.example/v1.0/users?side=2"
                                }
                                """.trimIndent()
                            }
                            else -> """{"value":[{"id":"$saksbehandlergruppe"},{"id":"$egenansattgruppe"}]}"""
                        }
                    respond(json, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
                }
            val oppslag =
                CachedSaksbehandlerOppslag(
                    lagOppslag(
                        engine = engine,
                        msGraphBaseUrl = "https://graph.example",
                        tilgangMapper = TilgangMapper(saksbehandlergruppe, "beslutter", egenansattgruppe, "fortrolig", "strengt", "utland"),
                    ),
                    PrometheusRegistry(),
                )

            repeat(2) {
                oppslag.finnSaksbehandlerMedTilganger("A000001")?.tilganger shouldBe
                    setOf(TilgangType.SAKSBEHANDLER, TilgangType.EGNE_ANSATTE)
            }
            engine.requestHistory.map { it.url.encodedPath } shouldBe List(2) { listOf("/v1.0/users", gruppeSti) }.flatten()
        }

    @Test
    fun `Avvist tilgangsoppslag er ikke det samme som en ukjent saksbehandler`(): Unit =
        runBlocking {
            val ukjent = MockEngine { respond("""{"value":[]}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            val avvist = MockEngine { respondError(HttpStatusCode.Forbidden) }

            lagOppslag(ukjent).finnSaksbehandlerMedTilganger("A000001") shouldBe null
            shouldThrow<SaksbehandlerTilgangsoppslagFeilet> {
                lagOppslag(avvist).finnSaksbehandlerMedTilganger("A000001")
            }
        }

    @Test
    fun `Oppslagene godtar alle identformater og escaper apostrof i Graph-filteret`(): Unit =
        runBlocking {
            val engine = MockEngine { respond("""{"value":[]}""", headers = headersOf(HttpHeaders.ContentType, "application/json")) }
            val oppslag = lagOppslag(engine)

            oppslag.finnSaksbehandlerMedTilganger("annet-format") shouldBe null
            oppslag.finnSaksbehandlerMedTilganger("X' or givenName eq 'Y") shouldBe null
            oppslag.finnSaksbehandlerprofil("X' or givenName eq 'Y") shouldBe SaksbehandlerOppslag.Profilresultat.IkkeFunnet

            engine.requestHistory.map { it.url.parameters["\$filter"] } shouldBe
                listOf(
                    "onPremisesSamAccountName eq 'annet-format'",
                    "onPremisesSamAccountName eq 'X'' or givenName eq ''Y'",
                    "onPremisesSamAccountName eq 'X'' or givenName eq ''Y'",
                )
        }

    @Test
    fun `Tilgangsoppslaget avviser et ufullstendig gruppesvar uten å hente neste side`(): Unit =
        runBlocking {
            val brukerId = "00000000-0000-0000-0000-000000000001"
            val engine =
                MockEngine { request ->
                    val json =
                        if (request.url.encodedPath == "/v1.0/users") {
                            """{"value":[{"id":"$brukerId","givenName":"Test","surname":"Bruker","streetAddress":"1234"}]}"""
                        } else {
                            """{"value":[],"@odata.nextLink":"https://graph.example/v1.0/users/$brukerId/memberOf?side=2"}"""
                        }
                    respond(
                        json,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }

            shouldThrow<SaksbehandlerTilgangsoppslagFeilet> {
                lagOppslag(engine, msGraphBaseUrl = "https://graph.example").finnSaksbehandlerMedTilganger("A000001")
            }
            engine.requestHistory.map { it.url.encodedPath } shouldBe listOf("/v1.0/users", "/v1.0/users/$brukerId/memberOf")
        }

    @Test
    fun `Tilgangsoppslaget avviser en bruker uten Graph-id før det henter medlemskap`(): Unit =
        runBlocking {
            val engine =
                MockEngine {
                    respond(
                        """{"value":[{"givenName":"Test","surname":"Bruker","streetAddress":"1234"}]}""",
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }

            shouldThrow<SaksbehandlerTilgangsoppslagFeilet> {
                lagOppslag(engine).finnSaksbehandlerMedTilganger("A000001")
            }
            engine.requestHistory.map { it.url.encodedPath } shouldBe listOf("/v1.0/users")
        }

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
                                        "id": "00000000-0000-0000-0000-000000000001",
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
        msGraphBaseUrl: String = "http://localhost",
        tilgangMapper: TilgangMapper = TilgangMapper("saksbehandler", "beslutter", "egenansatt", "fortrolig", "strengt", "utland"),
    ) = SaksbehandlerOppslagImpl(
        norgBaseUrl = "http://localhost",
        msGraphBaseUrl = msGraphBaseUrl,
        tokenProvider = mockTokenProvider,
        tilgangMapper = tilgangMapper,
        prometheusRegistry = registry,
        engine = engine,
    )

    @Test
    fun `Profiloppslaget henter navn fra Graph og enhetsinformasjon fra Norg`(): Unit =
        runBlocking {
            val registry = PrometheusRegistry()
            val result = lagOppslag(mockEngine, registry).hentSaksbehandlerprofil(saksbehandler.ident)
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

            val fallback = oppslag.hentSaksbehandlerprofilEllerUkjent(saksbehandler.ident)
            fallback.fornavn shouldBe "UKJENT(${saksbehandler.ident})"
            shouldThrow<NoSuchElementException> {
                oppslag.hentSaksbehandlerprofil(saksbehandler.ident)
            }
            engine.requestHistory.size shouldBe 1
        }

    @Test
    fun `Teknisk feil fra Graph gir ikke fallback`(): Unit =
        runBlocking {
            val oppslag = lagOppslag(MockEngine { respondError(HttpStatusCode.ServiceUnavailable) })

            shouldThrow<ServerResponseException> {
                oppslag.hentSaksbehandlerprofilEllerUkjent(saksbehandler.ident)
            }
        }
}
