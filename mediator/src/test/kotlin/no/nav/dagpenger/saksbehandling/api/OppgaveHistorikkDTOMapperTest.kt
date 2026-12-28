package no.nav.dagpenger.saksbehandling.api

import io.kotest.assertions.json.shouldEqualSpecifiedJsonIgnoringOrder
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import no.nav.dagpenger.saksbehandling.Applikasjon
import no.nav.dagpenger.saksbehandling.Emneknagg
import no.nav.dagpenger.saksbehandling.FjernOppgaveAnsvarÅrsak
import no.nav.dagpenger.saksbehandling.Notat
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.PAA_VENT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_KONTROLL
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Saksbehandler
import no.nav.dagpenger.saksbehandling.TestHelper
import no.nav.dagpenger.saksbehandling.TilgangType.BESLUTTER
import no.nav.dagpenger.saksbehandling.TilgangType.SAKSBEHANDLER
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTOEnhetDTO
import no.nav.dagpenger.saksbehandling.api.models.BehandlerDTORolleDTO
import no.nav.dagpenger.saksbehandling.api.models.OppgaveHistorikkDTOBehandlerDTO
import no.nav.dagpenger.saksbehandling.db.oppgave.OppgaveRepository
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.GodkjentBehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SkriptHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.saksbehandler.SaksbehandlerOppslag
import no.nav.dagpenger.saksbehandling.serder.objectMapper
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

class OppgaveHistorikkDTOMapperTest {
    private val enhet =
        BehandlerDTOEnhetDTO(
            navn = "Enhet",
            enhetNr = "1234",
            postadresse = "Postadresse",
        )

    @Test
    fun `Overføring på vent vises med avsender, mottaker og årsak`(): Unit =
        runBlocking {
            val avsender = Saksbehandler("A000001", emptySet())
            val oppslag = mockk<SaksbehandlerOppslag>()
            coEvery { oppslag.hentSaksbehandlerprofilEllerUkjent(avsender.navIdent) } returns
                BehandlerDTO(ident = avsender.navIdent, fornavn = "Test", etternavn = "Avsender", enhet = enhet)
            val hendelse = SettOppgaveAnsvarHendelse(UUIDv7.ny(), "A000002", avsender, FjernOppgaveAnsvarÅrsak.FRAVÆR)
            val logg = OppgaveTilstandslogg(Tilstandsendring(tilstand = PAA_VENT, hendelse = hendelse))

            val rad = OppgaveHistorikkDTOMapper(mockk(), oppslag).lagOppgaveHistorikk(logg).single()

            rad.tittel shouldBe "Oppgaven er overført"
            rad.behandler.navn shouldBe "Test Avsender"
            rad.body shouldBe "Overført til A000002. Årsak: Fravær."
        }

