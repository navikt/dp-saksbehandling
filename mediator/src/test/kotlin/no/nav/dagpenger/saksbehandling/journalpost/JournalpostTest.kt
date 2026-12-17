package no.nav.dagpenger.saksbehandling.journalpost

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class JournalpostTest {
    private val aktørId = "1234567890123"
    private val mottatt = LocalDateTime.of(2026, 12, 1, 10, 15, 30)

    @Test
    fun `gyldig innkommende dagpenger-journalpost`() {
        journalpost().let {
            it.journalpostId shouldBe "123"
            it.skjemaKode shouldBe "NAV 04-01.03"
            it.mottattTidspunkt shouldBe mottatt
        }
    }

    @Test
    fun `avviser journalpost med feil tema`() {
        shouldThrow<UlovligJournalpost> { journalpost(tema = "SYK") }
    }

    @Test
    fun `avviser utgående journalpost`() {
        shouldThrow<UlovligJournalpost> { journalpost(journalposttype = "U") }
    }

    @Test
    fun `tilhører personen når eier er blant identene`() {
        journalpost().tilhører(listOf("12345678901", aktørId)) shouldBe true
        journalpost().tilhører(listOf("12345678901")) shouldBe false
    }

    private fun journalpost(
        tema: String = "DAG",
        journalposttype: String = "I",
    ) = Journalpost(
        journalpostId = "123",
        tema = tema,
        journalposttype = journalposttype,
        ident = aktørId,
        mottattTidspunkt = mottatt,
        skjemaKode = "NAV 04-01.03",
    )
}
