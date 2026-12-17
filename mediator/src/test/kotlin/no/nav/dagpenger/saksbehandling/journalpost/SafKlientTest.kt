package no.nav.dagpenger.saksbehandling.journalpost

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.ClientRequestException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.journalpost.SafKlient.Companion.lagSafHttpClient
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class SafKlientTest {
    private val aktørId = "1234567890123"
    private val safUrl = "https://saf.example.test/graphql"

    private fun journalpostJson() =
        """
        {
          "data": {
            "journalpost": {
              "journalpostId": "123",
              "journalposttype": "I",
              "tema": "DAG",
              "datoOpprettet": "2026-12-02T08:00:00",
              "relevanteDatoer": [{ "dato": "2026-12-01T10:15:30", "datotype": "DATO_REGISTRERT" }],
              "bruker": { "id": "$aktørId", "type": "AKTOERID" },
              "dokumenter": [{ "dokumentInfoId": "1", "brevkode": "NAV 04-01.03" }]
            }
          }
        }
        """.trimIndent()

    private fun hent(
        respons: String,
        status: HttpStatusCode = HttpStatusCode.OK,
    ) = hent(
        MockEngine {
            respond(respons, status = status, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        },
    )

    private fun hent(engine: MockEngine) =
        runBlocking {
            lagSafHttpClient(engine, registry = PrometheusRegistry()).use { httpClient ->
                SafKlient(
                    url = safUrl,
                    tokenProvider = {
                        it shouldBe "saksbehandler-token"
                        "saf-token"
                    },
                    httpClient = httpClient,
                ).hentJournalpost("123", "saksbehandler-token")
            }
        }

    @Test
    fun `sender journalpost-ID og SAF-token til GraphQL-endepunktet`() {
        hent(
            MockEngine { request ->
                request.method shouldBe HttpMethod.Post
                request.url.toString() shouldBe safUrl
                request.headers[HttpHeaders.Authorization] shouldBe "Bearer saf-token"
                val body = objectMapper.readTree(request.body.toByteArray())
                body["variables"]["journalpostId"].stringValue() shouldBe "123"
                body["query"].stringValue() shouldContain "journalpost(journalpostId: \$journalpostId)"
                respond(journalpostJson(), headers = headersOf(HttpHeaders.ContentType, "application/json"))
            },
        )
    }

    @Test
    fun `mapper SAF-respons til journalpost`() {
        hent(journalpostJson()).tilJournalpost().let {
            it.journalpostId shouldBe "123"
            it.skjemaKode shouldBe "NAV 04-01.03"
            it.mottattTidspunkt shouldBe LocalDateTime.of(2026, 12, 1, 10, 15, 30)
            it.tilhører(listOf(aktørId)) shouldBe true
        }
    }

    @Test
    fun `avviser journalpost uten bruker`() {
        shouldThrow<UlovligJournalpost> {
            hent(journalpostJson().replace(""""bruker": { "id": "$aktørId", "type": "AKTOERID" },""", "")).tilJournalpost()
        }
    }

    @Test
    fun `kaster SafException når SAF svarer med feil`() {
        shouldThrow<SafException> {
            hent("""{ "data": { "journalpost": null }, "errors": [{ "message": "Fant ikke", "extensions": { "code": "not_found" } }] }""")
        }
    }

    @Test
    fun `avviser HTTP 403 fra SAF`() {
        shouldThrow<ClientRequestException> {
            hent("{}", status = HttpStatusCode.Forbidden)
        }.response.status shouldBe HttpStatusCode.Forbidden
    }

    @Test
    fun `avviser GraphQL-tilgangsfeil selv om SAF svarer HTTP 200`() {
        shouldThrow<SafException> {
            hent("""{"data":{"journalpost":null},"errors":[{"extensions":{"code":"forbidden"}}]}""")
        }
    }

    @Test
    fun `kaster SafException når journalpost mangler`() {
        shouldThrow<SafException> { hent("""{ "data": { "journalpost": null } }""") }
    }

    @Disabled("Manuell test mot SAF i dev. Krever gyldig OBO-token.")
    @Test
    fun e2e() {
        SafKlient(
            url = "https://saf-q2.dev-fss-pub.nais.io/graphql",
            tokenProvider = {
                """""".trimIndent()
            },
            httpClient = lagSafHttpClient(),
        ).let {
            runBlocking {
                print(it.hentJournalpost("454255028", "asfdasf"))
            }
        }
    }
}
