package no.nav.dagpenger.saksbehandling

import io.kotest.assertions.throwables.shouldNotThrow
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.FORTROLIG
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.STRENGT_FORTROLIG
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.STRENGT_FORTROLIG_UTLAND
import no.nav.dagpenger.saksbehandling.AdressebeskyttelseGradering.UGRADERT
import no.nav.dagpenger.saksbehandling.TilgangType.EGNE_ANSATTE
import no.nav.dagpenger.saksbehandling.TilgangType.FORTROLIG_ADRESSE
import no.nav.dagpenger.saksbehandling.TilgangType.SAKSBEHANDLER
import no.nav.dagpenger.saksbehandling.TilgangType.STRENGT_FORTROLIG_ADRESSE
import no.nav.dagpenger.saksbehandling.TilgangType.STRENGT_FORTROLIG_ADRESSE_UTLAND
import no.nav.dagpenger.saksbehandling.db.kjørendeTransaksjoner
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveRepository
import no.nav.dagpenger.saksbehandling.tilgangsstyring.ManglendeTilgang
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import java.time.LocalDateTime
import java.util.stream.Stream

class OppgaveMediatorTilgangskontrollTest {
    companion object {
        @JvmStatic
        private fun adressebeskyttelseTester(): Stream<Arguments> =
            Stream.of(
                // oppgavens gradering, saksbehandlers tilgang, forventet tilgang
                Arguments.of(UGRADERT, SAKSBEHANDLER, true),
                Arguments.of(FORTROLIG, SAKSBEHANDLER, false),
                Arguments.of(STRENGT_FORTROLIG, SAKSBEHANDLER, false),
                Arguments.of(STRENGT_FORTROLIG_UTLAND, SAKSBEHANDLER, false),
                Arguments.of(UGRADERT, FORTROLIG_ADRESSE, true),
                Arguments.of(FORTROLIG, FORTROLIG_ADRESSE, true),
                Arguments.of(STRENGT_FORTROLIG, FORTROLIG_ADRESSE, false),
                Arguments.of(STRENGT_FORTROLIG_UTLAND, FORTROLIG_ADRESSE, false),
                Arguments.of(UGRADERT, STRENGT_FORTROLIG_ADRESSE, true),
                Arguments.of(FORTROLIG, STRENGT_FORTROLIG_ADRESSE, false),
                Arguments.of(STRENGT_FORTROLIG, STRENGT_FORTROLIG_ADRESSE, true),
                Arguments.of(STRENGT_FORTROLIG_UTLAND, STRENGT_FORTROLIG_ADRESSE, false),
                Arguments.of(UGRADERT, STRENGT_FORTROLIG_ADRESSE_UTLAND, true),
                Arguments.of(FORTROLIG, STRENGT_FORTROLIG_ADRESSE_UTLAND, false),
                Arguments.of(STRENGT_FORTROLIG, STRENGT_FORTROLIG_ADRESSE_UTLAND, false),
                Arguments.of(STRENGT_FORTROLIG_UTLAND, STRENGT_FORTROLIG_ADRESSE_UTLAND, true),
            )
    }

    @ParameterizedTest
    @MethodSource("adressebeskyttelseTester")
    fun `Saksbehandler må ha tilgang for å hente en oppgave med adressebeskyttelse`(
        adressebeskyttelseGradering: AdressebeskyttelseGradering,
        saksbehandlerTilgang: TilgangType,
        forventetTilgang: Boolean,
    ) {
        val oppgave =
            TestHelper.lagOppgave(person = TestHelper.lagPerson(addresseBeskyttelseGradering = adressebeskyttelseGradering))
        val saksbehandler =
            Saksbehandler(
                navIdent = "saksbehandler",
                grupper = setOf(),
                tilganger = setOf(saksbehandlerTilgang),
            )

        val oppgaveRepositoryMock =
            mockk<OppgaveRepository>().also { every { it.hentOppgave(oppgave.oppgaveId) } returns oppgave }
        val oppgaveMediator =
            OppgaveMediator(
                personMediator = mockk(relaxed = true),
                oppgaveRepository = oppgaveRepositoryMock,
                behandlingKlient = mockk(),
                utsendingMediator = mockk(),
                sakMediator = mockk(),
                utboks = mockk(relaxed = true),
                transaksjoner = kjørendeTransaksjoner(),
                dpMeldekortKlient = mockk(relaxed = true),
            )

        if (forventetTilgang) {
            shouldNotThrow<ManglendeTilgang> { oppgaveMediator.hentOppgave(oppgave.oppgaveId, saksbehandler) }
        } else {
            shouldThrow<ManglendeTilgang> { oppgaveMediator.hentOppgave(oppgave.oppgaveId, saksbehandler) }
        }
    }

