package no.nav.dagpenger.saksbehandling.api

import io.kotest.assertions.json.shouldEqualSpecifiedJson
import io.kotest.matchers.shouldBe
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.jackson3.jackson
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import no.nav.dagpenger.saksbehandling.Configuration
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.SakHistorikk
import no.nav.dagpenger.saksbehandling.TestHelper
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.autentisert
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigMaskinToken
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigSaksbehandlerToken
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigTokenForADGruppe
import no.nav.dagpenger.saksbehandling.api.models.PersonIdentDTO
import no.nav.dagpenger.saksbehandling.audit.TestAuditlogg
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.sak.SakMediator
import org.junit.jupiter.api.Test
import java.time.LocalDate

class SakApiTest {
    init {
        mockAzure()
    }

    private val behandlingId = UUIDv7.ny()
    private val ident = "12345678901"
    private val sakId = UUIDv7.ny()

    @Test
    fun `Skal kaste feil når det mangler autentisering`() {
        withSakApi(mockk<SakMediator>()) {
            client.get("behandling/$behandlingId/sakId").status shouldBe HttpStatusCode.Unauthorized
            client
                .post("person/sak-liste") {
                    contentType(ContentType.Application.Json)
                    setBody(PersonIdentDTO(ident = ident))
                }.status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @Test
    fun `Skal kunne hente ut sak-liste med saksbehandler og les bruker`() {
        val sak1 = Sak(opprettet = LocalDate.of(2026, 11, 1).atStartOfDay())
        val sak2 = Sak(opprettet = LocalDate.of(2025, 11, 1).atStartOfDay())
        //language=json
        val expectedJson =
            """
            [
              {
                "sakId": "${sak1.sakId}",
                "opprettetDato": "2026-11-01T00:00:00"
              },
              {
                "sakId": "${sak2.sakId}",
                "opprettetDato": "2025-11-01T00:00:00"
              }
            ]
            """.trimIndent()

        val sakMediator =
            mockk<SakMediator>().also { mediator ->
                coEvery { mediator.finnSakHistorikk(ident) } returns
                    mockk<SakHistorikk>().also {
                        every { it.alleSaker() } returns listOf(sak1, sak2)
                    }
            }

        withSakApi(sakMediator) {
            client
                .post("person/sak-liste") {
                    contentType(ContentType.Application.Json)
                    header(
                        HttpHeaders.Authorization,
                        "Bearer ${gyldigTokenForADGruppe(Configuration.saksbehandlerADGruppe)}",
                    )
                    setBody(PersonIdentDTO(ident = ident))
                }.bodyAsText() shouldEqualSpecifiedJson expectedJson

            client
                .post("person/sak-liste") {
                    contentType(ContentType.Application.Json)
                    header(
                        HttpHeaders.Authorization,
                        "Bearer ${gyldigTokenForADGruppe(Configuration.lesADgruppe)}",
                    )
                    setBody(PersonIdentDTO(ident = ident))
                }.bodyAsText() shouldEqualSpecifiedJson expectedJson
        }
    }

    @Test
    fun `Skal kunne hente ut sakId for en behandlingId`() {
        val sakMediator =
            mockk<SakMediator>().also {
                every { it.hentDagpengerSakIdForBehandlingId(behandlingId) } returns sakId
            }
        val token = gyldigMaskinToken()
        withSakApi(sakMediator) {
            client
                .get("behandling/$behandlingId/sakId") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }.bodyAsText() shouldBe sakId.toString()
        }
    }

    @Test
    fun `404 med http problem hvis sakId ikke finnes`() {
        val sakMediator =
            mockk<SakMediator>().also {
                every { it.hentDagpengerSakIdForBehandlingId(any()) } throws DataNotFoundException("Fant ikke sakId for behandling")
            }
        val token = gyldigMaskinToken()
        withSakApi(sakMediator) {
            client
                .get("behandling/$behandlingId/sakId") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                }.let {
                    it.status shouldBe HttpStatusCode.NotFound
                    //language=Json
                    it.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                          "type": "dagpenger.nav.no/saksbehandling:problem:ressurs-ikke-funnet",
                          "title": "Ressurs ikke funnet",
                          "status": 404,
                          "detail": "Fant ikke sakId for behandling",
                          "instance": "/behandling/$behandlingId/sakId"
                        }
                        """.trimIndent()
                }
        }
    }

    @Test
    fun `Skal returnere sakId når person har dagpenger-sak`() {
        val sakMediator =
            mockk<SakMediator>().also {
                every { it.finnSisteDagpengeSakId(ident) } returns sakId
            }
        val token = gyldigMaskinToken()
        withSakApi(sakMediator) {
            client
                .post("person/siste-dagpenger-sak") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody("""{"ident": "$ident"}""")
                }.let {
                    it.status shouldBe HttpStatusCode.OK
                    it.bodyAsText() shouldBe sakId.toString()
                }
        }
    }

    @Test
    fun `Skal returnere 404 når person ikke har dagpenger-sak`() {
        val sakMediator =
            mockk<SakMediator>().also {
                every { it.finnSisteDagpengeSakId("99999999999") } returns null
            }
        val token = gyldigMaskinToken()
        withSakApi(sakMediator) {
            client
                .post("person/siste-dagpenger-sak") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    contentType(ContentType.Application.Json)
                    setBody("""{"ident": "99999999999"}""")
                }.status shouldBe HttpStatusCode.NotFound
        }
    }

    @Test
    fun `Skal returnere 201 Created når behandling flyttes til ny sak`() {
        val saksbehandlerToken = gyldigSaksbehandlerToken(navIdent = TestHelper.saksbehandler.navIdent)
        val sakMediator =
            mockk<SakMediator>().also {
                coEvery {
                    it.flyttBehandlingTilNySak(
                        behandlingId = behandlingId,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } just Runs
            }
        withSakApi(sakMediator) {
            client
                .post("behandling/$behandlingId/flytt-til-ny-sak") {
                    autentisert(token = saksbehandlerToken)
                    contentType(ContentType.Application.Json)
                    setBody("""{"ident": "$ident"}""")
                }.status shouldBe HttpStatusCode.Created
        }
    }

    @Test
    fun `Skal kreve autentisering for siste-dagpenger-sak`() {
        withSakApi(mockk<SakMediator>()) {
            client
                .post("person/siste-dagpenger-sak") {
                    contentType(ContentType.Application.Json)
                    setBody("""{"ident": "$ident"}""")
                }.status shouldBe HttpStatusCode.Unauthorized
        }
    }

    private fun withSakApi(
        sakMediator: SakMediator,
        test: suspend ApplicationTestBuilder.() -> Unit,
    ) {
        testApplication {
            client =
                createClient {
                    install(ContentNegotiation) {
                        jackson()
                    }
                }

            this.application {
                installerApis(
                    oppgaveMediator = mockk(),
                    oppgaveDTOMapper = mockk(),
                    produksjonsstatistikkRepository = mockk(),
                    klageMediator = mockk(),
                    klageDTOMapper = mockk(),
                    personMediator = mockk(),
                    sakMediator = sakMediator,
                    innsendingMediator = mockk(),
                    meldingOmVedtakMediator = mockk(relaxed = true),
                    oppfølgingMediator = mockk(relaxed = true),
                    tilbakekrevingMediator = mockk(),
                    auditlogg = TestAuditlogg(),
                )
            }
            test()
        }
    }
}
