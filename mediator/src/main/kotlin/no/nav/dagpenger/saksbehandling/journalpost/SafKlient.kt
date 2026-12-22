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
import java.time.LocalDateTime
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
    ): SafJournalpost =
        httpClient
            .post(url) {
                header(HttpHeaders.Authorization, "Bearer ${tokenProvider(saksbehandlerToken)}")
                header(HttpHeaders.ContentType, "application/json")
                header(HttpHeaders.Accept, "application/json")
                setBody(JournalpostQuery(journalpostId))
            }.bodyAsText()
            .let { body -> SafRespons.fromJson(body) }
            .data
            ?.journalpost
            ?: throw SafException("Fant ikke journalpost $journalpostId")

    private data class JournalpostQuery(
        val variables: Map<String, String>,
    ) {
        constructor(journalpostId: String) : this(mapOf("journalpostId" to journalpostId))

        @Suppress("unused")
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

    private data class SafRespons(
        val data: Data? = null,
        val errors: List<SafFeil> = emptyList(),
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
            val journalpost: SafJournalpost? = null,
        )

        data class SafFeil(
            val message: String? = null,
            val extensions: Extensions? = null,
        ) {
            data class Extensions(
                val code: String? = null,
            )
        }
    }
}

data class SafJournalpost(
    val journalpostId: String,
    val journalposttype: String? = null,
    val tema: String? = null,
    val relevanteDatoer: List<RelevantDato> = emptyList(),
    val bruker: Bruker? = null,
    val dokumenter: List<Dokument> = emptyList(),
) {
    fun tilJournalpost(): Journalpost =
        Journalpost(
            journalpostId = journalpostId,
            tema = påkrevd(tema, "tema"),
            journalposttype = påkrevd(journalposttype, "journalposttype"),
            ident = påkrevd(bruker?.id, "bruker"),
            mottattTidspunkt =
                påkrevd(
                    relevanteDatoer.firstOrNull { it.datotype == "DATO_REGISTRERT" }?.let { LocalDateTime.parse(it.dato) },
                    "DATO_REGISTRERT",
                ),
            skjemaKode = påkrevd(dokumenter.firstOrNull()?.brevkode, "skjemakode"),
        )

    private fun <T> påkrevd(
        verdi: T?,
        felt: String,
    ): T = verdi ?: throw UlovligJournalpost("Journalpost $journalpostId mangler $felt")

    data class RelevantDato(
        val dato: String,
        val datotype: String,
    )

    data class Bruker(
        val id: String?,
        val type: String?,
    ) {
        override fun toString(): String = "Bruker(type=$type, id=<REDACTED>)"
    }

    data class Dokument(
        val dokumentInfoId: String,
        val brevkode: String?,
    )
}

class SafException(
    message: String,
    t: Throwable? = null,
) : RuntimeException(message, t)
