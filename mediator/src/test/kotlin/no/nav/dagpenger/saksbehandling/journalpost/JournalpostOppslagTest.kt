package no.nav.dagpenger.saksbehandling.journalpost

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.pdl.PDLIdent
import no.nav.dagpenger.saksbehandling.pdl.PDLKlient
import org.junit.jupiter.api.Test

class JournalpostOppslagTest {
    private val ident = "12345678901"
    private val aktørId = "1234567890123"

    private val pdlKlient =
        mockk<PDLKlient>().also {
            coEvery { it.identer(ident) } returns
                Result.success(
                    listOf(ident, aktørId).map { id -> mockk<PDLIdent> { every { this@mockk.ident } returns id } },
                )
        }

    private fun hent(eierId: String) =
        runBlocking {
            val safKlient =
                mockk<SafKlient>().also {
                    coEvery { it.hentJournalpost("123", "token") } returns
                        SafJournalpost(
                            journalpostId = "123",
                            journalposttype = "I",
                            tema = "DAG",
                            relevanteDatoer = listOf(SafJournalpost.RelevantDato("2026-12-01T10:15:30", "DATO_REGISTRERT")),
                            bruker = SafJournalpost.Bruker(id = eierId, type = "AKTOERID"),
                            dokumenter = listOf(SafJournalpost.Dokument("1", "NAV 04-01.03")),
                        )
                }
            JournalpostOppslag(safKlient, pdlKlient).hentInnkommendeDagpengerJournalpostForIdent("123", ident, "token")
        }

    @Test
    fun `returnerer journalpost som tilhører personen`() {
        hent(eierId = aktørId).journalpostId shouldBe "123"
    }

    @Test
    fun `avviser journalpost som tilhører en annen person`() {
        shouldThrow<UlovligJournalpost> { hent(eierId = "99999999999") }
    }
}
