package no.nav.dagpenger.saksbehandling.mottak

import com.github.navikt.tbd_libs.rapids_and_rivers.test_support.TestRapid
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.dagpenger.saksbehandling.OppgaveMediator
import no.nav.dagpenger.saksbehandling.UUIDv7
import org.junit.jupiter.api.Test
import java.util.UUID

class MeldekortPeriodeLøsningMottakTest {
    private val testRapid = TestRapid()
    private val oppgaveId = UUIDv7.ny()
    private val behandlingId = UUIDv7.ny()
    private val meldekortId = "meldekort-123"
    private val oppgaveMediator =
        mockk<OppgaveMediator>().also {
            every { it.leggTilEmneknagger(any<UUID>(), any()) } returns Unit
        }

    init {
        MeldekortPeriodeLøsningMottak(testRapid, oppgaveMediator)
    }

    @Test
    fun `Skal bare legge til emneknagg fra den endelige løsningen`() {
        val endeligLøsning =
            //language=json
            """
            {
              "@event_name": "behov",
              "@behov": ["MeldekortPeriode"],
              "@final": true,
              "ident": "12345678910",
              "meldekortId": "$meldekortId",
              "behandlingId": "$behandlingId",
              "oppgaveId": "$oppgaveId",
              "@løsning": {
                "MeldekortPeriode": {
                  "periode": {
                    "fraOgMed": "2026-01-05",
                    "tilOgMed": "2026-01-18"
                  }
                }
              }
            }
            """.trimIndent()

        testRapid.sendTestMessage(endeligLøsning.replace("\"@final\": true,", ""))
        testRapid.sendTestMessage(endeligLøsning)

        verify(exactly = 1) {
            oppgaveMediator.leggTilEmneknagger(oppgaveId, setOf("Meldeperiode(2026-01-05)"))
        }
    }

    @Test
    fun `Skal ikke legge til emneknagg når behovet har feil i stedet for løsning`() {
        testRapid.sendTestMessage(
            //language=json
            """
            {
              "@event_name": "behov",
              "@behov": ["MeldekortPeriode"],
              "ident": "12345678910",
              "meldekortId": "$meldekortId",
              "behandlingId": "$behandlingId",
              "oppgaveId": "$oppgaveId",
              "@feil": {
                "MeldekortPeriode": {
                  "feilmelding": "Fant ikke meldekort med id $meldekortId"
                }
              }
            }
            """.trimIndent(),
        )

        verify(exactly = 0) { oppgaveMediator.leggTilEmneknagger(any<UUID>(), any()) }
    }

    @Test
    fun `Skal ikke reagere på utgående behov uten løsning`() {
        testRapid.sendTestMessage(
            //language=json
            """
            {
              "@event_name": "behov",
              "@behov": ["MeldekortPeriode"],
              "ident": "12345678910",
              "meldekortId": "$meldekortId",
              "behandlingId": "$behandlingId",
              "oppgaveId": "$oppgaveId"
            }
            """.trimIndent(),
        )

        verify(exactly = 0) { oppgaveMediator.leggTilEmneknagger(any<UUID>(), any()) }
    }

    @Test
    fun `Skal ikke reagere på løsning for andre behov`() {
        testRapid.sendTestMessage(
            //language=json
            """
            {
              "@event_name": "behov",
              "@behov": ["EØSArbeid"],
              "ident": "12345678910",
              "behandlingId": "$behandlingId",
              "oppgaveId": "$oppgaveId",
              "@løsning": {
                "EØSArbeid": { "verdi": true }
              }
            }
            """.trimIndent(),
        )

        verify(exactly = 0) { oppgaveMediator.leggTilEmneknagger(any<UUID>(), any()) }
    }
}
