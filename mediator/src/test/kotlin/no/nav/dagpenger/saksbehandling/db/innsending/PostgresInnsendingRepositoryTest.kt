package no.nav.dagpenger.saksbehandling.db.innsending

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DBTestHelper.Companion.dbTestPerson
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst.IkkeAktiv
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.innsending.Innsending
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

class PostgresInnsendingRepositoryTest {
    @Test
    fun `Skal kunne opprette, endre og hente innsending fra database`() {
        DBTestHelper.withSak(
            person = dbTestPerson,
        ) { ds ->
            val mottatt = LocalDateTime.of(2026, 8, 23, 12, 34, 54).truncatedTo(ChronoUnit.SECONDS)

            val innsending =
                Innsending.rehydrer(
                    innsendingId = UUIDv7.ny(),
                    person = dbTestPerson,
                    journalpostId = "jp123",
                    mottatt = mottatt,
                    skjemaKode = "skjemaKode",
                    kategori = Kategori.NY_SØKNAD,
                    søknadId = UUIDv7.ny(),
                    tilstand = "BEHANDLES",
                    vurdering = "Dette er en vurdering",
                    innsendingResultat =
                        Innsending.InnsendingResultat.RettTilDagpenger(
                            UUIDv7.ny(),
                        ),
                    valgtSakId = null,
                )
            val repository = PostgresInnsendingRepository(DatabaseSession(ds))
            repository.opprett(innsending = innsending, ctx = IkkeAktiv)

            repository.hent(innsending.innsendingId).also { dbInnsending ->
                dbInnsending shouldBe innsending
            }

            val endretInnsending =
                Innsending.rehydrer(
                    innsendingId = innsending.innsendingId,
                    person = dbTestPerson.copy(ident = "22345678901"),
                    journalpostId = "nyJp",
                    mottatt = mottatt.plusMonths(1),
                    skjemaKode = "nySkjema",
                    kategori = Kategori.ETTERSENDING,
                    søknadId = UUIDv7.ny(),
                    tilstand = "FERDIGSTILT",
                    vurdering = "Endret vurdering",
                    innsendingResultat = Innsending.InnsendingResultat.Klage(UUIDv7.ny()),
                    valgtSakId = DBTestHelper.dbSakId,
                )

            repository.oppdaterInnsending(innsending = endretInnsending, ctx = IkkeAktiv)
            repository.hent(innsending.innsendingId).also {
                it.person shouldBe dbTestPerson
                it.journalpostId shouldBe innsending.journalpostId
                it.mottatt shouldBe innsending.mottatt
                it.skjemaKode shouldBe innsending.skjemaKode
                it.kategori shouldBe innsending.kategori
                it.søknadId shouldBe innsending.søknadId

                it.tilstand() shouldBe endretInnsending.tilstand()
                it.vurdering() shouldBe endretInnsending.vurdering()
                it.innsendingResultat() shouldBe endretInnsending.innsendingResultat()
                it.valgtSakId() shouldBe endretInnsending.valgtSakId()
            }
        }
    }

    @Test
    fun `Skal ikke opprette en ny innsending for samme journalpost`() {
        DBTestHelper.withPerson { ds ->
            val repository = PostgresInnsendingRepository(DatabaseSession(ds))
            val førsteInnsending = lagInnsending()
            val duplikat = lagInnsending()

            repository.opprett(førsteInnsending, IkkeAktiv)
            shouldThrow<IllegalStateException> {
                repository.opprett(duplikat, IkkeAktiv)
            }

            repository.finnInnsendingerForPerson(dbTestPerson.ident) shouldBe listOf(førsteInnsending)
        }
    }

    @Test
    fun `Skal ikke opprette en innsending ved oppdatering av ukjent ID`() {
        DBTestHelper.withPerson { ds ->
            val repository = PostgresInnsendingRepository(DatabaseSession(ds))

            shouldThrow<DataNotFoundException> {
                repository.oppdaterInnsending(lagInnsending(), IkkeAktiv)
            }

            repository.finnInnsendingerForPerson(dbTestPerson.ident) shouldBe emptyList()
        }
    }

    private fun lagInnsending() =
        Innsending.rehydrer(
            person = dbTestPerson,
            journalpostId = "jp123",
            mottatt = LocalDateTime.of(2026, 8, 23, 12, 34, 54),
            skjemaKode = "skjemaKode",
            kategori = Kategori.NY_SØKNAD,
            søknadId = null,
            tilstand = "BEHANDLES",
            vurdering = null,
            innsendingResultat = null,
            valgtSakId = null,
        )
}
