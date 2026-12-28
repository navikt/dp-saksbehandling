package no.nav.dagpenger.saksbehandling.api

import io.kotest.assertions.json.shouldEqualJson
import io.kotest.assertions.json.shouldEqualSpecifiedJson
import io.kotest.assertions.json.shouldEqualSpecifiedJsonIgnoringOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import io.mockk.verify
import no.nav.dagpenger.aktivitetslogg.AuditOperasjon
import no.nav.dagpenger.saksbehandling.Arbeidsnotat
import no.nav.dagpenger.saksbehandling.Arbeidsnotatversjon
import no.nav.dagpenger.saksbehandling.Configuration
import no.nav.dagpenger.saksbehandling.Emneknagg.AvbrytBehandling.AVBRUTT_ANNET
import no.nav.dagpenger.saksbehandling.Emneknagg.PåVent.AVVENT_RAPPORTERINGSFRIST
import no.nav.dagpenger.saksbehandling.EmneknaggKategori
import no.nav.dagpenger.saksbehandling.FjernOppgaveAnsvarÅrsak
import no.nav.dagpenger.saksbehandling.KvalitetskontrollÅrsak
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.Companion.søkbareTilstander
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.UlovligTilstandsendringException
import no.nav.dagpenger.saksbehandling.OppgaveMedArbeidsnotat
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.ReturnerTilSaksbehandlingÅrsak
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TestHelper
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.autentisert
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigSaksbehandlerToken
import no.nav.dagpenger.saksbehandling.api.MockAzure.Companion.gyldigTokenForADGruppe
import no.nav.dagpenger.saksbehandling.api.OppgaveApiTestHelper.withOppgaveApi
import no.nav.dagpenger.saksbehandling.api.models.AdressebeskyttelseGraderingDTO
import no.nav.dagpenger.saksbehandling.api.models.AvbrytOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTORolleDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlingTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.KjonnDTO
import no.nav.dagpenger.saksbehandling.api.models.KontrollertBrevDTO
import no.nav.dagpenger.saksbehandling.api.models.KvalitetskontrollAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.LeggTilbakeAarsakDTO
import no.nav.dagpenger.saksbehandling.api.models.LovligeEndringerDTO
import no.nav.dagpenger.saksbehandling.api.models.MeldingOmVedtakKildeDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTOBehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTOTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveIdDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveOversiktResultatDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveTilstandDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonIdDTO
import no.nav.dagpenger.saksbehandling.api.models.PersonOversiktDTO
import no.nav.dagpenger.saksbehandling.api.models.SakDTO
import no.nav.dagpenger.saksbehandling.api.models.SikkerhetstiltakDTO
import no.nav.dagpenger.saksbehandling.api.models.UtlostAvTypeDTO
import no.nav.dagpenger.saksbehandling.api.models.UtsettOppgaveAarsakDTO
import no.nav.dagpenger.saksbehandling.audit.TestAuditlogg
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveOversiktResultat
import no.nav.dagpenger.saksbehandling.db.oppgave.Periode
import no.nav.dagpenger.saksbehandling.db.oppgave.Søkefilter
import no.nav.dagpenger.saksbehandling.db.person.PersonMediator
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerTilgangsoppslagFeilet
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import org.intellij.lang.annotations.Language
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.core.type.TypeReference
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.stream.Stream

class OppgaveApiTest {
    init {
        mockAzure()
    }

    private val ugyldigToken =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDI" +
            "yfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"

    companion object {
        @JvmStatic
        private fun endepunktOgHttpMetodeProvider(): Stream<Arguments> =
            Stream.of(
                Arguments.of("/oppgave", HttpMethod.Get),
                Arguments.of("/oppgave/neste", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId", HttpMethod.Get),
                Arguments.of("/oppgave/oppgaveId/tildel", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/notat", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/notat", HttpMethod.Delete),
                Arguments.of("/oppgave/oppgaveId/arbeidsnotat", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/utsett", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/legg-tilbake", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/avbryt", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/send-til-kontroll", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/returner-til-saksbehandler", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/ferdigstill", HttpMethod.Put),
                Arguments.of("/person/personId", HttpMethod.Post),
                Arguments.of("/person/${UUIDv7.ny()}", HttpMethod.Get),
                Arguments.of("/person/oppgaver", HttpMethod.Post),
                Arguments.of("/behandling/behandlingId/oppgaveId", HttpMethod.Get),
            )

        @JvmStatic
        private fun saksbehandlerendepunktProvider(): Stream<Arguments> =
            Stream.of(
                Arguments.of("/oppgave/neste", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/kontrollert-brev", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/melding-om-vedtak-kilde", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/notat", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/notat", HttpMethod.Delete),
                Arguments.of("/oppgave/oppgaveId/arbeidsnotat", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/tildel", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/utsett", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/legg-tilbake", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/send-til-kontroll", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/returner-til-saksbehandler", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/avbryt", HttpMethod.Put),
                Arguments.of("/oppgave/oppgaveId/ferdigstill", HttpMethod.Put),
            )

        @JvmStatic
        private fun lesOgSaksbehandlerADGruppeProvider(): Stream<Arguments> =
            Stream.of(
                Arguments.of(Configuration.lesADgruppe),
                Arguments.of(Configuration.saksbehandlerADGruppe),
            )
    }

    @ParameterizedTest
    @MethodSource("endepunktOgHttpMetodeProvider")
    fun `Skal avvise kall uten gyldig saksbehandler token`(
        endepunkt: String,
        httpMethod: HttpMethod,
    ) {
        withOppgaveApi {
            client
                .request(endepunkt) {
                    method = httpMethod
                    autentisert(token = ugyldigToken)
                }.status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @ParameterizedTest
    @MethodSource("saksbehandlerendepunktProvider")
    fun `Skal avvise kall med lesetilgang på endepunkter som krever saksbehandlerrolle`(
        endepunkt: String,
        httpMethod: HttpMethod,
    ) {
        withOppgaveApi {
            client
                .request(endepunkt) {
                    method = httpMethod
                    autentisert(token = gyldigTokenForADGruppe(Configuration.lesADgruppe))
                }.status shouldBe HttpStatusCode.Unauthorized
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `GET på oppgaver uten query parameters`(gruppe: String) {
        val iMorgen = LocalDate.now().plusDays(1)
        val oppgave1 =
            TestHelper.lagOppgaveOversikt(
                tilstand = KLAR_TIL_BEHANDLING,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
                utsattTil = iMorgen,
            )
        val oppgave2 =
            TestHelper.lagOppgaveOversikt(
                tilstand = KLAR_TIL_BEHANDLING,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
                skjermesSomEgneAnsatte = true,
            )

        val oppgave3 =
            TestHelper.lagOppgaveOversikt(
                tilstand = UNDER_BEHANDLING,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.søk(
                        Søkefilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            tilstander = søkbareTilstander,
                            behandlerIdent = null,
                            personIdent = null,
                            oppgaveId = null,
                            behandlingId = null,
                        ),
                    )
                } returns OppgaveOversiktResultat(listOf(oppgave1, oppgave2, oppgave3), 3)
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client.get("/oppgave") { autentisert(token = gyldigTokenForADGruppe(gruppe)) }.let { response ->
                response.status shouldBe HttpStatusCode.OK
                "${response.contentType()}" shouldContain "application/json"
                val json = response.bodyAsText()
                //language=JSON
                json shouldEqualSpecifiedJsonIgnoringOrder
                    """
                    {
                        "oppgaver": [
                            {
                                "oppgaveId": "${oppgave1.oppgaveId}",
                                "behandlingId": "${oppgave1.behandlingId}",
                                "personIdent": "${oppgave1.personIdent}",
                                "emneknagger": [],
                                "skjermesSomEgneAnsatte": ${oppgave1.skjermesSomEgneAnsatte},
                                "adressebeskyttelseGradering": "${AdressebeskyttelseGraderingDTO.UGRADERT}",
                                "tilstand": "${OppgaveTilstandDTO.KLAR_TIL_BEHANDLING}",
                                "lovligeEndringer": {
                                    "paaVentAarsaker": [],
                                    "avbrytAarsaker": [],
                                    "leggTilbakeAarsaker": []
                                },
                                "behandlerIdent": "${oppgave1.behandlerIdent}",
                                "utsattTilDato": "${oppgave1.utsattTilDato}"
                            },
                            {
                                "oppgaveId": "${oppgave2.oppgaveId}",
                                "behandlingId": "${oppgave2.behandlingId}",
                                "personIdent": "${oppgave2.personIdent}",
                                "emneknagger": [],
                                "skjermesSomEgneAnsatte": ${oppgave2.skjermesSomEgneAnsatte},
                                "adressebeskyttelseGradering": "${AdressebeskyttelseGraderingDTO.UGRADERT}",
                                "tilstand": "${OppgaveTilstandDTO.KLAR_TIL_BEHANDLING}",
                                "lovligeEndringer": {
                                    "paaVentAarsaker": [],
                                    "avbrytAarsaker": [],
                                    "leggTilbakeAarsaker": []
                                }
                            },
                            {
                                "oppgaveId": "${oppgave3.oppgaveId}",
                                "behandlingId": "${oppgave3.behandlingId}",
                                "personIdent": "${oppgave3.personIdent}",
                                "emneknagger": [],
                                "skjermesSomEgneAnsatte": ${oppgave3.skjermesSomEgneAnsatte},
                                "adressebeskyttelseGradering": "${AdressebeskyttelseGraderingDTO.UGRADERT}",
                                "tilstand": "${OppgaveTilstandDTO.UNDER_BEHANDLING}",
                                "lovligeEndringer": {
                                    "paaVentAarsaker": [
                                        "AVVENT_SVAR",
                                        "AVVENT_DOKUMENTASJON",
                                        "AVVENT_MELDEKORT",
                                        "AVVENT_PERMITTERINGSÅRSAK",
                                        "AVVENT_RAPPORTERINGSFRIST",
                                        "AVVENT_SVAR_PÅ_FORESPØRSEL",
                                        "SØKT_FOR_TIDLIG",
                                        "MANGLENDE_FUNKSJONALITET",
                                        "ANNET"
                                    ],
                                    "avbrytAarsaker": [
                                        "BEHANDLES_I_ARENA",
                                        "FLERE_SØKNADER",
                                        "TRUKKET_SØKNAD",
                                        "INGEN_BEHANDLING",
                                        "ANNET"
                                    ],
                                    "leggTilbakeAarsaker": [
                                        "MANGLER_KOMPETANSE",
                                        "INHABILITET",
                                        "FRAVÆR",
                                        "KONTROLL_AV_KLAGE",
                                        "ANNET"
                                    ],
                                    "returnerTilSaksbehandlingAarsaker": []
                                }
                            }
                        ],
                        "totaltAntallOppgaver" : 3
                    }
                    """.trimIndent()
            }
        }
    }

    @Test
    fun `Hent alle oppgaver med tilstander basert på query parameter`() {
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                val oppgaveSøkResultat =
                    listOf(
                        TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
                        TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
                    ).let {
                        OppgaveOversiktResultat(it, it.size)
                    }

                every {
                    it.søk(
                        Søkefilter(
                            periode = Periode.UBEGRENSET_PERIODE,
                            tilstander = setOf(KLAR_TIL_BEHANDLING, UNDER_BEHANDLING),
                        ),
                    )
                } returns
                    oppgaveSøkResultat
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .get("/oppgave?tilstand=KLAR_TIL_BEHANDLING&tilstand=UNDER_BEHANDLING") { autentisert() }
                .let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val oppgaveOversiktResultatDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<OppgaveOversiktResultatDTO>() {},
                        )
                    oppgaveOversiktResultatDTO.totaltAntallOppgaver shouldBe 2
                    oppgaveOversiktResultatDTO.oppgaver.size shouldBe 2
                }
        }
    }

