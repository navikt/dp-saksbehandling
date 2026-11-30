package no.nav.dagpenger.saksbehandling.db.sak

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import kotliquery.queryOf
import kotliquery.sessionOf
import no.nav.dagpenger.saksbehandling.Behandling
import no.nav.dagpenger.saksbehandling.HendelseBehandler
import no.nav.dagpenger.saksbehandling.Oppgave
import no.nav.dagpenger.saksbehandling.Oppgave.Tilstand.Type.FERDIG_BEHANDLET
import no.nav.dagpenger.saksbehandling.OppgaveTilstandslogg
import no.nav.dagpenger.saksbehandling.Sak
import no.nav.dagpenger.saksbehandling.SakHistorikk
import no.nav.dagpenger.saksbehandling.Tilstandsendring
import no.nav.dagpenger.saksbehandling.UUIDv7
import no.nav.dagpenger.saksbehandling.db.DBTestHelper
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.hendelser.DpBehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.SøknadsbehandlingOpprettetHendelse
import no.nav.dagpenger.saksbehandling.hendelser.TomHendelse
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.sql.DataSource

class PostgresSakRepositoryTest {
    private val nå = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)
    private val person = DBTestHelper.dbTestPerson

    private val oppgaveId = UUIDv7.ny()
    private val søknadIdSak1 = UUIDv7.ny()
    private val behandlingIdForSøknad1iSak1 = UUIDv7.ny()
    private val behandlingAvSøknad1iSak1 =
        Behandling(
            behandlingId = behandlingIdForSøknad1iSak1,
            utløstAv = HendelseBehandler.DpBehandling.Søknad,
            opprettet = nå.minusDays(1),
            oppgaveId = oppgaveId,
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadIdSak1,
                    behandlingId = behandlingIdForSøknad1iSak1,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                ),
        )
    private val behandlingAvSøknad2iSak1 =
        Behandling(
            behandlingId = UUIDv7.ny(),
            utløstAv = HendelseBehandler.DpBehandling.Søknad,
            opprettet = nå,
            hendelse = TomHendelse,
        )

    private val søknadId1Sak2 = UUIDv7.ny()
    private val søknadId2Sak2 = UUIDv7.ny()
    private val behandlingIdForSøknad1iSak2 = UUIDv7.ny()
    private val behandlingIdForSøknad2iSak2 = UUIDv7.ny()
    private val behandlingAvSøknad1iSak2 =
        Behandling(
            behandlingId = behandlingIdForSøknad1iSak2,
            utløstAv = HendelseBehandler.DpBehandling.Søknad,
            opprettet = nå,
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId1Sak2,
                    behandlingId = behandlingIdForSøknad1iSak1,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                ),
        )
    private val behandlingAvSøknad2iSak2 =
        Behandling(
            behandlingId = behandlingIdForSøknad2iSak2,
            utløstAv = HendelseBehandler.DpBehandling.Søknad,
            opprettet = nå,
            hendelse =
                SøknadsbehandlingOpprettetHendelse(
                    søknadId = søknadId2Sak2,
                    behandlingId = behandlingIdForSøknad2iSak2,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = behandlingIdForSøknad1iSak2,
                ),
        )
    private val behandlingAvKlageISak2 =
        Behandling(
            behandlingId = UUIDv7.ny(),
            utløstAv = HendelseBehandler.Intern.Klage,
            opprettet = nå,
            hendelse = TomHendelse,
        )
    private val behandlingAvInnsendingISak2 =
        Behandling(
            behandlingId = UUIDv7.ny(),
            utløstAv = HendelseBehandler.Intern.Innsending,
            opprettet = nå,
            hendelse = TomHendelse,
        )
    private val behandlingAvTilbakekervingISak2 =
        Behandling(
            behandlingId = UUIDv7.ny(),
            utløstAv = HendelseBehandler.Intern.Tilbakekreving,
            opprettet = nå,
            hendelse = TomHendelse,
        )
    private val sak1 =
        Sak(
            opprettet = nå,
        ).also {
            it.leggTilBehandling(behandlingAvSøknad1iSak1)
            it.leggTilBehandling(behandlingAvSøknad2iSak1)
        }
    private val sak2 =
        Sak(
            opprettet = nå,
        ).also {
            // Emulerer out of order lesing
            it.leggTilBehandling(behandlingAvSøknad2iSak2)
            it.leggTilBehandling(behandlingAvSøknad1iSak2)
            it.leggTilBehandling(behandlingAvKlageISak2)
            it.leggTilBehandling(behandlingAvInnsendingISak2)
            it.leggTilBehandling(behandlingAvTilbakekervingISak2)
        }
    private val sakHistorikk =
        SakHistorikk(
            person = person,
        ).also {
            it.leggTilSak(sak1)
            it.leggTilSak(sak2)
        }

    @Test
    fun `Skal kunne flytte en behandling til en valgt sakId`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val behandlingId = behandlingIdForSøknad1iSak1
            val gammelSakId = sak1.sakId
            val nySakId = sak2.sakId

            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)

            sakRepository
                .hentSakHistorikk(behandlingId = behandlingId)
                .hentSak(gammelSakId)
                .behandlinger()
                .single { it.behandlingId == behandlingId }
                .behandlingId shouldBe behandlingId

            sakRepository.flyttBehandling(
                behandlingId = behandlingId,
                gammelSakId = gammelSakId,
                nySakId = nySakId,
            ) shouldBe 1

            sakRepository
                .hentSakHistorikk(behandlingId = behandlingId)
                .hentSak(nySakId)
                .behandlinger()
                .single { it.behandlingId == behandlingId }
                .behandlingId shouldBe behandlingId

            sakRepository
                .hentSakHistorikk(behandlingId = behandlingId)
                .hentSak(gammelSakId)
                .behandlinger()
                .singleOrNull { it.behandlingId == behandlingId } shouldBe null
        }
    }

    @Test
    fun `Skal kunne hente sakHistorikk for en bestemt behandlingId`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            this.leggTilOppgave(oppgaveId, behandlingAvSøknad1iSak1.behandlingId)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(behandlingIdForSøknad1iSak1)
            sakHistorikkFraDB shouldBe sakHistorikk
        }
    }

    @Test
    fun `Skal kunne lagre sakHistorikk`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            this.leggTilOppgave(oppgaveId, behandlingAvSøknad1iSak1.behandlingId)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)

            sakHistorikkFraDB shouldBe sakHistorikk

            // Sjekker at saker og behandling blir sortert kronologisk, med nyeste først
            sakHistorikkFraDB
                .alleSaker()
                .first()
                .behandlinger()
                .first()
                .behandlingId shouldBe behandlingAvTilbakekervingISak2.behandlingId
        }
    }

    @Test
    fun `Skal kunne flytte en behandling fra en sak og starte ny sak`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            this.leggTilOppgave(oppgaveId, behandlingAvSøknad1iSak1.behandlingId)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)

            sakHistorikkFraDB shouldBe sakHistorikk
        }
    }

    @Test
    fun `Skal hente behandlinger som kan påklages`() {
        val klageBehandling =
            Behandling(
                behandlingId = UUIDv7.ny(),
                utløstAv = HendelseBehandler.Intern.Klage,
                opprettet = nå,
                hendelse = TomHendelse,
            )
        DBTestHelper.withBehandlinger(
            behandlinger = listOf(behandlingAvSøknad1iSak1, behandlingAvSøknad2iSak1, klageBehandling),
        ) { dataSource ->
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            this.leggTilOppgave(
                behandlingId = behandlingAvSøknad1iSak1.behandlingId,
                tilstand = Oppgave.FerdigBehandlet,
                tilstandslogg =
                    OppgaveTilstandslogg(
                        tilstandsendringer =
                            listOf(
                                Tilstandsendring(
                                    tilstand = FERDIG_BEHANDLET,
                                    hendelse = TomHendelse,
                                ),
                            ),
                    ),
            )
            this.leggTilOppgave(
                behandlingId = behandlingAvSøknad2iSak1.behandlingId,
                tilstand = Oppgave.FerdigBehandlet,
                tilstandslogg =
                    OppgaveTilstandslogg(
                        tilstandsendringer =
                            listOf(
                                Tilstandsendring(
                                    tilstand = FERDIG_BEHANDLET,
                                    hendelse = TomHendelse,
                                ),
                            ),
                    ),
            )
            val behandlingerSomKanPåklages = sakRepository.behandlingIderSomKanPåklages(sakId = DBTestHelper.dbSakId)
            behandlingerSomKanPåklages.size shouldBe 2
        }
    }

    @Test
    fun `Skal merke sak som dp-sak hvis behandling er Ferietillegg, men skal ikke hentes ifm siste sak`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val behandlingIdFerietillegg = UUIDv7.ny()
            val hendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = behandlingIdFerietillegg,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                    behandlingskjedeId = behandlingIdFerietillegg,
                    type = HendelseBehandler.DpBehandling.Ferietillegg,
                )
            val behandlingFerietillegg =
                Behandling(
                    behandlingId = hendelse.behandlingId,
                    utløstAv = hendelse.type,
                    opprettet = hendelse.opprettet,
                    hendelse = hendelse,
                )
            val sakFerietillegg =
                Sak(
                    opprettet = behandlingFerietillegg.opprettet,
                ).also {
                    it.leggTilBehandling(behandlingFerietillegg)
                }
            val sakHistorikkMedFerietillegg =
                SakHistorikk(
                    person = person,
                ).also {
                    it.leggTilSak(sak1)
                    it.leggTilSak(sakFerietillegg)
                }
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikkMedFerietillegg)
            dataSource.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad1iSak1.behandlingId)
            dataSource.opprettOppgaveForBehandling(behandlingId = behandlingFerietillegg.behandlingId)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)

            // Sjekker at saker og behandling blir sortert kronologisk, med nyeste sak og behandling først
            sakHistorikkFraDB
                .alleSaker()
                .first()
                .behandlinger()
                .single()
                .behandlingId shouldBe behandlingFerietillegg.behandlingId

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null

            sakRepository.merkSakenSomDpSak(sak1.sakId, true)

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe sak1.sakId
            // sakHistorikkFraDB shouldBe sakHistorikkMedFerietillegg
        }
    }

    @Test
    fun `Skal merke ny sak som dp-sak hvis personen allerede har en sak som er merket som dp-sak`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val andreBehandlingIdDpSak = UUIDv7.ny()
            val andreSøknadHendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = andreBehandlingIdDpSak,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                    behandlingskjedeId = andreBehandlingIdDpSak,
                    type = HendelseBehandler.DpBehandling.Søknad,
                )
            val andreBehandling =
                Behandling(
                    behandlingId = andreSøknadHendelse.behandlingId,
                    utløstAv = andreSøknadHendelse.type,
                    opprettet = andreSøknadHendelse.opprettet,
                    hendelse = andreSøknadHendelse,
                )
            val andreSak =
                Sak(
                    opprettet = andreBehandling.opprettet,
                ).also {
                    it.leggTilBehandling(andreBehandling)
                }
            val sakHistorikk =
                SakHistorikk(
                    person = person,
                ).also {
                    it.leggTilSak(sak1)
                }
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            dataSource.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad1iSak1.behandlingId)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDB.alleSaker().size shouldBe 1

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null

            sakRepository.merkSakenSomDpSak(sak1.sakId, true)

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe sak1.sakId

            sakHistorikkFraDB.leggTilSak(andreSak)
            sakRepository.lagre(sakHistorikkFraDB)
            dataSource.opprettOppgaveForBehandling(behandlingId = andreBehandling.behandlingId)
            val sakHistorikkFraDBEtterNySak = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDBEtterNySak.alleSaker().size shouldBe 2

            // Sjekker at saker blir sortert kronologisk, med nyeste sak først
            sakHistorikkFraDBEtterNySak
                .alleSaker()
                .first()
                .sakId shouldBe andreSak.sakId

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe andreSak.sakId
        }
    }

    @Test
    fun `Skal ikke merke ny sak som dp-sak hvis personen er nødbremset, selv om hen har en dp-sak`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val andreBehandlingIdDpSak = UUIDv7.ny()
            val andreSøknadHendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = andreBehandlingIdDpSak,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                    behandlingskjedeId = andreBehandlingIdDpSak,
                    type = HendelseBehandler.DpBehandling.Søknad,
                )
            val andreBehandling =
                Behandling(
                    behandlingId = andreSøknadHendelse.behandlingId,
                    utløstAv = andreSøknadHendelse.type,
                    opprettet = andreSøknadHendelse.opprettet,
                    hendelse = andreSøknadHendelse,
                )
            val andreSak =
                Sak(
                    opprettet = andreBehandling.opprettet,
                ).also {
                    it.leggTilBehandling(andreBehandling)
                }
            val sakHistorikk =
                SakHistorikk(
                    person = person,
                ).also {
                    it.leggTilSak(sak1)
                }
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            sak1.behandlinger().forEach { behandlet ->
                dataSource.opprettOppgaveForBehandling(behandlingId = behandlet.behandlingId)
            }
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDB.alleSaker().size shouldBe 1

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null

            sakRepository.merkSakenSomDpSak(sak1.sakId, true)

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe sak1.sakId

            dataSource.nødbremsPerson(personId = person.id)

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null

            sakHistorikkFraDB.leggTilSak(andreSak)
            sakRepository.lagre(sakHistorikkFraDB)
            dataSource.opprettOppgaveForBehandling(behandlingId = andreBehandling.behandlingId)

            val sakHistorikkFraDBEtterNySak = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDBEtterNySak.alleSaker().size shouldBe 2

            // Sjekker at saker blir sortert kronologisk, med nyeste sak først
            sakHistorikkFraDBEtterNySak
                .alleSaker()
                .first()
                .sakId shouldBe andreSak.sakId

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null
        }
    }

    @Test
    fun `Skal ikke merke ny sak som dp-sak hvis personen ikke allerede har en sak som er merket som dp-sak`() {
        DBTestHelper.withPerson(person) { dataSource ->
            val andreBehandlingIdDpSak = UUIDv7.ny()
            val andreSøknadHendelse =
                DpBehandlingOpprettetHendelse(
                    behandlingId = andreBehandlingIdDpSak,
                    ident = DBTestHelper.dbTestPerson.ident,
                    opprettet = nå,
                    basertPåBehandling = null,
                    behandlingskjedeId = andreBehandlingIdDpSak,
                    type = HendelseBehandler.DpBehandling.Søknad,
                )
            val andreBehandling =
                Behandling(
                    behandlingId = andreSøknadHendelse.behandlingId,
                    utløstAv = andreSøknadHendelse.type,
                    opprettet = andreSøknadHendelse.opprettet,
                    hendelse = andreSøknadHendelse,
                )
            val andreSak =
                Sak(
                    opprettet = andreBehandling.opprettet,
                ).also {
                    it.leggTilBehandling(andreBehandling)
                }
            val sakHistorikk =
                SakHistorikk(
                    person = person,
                ).also {
                    it.leggTilSak(sak1)
                }
            val sakRepository = PostgresSakRepository(DatabaseSession(dataSource))
            sakRepository.lagre(sakHistorikk)
            val sakHistorikkFraDB = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDB.alleSaker().size shouldBe 1

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null

            sakHistorikkFraDB.leggTilSak(andreSak)
            sakRepository.lagre(sakHistorikkFraDB)

            val sakHistorikkFraDBEtterNySak = sakRepository.hentSakHistorikk(person.ident)
            sakHistorikkFraDBEtterNySak.alleSaker().size shouldBe 2

            // Sjekker at saker blir sortert kronologisk, med nyeste sak først
            sakHistorikkFraDBEtterNySak
                .alleSaker()
                .first() shouldBe andreSak

            sakRepository.finnSisteDagpengeSakId(person.ident) shouldBe null
        }
    }

    @Test
    fun `Hent sakId basert på behandlingId`() {
        DBTestHelper.withSaker(saker = listOf(sak1)) { ds ->
            val sakRepository = PostgresSakRepository(DatabaseSession(ds))

            sakRepository.merkSakenSomDpSak(sak1.sakId, true)
            sakRepository.hentSakIdForBehandlingId(behandlingAvSøknad1iSak1.behandlingId) shouldBe sak1.sakId
            sakRepository.hentDagpengerSakIdForBehandlingId(behandlingAvSøknad1iSak1.behandlingId) shouldBe sak1.sakId

            sakRepository.merkSakenSomDpSak(sak1.sakId, false)
            sakRepository.hentSakIdForBehandlingId(behandlingAvSøknad1iSak1.behandlingId) shouldBe sak1.sakId
            shouldThrow<DataNotFoundException> {
                sakRepository.hentDagpengerSakIdForBehandlingId(behandlingAvSøknad1iSak1.behandlingId) shouldBe sak1.sakId
            }
        }
    }

    @Test
    fun `Henter sakId til nyeste dp-sak for en person`() {
        DBTestHelper.withSaker(saker = listOf(sak1, sak2)) { ds ->
            val sakRepository = PostgresSakRepository(DatabaseSession(ds))

            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad1iSak1.behandlingId)
            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad2iSak1.behandlingId)
            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad1iSak2.behandlingId)
            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvSøknad2iSak2.behandlingId)

            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvKlageISak2.behandlingId)
            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvInnsendingISak2.behandlingId)
            ds.opprettOppgaveForBehandling(behandlingId = behandlingAvTilbakekervingISak2.behandlingId)

            sakRepository.finnSisteDagpengeSakId(ident = person.ident) shouldBe null

            sakRepository.merkSakenSomDpSak(sakId = sak1.sakId, erDpSak = true)
            sakRepository.finnSisteDagpengeSakId(ident = person.ident) shouldBe sak1.sakId

            sakRepository.merkSakenSomDpSak(sakId = sak2.sakId, erDpSak = true)
            sakRepository.finnSisteDagpengeSakId(ident = person.ident) shouldBe sak2.sakId

            ds.avbrytOppgave(behandlingId = behandlingAvSøknad2iSak2.behandlingId)
            sakRepository.finnSisteDagpengeSakId(ident = person.ident) shouldBe sak2.sakId

            ds.avbrytOppgave(behandlingId = behandlingAvSøknad1iSak2.behandlingId)
            sakRepository.finnSisteDagpengeSakId(ident = person.ident) shouldBe sak1.sakId
        }
    }

    @Test
    fun `Finner sakId for en søknad`() {
        DBTestHelper.withSaker(saker = listOf(sak1, sak2)) { ds ->
            val sakRepository = PostgresSakRepository(DatabaseSession(ds))

            sakRepository.finnSakIdForSøknad(
                søknadId = søknadIdSak1,
                ident = DBTestHelper.dbTestPerson.ident,
            ) shouldBe null

            sakRepository.merkSakenSomDpSak(sakId = sak1.sakId, erDpSak = true)
            sakRepository.finnSakIdForSøknad(
                søknadId = søknadIdSak1,
                ident = DBTestHelper.dbTestPerson.ident,
            ) shouldBe sak1.sakId

            sakRepository.merkSakenSomDpSak(sakId = sak2.sakId, erDpSak = true)
            sakRepository.finnSakIdForSøknad(
                søknadId = søknadId1Sak2,
                ident = DBTestHelper.dbTestPerson.ident,
            ) shouldBe sak2.sakId
        }
    }

    private fun DataSource.avbrytOppgave(behandlingId: UUID) =
        sessionOf(this).use { session ->
            session.run(
                action =
                    queryOf(
                        //language=PostgreSQL
                        statement =
                            """
                            UPDATE oppgave_v1
                            SET    tilstand = 'AVBRUTT'
                            WHERE  behandling_id = :behandling_id
                            """.trimIndent(),
                        paramMap =
                            mapOf(
                                "behandling_id" to behandlingId,
                            ),
                    ).asUpdate,
            )
        }

    private fun DataSource.opprettOppgaveForBehandling(
        behandlingId: UUID,
        tilstand: String = "KLAR_TIL_BEHANDLING",
    ) = sessionOf(this).use { session ->
        session.run(
            action =
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        INSERT INTO oppgave_v1
                        ( id, behandling_id, opprettet, tilstand, melding_om_vedtak_kilde, kontrollert_brev )
                        VALUES
                        ( gen_random_uuid(), :behandling_id, now(), :tilstand, 'DP_SAK', 'IKKE_RELEVANT')
                        ON CONFLICT (id) DO NOTHING 
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "behandling_id" to behandlingId,
                            "tilstand" to tilstand,
                        ),
                ).asUpdate,
        )
    }

    private fun DataSource.nødbremsPerson(personId: UUID) =
        sessionOf(this).use { session ->
            session.run(
                action =
                    queryOf(
                        //language=PostgreSQL
                        statement =
                            """
                            INSERT INTO nodbremset_person_v1
                            ( person_id )
                            VALUES
                            ( :person_id )
                            ON CONFLICT DO NOTHING 
                            """.trimIndent(),
                        paramMap =
                            mapOf(
                                "person_id" to personId,
                            ),
                    ).asUpdate,
            )
        }
}
