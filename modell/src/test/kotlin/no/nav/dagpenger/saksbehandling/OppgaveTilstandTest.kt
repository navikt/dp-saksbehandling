package no.nav.dagpenger.saksbehandling

import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldNotThrow
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import no.nav.dagpenger.saksbehandling.Emneknagg.AvbrytBehandling
import no.nav.dagpenger.saksbehandling.ModellTestHelper.lagOppgave
import no.nav.dagpenger.saksbehandling.Oppgave.AlleredeTildeltException
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.MåVæreSisteSaksbehandler
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.AVBRUTT_MASKINELT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.KLAR_TIL_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.OPPRETTET
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.PAA_VENT
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_BEHANDLING
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.UNDER_KONTROLL
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.UlovligTilstandsendringException
import no.nav.dagpenger.saksbehandling.TilgangType.BESLUTTER
import no.nav.dagpenger.saksbehandling.TilgangType.SAKSBEHANDLER
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytKlageHendelse
import no.nav.dagpenger.saksbehandling.hendelser.AvbrytOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingAvbruttHendelse
import no.nav.dagpenger.saksbehandling.hendelser.BehandlingTilGodkjenningHendelse
import no.nav.dagpenger.saksbehandling.hendelser.FjernOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ForslagTilVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.GodkjentBehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.InnsendingMottattHendelse
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.hendelser.KlageBehandlingUtført
import no.nav.dagpenger.saksbehandling.hendelser.KlageinstansVedtakHendelse
import no.nav.dagpenger.saksbehandling.hendelser.NotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.OpprettOppfølgingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.ReturnerTilSaksbehandlingHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SendTilKontrollHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SettOppgaveAnsvarHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SlettNotatHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TomHendelse
import no.nav.dagpenger.saksbehandling.hendelser.UtsettOppgaveHendelse
import no.nav.dagpenger.saksbehandling.hendelser.VedtakFattetHendelse
import no.nav.dagpenger.saksbehandling.klage.UtfallType
import no.nav.dagpenger.saksbehandling.tilgangsstyring.ManglendeTilgang
import no.nav.dagpenger.saksbehandling.tilgangsstyring.SaksbehandlerErIkkeEier
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate
import java.time.LocalDateTime

class OppgaveTilstandTest {
    private val oppgaveId = UUIDv7.ny()
    private val testIdent = "12345699999"
    private val saksbehandler = Saksbehandler("sbIdent", grupper = emptySet())
    private val utsendingSak = UtsendingSak("12342", "Arena")

