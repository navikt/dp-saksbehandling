package no.nav.dagpenger.saksbehandling.journalpost

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.prometheus.metrics.model.registry.PrometheusRegistry
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.journalpost.SafKlient.Companion.lagSafHttpClient
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class SafKlientTest {
    private val aktørId = "1234567890123"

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

    private fun hent(respons: String) =
        runBlocking {
            val engine =
                MockEngine {
                    respond(respons, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            SafKlient(
                url = "http://saf/graphql",
                tokenProvider = { it },
                httpClient = lagSafHttpClient(engine, registry = PrometheusRegistry()),
            ).hentJournalpost("123", "token")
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
    fun `kaster SafException når journalpost mangler`() {
        shouldThrow<SafException> { hent("""{ "data": { "journalpost": null } }""") }
    }

    @Disabled("Manuell test mot SAF i dev. Krever gyldig OBO-token.")
    @Test
    fun hubba() {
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
