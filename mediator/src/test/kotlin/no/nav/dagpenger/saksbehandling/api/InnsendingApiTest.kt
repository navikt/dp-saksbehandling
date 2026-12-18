package no.nav.dagpenger.saksbehandling.api

import io.kotest.assertions.json.shouldEqualSpecifiedJson
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import no.nav.dagpenger.aktivitetslogg.AuditOperasjon
import no.nav.dagpenger.saksbehandling.Configuration
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TestHelper
import no.nav.dagpenger.saksbehandling.TestHelper.ISO_TIMESTAMP
import no.nav.dagpenger.saksbehandling.TilgangType.SAKSBEHANDLER
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.autentisert
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigSaksbehandlerToken
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigTokenForADGruppe
import no.nav.dagpenger.saksbehandling.audit.Auditlogg
import no.nav.dagpenger.saksbehandling.audit.TestAuditlogg
import no.nav.dagpenger.saksbehandling.hendelser.FerdigstillInnsendingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.innsending.Aksjon
import no.nav.dagpenger.saksbehandling.innsending.Innsending
import no.nav.dagpenger.saksbehandling.innsending.InnsendingMediator
import okhttp3.internal.dns.DnsMessage.Companion.response
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.util.UUID
import java.util.stream.Stream

class InnsendingApiTest {
    init {
        mockAzure()
    }

    companion object {
        @JvmStatic
        private fun lesOgSaksbehandlerADGruppeProvider(): Stream<Arguments> =
            Stream.of(
                Arguments.of(Configuration.lesADgruppe),
                Arguments.of(Configuration.saksbehandlerADGruppe),
            )
    }

    private val innsendingId = UUIDv7.ny()

    @Test
    fun `Skal kaste feil når det mangler autentisering`() {
        val innsendingMediator = mockk<InnsendingMediator>()
        withInnsendingApi(innsendingMediator) {
            client.get("innsending/$innsendingId").status shouldBe HttpStatusCode.Unauthorized
            client
                .post("innsending/opprett") {
                    headers[HttpHeaders.ContentType] = "application/json"
                    //language=json
                    setBody("""{ "tullebody": "tull" }""".trimIndent())
                }.let { response ->
                    response.status shouldBe HttpStatusCode.Unauthorized
                }
            client
                .put("innsending/$innsendingId/ferdigstill") {
                    headers[HttpHeaders.ContentType] = "application/json"
                    //language=json
                    setBody("""{ "tullebody": "tull" }""".trimIndent())
                }.let { response ->
                    response.status shouldBe HttpStatusCode.Unauthorized
                }
        }
    }

