package no.nav.dagpenger.saksbehandling.journalpost

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.prometheus.metrics.model.registry.PrometheusRegistry
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import no.nav.dagpenger.saksbehandling.skjerming.createHttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class SafKlient(
    private val url: String,
    private val tokenProvider: (String) -> String,
    private val httpClient: HttpClient = lagSafHttpClient(),
) {
    companion object {
        fun lagSafHttpClient(
            engine: HttpClientEngine = CIO.create {},
            registry: PrometheusRegistry = PrometheusRegistry.defaultRegistry,
            timeout: Duration = 15.seconds,
        ): HttpClient =
            createHttpClient(
                prometheusRegistry = registry,
                engine = engine,
                metricsBaseName = "dp_saksbehandling_saf_httpklient",
            ) {
                install(HttpTimeout) {
                    this.requestTimeoutMillis = timeout.inWholeMilliseconds
                }
            }
    }

    suspend fun hentJournalpost(
        journalpostId: String,
        saksbehandlerToken: String,
    ): String =
        httpClient
            .post(url) {
                header(HttpHeaders.Authorization, "Bearer ${tokenProvider(saksbehandlerToken)}")
                header(HttpHeaders.ContentType, "application/json")
                header(HttpHeaders.Accept, "application/json")
                setBody(JournalpostQuery(journalpostId))
            }.bodyAsText()
            .let { body -> SafRespons.fromJson(body) }
            .data.journalpost

    private data class JournalpostQuery(
        val variables: Map<String, String>,
    ) {
        constructor(journalpostId: String) : this(mapOf("journalpostId" to journalpostId))

        val query: String =
            //language=Graphql
            """
            query(${'$'}journalpostId: String!) {
              journalpost(journalpostId: ${'$'}journalpostId) {
                journalpostId
                journalposttype
                tema
                datoOpprettet
                relevanteDatoer {
                  dato
                  datotype
                }
                bruker {
                  id
                  type
                }
                dokumenter {
                  dokumentInfoId
                  brevkode
                }
              }
            }
            """.trimIndent()
    }

    private class SafRespons private constructor(
        val data: Data,
        val errors: List<SafFeil>,
    ) {
        companion object {
            fun fromJson(json: String): SafRespons {
                val safRespons =
                    try {
                        objectMapper.readValue(json, SafRespons::class.java)
                    } catch (e: Exception) {
                        throw SafException("Kunne ikke parse json", e)
                    }

                if (safRespons.errors.isNotEmpty()) {
                    throw SafException("Saf response inneholder feil: ${safRespons.errors}")
                }
                return safRespons
            }
        }

        data class Data(
            val journalpost: String,
        )

        data class SafFeil(
            val message: String,
            val extensions: Extensions,
        ) {
            data class Extensions(
                val code: String,
            )
        }
    }
}

class SafException(
    message: String,
    t: Throwable? = null,
) : RuntimeException(message, t)
