package no.nav.dagpenger.saksbehandling

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.LocalDate

class EmneknaggTest {
    @Test
    fun `Meldeperiode har startdato i visningsnavn og egen kategori`() {
        val emneknagg = Emneknagg.Meldeperiode(fraOgMed = LocalDate.of(2026, 1, 5))

        emneknagg.visningsnavn shouldBe "Meldeperiode(2026-01-05)"
        hentEmneknaggKategori(emneknagg.visningsnavn) shouldBe EmneknaggKategori.MELDEPERIODE
        erDatertEmneknagg(emneknagg.visningsnavn) shouldBe true
    }
}