    @Test
    fun `Skal opprette og auditlogge en manuell innsending`() {
        val testInnsending = TestHelper.lagInnsending(innsendingId)
        val auditlogg = TestAuditlogg()
        val sakId = UUID.randomUUID()
        val journalPostId = "123"
        val ident = "12345612345"
        val kategori = "NY_SØKNAD"
        val saksbehandler =
            Saksbehandler(
                navIdent = "saksbehandler",
                grupper = setOf("SaksbehandlerADGruppe"),
                tilganger = setOf(SAKSBEHANDLER),
            )
        val saksbehandlerToken =
            gyldigSaksbehandlerToken(
                navIdent = saksbehandler.navIdent,
            )
        val innsendingMediator =
            mockk<InnsendingMediator>().also {
                coEvery {
                    it.opprettManuelt(
                        journalpostId = journalPostId,
                        ident = ident,
                        sakId = sakId,
                        kategori = Kategori.valueOf(kategori),
                        saksbehandler = saksbehandler,
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } returns testInnsending
            }

        withInnsendingApi(innsendingMediator, auditlogg) {
            //language=Json
            client
                .post("innsending/opprett") {
                    autentisert(token = saksbehandlerToken)
                    this.header(HttpHeaders.ContentType, "application/json")
                    this.header(HttpHeaders.Accept, "application/json")
                    setBody(
                        """
                        {
                          "ident": "$ident",
                          "sakId": "$sakId",
                          "journalpostId": "$journalPostId",
                          "kategori": "$kategori"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.Created
                    response.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                          "innsendingId": "${testInnsending.innsendingId}"
                        }
                        """.trimIndent()
                }
        }
        val hendelse = auditlogg.hendelser.single()
        hendelse.operasjon shouldBe AuditOperasjon.CREATE
        hendelse.melding shouldBe "Opprettet innsending manuelt med id $innsendingId"
        hendelse.ident shouldBe testInnsending.person.ident
        hendelse.saksbehandler shouldBe saksbehandler.navIdent
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Skal kunne hente en innsending`(gruppe: String) {
        val auditlogg = TestAuditlogg()
        val innsendingResultat = Innsending.InnsendingResultat.RettTilDagpenger(UUIDv7.ny())
        val sak =
            Sak(
                sakId = UUIDv7.ny(),
                opprettet = TestHelper.opprettetNå,
            )
        val innsending =
            TestHelper.lagInnsending(
                innsendingId = innsendingId,
                vurdering = "hubba",
                innsendingResultat = innsendingResultat,
                valgtSakId = sak.sakId,
            )
        val mediator =
            mockk<InnsendingMediator>().also {
                every { it.hentInnsending(innsendingId, any()) } returns innsending
                every { it.hentAlleSaker(TestHelper.personIdent) } returns
                    listOf(
                        sak,
                    )
            }
        withInnsendingApi(mediator, auditlogg) {
            client
                .get("innsending/$innsendingId") {
                    autentisert(gyldigTokenForADGruppe(gruppe))
                    this.header(HttpHeaders.Accept, "application/json")
                }.bodyAsText() shouldEqualSpecifiedJson
                """
                {
                  "behandlingId": "${innsending.innsendingId}",
                  "journalpostId": "journalpostId",
                  "sakId": "${sak.sakId}",
                  "vurdering": "hubba",
                  "nyBehandling": {
                      "behandlingId": "${innsendingResultat.behandlingId}",
                      "behandlingType": "RETT_TIL_DAGPENGER"
                    },
                  "lovligeSaker": [
                    {
                      "sakId": "${sak.sakId}",
                      "opprettetDato": "${sak.opprettet.format(ISO_TIMESTAMP)}"
                    }
                  ]
                }
                """.trimIndent()

            auditlogg.hendelser shouldHaveSize 1
            auditlogg.hendelser.first().let {
                it.operasjon shouldBe AuditOperasjon.READ
                it.melding shouldBe "Så på innsending med id $innsendingId"
            }
        }
    }

    @Test
    fun `Skal kunne ferdigstille en innsending uten aksjon`() {
        val sakId = UUIDv7.ny()
        val slot = slot<FerdigstillInnsendingHendelse>()
        val mediator =
            mockk<InnsendingMediator>().also {
                coEvery { it.ferdigstill(capture(slot)) } returns Unit
            }
        withInnsendingApi(mediator) {
            client
                .put("innsending/$innsendingId/ferdigstill") {
                    autentisert()
                    this.header(HttpHeaders.ContentType, "application/json")
                    //language=json
                    setBody(
                        """
                        {
                            "sakId": "$sakId",
                            "vurdering": "Hubba Bubba"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                    slot.captured.let {
                        it.innsendingId shouldBe innsendingId
                        it.valgtSakId() shouldBe sakId
                        it.vurdering shouldBe "Hubba Bubba"
                        it.aksjon.type shouldBe Aksjon.Type.AVSLUTT
                    }
                }
        }
    }

    @Test
    fun `Skal kunne ferdigstille en innsending med å opprette en klagebehandling`() {
        val sakId = UUIDv7.ny()
        val slot = slot<FerdigstillInnsendingHendelse>()
        val mediator =
            mockk<InnsendingMediator>().also {
                coEvery { it.ferdigstill(capture(slot)) } returns Unit
            }
        withInnsendingApi(mediator) {
            client
                .put("innsending/$innsendingId/ferdigstill") {
                    autentisert()
                    this.header(HttpHeaders.ContentType, "application/json")
                    //language=json
                    setBody(
                        """
                        {
                            "sakId": "$sakId",
                            "vurdering": "Hubba Bubba",
                            "behandlingsvariant": "KLAGE"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                    slot.captured.let {
                        it.innsendingId shouldBe innsendingId
                        it.valgtSakId() shouldBe sakId
                        it.vurdering shouldBe "Hubba Bubba"
                        it.aksjon.type shouldBe Aksjon.Type.OPPRETT_KLAGE
                    }
                }
        }
    }

    @Test
    fun `Skal kunne ferdigstille en innsending med å opprette en manuell behandling`() {
        val sakId = UUIDv7.ny()
        val slot = slot<FerdigstillInnsendingHendelse>()
        val mediator =
            mockk<InnsendingMediator>().also {
                coEvery { it.ferdigstill(capture(slot)) } returns Unit
            }
        withInnsendingApi(mediator) {
            client
                .put("innsending/$innsendingId/ferdigstill") {
                    autentisert()
                    this.header(HttpHeaders.ContentType, "application/json")
                    //language=json
                    setBody(
                        """
                        {
                            "sakId": "$sakId",
                            "vurdering": "Hubba Bubba",
                            "behandlingsvariant": "RETT_TIL_DAGPENGER_MANUELL"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                    slot.captured.let {
                        it.innsendingId shouldBe innsendingId
                        it.valgtSakId() shouldBe sakId
                        it.vurdering shouldBe "Hubba Bubba"
                        it.aksjon.type shouldBe Aksjon.Type.OPPRETT_MANUELL_BEHANDLING
                    }
                }
        }
    }

    @Test
    fun `Skal kunne ferdigstille en innsending med å opprette en revurdering behandling`() {
        val sakId = UUIDv7.ny()
        val slot = slot<FerdigstillInnsendingHendelse>()
        val mediator =
            mockk<InnsendingMediator>().also {
                coEvery { it.ferdigstill(capture(slot)) } returns Unit
            }
        withInnsendingApi(mediator) {
            client
                .put("innsending/$innsendingId/ferdigstill") {
                    autentisert()
                    this.header(HttpHeaders.ContentType, "application/json")
                    //language=json
                    setBody(
                        """
                        {
                            "sakId": "$sakId",
                            "vurdering": "Hubba Bubba",
                            "behandlingsvariant": "RETT_TIL_DAGPENGER_REVURDERING"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                    slot.captured.let {
                        it.innsendingId shouldBe innsendingId
                        it.valgtSakId() shouldBe sakId
                        it.vurdering shouldBe "Hubba Bubba"
                        it.aksjon.type shouldBe Aksjon.Type.OPPRETT_REVURDERING_BEHANDLING
                    }
                }
        }
    }

    @Test
    fun `Skal auditlogge READ ved visning av innsending`() {
        val auditlogg = TestAuditlogg()
        val innsending = TestHelper.lagInnsending(innsendingId = innsendingId)
        val mediator =
            mockk<InnsendingMediator>().also {
                every { it.hentInnsending(innsendingId, any()) } returns innsending
                every { it.hentAlleSaker(any()) } returns emptyList()
            }

        withInnsendingApi(mediator, auditlogg = auditlogg) {
            client.get("innsending/$innsendingId") { autentisert() }
        }

        auditlogg.hendelser shouldHaveSize 1
        auditlogg.hendelser.first().let {
            it.operasjon shouldBe AuditOperasjon.READ
            it.melding shouldStartWith "Så på innsending"
            it.ident shouldBe innsending.person.ident
            it.saksbehandler shouldBe TestHelper.saksbehandler.navIdent
        }
    }

    private fun withInnsendingApi(
        innsendingMediator: InnsendingMediator,
        auditlogg: Auditlogg = TestAuditlogg(),
        test: suspend ApplicationTestBuilder.() -> Unit,
    ) {
        testApplication {
            this.application {
                installerApis(
                    oppgaveMediator = mockk(),
                    oppgaveDTOMapper = mockk(),
                    produksjonsstatistikkRepository = mockk(),
                    klageMediator = mockk(),
                    klageDTOMapper = mockk(),
                    personMediator = mockk(),
                    sakMediator = mockk(),
                    innsendingMediator = innsendingMediator,
                    meldingOmVedtakMediator = mockk(relaxed = true),
                    oppfølgingMediator = mockk(relaxed = true),
                    tilbakekrevingMediator = mockk(relaxed = true),
                    auditlogg = auditlogg,
                )
            }
            test()
        }
    }
}
