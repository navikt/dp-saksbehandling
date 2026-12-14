package no.nav.dagpenger.saksbehandling.journalpost

import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.journalpost.SafJournalpostOppslag.Companion.lagSafHttpClient
import org.junit.jupiter.api.Test

class SafJournalpostOppslagTest {
    @Test
    fun hubba() {
        SafJournalpostOppslag(
            url = "https://saf-q2.dev-fss-pub.nais.io/graphql",
            tokenProvider = {
                """""".trimIndent()
            },
            httpClient = lagSafHttpClient(),
        ).let {
            runBlocking {
                print(it.hentJournalpost("454255028", "asfdasf", "asdf"))
            }
        }
    }
}