    @Test
    fun `Skal på nytt kunne tildele en tildelt oppgave til samme saksbehandler`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING, saksbehandler)

        shouldNotThrow<AlleredeTildeltException> {
            oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, saksbehandler.navIdent, saksbehandler))
        }
        val enAnnenSaksbehandler = Saksbehandler("enAnnenSaksbehandler", emptySet())
        shouldThrow<AlleredeTildeltException> {
            oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, enAnnenSaksbehandler.navIdent, enAnnenSaksbehandler))
        }
    }

    @Test
    fun `Skal på nytt kunne tildele en oppgave UnderKontroll til samme beslutter`() {
        val saksbehandler = Saksbehandler("saksbehandler", emptySet(), setOf(SAKSBEHANDLER))
        val beslutter = Saksbehandler("beslutter", emptySet(), setOf(BESLUTTER))
        val oppgave = lagOppgave(tilstandType = UNDER_KONTROLL, saksbehandler = saksbehandler, beslutter = beslutter)
        shouldNotThrow<AlleredeTildeltException> {
            oppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
        }
        shouldNotThrow<ManglendeTilgang> {
            oppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
        }
        oppgave.tilstand().type shouldBe UNDER_KONTROLL
    }

    @Test
    fun `Tidligere beslutter som overtar saksbehandlingen skal ikke få kontrollen av eget arbeid`() {
        val beslutter = Saksbehandler("beslutter", emptySet(), setOf(SAKSBEHANDLER, BESLUTTER))
        val oppgave =
            lagOppgave(
                tilstandType = UNDER_KONTROLL,
                saksbehandler = saksbehandler,
                beslutter = beslutter,
            )

        oppgave.returnerTilSaksbehandling(
            ReturnerTilSaksbehandlingHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = beslutter),
        )
        oppgave.fjernAnsvar(
            FjernOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                årsak = FjernOppgaveAnsvarÅrsak.MANGLER_KOMPETANSE,
                utførtAv = saksbehandler,
            ),
        )
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = beslutter.navIdent,
                utførtAv = beslutter,
            ),
        )

        oppgave.behandlerIdent shouldBe beslutter.navIdent
        oppgave.sisteSaksbehandlerIdent shouldBe beslutter.navIdent
        oppgave.sisteBeslutterIdent shouldBe beslutter.navIdent

        oppgave.sendTilKontroll(
            SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = beslutter),
        )

        assertSoftly {
            oppgave.tilstand().type shouldBe KLAR_TIL_KONTROLL
            oppgave.behandlerIdent shouldBe null
            oppgave.sisteSaksbehandlerIdent shouldBe beslutter.navIdent
            oppgave.sisteBeslutterIdent shouldBe null
        }
    }

    @Test
    fun `Skal ikke kunne tildele oppgave i tilstand Opprettet`() {
        val oppgave = lagOppgave(OPPRETTET)
        shouldThrow<UlovligTilstandsendringException> {
            oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, saksbehandler.navIdent, saksbehandler))
        }
    }

    @Test
    fun `Skal kun endre tilstand dersom forslag til vedtak mottas i tilstand Opprettet`() {
        val hendelse =
            ForslagTilVedtakHendelse(
                ident = testIdent,
                behandletHendelseId = UUIDv7.ny().toString(),
                behandletHendelseType = "Søknad",
                behandlingId = UUIDv7.ny(),
                utførtAv = Applikasjon.DpBehandling,
            )

        lagOppgave(tilstandType = OPPRETTET).let { oppgave ->
            oppgave.oppgaveKlarTilBehandling(hendelse) shouldBe Oppgave.Handling.LAGRE_OPPGAVE
            oppgave.tilstand().type shouldBe KLAR_TIL_BEHANDLING
        }

        setOf(KLAR_TIL_BEHANDLING, PAA_VENT, UNDER_BEHANDLING).forEach { tilstand ->
            lagOppgave(tilstandType = tilstand).let { oppgave ->
                val tilstandFørHendelse = oppgave.tilstand().type
                oppgave.oppgaveKlarTilBehandling(hendelse) shouldBe Oppgave.Handling.LAGRE_OPPGAVE
                oppgave.tilstand().type shouldBe tilstandFørHendelse
            }
        }
    }

    @Test
    fun `Skal ferdigstille en oppgave på bakgrunn av et manuelt fattet vedtak fra alle lovlige tilstander`() {
        val lovligeTilstander =
            setOf(PAA_VENT, UNDER_BEHANDLING, OPPRETTET, KLAR_TIL_BEHANDLING, FERDIG_BEHANDLET, UNDER_KONTROLL)
        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            val resultat =
                oppgave.ferdigstill(
                    VedtakFattetHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                        automatiskBehandlet = false,
                        sak = utsendingSak,
                    ),
                )
            oppgave.tilstand().type shouldBe FERDIG_BEHANDLET
            when (tilstand) {
                in setOf(FERDIG_BEHANDLET) -> resultat shouldBe Oppgave.Handling.INGEN
                else -> resultat shouldBe Oppgave.Handling.LAGRE_OPPGAVE
            }
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.ferdigstill(
                    VedtakFattetHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                        automatiskBehandlet = false,
                        sak = utsendingSak,
                    ),
                )
            }
        }
    }

    @Test
    fun `Skal ferdigstille en oppgave på bakgrunn av et automatisk fattet vedtak fra alle lovlige tilstander`() {
        val lovligeTilstander =
            setOf(PAA_VENT, UNDER_BEHANDLING, OPPRETTET, KLAR_TIL_BEHANDLING, FERDIG_BEHANDLET, UNDER_KONTROLL)
        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            val resultat =
                oppgave.ferdigstill(
                    VedtakFattetHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                        sak = utsendingSak,
                        automatiskBehandlet = true,
                    ),
                )

            oppgave.tilstand().type shouldBe FERDIG_BEHANDLET

            when (tilstand) {
                in setOf(FERDIG_BEHANDLET) -> resultat shouldBe Oppgave.Handling.INGEN
                else -> resultat shouldBe Oppgave.Handling.LAGRE_OPPGAVE
            }
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.ferdigstill(
                    VedtakFattetHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                        automatiskBehandlet = true,
                        sak = utsendingSak,
                    ),
                )
            }
        }
    }

    @Test
    fun `Skal avbryte en klageoppgave basert på AvbrytKlageHendelse`() {
        val lovligeTilstander =
            setOf(UNDER_BEHANDLING)

        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstand, saksbehandler = saksbehandler)
            shouldNotThrowAny {
                oppgave.avbryt(
                    avbrytKlageHendelse =
                        AvbrytKlageHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            årsak = Emneknagg.AvbrytKlage.AVBRUTT_FLERE_KLAGER,
                            navIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                )
            }
            oppgave.tilstand().type shouldBe AVBRUTT
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand, saksbehandler = saksbehandler)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.avbryt(
                    avbrytKlageHendelse =
                        AvbrytKlageHendelse(
                            oppgaveId = oppgave.oppgaveId,
                            årsak = Emneknagg.AvbrytKlage.AVBRUTT_FLERE_KLAGER,
                            navIdent = saksbehandler.navIdent,
                            utførtAv = saksbehandler,
                        ),
                )
            }
        }
    }

    @Test
    fun `Skal kunne avbryte en oppgave fra alle lovlige tilstander når behandling er avbrutt`() {
        val lovligeTilstander =
            setOf(
                OPPRETTET,
                PAA_VENT,
                KLAR_TIL_BEHANDLING,
                UNDER_BEHANDLING,
                KLAR_TIL_KONTROLL,
                UNDER_KONTROLL,
                AVBRUTT,
                AVBRUTT_MASKINELT,
            )

        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstand, saksbehandler = null)
            shouldNotThrowAny {
                oppgave.avbryt(
                    BehandlingAvbruttHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                        årsak = "Orker ikke, gidder ikke",
                    ),
                )
            }
            when (tilstand) {
                OPPRETTET -> oppgave.tilstand().type shouldBe AVBRUTT_MASKINELT
                AVBRUTT_MASKINELT -> oppgave.tilstand().type shouldBe AVBRUTT_MASKINELT
                else -> oppgave.tilstand().type shouldBe AVBRUTT
            }
            oppgave.emneknagger shouldBe setOf("Orker ikke, gidder ikke")
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.avbryt(
                    BehandlingAvbruttHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                    ),
                )
            }
        }
    }

    @Test
    fun `Saksbehandler skal kunne avbryte en oppgave i tilstand UnderBehandling`() {
        val lovligeTilstander = setOf(UNDER_BEHANDLING)

        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstandType = tilstand, saksbehandler = saksbehandler)
            shouldNotThrowAny {
                oppgave.avbryt(
                    AvbrytOppgaveHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        årsak = AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA,
                        navIdent = saksbehandler.navIdent,
                        utførtAv = saksbehandler,
                    ),
                )
            }
            oppgave.tilstand().type shouldBe AVBRUTT
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.avbryt(
                    AvbrytOppgaveHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        årsak = AvbrytBehandling.AVBRUTT_BEHANDLES_I_ARENA,
                        navIdent = saksbehandler.navIdent,
                        utførtAv = saksbehandler,
                    ),
                )
            }
        }
    }

    @Test
    fun `Skal kunne motta forslag til vedtak fra alle lovlige tilstander`() {
        val lovligeTilstander =
            setOf(
                FERDIG_BEHANDLET,
                KLAR_TIL_BEHANDLING,
                OPPRETTET,
                PAA_VENT,
                UNDER_BEHANDLING,
                UNDER_KONTROLL,
            )

        lovligeTilstander.forEach { tilstand ->
            val oppgave = lagOppgave(tilstand, saksbehandler = null)
            shouldNotThrowAny {
                oppgave.oppgaveKlarTilBehandling(
                    ForslagTilVedtakHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                    ),
                )
            }

            when (tilstand) {
                FERDIG_BEHANDLET -> FERDIG_BEHANDLET
                KLAR_TIL_BEHANDLING -> KLAR_TIL_BEHANDLING
                KLAR_TIL_KONTROLL -> KLAR_TIL_KONTROLL
                OPPRETTET -> KLAR_TIL_BEHANDLING
                PAA_VENT -> PAA_VENT
                UNDER_BEHANDLING -> UNDER_BEHANDLING
                UNDER_KONTROLL -> UNDER_KONTROLL
                else -> throw IllegalStateException("Ukjent tilstand")
            }.let { forventetTilstand ->
                oppgave.tilstand().type shouldBe forventetTilstand
            }
        }

        (Type.values.toMutableSet() - lovligeTilstander).forEach { tilstand ->
            val oppgave = lagOppgave(tilstand)
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.oppgaveKlarTilBehandling(
                    ForslagTilVedtakHendelse(
                        behandlingId = oppgave.behandling.behandlingId,
                        behandletHendelseId = UUIDv7.ny().toString(),
                        behandletHendelseType = "Søknad",
                        ident = testIdent,
                    ),
                )
            }
        }
    }

    @Test
    fun `Skal gå fra UnderBehandling til KlarTilBehandling når oppgaveansvar fjernes`() {
        val oppgave = lagOppgave(tilstandType = UNDER_BEHANDLING, saksbehandler = saksbehandler)

        shouldNotThrowAny {
            oppgave.fjernAnsvar(
                FjernOppgaveAnsvarHendelse(
                    oppgaveId = oppgaveId,
                    utførtAv = saksbehandler,
                ),
            )
        }

        oppgave.tilstand().type shouldBe KLAR_TIL_BEHANDLING
        oppgave.behandlerIdent shouldBe null
    }

    @Test
    fun `Skal gå fra UnderBehandling til Avbrutt når oppgaven avbrytes`() {
        val oppgave = lagOppgave(tilstandType = UNDER_BEHANDLING, saksbehandler = saksbehandler)

        shouldNotThrowAny {
            oppgave.avbryt(
                BehandlingAvbruttHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    ident = testIdent,
                ),
            )
        }
        oppgave.tilstand().type shouldBe AVBRUTT
    }

    @Test
    fun `Skal gå fra UnderKontroll til KlarTilKontroll når oppgaveansvar fjernes`() {
        val oppgave = lagOppgave(tilstandType = UNDER_KONTROLL, saksbehandler = saksbehandler)

        shouldNotThrowAny {
            oppgave.fjernAnsvar(
                FjernOppgaveAnsvarHendelse(
                    oppgaveId = oppgaveId,
                    utførtAv = saksbehandler,
                ),
            )
        }

        oppgave.tilstand().type shouldBe KLAR_TIL_KONTROLL
        oppgave.behandlerIdent shouldBe null
    }

    @Test
    fun `Beslutter skal kunne returnere en oppgave til saksbehandler`() {
        val saksbehandler = Saksbehandler("saksbehandlerIdent", emptySet(), setOf(SAKSBEHANDLER))
        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        val oppgave =
            lagOppgave(
                tilstandType = UNDER_KONTROLL,
                saksbehandler = saksbehandler,
                beslutter = beslutter,
            )

        shouldNotThrowAny {
            oppgave.returnerTilSaksbehandling(
                ReturnerTilSaksbehandlingHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    utførtAv = beslutter,
                ),
            )
        }

        oppgave.tilstand().type shouldBe UNDER_BEHANDLING
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.emneknagger.shouldContain(Emneknagg.Kontroll.RETUR_FRA_KONTROLL.visningsnavn)
    }

    @Test
    fun `Skal erstatte oversendt klageinstans emneknagg med klageinstansutfall og legge til tilstandsendring`() {
        val oppgave =
            lagOppgave(
                tilstandType = FERDIG_BEHANDLET,
                emneknagger = mutableSetOf(Emneknagg.Klage.KLAGE_OVERSENDT_KLAGEINSTANS.visningsnavn),
            )

        val klageinstansVedtakHendelse =
            KlageinstansVedtakHendelse(
                type = KlageinstansVedtakHendelse.KlageinstansVedtakType.KLAGE,
                klageId = oppgave.behandling.behandlingId,
                klageinstansVedtakId = UUIDv7.ny(),
                avsluttet = LocalDateTime.now(),
                utfall = "UGUNST",
                journalpostIder = listOf("JP1"),
            )

        shouldNotThrowAny {
            oppgave.håndterUtfallFraKlageinstans(
                klageinstansVedtakHendelse = klageinstansVedtakHendelse,
            )
        }
        oppgave.emneknagger.shouldContain(Emneknagg.Klage.KLAGE_UTFALL_KLAGEINSTANS_UGUNST.visningsnavn)
        oppgave.emneknagger.shouldNotContain(Emneknagg.Klage.KLAGE_OVERSENDT_KLAGEINSTANS.visningsnavn)
        oppgave.tilstandslogg.first().tilstand shouldBe FERDIG_BEHANDLET
        oppgave.tilstandslogg.first().hendelse shouldBe klageinstansVedtakHendelse
    }

    @ParameterizedTest
    @EnumSource(Type::class)
    fun `Skal feile hvis klageinstansutfall ikke er FERDIG_BEHANDLET`(tilstandstype: Type) {
        if (tilstandstype != FERDIG_BEHANDLET) {
            val oppgave = lagOppgave(tilstandType = tilstandstype)
            val klageinstansVedtakHendelse =
                KlageinstansVedtakHendelse(
                    type = KlageinstansVedtakHendelse.KlageinstansVedtakType.KLAGE,
                    klageId = oppgave.behandling.behandlingId,
                    klageinstansVedtakId = UUIDv7.ny(),
                    avsluttet = LocalDateTime.now(),
                    utfall = "MEDHOLD",
                    journalpostIder = listOf("JP444"),
                )

            shouldThrow<UlovligTilstandsendringException> {
                oppgave.håndterUtfallFraKlageinstans(
                    klageinstansVedtakHendelse = klageinstansVedtakHendelse,
                )
            }
            oppgave.emneknagger.shouldNotContain(Emneknagg.Klage.KLAGE_UTFALL_KLAGEINSTANS_MEDHOLD.visningsnavn)
        }
    }

    @ParameterizedTest
    @CsvSource(
        "TRUKKET, true",
        "RETUR, true",
        "OPPHEVET, true",
        "MEDHOLD, true",
        "DELVIS_MEDHOLD, true",
        "STADFESTELSE, true",
        "UGUNST, true",
        "AVVIST, true",
        "HENLAGT, true",
        "UKJENT_UTFALL, false",
    )
    fun `Skal håndtere alle utfall fra klageinstans og feile ved ukjent utfall`(
        utfall: String,
        forventetOk: Boolean,
    ) {
        val oppgave = lagOppgave(tilstandType = FERDIG_BEHANDLET)
        val klageinstansVedtakHendelse =
            KlageinstansVedtakHendelse(
                type = KlageinstansVedtakHendelse.KlageinstansVedtakType.KLAGE,
                klageId = oppgave.behandling.behandlingId,
                klageinstansVedtakId = UUIDv7.ny(),
                avsluttet = LocalDateTime.now(),
                utfall = utfall,
                journalpostIder = listOf("JP444"),
            )

        if (forventetOk) {
            shouldNotThrowAny {
                oppgave.håndterUtfallFraKlageinstans(
                    klageinstansVedtakHendelse = klageinstansVedtakHendelse,
                )
            }
        } else {
            shouldThrow<IllegalArgumentException> {
                oppgave.håndterUtfallFraKlageinstans(
                    klageinstansVedtakHendelse = klageinstansVedtakHendelse,
                )
            }
        }
    }

    @Test
    fun `Saksbehandler skal kunne ta en oppgave tilbake under behandling hvis den er klar til kontroll`() {
        val saksbehandler = Saksbehandler("saksbehandlerIdent", emptySet(), setOf(SAKSBEHANDLER))
        val enAnnenSaksbehandler = Saksbehandler("annenSaksbehandlerIdent", emptySet(), setOf(SAKSBEHANDLER))
        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        val oppgave1 = lagOppgave(tilstandType = KLAR_TIL_KONTROLL, saksbehandler = saksbehandler)
        val oppgave2 = lagOppgave(tilstandType = KLAR_TIL_KONTROLL, saksbehandler = saksbehandler)
        val oppgave3 = lagOppgave(tilstandType = UNDER_KONTROLL, saksbehandler = saksbehandler, beslutter = beslutter)

        shouldNotThrowAny {
            oppgave1.returnerTilSaksbehandling(
                ReturnerTilSaksbehandlingHendelse(
                    oppgaveId = oppgave1.oppgaveId,
                    utførtAv = saksbehandler,
                ),
            )
        }

        oppgave1.tilstand().type shouldBe UNDER_BEHANDLING
        oppgave1.behandlerIdent shouldBe saksbehandler.navIdent

        shouldThrow<MåVæreSisteSaksbehandler> {
            oppgave2.returnerTilSaksbehandling(
                ReturnerTilSaksbehandlingHendelse(
                    oppgaveId = oppgave2.oppgaveId,
                    utførtAv = enAnnenSaksbehandler,
                ),
            )
        }

        oppgave2.tilstand().type shouldBe KLAR_TIL_KONTROLL
        oppgave2.behandlerIdent shouldBe null
        oppgave2.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent

        shouldThrow<ManglendeTilgang> {
            oppgave3.returnerTilSaksbehandling(
                ReturnerTilSaksbehandlingHendelse(
                    oppgaveId = oppgave3.oppgaveId,
                    utførtAv = saksbehandler,
                ),
            )
        }

        oppgave3.tilstand().type shouldBe UNDER_KONTROLL
        oppgave3.behandlerIdent shouldBe beslutter.navIdent
        oppgave3.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `Skal gå fra UnderBehandling til FerdigBehandlet når saksbehandler godkjenner en behandling`() {
        val saksbehandler = Saksbehandler("sIdent", emptySet())
        val oppgave = lagOppgave(tilstandType = UNDER_BEHANDLING, saksbehandler = saksbehandler)

        oppgave.ferdigstill(
            godkjentBehandlingHendelse =
                GodkjentBehandlingHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    meldingOmVedtak = "Melding om vedtak",
                    utførtAv = saksbehandler,
                ),
        )

        oppgave.tilstand().type shouldBe FERDIG_BEHANDLET
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
    }

    @ParameterizedTest
    @CsvSource(
        "MEDHOLD, Medhold",
        "DELVIS_MEDHOLD, Delvis medhold",
        "AVVIST, Avvist",
        "OPPRETTHOLDELSE, Oversendt klageinstans",
    )
    fun `Skal ferdigbehandle og sette emneknagg med utfall når saksbehandler godkjenner en klagebehandling`(
        utfallType: String,
        forventetEmneknagg: String,
    ) {
        val saksbehandler = Saksbehandler("sIdent", emptySet())
        val behandling =
            Behandling(
                behandlingId = UUIDv7.ny(),
                opprettet = LocalDateTime.now(),
                utløstAv = HendelseBehandler.Intern.Klage,
                hendelse = TomHendelse,
            )
        val oppgave =
            lagOppgave(
                tilstandType = UNDER_BEHANDLING,
                saksbehandler = saksbehandler,
                behandling = behandling,
            )

        oppgave.ferdigstill(
            klageBehandlingUtført =
                KlageBehandlingUtført(
                    behandlingId = behandling.behandlingId,
                    utførtAv = saksbehandler,
                ),
            klageUtfall = UtfallType.valueOf(utfallType),
        )

        oppgave.tilstand().type shouldBe FERDIG_BEHANDLET
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.emneknagger shouldContain forventetEmneknagg
    }

    @Test
    fun `Nytt forslag til vedtak erstatter bare regelknagger når oppgaven er klar til behandling`() {
        val emneknaggerSomSkalBeholdes =
            buildSet {
                addAll(
                    setOf(
                        Emneknagg.Ettersending(LocalDate.now()).visningsnavn,
                        Emneknagg.Meldeperiode(LocalDate.of(2026, 10, 19)).visningsnavn,
                        Emneknagg.Søknadsavklaring.D_NUMMER.visningsnavn,
                        "Meldekortsberegning",
                    ),
                )
                Emneknagg.Kontroll.entries.mapTo(this) { it.visningsnavn }
                Emneknagg.PåVent.entries.mapTo(this) { it.visningsnavn }
            }
        val oppgave =
            lagOppgave(
                KLAR_TIL_BEHANDLING,
                emneknagger = emneknaggerSomSkalBeholdes + Emneknagg.Regelknagg.AVSLAG.visningsnavn,
            )
        val nyeEmneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn)
        shouldNotThrow<Exception> {
            oppgave.oppgaveKlarTilBehandling(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = oppgave.behandling.behandlingId,
                    utførtAv = Applikasjon.DpBehandling,
                    emneknagger = nyeEmneknagger,
                ),
            )
        }
        oppgave.emneknagger shouldBe nyeEmneknagger + emneknaggerSomSkalBeholdes
        oppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
    }

    @Test
    fun `Bare eier av en oppgave kan endre eller slette notat`() {
        val beslutter = Saksbehandler("kontroller", grupper = emptySet())
        val saksbehandler = Saksbehandler("saksbehandler", grupper = emptySet())
        lagOppgave(tilstandType = UNDER_KONTROLL, beslutter = beslutter).let { oppgave ->
            shouldNotThrowAny {
                oppgave.lagreNotat(
                    NotatHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        tekst = "test",
                        utførtAv = beslutter,
                    ),
                )
            }

            shouldThrow<SaksbehandlerErIkkeEier> {
                oppgave.lagreNotat(
                    NotatHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        tekst = "test",
                        utførtAv = saksbehandler,
                    ),
                )
            }

            shouldThrow<SaksbehandlerErIkkeEier> {
                oppgave.slettNotat(
                    SlettNotatHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = saksbehandler,
                    ),
                )
            }
        }
    }

    @Test
    fun `Nytt forslag til vedtak erstatter regelknagger og bevarer kontrollknagger på vent`() {
        val kontrollEmneknagger =
            Emneknagg.Kontroll.entries
                .map { it.visningsnavn }
                .toSet()
        val oppgave = lagOppgave(PAA_VENT, emneknagger = kontrollEmneknagger + Emneknagg.Regelknagg.AVSLAG.visningsnavn)
        val nyeEmneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn)
        shouldNotThrow<Exception> {
            oppgave.oppgaveKlarTilBehandling(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = oppgave.behandling.behandlingId,
                    utførtAv = Applikasjon.DpBehandling,
                    emneknagger = nyeEmneknagger,
                ),
            )
        }
        oppgave.emneknagger shouldBe nyeEmneknagger + kontrollEmneknagger
        oppgave.tilstand() shouldBe Oppgave.PåVent
    }

    @Test
    fun `Nytt forslag til vedtak erstatter regelknagger og bevarer kontrollknagger under behandling`() {
        val kontrollEmneknagger =
            Emneknagg.Kontroll.entries
                .map { it.visningsnavn }
                .toSet()
        val oppgave =
            lagOppgave(UNDER_BEHANDLING, emneknagger = kontrollEmneknagger + Emneknagg.Regelknagg.AVSLAG.visningsnavn)
        val nyeEmneknagger = setOf(Emneknagg.Regelknagg.INNVILGELSE.visningsnavn)
        shouldNotThrow<Exception> {
            oppgave.oppgaveKlarTilBehandling(
                ForslagTilVedtakHendelse(
                    ident = testIdent,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    behandlingId = oppgave.behandling.behandlingId,
                    utførtAv = Applikasjon.DpBehandling,
                    emneknagger = nyeEmneknagger,
                ),
            )
        }
        oppgave.emneknagger shouldBe nyeEmneknagger + kontrollEmneknagger
        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
    }

    @Test
    fun `Ikke tillatt med tildel eller fjern ansvar i tilstand FerdigBehandlet`() {
        val oppgave = lagOppgave(FERDIG_BEHANDLET)

        shouldThrow<UlovligTilstandsendringException> {
            oppgave.fjernAnsvar(FjernOppgaveAnsvarHendelse(oppgaveId = UUIDv7.ny(), utførtAv = saksbehandler))
        }

        shouldThrow<UlovligTilstandsendringException> {
            oppgave.tildel(SettOppgaveAnsvarHendelse(UUIDv7.ny(), saksbehandler.navIdent, saksbehandler))
        }
    }

    @Test
    fun `Skal kunne utsette en opppgave uten å beholde den og deretter ta den tilbake UnderBehandling`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING, saksbehandler)
        val utsattTil = LocalDate.now().plusDays(1)

        oppgave.utsett(
            UtsettOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                navIdent = saksbehandler.navIdent,
                utsattTil = utsattTil,
                beholdOppgave = false,
                utførtAv = saksbehandler,
            ),
        )

        oppgave.tilstand() shouldBe Oppgave.PåVent
        oppgave.utsattTil() shouldBe utsattTil
        oppgave.behandlerIdent shouldBe null

        oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, saksbehandler.navIdent, saksbehandler))

        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
        oppgave.utsattTil() shouldBe null
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `Saksbehandler skal kunne beholde en oppgave når den settes på vent`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING, saksbehandler)
        val utsattTil = LocalDate.now().plusDays(1)

        oppgave.utsett(
            UtsettOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                navIdent = saksbehandler.navIdent,
                utsattTil = utsattTil,
                beholdOppgave = true,
                utførtAv = saksbehandler,
            ),
        )

        oppgave.tilstand() shouldBe Oppgave.PåVent
        oppgave.utsattTil() shouldBe utsattTil
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `Fjerning av ansvar fra en utsatt oppgave skal også fjerne datoen det er utsatt til`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING, saksbehandler)
        val utsattTil = LocalDate.now().plusDays(1)

        oppgave.utsett(
            UtsettOppgaveHendelse(
                oppgaveId = oppgave.oppgaveId,
                navIdent = saksbehandler.navIdent,
                utsattTil = utsattTil,
                beholdOppgave = false,
                utførtAv = saksbehandler,
            ),
        )

        oppgave.fjernAnsvar(
            FjernOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                utførtAv = saksbehandler,
            ),
        )

        oppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
        oppgave.utsattTil() shouldBe null
        oppgave.behandlerIdent shouldBe null
    }

    @Test
    fun `Skal gå fra UnderBehandling til AvventerLåsAvBehandling når oppgave sendes til kontroll`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING, saksbehandler)

        oppgave.sendTilKontroll(
            SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
        )

        oppgave.tilstand() shouldBe Oppgave.KlarTilKontroll
        oppgave.behandlerIdent shouldBe null
    }

    @Test
    fun `Skal sette og fjerne aktuell emneknagger når oppgave returneres fra kontroll og sendes til kontroll på nytt`() {
        val oppgave = lagOppgave(KLAR_TIL_BEHANDLING)

        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = saksbehandler.navIdent,
                utførtAv = saksbehandler,
            ),
        )

        oppgave.sendTilKontroll(
            SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
        )

        oppgave.tilstand() shouldBe Oppgave.KlarTilKontroll
        oppgave.behandlerIdent shouldBe null
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.RETUR_FRA_KONTROLL.visningsnavn

        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = beslutter.navIdent,
                utførtAv = beslutter,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.UnderKontroll()
        oppgave.behandlerIdent shouldBe beslutter.navIdent
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.RETUR_FRA_KONTROLL.visningsnavn

        oppgave.returnerTilSaksbehandling(
            ReturnerTilSaksbehandlingHendelse(
                oppgaveId = oppgave.oppgaveId,
                utførtAv = beslutter,
            ),
        )

        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.RETUR_FRA_KONTROLL.visningsnavn

        oppgave.sendTilKontroll(
            SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler),
        )

        oppgave.tilstand() shouldBe Oppgave.UnderKontroll()
        oppgave.behandlerIdent shouldBe beslutter.navIdent
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.RETUR_FRA_KONTROLL.visningsnavn
    }

    @ParameterizedTest
    @EnumSource(Type::class)
    fun `Ulovlige bruk av sendTilKontroll`(tilstandstype: Type) {
        val oppgave = lagOppgave(tilstandType = tilstandstype, saksbehandler)

        if (tilstandstype != UNDER_BEHANDLING) {
            shouldThrow<UlovligTilstandsendringException> {
                oppgave.sendTilKontroll(
                    SendTilKontrollHendelse(
                        oppgaveId = oppgave.oppgaveId,
                        utførtAv = Saksbehandler("ident", emptySet()),
                    ),
                )
            }
        }
    }

    @Test
    fun `Skal gå fra KlarTilKontroll til UnderKontroll når beslutter tildeles en oppgave`() {
        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        val oppgave = lagOppgave(KLAR_TIL_KONTROLL, null)

        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = beslutter.navIdent,
                utførtAv = beslutter,
            ),
        )
        oppgave.tilstand().type shouldBe UNDER_KONTROLL
        oppgave.behandlerIdent shouldBe beslutter.navIdent
    }

    @Test
    fun `Skal gå fra KlarTilBehandling til UnderBehandling når saksbehandler tildeles en oppgave`() {
        val saksbehandler = Saksbehandler("saksbehandler", emptySet(), setOf())
        val oppgave = lagOppgave(tilstandType = KLAR_TIL_BEHANDLING, null)
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = saksbehandler.navIdent,
                utførtAv = saksbehandler,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `Skal gå fra KlarTilBehandling til Avbrutt når oppgaven avbrytes`() {
        val oppgave = lagOppgave(tilstandType = KLAR_TIL_BEHANDLING, saksbehandler = saksbehandler)

        shouldNotThrowAny {
            oppgave.avbryt(
                BehandlingAvbruttHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    behandletHendelseId = UUIDv7.ny().toString(),
                    behandletHendelseType = "Søknad",
                    ident = testIdent,
                ),
            )
        }
        oppgave.tilstand().type shouldBe AVBRUTT
    }

    @Test
    fun `Skal gå fra PaaVent til UnderBehandling når saksbehandler tildeles en oppgave`() {
        val saksbehandler = Saksbehandler("saksbehandler", emptySet(), setOf())
        val oppgave = lagOppgave(tilstandType = PAA_VENT, saksbehandler)
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = saksbehandler.navIdent,
                utførtAv = saksbehandler,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
    }

    @Test
    fun `Ulovlige tilstandsendringer for tildeling av oppgave`() {
        val beslutter = Saksbehandler("saksbehandler", emptySet(), setOf(SAKSBEHANDLER, BESLUTTER))

        val opprettetOppgave = lagOppgave(tilstandType = OPPRETTET, null)
        shouldThrow<UlovligTilstandsendringException> {
            opprettetOppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = opprettetOppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
        }

        val ferdigBehandletOppgave = lagOppgave(tilstandType = FERDIG_BEHANDLET, beslutter)
        shouldThrow<UlovligTilstandsendringException> {
            ferdigBehandletOppgave.tildel(
                SettOppgaveAnsvarHendelse(
                    oppgaveId = ferdigBehandletOppgave.oppgaveId,
                    ansvarligIdent = beslutter.navIdent,
                    utførtAv = beslutter,
                ),
            )
        }
    }

    @Test
    fun `Skal ferdigstille med brev i ny løsning fra UnderKontroll`() {
        val saksbehandler = Saksbehandler("saksbehandler", emptySet(), setOf(SAKSBEHANDLER))
        val beslutter = Saksbehandler("beslutter", emptySet(), setOf(BESLUTTER))
        val oppgave = lagOppgave(tilstandType = UNDER_KONTROLL, saksbehandler = saksbehandler, beslutter = beslutter)
        oppgave.ferdigstill(
            godkjentBehandlingHendelse =
                GodkjentBehandlingHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    meldingOmVedtak = "Melding om vedtak",
                    utførtAv = beslutter,
                ),
        )

        oppgave.tilstand() shouldBe Oppgave.FerdigBehandlet
        oppgave.behandlerIdent shouldBe beslutter.navIdent
    }

    @Test
    fun `Finn saksbehandler og beslutter på oppgaven`() {
        val oppgave = lagOppgave(OPPRETTET)
        val oppgaveId = oppgave.oppgaveId
        oppgave.oppgaveKlarTilBehandling(
            ForslagTilVedtakHendelse(
                ident = testIdent,
                behandletHendelseId = UUIDv7.ny().toString(),
                behandletHendelseType = "Søknad",
                behandlingId = UUIDv7.ny(),
                utførtAv = Applikasjon.DpBehandling,
            ),
        )

        oppgave.sisteSaksbehandlerIdent shouldBe null

        val saksbehandler1 = Saksbehandler("saksbehandler 1", emptySet())
        oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, saksbehandler1.navIdent, saksbehandler1))
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler1.navIdent

        oppgave.fjernAnsvar(
            FjernOppgaveAnsvarHendelse(
                oppgaveId = oppgaveId,
                utførtAv = saksbehandler1,
            ),
        )
        oppgave.sisteSaksbehandlerIdent shouldBe null

        val saksbehandler2 = Saksbehandler("saksbehandler 2", emptySet())
        oppgave.tildel(SettOppgaveAnsvarHendelse(oppgaveId, saksbehandler2.navIdent, saksbehandler2))
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler2.navIdent

        oppgave.sendTilKontroll(SendTilKontrollHendelse(oppgaveId = oppgaveId, utførtAv = saksbehandler2))
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler2.navIdent

        val beslutter1 = Saksbehandler("beslutter 1", emptySet(), setOf(BESLUTTER))
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgave.oppgaveId,
                ansvarligIdent = beslutter1.navIdent,
                utførtAv = beslutter1,
            ),
        )
        oppgave.sisteBeslutterIdent shouldBe beslutter1.navIdent

        oppgave.returnerTilSaksbehandling(
            ReturnerTilSaksbehandlingHendelse(
                oppgaveId = oppgaveId,
                utførtAv = beslutter1,
            ),
        )

        oppgave.sisteBeslutterIdent shouldBe beslutter1.navIdent
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler2.navIdent

        val beslutter2 = Saksbehandler("beslutter 2", emptySet(), setOf(BESLUTTER))
        oppgave.sendTilKontroll(SendTilKontrollHendelse(oppgaveId = oppgave.oppgaveId, utførtAv = saksbehandler2))

        oppgave.sisteBeslutterIdent shouldBe beslutter1.navIdent
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler2.navIdent
        oppgave.tilstand().type shouldBe UNDER_KONTROLL

        oppgave.fjernAnsvar(FjernOppgaveAnsvarHendelse(oppgaveId = oppgaveId, utførtAv = beslutter1))
        oppgave.tildel(
            SettOppgaveAnsvarHendelse(
                oppgaveId = oppgaveId,
                ansvarligIdent = beslutter2.navIdent,
                utførtAv = beslutter2,
            ),
        )
        oppgave.sisteBeslutterIdent shouldBe beslutter2.navIdent
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler2.navIdent

        oppgave.ferdigstill(
            godkjentBehandlingHendelse =
                GodkjentBehandlingHendelse(
                    oppgaveId = oppgave.oppgaveId,
                    meldingOmVedtak = "Melding om vedtak",
                    utførtAv = beslutter2,
                ),
        )
    }

    @Test
    fun `Default oppgave oppførsel ved ettersending til søknad`() {
        val innsendingMottattHendelse =
            InnsendingMottattHendelse(
                ident = "12345678901",
                journalpostId = "jp",
                registrertTidspunkt = LocalDateTime.now(),
                søknadId = UUIDv7.ny(),
                skjemaKode = "NAV 04-07.05",
                kategori = Kategori.ETTERSENDING,
            )

        val lagEmneknaggTilstander =
            setOf(UNDER_BEHANDLING, UNDER_KONTROLL, PAA_VENT, KLAR_TIL_BEHANDLING, KLAR_TIL_KONTROLL)

        lagEmneknaggTilstander.forEach { tilstandType ->
            val oppgave = lagOppgave(tilstandType)
            oppgave.settEmneknagg(innsendingMottattHendelse)

            oppgave.emneknagger shouldContain "Ettersending(${LocalDate.now()})"
            if (tilstandType == PAA_VENT) {
                oppgave.tilstandslogg.size shouldBe 2
            } else {
                oppgave.tilstandslogg.size shouldBe 1
            }
            oppgave.tilstandslogg.single { it.hendelse is InnsendingMottattHendelse }.hendelse shouldBe
                innsendingMottattHendelse
        }

        (Type.values - lagEmneknaggTilstander).forEach {
            val oppgave = lagOppgave(it)
            oppgave.settEmneknagg(innsendingMottattHendelse)

            oppgave.emneknagger.size shouldBe 0
            oppgave.tilstandslogg.size shouldBe 0
        }
    }

    @Test
    fun `Skal endre tilstand ved ettersending til søknad for oppgaver i tilstand Påvent`() {
        val innsendingMottattHendelse =
            InnsendingMottattHendelse(
                ident = "12345678901",
                journalpostId = "jp",
                registrertTidspunkt = LocalDateTime.now(),
                søknadId = UUIDv7.ny(),
                skjemaKode = "NAV 04-07.05",
                kategori = Kategori.ETTERSENDING,
            )

        lagOppgave(PAA_VENT).let {
            it.settEmneknagg(innsendingMottattHendelse)
            it.tilstand() shouldBe Oppgave.KlarTilBehandling
        }

        lagOppgave(
            tilstandType = PAA_VENT,
            saksbehandler = saksbehandler,
        ).let {
            it.settEmneknagg(innsendingMottattHendelse)
            it.tilstand() shouldBe Oppgave.UnderBehandling
        }
    }

    @Test
    fun `klargjørForBehandling - uten frist og uten beholdOppgaven gir KlarTilBehandling`() {
        val oppgave = lagOppgave(OPPRETTET)
        oppgave.klargjørForBehandling(
            OpprettOppfølgingHendelse(
                ident = "12345678910",
                aarsak = "Test",
                tittel = "Test",
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.KlarTilBehandling
        oppgave.behandlerIdent shouldBe null
        oppgave.utsattTil() shouldBe null
    }

    @Test
    fun `klargjørForBehandling - uten frist med beholdOppgaven gir UnderBehandling tildelt saksbehandler`() {
        val oppgave = lagOppgave(OPPRETTET)
        val saksbehandler = Saksbehandler("Z999999", emptySet(), setOf(SAKSBEHANDLER))
        oppgave.klargjørForBehandling(
            OpprettOppfølgingHendelse(
                ident = "12345678910",
                aarsak = "Test",
                tittel = "Test",
                beholdOppgaven = true,
                utførtAv = saksbehandler,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.UnderBehandling
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.utsattTil() shouldBe null
        oppgave.sisteSaksbehandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `klargjørForBehandling - med frist uten beholdOppgaven gir PåVent`() {
        val oppgave = lagOppgave(OPPRETTET)
        val frist = LocalDate.now().plusDays(7)
        oppgave.klargjørForBehandling(
            OpprettOppfølgingHendelse(
                ident = "12345678910",
                aarsak = "Test",
                tittel = "Test",
                beholdOppgaven = false,
                frist = frist,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.PåVent
        oppgave.utsattTil() shouldBe frist
        oppgave.behandlerIdent shouldBe null
    }

    @Test
    fun `klargjørForBehandling - med frist og beholdOppgaven gir PåVent forhåndsreservert til saksbehandler`() {
        val oppgave = lagOppgave(OPPRETTET)
        val saksbehandler = Saksbehandler("Z999999", emptySet(), setOf(SAKSBEHANDLER))
        val frist = LocalDate.now().plusDays(7)
        oppgave.klargjørForBehandling(
            OpprettOppfølgingHendelse(
                ident = "12345678910",
                aarsak = "Test",
                tittel = "Test",
                frist = frist,
                beholdOppgaven = true,
                utførtAv = saksbehandler,
            ),
        )
        oppgave.tilstand() shouldBe Oppgave.PåVent
        oppgave.utsattTil() shouldBe frist
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
    }

    @Test
    fun `Skal gå fra UnderKontroll til UnderBehandling hos siste saksbehandler når behandling er til godkjenning`() {
        val saksbehandler = Saksbehandler("saksbehandlerIdent", emptySet(), setOf(SAKSBEHANDLER))
        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        val oppgave =
            lagOppgave(
                tilstandType = UNDER_KONTROLL,
                saksbehandler = saksbehandler,
                beslutter = beslutter,
                emneknagger = setOf(Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn),
            )

        shouldNotThrowAny {
            oppgave.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = testIdent,
                ),
            )
        }

        oppgave.tilstand().type shouldBe UNDER_BEHANDLING
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.TIDLIGERE_KONTROLLERT.visningsnavn
    }

    @Test
    fun `Skal gå fra UnderKontroll til KlarTilBehandling når det ikke finnes en siste saksbehandler`() {
        val beslutter = Saksbehandler("beslutterIdent", emptySet(), setOf(BESLUTTER))
        val oppgave =
            lagOppgave(
                tilstandType = UNDER_KONTROLL,
                beslutter = beslutter,
            )

        shouldNotThrowAny {
            oppgave.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = testIdent,
                ),
            )
        }

        oppgave.tilstand().type shouldBe KLAR_TIL_BEHANDLING
        oppgave.behandlerIdent shouldBe null
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
    }

    @Test
    fun `Skal være idempotent når oppgave allerede er UnderBehandling ved behandling til godkjenning`() {
        val oppgave = lagOppgave(UNDER_BEHANDLING)
        val tilstandFør = oppgave.tilstand().type
        val behandlerFør = oppgave.behandlerIdent
        val antallEmneknaggerFør = oppgave.emneknagger.size

        shouldNotThrowAny {
            oppgave.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = testIdent,
                ),
            )
        }

        oppgave.tilstand().type shouldBe tilstandFør
        oppgave.behandlerIdent shouldBe behandlerFør
        oppgave.emneknagger.size shouldBe antallEmneknaggerFør
        oppgave.emneknagger shouldNotContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
    }

    @Test
    fun `Skal gå fra KlarTilKontroll til UnderBehandling hos siste saksbehandler når behandling er til godkjenning`() {
        val saksbehandler = Saksbehandler("saksbehandlerIdent", emptySet(), setOf(SAKSBEHANDLER))
        val oppgave =
            lagOppgave(
                tilstandType = KLAR_TIL_KONTROLL,
                saksbehandler = saksbehandler,
            )

        shouldNotThrowAny {
            oppgave.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = testIdent,
                ),
            )
        }

        oppgave.tilstand().type shouldBe UNDER_BEHANDLING
        oppgave.behandlerIdent shouldBe saksbehandler.navIdent
        oppgave.emneknagger shouldContain Emneknagg.Kontroll.BEHANDLING_OPPDATERT.visningsnavn
    }

    @ParameterizedTest
    @EnumSource(
        value = Type::class,
        names = ["UNDER_KONTROLL", "UNDER_BEHANDLING", "KLAR_TIL_KONTROLL", "FERDIG_BEHANDLET", "AVBRUTT"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `Ulovlig tilstandsendring for behandling til godkjenning i andre tilstander enn kontroll-tilstandene, ferdig og avbrutt `(
        tilstandType: Type,
    ) {
        val oppgave = lagOppgave(tilstandType)

        shouldThrow<UlovligTilstandsendringException> {
            oppgave.behandlingTilGodkjenning(
                BehandlingTilGodkjenningHendelse(
                    behandlingId = oppgave.behandling.behandlingId,
                    ident = testIdent,
                ),
            )
        }
    }
}