    @Test
    fun `Bare saksbehandlere får arbeidsnotatet og oppgaven hentes én gang per oppslag`() {
        val oppgave = TestHelper.lagOppgave(person = TestHelper.lagPerson(addresseBeskyttelseGradering = FORTROLIG))
        val oppgaveId = oppgave.oppgaveId
        val saksbehandler = Saksbehandler("saksbehandler", emptySet(), setOf(SAKSBEHANDLER, FORTROLIG_ADRESSE))
        val leser = Saksbehandler("leser", emptySet(), setOf(FORTROLIG_ADRESSE))
        val utenPersontilgang = Saksbehandler("utenPersontilgang", emptySet(), setOf(SAKSBEHANDLER))
        val versjon = Arbeidsnotatversjon(2, "Siste utkast", "saksbehandler", LocalDateTime.of(2026, 12, 17, 13, 0))
        val repository =
            mockk<OppgaveRepository>().also {
                every { it.hentOppgave(oppgaveId) } returns oppgave
                every { it.hentGjeldendeArbeidsnotatversjon(oppgaveId) } returns versjon
            }
        val mediator =
            OppgaveMediator(
                oppgaveRepository = repository,
                personMediator = mockk(),
                behandlingKlient = mockk(),
                utsendingMediator = mockk(),
                sakMediator = mockk(),
                utboks = mockk(),
                transaksjoner = kjørendeTransaksjoner(),
                dpMeldekortKlient = mockk(),
            )

        val svar = mediator.hentOppgaveMedArbeidsnotat(oppgaveId, saksbehandler)
        svar.oppgave shouldBe oppgave
        svar.arbeidsnotat?.gjeldendeVersjon shouldBe versjon
        verify(exactly = 1) { repository.hentOppgave(oppgaveId) }

        mediator.hentOppgaveMedArbeidsnotat(oppgaveId, leser).arbeidsnotat shouldBe null
        shouldThrow<ManglendeTilgang> { mediator.hentOppgaveMedArbeidsnotat(oppgaveId, utenPersontilgang) }
        verify(exactly = 1) { repository.hentGjeldendeArbeidsnotatversjon(any()) }

        val behandlingId = oppgave.behandling.behandlingId
        every { repository.hentOppgaveForBehandling(behandlingId) } returns oppgave

        val svarForBehandling = mediator.hentOppgaveMedArbeidsnotatForBehandling(behandlingId, saksbehandler)
        svarForBehandling.oppgave shouldBe oppgave
        svarForBehandling.arbeidsnotat?.gjeldendeVersjon shouldBe versjon
        verify(exactly = 1) { repository.hentOppgaveForBehandling(behandlingId) }

        mediator.hentOppgaveMedArbeidsnotatForBehandling(behandlingId, leser).arbeidsnotat shouldBe null
        shouldThrow<ManglendeTilgang> {
            mediator.hentOppgaveMedArbeidsnotatForBehandling(behandlingId, utenPersontilgang)
        }
        verify(exactly = 2) { repository.hentGjeldendeArbeidsnotatversjon(any()) }
    }

    @Test
    fun `Saksbehandler må ha tilgang for å hente en oppgave med egne ansatte`() {
        val oppgave = TestHelper.lagOppgave(person = TestHelper.lagPerson(skjermesSomEgneAnsatte = true))

        val oppgaveRepositoryMock =
            mockk<OppgaveRepository>().also { every { it.hentOppgave(oppgave.oppgaveId) } returns oppgave }
        val oppgaveMediator =
            OppgaveMediator(
                personMediator = mockk(relaxed = true),
                oppgaveRepository = oppgaveRepositoryMock,
                behandlingKlient = mockk(),
                utsendingMediator = mockk(),
                sakMediator = mockk(),
                utboks = mockk(relaxed = true),
                transaksjoner = kjørendeTransaksjoner(),
                dpMeldekortKlient = mockk(relaxed = true),
            )

        shouldNotThrow<ManglendeTilgang> {
            oppgaveMediator.hentOppgave(
                oppgave.oppgaveId,
                Saksbehandler(
                    navIdent = "saksbehandler 1",
                    grupper = setOf(),
                    tilganger = setOf(EGNE_ANSATTE),
                ),
            )
        }

        shouldThrow<ManglendeTilgang> {
            oppgaveMediator.hentOppgave(
                oppgave.oppgaveId,
                Saksbehandler(
                    navIdent = "saksbehandler 2",
                    grupper = setOf(),
                    tilganger = emptySet(),
                ),
            )
        }
    }
}
