package no.nav.dagpenger.saksbehandling.journalpost

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpProtocolVersion
import io.ktor.server.auth.UserIdPrincipal
import io.prometheus.metrics.model.registry.PrometheusRegistry
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import no.nav.dagpenger.saksbehandling.skjerming.createHttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

interface JournalpostOppslag {
    suspend fun hentJournalpost(
        journalpostId: String,
        ident: String,
        saksbehandlerToken: String,
    ): Journalpost
}

class JournalpostOppslagImpl(
    private val safJournalpostOppslag: SafJournalpostOppslag,
    private val pdlKlient: PDLKlient

) : JournalpostOppslag {
    override suspend fun hentJournalpost(
        journalpostId: String,
        ident: String,
        saksbehandlerToken: String
    ): Journalpost {
        val journalpost = safJournalpostOppslag.hentJournalpost(
            journalpostId = journalpostId,
            saksbehandlerToken = saksbehandlerToken
        )

        val identer = pdlKlient.identer(ident).getOrThrow().map {
            it.ident
        }

        return if (!identer.contains(journalpost.bruker?.id)) {
            throw IllegalStateException("Fant ikke identer i PDL")
        } else {
            Journalpost(
                journalpost.journalpostId,
                journalpost.dokumenter?.first()?.brevkode ?: throw IllegalStateException("Fant ikke brevkode"),
            )
        }
    }
}


class SafJournalpostOppslag(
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
    ): SafRespons.Journalpost =
        httpClient
            .post(url) {
                header(HttpHeaders.Authorization, "Bearer ${tokenProvider(saksbehandlerToken)}")
                header(HttpHeaders.ContentType, "application/json")
                header(HttpHeaders.Accept, "application/json")
                setBody(JournalpostQuery(journalpostId))
            }.bodyAsText()
            .let { body ->
                objectMapper.readValue(body, SafRespons::class.java)?.data?.journalpost
            } ?: throw IllegalStateException("Feil ved henting av journalpost")
}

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

data class SafRespons(
    val data: Data?,
    val errors: List<SafFeil>?,
) {
    data class Data(
        val journalpost: Journalpost?,
    )

    data class SafFeil(
        val message: String?,
        val extensions: Extensions?,
    ) {
        data class Extensions(
            val code: String?,
        )
    }

    data class Journalpost(
        val journalpostId: String,
        val journalposttype: String?,
        val tema: String?,
        val datoOpprettet: String,
        val relevanteDatoer: List<RelevantDato>?,
        val bruker: Bruker?,
        val dokumenter: List<Dokument>?,
    )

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

data class Journalpost(
    val journalpostId: String,
    val skjemaKode: String,
)