    @Test
    fun `Hent alle oppgaver basert på emneknagg`() {
        val søkResultat =
            listOf(
                TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
                TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
            ).let {
                OppgaveOversiktResultat(it, it.size)
            }

        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.søk(
                        match {
                            it.emneknaggGruppertPerKategori ==
                                mapOf(
                                    EmneknaggKategori.RETTIGHET to
                                        setOf(
                                            "TULLBALL",
                                            "KLAGE",
                                        ),
                                ) &&
                                it.tilstander == setOf(KLAR_TIL_BEHANDLING) &&
                                it.periode == Periode.UBEGRENSET_PERIODE
                        },
                    )
                } returns søkResultat
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .get("/oppgave?tilstand=${KLAR_TIL_BEHANDLING}&rettighet=TULLBALL&rettighet=KLAGE") { autentisert() }
                .let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val oppgaveOversiktResultatDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<OppgaveOversiktResultatDTO>() {},
                        )
                    oppgaveOversiktResultatDTO.oppgaver.size shouldBe 2
                    oppgaveOversiktResultatDTO.totaltAntallOppgaver shouldBe 2
                }
        }
    }

    @Test
    fun `Hent alle oppgaver med sorteringsfelt og sortering`() {
        val søkResultat =
            listOf(
                TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
                TestHelper.lagOppgaveOversikt(tilstand = KLAR_TIL_BEHANDLING),
            ).let {
                OppgaveOversiktResultat(it, it.size)
            }

        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.søk(
                        match {
                            it.sorteringsfelt == Søkefilter.Sorteringsfelt.SAKSBEHANDLER &&
                                it.sortering == Søkefilter.Sortering.ASC &&
                                it.tilstander == søkbareTilstander &&
                                it.periode == Periode.UBEGRENSET_PERIODE
                        },
                    )
                } returns søkResultat
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .get("/oppgave?sorteringsfelt=saksbehandler&sortering=asc") { autentisert() }
                .let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val oppgaveOversiktResultatDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<OppgaveOversiktResultatDTO>() {},
                        )
                    oppgaveOversiktResultatDTO.oppgaver.size shouldBe 2
                    oppgaveOversiktResultatDTO.totaltAntallOppgaver shouldBe 2
                }
        }
    }

    @Test
    fun `Hent alle oppgaver fom, tom, mine  og tilstand`() {
        val søkResultat =
            listOf(
                TestHelper.lagOppgaveOversikt(tilstand = UNDER_BEHANDLING),
                TestHelper.lagOppgaveOversikt(tilstand = UNDER_BEHANDLING),
            ).let {
                OppgaveOversiktResultat(it, it.size)
            }

        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.søk(
                        Søkefilter(
                            periode =
                                Periode(
                                    fom = LocalDate.parse("2021-01-01"),
                                    tom = LocalDate.parse("2023-01-01"),
                                ),
                            tilstander = setOf(UNDER_BEHANDLING),
                            behandlerIdent = TestHelper.saksbehandler.navIdent,
                        ),
                    )
                } returns søkResultat
            }
        withOppgaveApi(oppgaveMediatorMock) {
            client
                .get("/oppgave?tilstand=$UNDER_BEHANDLING&fom=2021-01-01&tom=2023-01-01&mineOppgaver=true") { autentisert() }
                .let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val oppgaveOversiktResultatDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<OppgaveOversiktResultatDTO>() {},
                        )
                    oppgaveOversiktResultatDTO.oppgaver.size shouldBe 2
                    oppgaveOversiktResultatDTO.totaltAntallOppgaver shouldBe 2
                }
        }
    }

    @Test
    fun `Skal kunne lagre et notat på en oppgave`() {
        val oppgaveId = UUIDv7.ny()

        val beslutterToken =
            gyldigSaksbehandlerToken(
                adGrupper = listOf(Configuration.beslutterADGruppe),
                navIdent = TestHelper.beslutter.navIdent,
            )

        val notat = "Dette er et notat"

        @Language("JSON")
        val notatJson = """ {"tekst": "$notat"} """

        val sisteEndretTidspunkt = LocalDateTime.of(2021, 1, 1, 12, 0)
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.lagreNotat(NotatHendelse(oppgaveId, notat, TestHelper.beslutter))
                } returns sisteEndretTidspunkt
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/$oppgaveId/notat") {
                    autentisert(token = beslutterToken)
                    header(HttpHeaders.ContentType, "application/json")
                    setBody(notatJson)
                }.let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    response.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                           "sistEndretTidspunkt" : "2021-01-01T12:00:00"
                        }
                        """.trimIndent()
                }
        }
    }

    @Test
    fun `Arbeidsnotat avviser manglende versjon uten å gjengi forespørselen`() {
        val oppgaveMediator = mockk<OppgaveMediator>()
        withOppgaveApi(oppgaveMediator = oppgaveMediator) {
            val response =
                client.put("/oppgave/${UUIDv7.ny()}/arbeidsnotat") {
                    autentisert(token = gyldigTokenForADGruppe(Configuration.saksbehandlerADGruppe))
                    header(HttpHeaders.ContentType, "application/json")
                    setBody("""{"tekst":"Unikt testinnhold"}""")
                }
            response.status shouldBe HttpStatusCode.BadRequest
            response.bodyAsText().contains("Unikt testinnhold") shouldBe false
            verify(exactly = 0) { oppgaveMediator.lagreArbeidsnotat(any(), any(), any(), any()) }
        }
    }

    @Test
    fun `Skal kunne slette et notat på en oppgave`() {
        val oppgaveId = UUIDv7.ny()
        val beslutterToken =
            gyldigSaksbehandlerToken(
                adGrupper = listOf(Configuration.beslutterADGruppe),
                navIdent = TestHelper.beslutter.navIdent,
            )
        val sisteEndretTidspunkt = LocalDateTime.of(2021, 1, 1, 12, 0)
        val slettNotatHendelse = SlettNotatHendelse(oppgaveId, TestHelper.beslutter)
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.slettNotat(slettNotatHendelse)
                } returns sisteEndretTidspunkt
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .delete("/oppgave/$oppgaveId/notat") {
                    autentisert(token = beslutterToken)
                }.let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    response.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                           "sistEndretTidspunkt" : "2021-01-01T12:00:00"
                        }
                        """.trimIndent()
                }
        }
        verify(exactly = 1) { oppgaveMediatorMock.slettNotat(slettNotatHendelse) }
    }

    @Test
    fun `Skal kunne ferdigstille en oppgave`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val saksbehandlerToken = gyldigSaksbehandlerToken(navIdent = TestHelper.saksbehandler.navIdent)
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                coEvery {
                    it.ferdigstillOppgave(
                        oppgaveId = oppgave.oppgaveId,
                        saksbehandler = any(),
                        saksbehandlerToken = saksbehandlerToken,
                    )
                } just Runs
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/${oppgave.oppgaveId}/ferdigstill") {
                    autentisert(token = saksbehandlerToken)
                    contentType(ContentType.Application.Json)
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }

            coVerify(exactly = 1) {
                oppgaveMediatorMock.ferdigstillOppgave(
                    oppgaveId = oppgave.oppgaveId,
                    saksbehandler = any(),
                    saksbehandlerToken = saksbehandlerToken,
                )
            }
        }
    }

    @Test
    fun `Skal kunne sende en oppgave til kontroll`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val saksbehandlerToken = gyldigSaksbehandlerToken(navIdent = TestHelper.saksbehandler.navIdent)
        val sendTilKontrollHendelse =
            SendTilKontrollHendelse(
                oppgaveId = oppgave.oppgaveId,
                utførtAv = TestHelper.saksbehandler,
                årsak = KvalitetskontrollÅrsak.ANNET,
            )
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                coEvery { it.sendTilKontroll(sendTilKontrollHendelse, saksbehandlerToken) } just Runs
            }
        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/${oppgave.oppgaveId}/send-til-kontroll") {
                    autentisert(token = saksbehandlerToken)
                    contentType(ContentType.Application.Json)
                    setBody("""{ "aarsak": "ANNET" }""")
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }

            coVerify(exactly = 1) {
                oppgaveMediatorMock.sendTilKontroll(sendTilKontrollHendelse, saksbehandlerToken)
            }
        }
    }

    @Test
    fun `Beslutter skal kunne sende en oppgave tilbake til saksbehandler`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderKontroll(),
                saksbehandlerIdent = TestHelper.beslutter.navIdent,
            )
        val beslutterToken =
            gyldigSaksbehandlerToken(
                navIdent = TestHelper.beslutter.navIdent,
                adGrupper = listOf(Configuration.beslutterADGruppe),
            )
        val returnerTilSaksbehandlingHendelse =
            ReturnerTilSaksbehandlingHendelse(
                oppgaveId = oppgave.oppgaveId,
                årsak = ReturnerTilSaksbehandlingÅrsak.FEIL_BRUK_AV_FAGSYSTEM,
                utførtAv = TestHelper.beslutter,
            )
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                coEvery { it.returnerTilSaksbehandling(returnerTilSaksbehandlingHendelse, any()) } just Runs
            }
        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/${oppgave.oppgaveId}/returner-til-saksbehandler") {
                    autentisert(token = beslutterToken)
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {
                            "aarsak": "FEIL_BRUK_AV_FAGSYSTEM"
                        }
                        """.trimIndent(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }
            coVerify(exactly = 1) {
                oppgaveMediatorMock.returnerTilSaksbehandling(returnerTilSaksbehandlingHendelse, beslutterToken)
            }
        }
    }

    @Test
    fun `Skal kunne hente og få tildelt neste oppgave`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.KlarTilBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
                tilstandslogg =
                    OppgaveTilstandslogg(
                        Tilstandsendring(
                            tilstand = KLAR_TIL_BEHANDLING,
                            hendelse =
                                ForslagTilVedtakHendelse(
                                    ident = TestHelper.personIdent,
                                    behandletHendelseId = TestHelper.søknadId.toString(),
                                    behandletHendelseType = "Søknad",
                                    behandlingId = UUID.randomUUID(),
                                ),
                            tidspunkt = TestHelper.opprettetNå,
                        ),
                    ),
            )

        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every { it.tildelOgHentNesteOppgave(any(), any()) } returns oppgave
            }
        val pdlMock = mockk<PDLKlient>()
        coEvery { pdlMock.person(any()) } returns Result.success(TestHelper.pdlPerson)

        val auditlogg = TestAuditlogg()
        withOppgaveApi(oppgaveMediator = oppgaveMediatorMock, pdlKlient = pdlMock, auditlogg = auditlogg) {
            client
                .put("/oppgave/neste") {
                    autentisert()
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {"queryParams":"emneknagg=knagg1&emneknagg=knagg2&fom=2021-01-01&tom=2023-01-01"}
                        """.trimMargin(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val json = response.bodyAsText()
                    //language=JSON
                    json shouldEqualSpecifiedJsonIgnoringOrder
                        """
                        {
                          "behandlingId": "${oppgave.behandling.behandlingId}",
                          "person": {
                            "ident": "${oppgave.personIdent()}",
                            "fornavn": "PETTER",
                            "etternavn": "SMART",
                            "fodselsdato": "2000-01-01",
                            "kjonn": "UKJENT",
                            "statsborgerskap": "NOR",
                            "skjermesSomEgneAnsatte": ${oppgave.person.skjermesSomEgneAnsatte}
                          },
                          "emneknagger": [],
                          "tilstand": "${OppgaveTilstandDTO.KLAR_TIL_BEHANDLING}",
                          "soknadId": "${TestHelper.søknadId}"
                        }
                        """.trimIndent()
                }
            auditlogg.hendelser shouldHaveSize 1
            auditlogg.hendelser.first().let {
                it.operasjon shouldBe AuditOperasjon.READ
                it.melding shouldBe "Hentet neste oppgave (id ${oppgave.oppgaveId})"
                it.ident shouldBe TestHelper.personIdent
                it.saksbehandler shouldBe TestHelper.saksbehandler.navIdent
            }
        }
    }

    @Test
    fun `404 når det ikke finnes noen neste oppgave for saksbehandler`() {
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every { it.tildelOgHentNesteOppgave(any(), any()) } returns null
            }
        val pdlMock = mockk<PDLKlient>()

        withOppgaveApi(oppgaveMediator = oppgaveMediatorMock, pdlKlient = pdlMock) {
            client
                .put("/oppgave/neste") {
                    autentisert()
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {"queryParams":"emneknagg=knagg1&emneknagg=knagg2&fom=2021-01-01&tom=2023-01-01"}
                        """.trimMargin(),
                    )
                }.status shouldBe HttpStatusCode.NotFound
        }
        coVerify(exactly = 0) { pdlMock.person(any()) }
    }

    @Test
    fun `Saksbehandler skal kunne ta en oppgave som er KLAR_TIL_BEHANDLING`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>()
        val testOppgaveId = UUIDv7.ny()
        coEvery {
            oppgaveMediatorMock.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = testOppgaveId,
                    ansvarligIdent = TestHelper.saksbehandler.navIdent,
                    utførtAv = TestHelper.saksbehandler,
                ),
            )
        } returns TestHelper.lagOppgave(oppgaveId = testOppgaveId, tilstand = Oppgave.UnderBehandling)

        withOppgaveApi(oppgaveMediatorMock) {
            client.put("/oppgave/$testOppgaveId/tildel") { autentisert() }.also { response ->
                response.status shouldBe HttpStatusCode.OK
                "${response.contentType()}" shouldContain "application/json"
                response.bodyAsText() shouldEqualSpecifiedJson
                    """
                    {
                      "nyTilstand" : "${OppgaveTilstandDTO.UNDER_BEHANDLING}",
                      "behandlingType" : "RETT_TIL_DAGPENGER",
                      "utlostAv" : "SØKNAD"
                    }
                    """.trimIndent()
            }
        }
    }

    @Test
    fun `Feilstatuser ved tildeling av kontrolloppgave`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>()
        val oppgaveSomIkkeFinnes = UUIDv7.ny()
        val oppgaveSomAlleredeErUnderKontroll = UUIDv7.ny()

        coEvery {
            oppgaveMediatorMock.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgaveSomIkkeFinnes,
                    ansvarligIdent = TestHelper.saksbehandler.navIdent,
                    utførtAv = TestHelper.saksbehandler,
                ),
            )
        } throws DataNotFoundException("Oppgave ikke funnet")

        coEvery {
            oppgaveMediatorMock.tildelOppgave(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgaveSomAlleredeErUnderKontroll,
                    ansvarligIdent = TestHelper.saksbehandler.navIdent,
                    utførtAv = TestHelper.saksbehandler,
                ),
            )
        } throws UlovligTilstandsendringException("Oppgaven er allerede under kontroll")

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/$oppgaveSomIkkeFinnes/tildel") { autentisert() }
                .also { response ->
                    response.status shouldBe HttpStatusCode.NotFound
                }
            client
                .put("/oppgave/$oppgaveSomAlleredeErUnderKontroll/tildel") { autentisert() }
                .also { response ->
                    response.status shouldBe HttpStatusCode.Conflict
                }
        }
    }

    @Test
    fun `Saksbehandler skal kunne gi fra seg ansvar for en oppgave`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>()
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )

        val forventetFjernOppgaveAnsvarHendelse =
            FjernOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                utførtAv = TestHelper.saksbehandler,
                årsak = FjernOppgaveAnsvarÅrsak.INHABILITET,
            )

        coEvery {
            oppgaveMediatorMock.fristillOppgave(
                forventetFjernOppgaveAnsvarHendelse,
            )
        } just runs

        withOppgaveApi(oppgaveMediator = oppgaveMediatorMock) {
            client
                .put("oppgave/${oppgave.oppgaveId}/legg-tilbake") {
                    autentisert()
                    contentType(ContentType.Application.Json)
                    setBody(
                        """
                         {
                           "aarsak": "INHABILITET"
                        }
                        """.trimIndent(),
                    )
                }.also { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }
        }

        verify(exactly = 1) {
            oppgaveMediatorMock.fristillOppgave(
                forventetFjernOppgaveAnsvarHendelse,
            )
        }
    }

    @Test
    fun `Legg tilbake med mottaker overfører oppgaven og rapporterer oppslagsfeil separat`() {
        val oppgaveId = UUIDv7.ny()
        val oppgaveMediator = mockk<OppgaveMediator>()
        val hendelse = FjernOppgaveAnsvarHendelse(oppgaveId, FjernOppgaveAnsvarÅrsak.FRAVÆR, TestHelper.saksbehandler)

        coEvery { oppgaveMediator.overførOppgave(hendelse, "A000001") } just runs
        coEvery { oppgaveMediator.overførOppgave(hendelse, "A000002") } throws SaksbehandlerTilgangsoppslagFeilet()

        withOppgaveApi(oppgaveMediator = oppgaveMediator) {
            for ((mottaker, status) in listOf("A000001" to HttpStatusCode.NoContent, "A000002" to HttpStatusCode.BadGateway)) {
                client
                    .put("oppgave/$oppgaveId/legg-tilbake") {
                        autentisert()
                        contentType(ContentType.Application.Json)
                        setBody("""{"aarsak":"FRAVÆR","mottakerIdent":"$mottaker"}""")
                    }.status shouldBe status
            }
        }
        verify(exactly = 0) { oppgaveMediator.fristillOppgave(any()) }
    }

    @Test
    fun `Saksbehandler skal kunne utsette oppgave`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>()
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val utsettTilDato = LocalDate.now().plusDays(1)
        val utsettOppgaveHendelse =
            UtsettOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                navIdent = TestHelper.saksbehandler.navIdent,
                utsattTil = utsettTilDato,
                beholdOppgave = true,
                utførtAv = TestHelper.saksbehandler,
                årsak = AVVENT_RAPPORTERINGSFRIST,
            )

        coEvery {
            oppgaveMediatorMock.utsettOppgave(utsettOppgaveHendelse)
        } just runs

        withOppgaveApi(oppgaveMediator = oppgaveMediatorMock) {
            client
                .put("oppgave/${oppgave.oppgaveId}/utsett") {
                    autentisert(token = gyldigSaksbehandlerToken())
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {
                          "utsettTilDato":"$utsettTilDato",
                          "beholdOppgave":"true",
                          "aarsak":"AVVENT_RAPPORTERINGSFRIST"
                        }
                        """.trimMargin(),
                    )
                }.also { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }
        }

        verify(exactly = 1) {
            oppgaveMediatorMock.utsettOppgave(utsettOppgaveHendelse)
        }
    }

    @Test
    fun `Saksbehandler skal kunne avbryte en oppgave`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val saksbehandlerToken = gyldigSaksbehandlerToken(navIdent = TestHelper.saksbehandler.navIdent)
        val avbrytOppgaveHendelse =
            AvbrytOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                årsak = AVBRUTT_ANNET,
                navIdent = TestHelper.saksbehandler.navIdent,
                utførtAv = TestHelper.saksbehandler,
            )
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.avbryt(
                        avbrytOppgaveHendelse = avbrytOppgaveHendelse,
                    )
                } just Runs
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/${oppgave.oppgaveId}/avbryt") {
                    autentisert(token = saksbehandlerToken)
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {
                          "aarsak": "ANNET"
                        }
                        """.trimMargin(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NoContent
                }

            coVerify(exactly = 1) {
                oppgaveMediatorMock.avbryt(
                    avbrytOppgaveHendelse = avbrytOppgaveHendelse,
                )
            }
        }
    }

    @Test
    fun `Skal få 404 hvis man forsøker å avbryte en oppgave som ikke finnes`() {
        val oppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        val saksbehandlerToken = gyldigSaksbehandlerToken(navIdent = TestHelper.saksbehandler.navIdent)
        val avbrytOppgaveHendelse =
            AvbrytOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                årsak = AVBRUTT_ANNET,
                navIdent = TestHelper.saksbehandler.navIdent,
                utførtAv = TestHelper.saksbehandler,
            )
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every {
                    it.avbryt(
                        avbrytOppgaveHendelse = avbrytOppgaveHendelse,
                    )
                } throws DataNotFoundException("Fant ikke oppgave med id ${oppgave.oppgaveId}")
            }

        withOppgaveApi(oppgaveMediatorMock) {
            client
                .put("/oppgave/${oppgave.oppgaveId}/avbryt") {
                    autentisert(token = saksbehandlerToken)
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """
                        {
                          "aarsak": "ANNET"
                        }
                        """.trimMargin(),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.NotFound
                    response.bodyAsText() shouldEqualSpecifiedJsonIgnoringOrder """{
                    "type" : "dagpenger.nav.no/saksbehandling:problem:ressurs-ikke-funnet",
                    "title" : "Ressurs ikke funnet",
                    "status" : 404,
                    "detail" : "Fant ikke oppgave med id ${oppgave.oppgaveId}"
                }"""
                }

            coVerify(exactly = 1) {
                oppgaveMediatorMock.avbryt(
                    avbrytOppgaveHendelse = avbrytOppgaveHendelse,
                )
            }
        }
    }

    @Test
    fun `Hent oppgave med tilhørende personinfo, sikkerhetstiltak og journalpostIder`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>()

        val testOppgave =
            TestHelper.lagOppgave(
                tilstand = Oppgave.UnderKontroll(),
                saksbehandlerIdent = TestHelper.beslutter.navIdent,
                person = TestHelper.testPerson,
            )
        val oppgaveMedArbeidsnotat =
            OppgaveMedArbeidsnotat(
                testOppgave,
                Arbeidsnotat(true, Arbeidsnotatversjon(2, "Gjeldende arbeidsnotat", "Saksbehandler", LocalDateTime.of(2021, 1, 1, 12, 0))),
            )
        val behandlingId = testOppgave.behandling.behandlingId
        every { oppgaveMediatorMock.hentOppgaveMedArbeidsnotat(testOppgave.oppgaveId, any()) } returns oppgaveMedArbeidsnotat
        every { oppgaveMediatorMock.hentOppgaveMedArbeidsnotatForBehandling(behandlingId, any()) } returns oppgaveMedArbeidsnotat
        val oppgaveDTOMapperMock =
            mockk<OppgaveDTOMapper>().also { mapperMock ->
                val tidspunkt = LocalDateTime.of(2021, 1, 1, 12, 0)
                coEvery { mapperMock.lagOppgaveDTO(testOppgave) } returns
                    OppgaveDTO(
                        oppgaveId = testOppgave.oppgaveId,
                        behandlingId = testOppgave.behandling.behandlingId,
                        person =
                            PersonDTO(
                                ident = TestHelper.pdlPerson.ident,
                                id = testOppgave.person.id,
                                fornavn = TestHelper.pdlPerson.fornavn,
                                etternavn = TestHelper.pdlPerson.etternavn,
                                fodselsdato = TestHelper.pdlPerson.fødselsdato,
                                alder = TestHelper.pdlPerson.alder,
                                kjonn = KjonnDTO.UKJENT,
                                skjermesSomEgneAnsatte = testOppgave.person.skjermesSomEgneAnsatte,
                                adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                                mellomnavn = TestHelper.pdlPerson.mellomnavn,
                                statsborgerskap = TestHelper.pdlPerson.statsborgerskap,
                                sikkerhetstiltak =
                                    listOf(
                                        SikkerhetstiltakDTO(
                                            beskrivelse =
                                                TestHelper.pdlPerson.sikkerhetstiltak
                                                    .first()
                                                    .beskrivelse,
                                            gyldigTom =
                                                TestHelper.pdlPerson.sikkerhetstiltak
                                                    .first()
                                                    .gyldigTom,
                                        ),
                                    ),
                                erNodbremset = false,
                            ),
                        tidspunktOpprettet = testOppgave.opprettet,
                        behandlingType = testOppgave.tilBehandlingTypeDTO(),
                        utlostAv = testOppgave.tilUtlostAvTypeDTO(),
                        emneknagger = testOppgave.emneknagger.tilOppgaveEmneknaggerDTOListe(),
                        tilstand = testOppgave.tilstand().type.tilOppgaveTilstandDTO(),
                        saksbehandler =
                            BehandlerDTO(
                                ident = TestHelper.saksbehandler.navIdent,
                                fornavn = "Saksbehandler fornavn",
                                etternavn = "Saksbehandler etternavn",
                                enhet =
                                    BehandlerDTOEnhetDTO(
                                        navn = "Enhet navn",
                                        enhetNr = "1234",
                                        postadresse = "Adresseveien 3, 0101 ADRESSA",
                                    ),
                            ),
                        beslutter =
                            BehandlerDTO(
                                ident = TestHelper.beslutter.navIdent,
                                fornavn = "Saksbeandler fornavn",
                                etternavn = "Saksbehandler etternavn",
                                enhet =
                                    BehandlerDTOEnhetDTO(
                                        navn = "Enhet navn",
                                        enhetNr = "1234",
                                        postadresse = "Adresseveien 3, 0101 ADRESSA",
                                    ),
                            ),
                        utsattTilDato = null,
                        journalpostIder = listOf("123456789"),
                        historikk =
                            listOf(
                                OppgaveHistorikkDTO(
                                    type = OppgaveHistorikkDTOTypeDTO.NOTAT,
                                    tidspunkt = tidspunkt,
                                    behandler =
                                        OppgaveHistorikkDTOBehandlerDTO(
                                            navn = "Ole Doffen",
                                            rolle = BehandlerDTORolleDTO.BESLUTTER,
                                        ),
                                    tittel = "Notat",
                                    body = "Dette er et notat",
                                ),
                            ),
                        notat = null,
                        lovligeEndringer =
                            LovligeEndringerDTO(
                                paaVentAarsaker = testOppgave.tilstand().type.lovligePåVentÅrsaker(),
                                avbrytAarsaker = testOppgave.tilstand().type.lovligeAvbrytÅrsaker(),
                                leggTilbakeAarsaker = testOppgave.tilstand().type.lovligeLeggTilbakeÅrsaker(),
                                returnerTilSaksbehandlingAarsaker = testOppgave.tilstand().type.lovligeReturnerTilSaksbehandlerÅrsaker(),
                                kvalitetskontrollAarsaker = testOppgave.tilstand().type.lovligeKvalitetskontrollÅrsaker(),
                            ),
                        meldingOmVedtakKilde = MeldingOmVedtakKildeDTO.DP_SAK,
                        kontrollertBrev = KontrollertBrevDTO.IKKE_RELEVANT,
                    )
            }

        withOppgaveApi(
            oppgaveMediator = oppgaveMediatorMock,
            oppgaveDTOMapper = oppgaveDTOMapperMock,
        ) {
            listOf("/oppgave/${testOppgave.oppgaveId}", "/behandling/$behandlingId/oppgave").forEach { path ->
                val response = client.get(path) { autentisert() }
                response.status shouldBe HttpStatusCode.OK
                response.headers[HttpHeaders.CacheControl] shouldBe "no-store"
                "${response.contentType()}" shouldContain "application/json"
                val json = response.bodyAsText()
                //language=JSON
                json shouldEqualSpecifiedJsonIgnoringOrder
                    """
                    {
                      "behandlingId": "${testOppgave.behandling.behandlingId}",
                      "person": {
                        "ident": "${testOppgave.personIdent()}",
                        "fornavn": "PETTER",
                        "etternavn": "SMART",
                        "fodselsdato": "2000-01-01",
                        "kjonn": "UKJENT",
                        "statsborgerskap": "NOR",
                        "sikkerhetstiltak": [
                          {
                            "beskrivelse": "${TestHelper.pdlPerson.sikkerhetstiltak.first().beskrivelse}",
                            "gyldigTom": "${TestHelper.pdlPerson.sikkerhetstiltak.first().gyldigTom}"
                          }
                        ],
                        "skjermesSomEgneAnsatte": ${testOppgave.person.skjermesSomEgneAnsatte}
                      },
                      "emneknagger": [],
                      "tilstand": "${OppgaveTilstandDTO.UNDER_KONTROLL}",
                      "arbeidsnotat": {
                        "kanRedigeres": true,
                        "gjeldendeVersjon": {
                          "versjon": 2,
                          "tekst": "Gjeldende arbeidsnotat",
                          "opprettetAv": "Saksbehandler",
                          "opprettet": "2021-01-01T12:00:00"
                        }
                      },
                      "journalpostIder": ["123456789"],
                      "saksbehandler": {
                        "ident": "${TestHelper.saksbehandler.navIdent}"
                      },
                      "beslutter": {
                        "ident": "${TestHelper.beslutter.navIdent}"
                      },
                      "historikk": [
                        {
                          "type": "notat",
                          "tidspunkt": "2021-01-01T12:00:00",
                          "tittel": "Notat",
                          "behandler": {
                            "navn": "Ole Doffen",
                            "rolle": "beslutter"
                          },
                          "body": "Dette er et notat"
                        }
                      ]
                    }
                    """.trimIndent()
            }
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Hent oppgave for behandlingId`(gruppe: String) {
        val expectedSaksbehandler = slot<Saksbehandler>()
        val expectedBehandlingId = slot<UUID>()

        val behandlingId = UUID.randomUUID()
        withOppgaveApi(
            oppgaveMediator =
                mockk<OppgaveMediator>(relaxed = true).also {
                    every {
                        it.hentOppgaveMedArbeidsnotatForBehandling(capture(expectedBehandlingId), capture(expectedSaksbehandler))
                    } returns
                        OppgaveMedArbeidsnotat(
                            TestHelper.lagOppgave(
                                person = TestHelper.testPerson,
                                tilstand = Oppgave.UnderBehandling,
                                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
                            ),
                            null,
                        )
                },
            oppgaveDTOMapper = mockk(relaxed = true),
        ) {
            client
                .get("/behandling/$behandlingId/oppgave") {
                    autentisert(gyldigTokenForADGruppe(adGruppe = gruppe))
                }.status shouldBe HttpStatusCode.OK

            expectedBehandlingId.captured shouldBe behandlingId
            expectedSaksbehandler.captured.navIdent shouldBe TestHelper.saksbehandler.navIdent
        }
    }

    @Test
    fun `Hent oppgave for person uten sikkerhetstiltak`() {
        val oppgaveMediatorMock = mockk<OppgaveMediator>(relaxed = true)
        val oppgave =
            TestHelper.lagOppgave(
                person = TestHelper.testPerson,
                tilstand = Oppgave.UnderBehandling,
                saksbehandlerIdent = TestHelper.saksbehandler.navIdent,
            )
        every { oppgaveMediatorMock.hentOppgaveMedArbeidsnotat(any(), any()) } returns OppgaveMedArbeidsnotat(oppgave, null)
        val oppgaveDTOMapperMock =
            mockk<OppgaveDTOMapper>().also { mapperMock ->
                val tidspunkt = LocalDateTime.of(2021, 1, 1, 12, 0)
                coEvery { mapperMock.lagOppgaveDTO(oppgave) } returns
                    OppgaveDTO(
                        oppgaveId = oppgave.oppgaveId,
                        behandlingId = oppgave.behandling.behandlingId,
                        person =
                            PersonDTO(
                                ident = TestHelper.pdlPerson.ident,
                                id = UUIDv7.ny(),
                                fornavn = TestHelper.pdlPerson.fornavn,
                                etternavn = TestHelper.pdlPerson.etternavn,
                                fodselsdato = TestHelper.pdlPerson.fødselsdato,
                                alder = TestHelper.pdlPerson.alder,
                                kjonn = KjonnDTO.UKJENT,
                                skjermesSomEgneAnsatte = oppgave.person.skjermesSomEgneAnsatte,
                                adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                                mellomnavn = TestHelper.pdlPerson.mellomnavn,
                                statsborgerskap = TestHelper.pdlPerson.statsborgerskap,
                                sikkerhetstiltak = emptyList(),
                                erNodbremset = false,
                            ),
                        tidspunktOpprettet = oppgave.opprettet,
                        behandlingType = oppgave.tilBehandlingTypeDTO(),
                        utlostAv = oppgave.tilUtlostAvTypeDTO(),
                        emneknagger = oppgave.emneknagger.tilOppgaveEmneknaggerDTOListe(),
                        tilstand = oppgave.tilstand().type.tilOppgaveTilstandDTO(),
                        saksbehandler =
                            BehandlerDTO(
                                ident = TestHelper.saksbehandler.navIdent,
                                fornavn = "Saksbehandler fornavn",
                                etternavn = "Saksbehandler etternavn",
                                enhet =
                                    BehandlerDTOEnhetDTO(
                                        navn = "Enhet navn",
                                        enhetNr = "1234",
                                        postadresse = "Adresseveien 3, 0101 ADRESSA",
                                    ),
                            ),
                        utsattTilDato = null,
                        journalpostIder = listOf("123456789"),
                        historikk =
                            listOf(
                                OppgaveHistorikkDTO(
                                    type = OppgaveHistorikkDTOTypeDTO.NOTAT,
                                    tidspunkt = tidspunkt,
                                    behandler =
                                        OppgaveHistorikkDTOBehandlerDTO(
                                            navn = "Ole Doffen",
                                            rolle = BehandlerDTORolleDTO.BESLUTTER,
                                        ),
                                    tittel = "Notat",
                                    body = "Dette er et notat",
                                ),
                            ),
                        notat = null,
                        lovligeEndringer =
                            LovligeEndringerDTO(
                                paaVentAarsaker = oppgave.tilstand().type.lovligePåVentÅrsaker(),
                                avbrytAarsaker = oppgave.tilstand().type.lovligeAvbrytÅrsaker(),
                                leggTilbakeAarsaker = oppgave.tilstand().type.lovligeLeggTilbakeÅrsaker(),
                                returnerTilSaksbehandlingAarsaker = oppgave.tilstand().type.lovligeReturnerTilSaksbehandlerÅrsaker(),
                                kvalitetskontrollAarsaker = oppgave.tilstand().type.lovligeKvalitetskontrollÅrsaker(),
                            ),
                        meldingOmVedtakKilde = MeldingOmVedtakKildeDTO.DP_SAK,
                        kontrollertBrev = KontrollertBrevDTO.IKKE_RELEVANT,
                    )
            }

        withOppgaveApi(
            oppgaveMediator = oppgaveMediatorMock,
            oppgaveDTOMapper = oppgaveDTOMapperMock,
        ) {
            client.get("/oppgave/${oppgave.oppgaveId}") { autentisert() }.also { response ->
                response.status shouldBe HttpStatusCode.OK
                "${response.contentType()}" shouldContain "application/json"
                val json = response.bodyAsText()
                //language=JSON
                json shouldEqualSpecifiedJsonIgnoringOrder
                    """
                    {
                      "behandlingId": "${oppgave.behandling.behandlingId}",
                      "person": {
                        "ident": "${oppgave.personIdent()}",
                        "fornavn": "PETTER",
                        "etternavn": "SMART",
                        "fodselsdato": "2000-01-01",
                        "kjonn": "UKJENT",
                        "statsborgerskap": "NOR",
                        "sikkerhetstiltak": [],
                        "skjermesSomEgneAnsatte": ${oppgave.person.skjermesSomEgneAnsatte}
                      },
                      "emneknagger": [],
                      "tilstand": "${OppgaveTilstandDTO.UNDER_BEHANDLING}",
                      "journalpostIder": ["123456789"],
                      "saksbehandler": {
                        "ident": "${TestHelper.saksbehandler.navIdent}"
                      },
                      "lovligeEndringer" : {
                          "paaVentAarsaker" : [ "AVVENT_SVAR", "AVVENT_DOKUMENTASJON", "AVVENT_MELDEKORT", "AVVENT_PERMITTERINGSÅRSAK", "AVVENT_RAPPORTERINGSFRIST", "AVVENT_SVAR_PÅ_FORESPØRSEL", "SØKT_FOR_TIDLIG", "MANGLENDE_FUNKSJONALITET", "ANNET" ],
                          "avbrytAarsaker" : [ "BEHANDLES_I_ARENA", "FLERE_SØKNADER", "TRUKKET_SØKNAD", "INGEN_BEHANDLING", "ANNET" ],
                          "leggTilbakeAarsaker": [ "MANGLER_KOMPETANSE", "INHABILITET", "FRAVÆR", "KONTROLL_AV_KLAGE", "ANNET" ]
                      },
                      "historikk": [
                        {
                          "type": "notat",
                          "tidspunkt": "2021-01-01T12:00:00",
                          "tittel": "Notat",
                          "behandler": {
                            "navn": "Ole Doffen",
                            "rolle": "beslutter"
                          },
                          "body": "Dette er et notat"
                        }
                      ]
                    }
                    """.trimIndent()
            }
        }
    }

    @Test
    fun `Får 404 Not Found ved forsøk på å hente oppgave som ikke finnes`() {
        val ikkeEksisterendeOppgaveId = UUIDv7.ny()
        val oppgaveMediator =
            mockk<OppgaveMediator>().also {
                every { it.hentOppgaveMedArbeidsnotat(any(), any()) } throws DataNotFoundException("Fant ikke testoppgave")
            }
        withOppgaveApi(oppgaveMediator) {
            client.get("/oppgave/$ikkeEksisterendeOppgaveId") { autentisert() }.also { response ->
                response.status shouldBe HttpStatusCode.NotFound
            }
        }
    }

    @Test
    fun `Får feil ved ugyldig oppgaveId`() {
        val ugyldigId = "noeSomIkkeKanParsesTilUUID"
        withOppgaveApi {
            client.get("/oppgave/$ugyldigId") { autentisert() }.status shouldBe HttpStatusCode.BadRequest
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Skal kunne hente ut alle oppgaver for en gitt person`(adGrupper: String) {
        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every { it.finnOppgaverFor(TestHelper.personIdent) } returns
                    listOf(
                        TestHelper.lagOppgaveOversikt(tilstand = FERDIG_BEHANDLET),
                        TestHelper.lagOppgaveOversikt(tilstand = FERDIG_BEHANDLET),
                    )
            }
        withOppgaveApi(oppgaveMediatorMock) {
            client
                .post("/person/oppgaver") {
                    autentisert(
                        gyldigTokenForADGruppe(adGrupper),
                    )
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """{"ident": ${TestHelper.personIdent}}""",
                    )
                }.also { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    val oppgaver =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<List<OppgaveOversiktDTO>>() {},
                        )
                    oppgaver.size shouldBe 2
                }
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Skal hente oppgaveId basert på behandlingId`(gruppe: String) {
        val behandlingIdSomFinnes = UUIDv7.ny()
        val behandlingIdSomIkkeFinnes = UUIDv7.ny()
        val oppgaveId = UUIDv7.ny()
        val forventetOppgaveIdDTO = OppgaveIdDTO(oppgaveId = oppgaveId)

        val oppgaveMediatorMock =
            mockk<OppgaveMediator>().also {
                every { it.hentOppgaveIdFor(behandlingIdSomFinnes) } returns oppgaveId
                every { it.hentOppgaveIdFor(behandlingIdSomIkkeFinnes) } returns null
            }
        withOppgaveApi(oppgaveMediator = oppgaveMediatorMock) {
            client
                .get("/behandling/$behandlingIdSomFinnes/oppgaveId") { autentisert(gyldigTokenForADGruppe(gruppe)) }
                .also { response ->

                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    response.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                            "oppgaveId": "$oppgaveId"
                        }
                        """.trimIndent()
                    val oppgaveIdDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<OppgaveIdDTO>() {},
                        )
                    oppgaveIdDTO shouldBe forventetOppgaveIdDTO
                }

            client.get("/behandling/$behandlingIdSomIkkeFinnes/oppgaveId") { autentisert() }.also { response ->
                response.status shouldBe HttpStatusCode.NotFound
                "${response.contentType()}" shouldContain "application/json"
                response.bodyAsText() shouldEqualSpecifiedJsonIgnoringOrder """{
                    "type" : "dagpenger.nav.no/saksbehandling:problem:ingen-oppgaveId-funnet",
                    "title" : "Ingen oppgaveId funnet",
                    "status" : 404,
                    "detail" : "Ingen oppgaveId funnet for behandlingId: $behandlingIdSomIkkeFinnes"
                }"""
            }
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Skal kunne hente person vha personId`(gruppe: String) {
        val person = TestHelper.testPerson
        val personMediatorMock =
            mockk<PersonMediator>().also {
                every { it.hentPerson(personId = person.id, saksbehandler = any()) } returns person
            }

        val behandlingId = UUIDv7.ny()
        val ferietilleggBehandlingId = UUIDv7.ny()
        val oppgaveId = UUIDv7.ny()
        val ferietilleggOppgaveId = UUIDv7.ny()
        val sakId = UUIDv7.ny()
        val ferietilleggSakId = UUIDv7.ny()
        val opprettet = LocalDateTime.of(2025, 1, 15, 10, 30, 0)
        val ferietilleggOpprettet = LocalDateTime.of(2025, 6, 10, 14, 24, 0)

        val forventetPersonOversikt =
            PersonOversiktDTO(
                person =
                    PersonDTO(
                        ident = person.ident,
                        id = person.id,
                        fornavn = "fornavn",
                        etternavn = "etternavn",
                        mellomnavn = null,
                        fodselsdato = LocalDate.of(2000, 1, 1),
                        alder = 25,
                        statsborgerskap = "NOR",
                        kjonn = KjonnDTO.KVINNE,
                        skjermesSomEgneAnsatte = false,
                        adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                        sikkerhetstiltak =
                            listOf(
                                SikkerhetstiltakDTO(
                                    beskrivelse = "To ansatte i samtale",
                                    gyldigTom = LocalDate.of(2025, 12, 31),
                                ),
                            ),
                        erNodbremset = false,
                    ),
                saker =
                    listOf(
                        SakDTO(
                            id = sakId,
                            oppgaver =
                                listOf(
                                    OppgaveOversiktDTO(
                                        oppgaveId = oppgaveId,
                                        behandlingId = behandlingId,
                                        personIdent = person.ident,
                                        behandlerIdent = "saksbehandlerIdent",
                                        tidspunktOpprettet = opprettet,
                                        behandlingType = BehandlingTypeDTO.RETT_TIL_DAGPENGER,
                                        utlostAv = UtlostAvTypeDTO.SØKNAD,
                                        emneknagger = emptyList(),
                                        skjermesSomEgneAnsatte = false,
                                        adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                                        tilstand = OppgaveTilstandDTO.UNDER_BEHANDLING,
                                        lovligeEndringer =
                                            LovligeEndringerDTO(
                                                paaVentAarsaker = UtsettOppgaveAarsakDTO.entries,
                                                avbrytAarsaker = AvbrytOppgaveAarsakDTO.entries,
                                                leggTilbakeAarsaker = LeggTilbakeAarsakDTO.entries,
                                                returnerTilSaksbehandlingAarsaker = emptyList(),
                                                kvalitetskontrollAarsaker = KvalitetskontrollAarsakDTO.entries,
                                            ),
                                        utsattTilDato = null,
                                    ),
                                ),
                        ),
                    ),
                oppgaver =
                    listOf(
                        OppgaveOversiktDTO(
                            oppgaveId = ferietilleggOppgaveId,
                            behandlingId = ferietilleggBehandlingId,
                            personIdent = person.ident,
                            behandlerIdent = "saksbehandlerIdent",
                            tidspunktOpprettet = ferietilleggOpprettet,
                            behandlingType = BehandlingTypeDTO.RETT_TIL_DAGPENGER,
                            utlostAv = UtlostAvTypeDTO.FERIETILLEGG,
                            emneknagger = emptyList(),
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                            tilstand = OppgaveTilstandDTO.FERDIG_BEHANDLET,
                            lovligeEndringer =
                                LovligeEndringerDTO(
                                    paaVentAarsaker = emptyList(),
                                    avbrytAarsaker = emptyList(),
                                    leggTilbakeAarsaker = emptyList(),
                                    returnerTilSaksbehandlingAarsaker = emptyList(),
                                    kvalitetskontrollAarsaker = emptyList(),
                                ),
                            utsattTilDato = null,
                        ),
                        OppgaveOversiktDTO(
                            oppgaveId = oppgaveId,
                            behandlingId = behandlingId,
                            personIdent = person.ident,
                            behandlerIdent = "saksbehandlerIdent",
                            tidspunktOpprettet = opprettet,
                            behandlingType = BehandlingTypeDTO.RETT_TIL_DAGPENGER,
                            utlostAv = UtlostAvTypeDTO.SØKNAD,
                            emneknagger = emptyList(),
                            skjermesSomEgneAnsatte = false,
                            adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                            tilstand = OppgaveTilstandDTO.UNDER_BEHANDLING,
                            lovligeEndringer =
                                LovligeEndringerDTO(
                                    paaVentAarsaker = UtsettOppgaveAarsakDTO.entries,
                                    avbrytAarsaker = AvbrytOppgaveAarsakDTO.entries,
                                    leggTilbakeAarsaker = LeggTilbakeAarsakDTO.entries,
                                    returnerTilSaksbehandlingAarsaker = emptyList(),
                                    kvalitetskontrollAarsaker = KvalitetskontrollAarsakDTO.entries,
                                ),
                            utsattTilDato = null,
                        ),
                    ),
                ferietilleggSaker =
                    listOf(
                        SakDTO(
                            id = ferietilleggSakId,
                            oppgaver =
                                listOf(
                                    OppgaveOversiktDTO(
                                        oppgaveId = ferietilleggOppgaveId,
                                        behandlingId = ferietilleggBehandlingId,
                                        personIdent = person.ident,
                                        behandlerIdent = "saksbehandlerIdent",
                                        tidspunktOpprettet = ferietilleggOpprettet,
                                        behandlingType = BehandlingTypeDTO.RETT_TIL_DAGPENGER,
                                        utlostAv = UtlostAvTypeDTO.FERIETILLEGG,
                                        emneknagger = emptyList(),
                                        skjermesSomEgneAnsatte = false,
                                        adressebeskyttelseGradering = AdressebeskyttelseGraderingDTO.UGRADERT,
                                        tilstand = OppgaveTilstandDTO.FERDIG_BEHANDLET,
                                        lovligeEndringer =
                                            LovligeEndringerDTO(
                                                paaVentAarsaker = emptyList(),
                                                avbrytAarsaker = emptyList(),
                                                leggTilbakeAarsaker = emptyList(),
                                                returnerTilSaksbehandlingAarsaker = emptyList(),
                                                kvalitetskontrollAarsaker = emptyList(),
                                            ),
                                        utsattTilDato = null,
                                    ),
                                ),
                        ),
                    ),
            )
        val oppgaveDTOMapperMock =
            mockk<OppgaveDTOMapper>().also {
                coEvery { it.lagPersonOversiktDTO(person, any()) } returns
                    forventetPersonOversikt
            }
        withOppgaveApi(
            personMediator = personMediatorMock,
            oppgaveDTOMapper = oppgaveDTOMapperMock,
        ) {
            client
                .get("/person/${person.id}") {
                    autentisert(
                        token = gyldigTokenForADGruppe(gruppe),
                    )
                }.let { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    //language=JSON
                    response.bodyAsText() shouldEqualJson
                        """
                        {
                          "person": {
                            "ident": "${person.ident}",
                            "id": "${person.id}",
                            "fornavn": "fornavn",
                            "etternavn": "etternavn",
                            "fodselsdato": "2000-01-01",
                            "alder": 25,
                            "statsborgerskap": "NOR",
                            "kjonn": "KVINNE",
                            "skjermesSomEgneAnsatte": false,
                            "adressebeskyttelseGradering": "UGRADERT",
                            "sikkerhetstiltak": [
                              {
                                "beskrivelse": "To ansatte i samtale",
                                "gyldigTom": "2025-12-31"
                              }
                            ],
                            "erNodbremset": false
                          },
                          "saker": [
                            {
                              "id": "$sakId",
                              "oppgaver": [
                                {
                                  "oppgaveId": "$oppgaveId",
                                  "behandlingId": "$behandlingId",
                                  "personIdent": "${person.ident}",
                                  "behandlerIdent": "saksbehandlerIdent",
                                  "tidspunktOpprettet": "2025-01-15T10:30:00",
                                  "behandlingType": "RETT_TIL_DAGPENGER",
                                  "utlostAv": "SØKNAD",
                                  "emneknagger": [],
                                  "skjermesSomEgneAnsatte": false,
                                  "adressebeskyttelseGradering": "UGRADERT",
                                  "tilstand": "UNDER_BEHANDLING",
                                  "lovligeEndringer": {
                                    "paaVentAarsaker": ${objectMapper.writeValueAsString(UtsettOppgaveAarsakDTO.entries)},
                                    "avbrytAarsaker": ${objectMapper.writeValueAsString(AvbrytOppgaveAarsakDTO.entries)},
                                    "leggTilbakeAarsaker": ${objectMapper.writeValueAsString(LeggTilbakeAarsakDTO.entries)},
                                    "returnerTilSaksbehandlingAarsaker": [],
                                    "kvalitetskontrollAarsaker": ${
                            objectMapper.writeValueAsString(
                                KvalitetskontrollAarsakDTO.entries,
                            )
                        }
                                  }
                                }
                              ]
                            }
                          ],
                          "oppgaver": [
                            {
                              "oppgaveId": "$ferietilleggOppgaveId",
                              "behandlingId": "$ferietilleggBehandlingId",
                              "personIdent": "${person.ident}",
                              "behandlerIdent": "saksbehandlerIdent",
                              "tidspunktOpprettet": "2025-06-10T14:24:00",
                              "behandlingType": "RETT_TIL_DAGPENGER",
                              "utlostAv": "FERIETILLEGG",
                              "emneknagger": [],
                              "skjermesSomEgneAnsatte": false,
                              "adressebeskyttelseGradering": "UGRADERT",
                              "tilstand": "FERDIG_BEHANDLET",
                              "lovligeEndringer": {
                                "paaVentAarsaker": [],
                                "avbrytAarsaker": [],
                                "leggTilbakeAarsaker": [],
                                "returnerTilSaksbehandlingAarsaker": [],
                                "kvalitetskontrollAarsaker": []
                              }
                            },
                            {
                              "oppgaveId": "$oppgaveId",
                              "behandlingId": "$behandlingId",
                              "personIdent": "${person.ident}",
                              "behandlerIdent": "saksbehandlerIdent",
                              "tidspunktOpprettet": "2025-01-15T10:30:00",
                              "behandlingType": "RETT_TIL_DAGPENGER",
                              "utlostAv": "SØKNAD",
                              "emneknagger": [],
                              "skjermesSomEgneAnsatte": false,
                              "adressebeskyttelseGradering": "UGRADERT",
                              "tilstand": "UNDER_BEHANDLING",
                              "lovligeEndringer": {
                                "paaVentAarsaker": ${objectMapper.writeValueAsString(UtsettOppgaveAarsakDTO.entries)},
                                "avbrytAarsaker": ${objectMapper.writeValueAsString(AvbrytOppgaveAarsakDTO.entries)},
                                "leggTilbakeAarsaker": ${objectMapper.writeValueAsString(LeggTilbakeAarsakDTO.entries)},
                                "returnerTilSaksbehandlingAarsaker": [],
                                "kvalitetskontrollAarsaker": ${
                            objectMapper.writeValueAsString(
                                KvalitetskontrollAarsakDTO.entries,
                            )
                        }
                              }
                            }
                          ],
                          "ferietilleggSaker": [
                            {
                              "id": "$ferietilleggSakId",
                              "oppgaver": [
                                {
                                  "oppgaveId": "$ferietilleggOppgaveId",
                                  "behandlingId": "$ferietilleggBehandlingId",
                                  "personIdent": "${person.ident}",
                                  "behandlerIdent": "saksbehandlerIdent",
                                  "tidspunktOpprettet": "2025-06-10T14:24:00",
                                  "behandlingType": "RETT_TIL_DAGPENGER",
                                  "utlostAv": "FERIETILLEGG",
                                  "emneknagger": [],
                                  "skjermesSomEgneAnsatte": false,
                                  "adressebeskyttelseGradering": "UGRADERT",
                                  "tilstand": "FERDIG_BEHANDLET",
                                  "lovligeEndringer": {
                                    "paaVentAarsaker": [],
                                    "avbrytAarsaker": [],
                                    "leggTilbakeAarsaker": [],
                                    "returnerTilSaksbehandlingAarsaker": [],
                                    "kvalitetskontrollAarsaker": []
                                  }
                                }
                              ]
                            }
                          ]
                        }
                        """.trimIndent()
                }
        }
    }

    @ParameterizedTest
    @MethodSource("lesOgSaksbehandlerADGruppeProvider")
    fun `Skal kunne hente personId vha fnr `(adGrupper: String) {
        val person = TestHelper.testPerson
        val personMediator =
            mockk<PersonMediator>().also {
                every { it.hentPerson(ident = person.ident, saksbehandler = any()) } returns person
            }
        val forventetPersonIdDTO =
            PersonIdDTO(
                id = person.id,
            )
        withOppgaveApi(
            personMediator = personMediator,
            oppgaveDTOMapper = mockk<OppgaveDTOMapper>(),
        ) {
            client
                .post("/person/personId") {
                    autentisert(
                        gyldigTokenForADGruppe(adGrupper),
                    )
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """{"ident": "${person.ident}"}""",
                    )
                }.also { response ->
                    response.status shouldBe HttpStatusCode.OK
                    "${response.contentType()}" shouldContain "application/json"
                    response.bodyAsText() shouldEqualSpecifiedJson
                        """
                        {
                            "id": "${person.id}"
                        }
                        """.trimIndent()
                    val personIdDTO =
                        objectMapper.readValue(
                            response.bodyAsText(),
                            object : TypeReference<PersonIdDTO>() {},
                        )
                    personIdDTO shouldBe forventetPersonIdDTO
                }
        }
    }

    @Test
    fun `Skal kaste feil når person ikke finnes`() {
        val personMediator =
            mockk<PersonMediator>().also {
                every {
                    it.hentPerson(
                        ident = any<String>(),
                        saksbehandler = any(),
                    )
                } throws DataNotFoundException("Fant ikke person")
                every {
                    it.hentPerson(
                        personId = any<UUID>(),
                        saksbehandler = any(),
                    )
                } throws DataNotFoundException("Fant ikke person")
            }
        withOppgaveApi(
            personMediator = personMediator,
        ) {
            client
                .post("/person/personId") {
                    autentisert()
                    contentType(ContentType.Application.Json)
                    setBody(
                        //language=JSON
                        """{"ident": "123123"}""",
                    )
                }.also { response ->
                    response.status shouldBe HttpStatusCode.NotFound
                    response.bodyAsText() shouldEqualSpecifiedJsonIgnoringOrder """{
                    "type" : "dagpenger.nav.no/saksbehandling:problem:ressurs-ikke-funnet",
                    "title" : "Ressurs ikke funnet",
                    "status" : 404,
                    "detail" : "Fant ikke person"
                }"""
                }

            client
                .get("/person/${UUIDv7.ny()}") { autentisert() }
                .let { response ->
                    response.status shouldBe HttpStatusCode.NotFound
                    response.bodyAsText() shouldEqualSpecifiedJsonIgnoringOrder """{
                    "type" : "dagpenger.nav.no/saksbehandling:problem:ressurs-ikke-funnet",
                    "title" : "Ressurs ikke funnet",
                    "status" : 404,
                    "detail" : "Fant ikke person"
                }"""
                }
        }
    }

    @Test
    fun `Skal auditlogge READ ved visning av oppgave`() {
        val auditlogg = TestAuditlogg()
        val oppgaveId = UUIDv7.ny()
        val oppgave =
            mockk<Oppgave>(relaxed = true).also {
                every { it.personIdent() } returns "12345678901"
            }
        val oppgaveMediator =
            mockk<OppgaveMediator>(relaxed = true).also {
                every { it.hentOppgaveMedArbeidsnotat(oppgaveId, any()) } returns OppgaveMedArbeidsnotat(oppgave, null)
            }

        OppgaveApiTestHelper.withOppgaveApi(
            oppgaveMediator = oppgaveMediator,
            auditlogg = auditlogg,
        ) {
            client.get("oppgave/$oppgaveId") { autentisert() }
        }

        auditlogg.hendelser shouldHaveSize 1
        auditlogg.hendelser.first().let {
            it.operasjon shouldBe AuditOperasjon.READ
            it.melding shouldBe "Så på oppgave med id $oppgaveId"
            it.ident shouldBe "12345678901"
            it.saksbehandler shouldBe TestHelper.saksbehandler.navIdent
        }
    }

    @Test
    fun `Skal auditlogge READ ved søk på oppgaver for en person med id`() {
        val auditlogg = TestAuditlogg()
        val oppgave = TestHelper.lagOppgaveOversikt(personIdent = TestHelper.personIdent)
        val oppgaveMediator =
            mockk<OppgaveMediator>(relaxed = true).also {
                every { it.finnOppgaverFor(ident = TestHelper.personIdent, antall = any()) } returns listOf(oppgave)
            }

        OppgaveApiTestHelper.withOppgaveApi(
            oppgaveMediator = oppgaveMediator,
            auditlogg = auditlogg,
        ) {
            client.get("person/${TestHelper.personId}") { autentisert() }
        }

        auditlogg.hendelser shouldHaveSize 1
        auditlogg.hendelser.first().let {
            it.operasjon shouldBe AuditOperasjon.READ
            it.melding shouldBe "Så personoversikt"
            it.saksbehandler shouldBe TestHelper.saksbehandler.navIdent
        }
    }

    @Test
    fun `Skal auditlogge READ ved søk på oppgaver for en person med fnr`() {
        val auditlogg = TestAuditlogg()
        val oppgave = TestHelper.lagOppgaveOversikt(personIdent = TestHelper.personIdent)
        val oppgaveMediator =
            mockk<OppgaveMediator>(relaxed = true).also {
                every { it.finnOppgaverFor(ident = TestHelper.personIdent) } returns listOf(oppgave)
            }

        OppgaveApiTestHelper.withOppgaveApi(
            oppgaveMediator = oppgaveMediator,
            auditlogg = auditlogg,
        ) {
            client.post("person/oppgaver") {
                autentisert()
                contentType(ContentType.Application.Json)
                setBody(
                    //language=JSON
                    """{"ident": ${TestHelper.personIdent}}""",
                )
            }
        }

        auditlogg.hendelser shouldHaveSize 1
        auditlogg.hendelser.first().let {
            it.operasjon shouldBe AuditOperasjon.READ
            it.melding shouldBe "Søkte oppgaver for person"
            it.saksbehandler shouldBe TestHelper.saksbehandler.navIdent
            it.ident shouldBe TestHelper.personIdent
        }
    }
}