    @Test
    fun `lage historikk for notat`() {
        runBlocking {
            val beslutter =
                Saksbehandler(
                    navIdent = "beslutterIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER, BESLUTTER),
                )

            val sistEndretTidspunkt = LocalDateTime.of(2024, 11, 1, 9, 50)
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns
                            Notat(
                                notatId = UUIDv7.ny(),
                                tekst = "Dette er et notat",
                                sistEndretTidspunkt = sistEndretTidspunkt,
                                skrevetAv = beslutter.navIdent,
                            )
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(beslutter.navIdent) } returns
                            BehandlerDTO(
                                ident = beslutter.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = UNDER_KONTROLL,
                                    hendelse =
                                        SettOppgaveAnsvarHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            ansvarligIdent = beslutter.navIdent,
                                            utførtAv = beslutter,
                                        ),
                                )
                            },
                    )

                historikk.size shouldBe 2
                historikk.first().tittel shouldBe "Notat"
                historikk.last().tittel shouldBe "Under kontroll"

                objectMapper.writeValueAsString(historikk) shouldEqualSpecifiedJsonIgnoringOrder """
                [
                    {
                        "type": "statusendring",
                        "tittel": "Under kontroll",
                        "behandler": {
                            "navn": "fornavn etternavn"
                        }
                    },
                    {
                        "type": "notat",
                        "tidspunkt": "2024-11-01T09:50:00",
                        "tittel": "Notat",
                        "behandler": {
                            "navn": "fornavn etternavn"
                        },
                        "body": "Dette er et notat"
                    }
                ]
            """
            }
        }
    }

    @Test
    fun `Skal vise årsak til at en oppgave er lagt tilbake i body`() {
        runBlocking {
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(saksbehandler.navIdent) } returns
                            BehandlerDTO(
                                ident = saksbehandler.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->

                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = KLAR_TIL_BEHANDLING,
                                    hendelse =
                                        FjernOppgaveAnsvarHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            årsak = FjernOppgaveAnsvarÅrsak.INHABILITET,
                                            utførtAv = saksbehandler,
                                        ),
                                )
                            },
                    )

                historikk.single().let { historikk ->
                    historikk.tittel shouldBe "Klar til behandling"
                    historikk.body shouldBe "Inhabilitet"
                }
            }
        }
    }

    @Test
    fun `Skal vise årsak til at en oppgave er avbrutt i body`() {
        runBlocking {
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(saksbehandler.navIdent) } returns
                            BehandlerDTO(
                                ident = saksbehandler.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = AVBRUTT,
                                    hendelse =
                                        AvbrytOppgaveHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            navIdent = saksbehandler.navIdent,
                                            årsak = Emneknagg.AvbrytBehandling.AVBRUTT_TRUKKET_SØKNAD,
                                            utførtAv = saksbehandler,
                                        ),
                                )
                            },
                    )

                historikk.single().let { historikk ->
                    historikk.tittel shouldBe "Avbrutt"
                    historikk.body shouldBe "Trukket søknad"
                }
            }
        }
    }

    @Test
    fun `Skal vise årsak til at en oppgave er satt på vent i body`() {
        runBlocking {
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(saksbehandler.navIdent) } returns
                            BehandlerDTO(
                                ident = saksbehandler.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = PAA_VENT,
                                    hendelse =
                                        UtsettOppgaveHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            navIdent = saksbehandler.navIdent,
                                            utsattTil = LocalDate.now().plusDays(1),
                                            beholdOppgave = true,
                                            årsak = Emneknagg.PåVent.AVVENT_DOKUMENTASJON,
                                            utførtAv = saksbehandler,
                                        ),
                                )
                            },
                    )

                historikk.single().let { historikk ->
                    historikk.tittel shouldBe "På vent"
                    historikk.body shouldBe "Avvent dokumentasjon"
                }
            }
        }
    }

    @Test
    fun `Skal vise årsak til at en klage er avbrutt i body`() {
        runBlocking {
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(saksbehandler.navIdent) } returns
                            BehandlerDTO(
                                ident = saksbehandler.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = AVBRUTT,
                                    hendelse =
                                        AvbrytKlageHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            navIdent = saksbehandler.navIdent,
                                            årsak = Emneknagg.AvbrytKlage.AVBRUTT_TRUKKET_KLAGE,
                                            utførtAv = saksbehandler,
                                            notat = "Brukeren ønsker ikke lenger å klage",
                                        ),
                                )
                            },
                    )

                historikk.single().let { historikk ->
                    historikk.tittel shouldBe "Avbrutt"
                    historikk.body shouldBe "Trukket klage\nBrukeren ønsker ikke lenger å klage"
                }
            }
        }
    }

    @Test
    fun `Skal vise egen tittel for ferdig behandlet tilstand når hendelse er KlageinstansVedtakHendelse`() {
        runBlocking {
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent(saksbehandler.navIdent) } returns
                            BehandlerDTO(
                                ident = saksbehandler.navIdent,
                                fornavn = "fornavn",
                                etternavn = "etternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = Oppgave.Tilstand.Type.FERDIG_BEHANDLET,
                                    hendelse =
                                        GodkjentBehandlingHendelse(
                                            oppgaveId = UUIDv7.ny(),
                                            utførtAv = saksbehandler,
                                        ),
                                )
                                it.leggTil(
                                    nyTilstand = Oppgave.Tilstand.Type.FERDIG_BEHANDLET,
                                    hendelse =
                                        KlageinstansVedtakHendelse(
                                            type = KlageinstansVedtakHendelse.KlageinstansVedtakType.KLAGE,
                                            klageId = UUIDv7.ny(),
                                            klageinstansVedtakId = UUIDv7.ny(),
                                            avsluttet = LocalDateTime.now(),
                                            utfall = "OPPHEVET",
                                            journalpostIder = listOf("journalpostId"),
                                        ),
                                )
                            },
                    )

                historikk.first().let { historikk ->
                    historikk.tittel shouldBe "Ferdig behandlet hos klageinstans"
                    historikk.behandler.rolle?.value shouldBe "system"
                    historikk.behandler.navn shouldBe "Kabal"
                }
                historikk.last().let { historikk ->
                    historikk.tittel shouldBe "Ferdig behandlet"
                    historikk.behandler.rolle?.value shouldBe "saksbehandler"
                    historikk.behandler.navn shouldBe "fornavn etternavn"
                }
            }
        }
    }

    @Test
    fun `Skal vise Skript som applikasjon hvis tilstandsendring har hendelsetype SkriptHendelse`() {
        runBlocking {
            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns null
                    },
                saksbehandlerOppslag = mockk(),
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg =
                            OppgaveTilstandslogg().also {
                                it.leggTil(
                                    nyTilstand = KLAR_TIL_BEHANDLING,
                                    hendelse =
                                        ForslagTilVedtakHendelse(
                                            ident = "12345612345",
                                            behandletHendelseId = UUIDv7.ny().toString(),
                                            behandletHendelseType = "Søknad",
                                            behandlingId = UUIDv7.ny(),
                                            emneknagger = setOf("Knaggen"),
                                        ),
                                )
                                it.leggTil(
                                    nyTilstand = AVBRUTT,
                                    hendelse =
                                        SkriptHendelse(
                                            utførtAv =
                                                Applikasjon.Generell(
                                                    navn = "dette_er_et_skript.sql",
                                                ),
                                        ),
                                )
                            },
                    )

                historikk.first().let { historikk ->
                    historikk.tittel shouldBe "Avbrutt"
                    historikk.behandler shouldBe
                        OppgaveHistorikkDTOBehandlerDTO(
                            navn = "Skript",
                            rolle = BehandlerDTORolleDTO.SYSTEM,
                        )
                }
                historikk.last().let { historikk ->
                    historikk.tittel shouldBe "Klar til behandling"
                    historikk.behandler shouldBe
                        OppgaveHistorikkDTOBehandlerDTO(
                            navn = "dp-behandling",
                            rolle = BehandlerDTORolleDTO.SYSTEM,
                        )
                }
            }
        }
    }

    @Test
    fun `Oppgavehistorikk med statusoverganger og ettersending`() {
        val søknadId = UUIDv7.ny()
        val oppgaveId = UUIDv7.ny()
        val sistEndretTidspunkt = LocalDateTime.of(2024, 11, 1, 9, 50)
        runBlocking {
            val oppgave =
                TestHelper.lagOppgave(
                    oppgaveId = oppgaveId,
                    tilstand = Oppgave.KlarTilBehandling,
                    tilstandslogg =
                        OppgaveTilstandslogg(
                            Tilstandsendring(
                                tilstand = KLAR_TIL_BEHANDLING,
                                hendelse =
                                    ForslagTilVedtakHendelse(
                                        ident = TestHelper.personIdent,
                                        behandletHendelseId = søknadId.toString(),
                                        behandletHendelseType = "Søknad",
                                        behandlingId = UUID.randomUUID(),
                                    ),
                            ),
                        ),
                )
            val saksbehandler =
                Saksbehandler(
                    navIdent = "saksbehandlerIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER),
                )

            val beslutter =
                Saksbehandler(
                    navIdent = "beslutterIdent",
                    grupper = emptySet(),
                    tilganger = setOf(SAKSBEHANDLER, BESLUTTER),
                )

            oppgave.oppgaveKlarTilBehandling(
                ForslagTilVedtakHendelse(
                    ident = oppgave.personIdent(),
                    behandletHendelseId = søknadId.toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = oppgave.behandling.behandlingId,
                ),
            )

            oppgave.settEmneknagg(
                InnsendingMottattHendelse(
                    ident = oppgave.personIdent(),
                    journalpostId = "journalpostId",
                    registrertTidspunkt = LocalDateTime.now(),
                    søknadId = søknadId,
                    skjemaKode = "MAVe 123",
                    kategori = Kategori.ETTERSENDING,
                ),
            )

            oppgave.tildel(
                settOppgaveAnsvarHendelse =
                    SettOppgaveAnsvarHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        ansvarligIdent = saksbehandler.navIdent,
                        utførtAv = saksbehandler,
                    ),
            )

            oppgave.sendTilKontroll(
                sendTilKontrollHendelse =
                    SendTilKontrollHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = saksbehandler,
                    ),
            )

            oppgave.tildel(
                settOppgaveAnsvarHendelse =
                    SettOppgaveAnsvarHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        ansvarligIdent = beslutter.navIdent,
                        utførtAv = beslutter,
                    ),
            )

            OppgaveHistorikkDTOMapper(
                repository =
                    mockk<OppgaveRepository>(relaxed = true).also {
                        every { it.finnNotat(any()) } returns
                            Notat(
                                notatId = UUIDv7.ny(),
                                tekst = "Dette er et notat",
                                sistEndretTidspunkt = sistEndretTidspunkt,
                                skrevetAv = beslutter.navIdent,
                            )
                    },
                saksbehandlerOppslag =
                    mockk<SaksbehandlerOppslag>().also {
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent("saksbehandlerIdent") } returns
                            BehandlerDTO(
                                ident = "saksbehandlerIdent",
                                fornavn = "saksbehandlerFornavn",
                                etternavn = "saksbehandlerEtternavn",
                                enhet = enhet,
                            )
                        coEvery { it.hentSaksbehandlerprofilEllerUkjent("beslutterIdent") } returns
                            BehandlerDTO(
                                ident = "beslutterIdent",
                                fornavn = "beslutterFornavn",
                                etternavn = "beslutterEtternavn",
                                enhet = enhet,
                            )
                    },
            ).let { mapper ->
                val historikk =
                    mapper.lagOppgaveHistorikk(
                        tilstandslogg = oppgave.tilstandslogg,
                    )

                historikk.size shouldBe 6
                historikk.first().tittel shouldBe "Notat"
                objectMapper.writeValueAsString(historikk) shouldEqualSpecifiedJsonIgnoringOrder """
                [
                    {
                        "type": "statusendring",
                        "tittel": "Under kontroll",
                        "behandler": {
                            "navn": "beslutterFornavn beslutterEtternavn"
                        }
                    },
                    {
                        "type": "notat",
                        "tidspunkt": "2024-11-01T09:50:00",
                        "tittel": "Notat",
                        "body": "Dette er et notat",
                        "behandler": {
                            "navn": "beslutterFornavn beslutterEtternavn"
                        }
                    },
                    {
                        "type": "statusendring",
                        "tittel": "Klar til kontroll",
                        "behandler": {
                            "navn": "saksbehandlerFornavn saksbehandlerEtternavn"
                        }
                    },
                    {
                        "type": "statusendring",
                        "tittel": "Under behandling",
                        "behandler": {
                            "navn": "saksbehandlerFornavn saksbehandlerEtternavn"
                        }
                    },
                    {
                        "type": "statusendring",
                        "tittel": "Innsending mottatt: Ettersending",
                        "behandler": {
                            "navn": "dp-mottak"
                        }
                    },
                    {
                        "type": "statusendring",
                        "tittel": "Klar til behandling",
                        "behandler": {
                            "navn": "dp-behandling"
                        }
                    }
                ]
            """
            }
        }
    }
}
