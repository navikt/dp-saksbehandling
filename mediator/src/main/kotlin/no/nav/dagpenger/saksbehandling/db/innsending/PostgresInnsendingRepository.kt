package no.nav.dagpenger.saksbehandling.db.innsending

import kotliquery.Row
import kotliquery.queryOf
import no.nav.dagpenger.saksbehandling.db.DatabaseSession
import no.nav.dagpenger.saksbehandling.db.Transaksjonskontekst
import no.nav.dagpenger.saksbehandling.db.oppgave.DataNotFoundException
import no.nav.dagpenger.saksbehandling.db.person.PostgresPersonRepository
import no.nav.dagpenger.saksbehandling.hendelser.Kategori
import no.nav.dagpenger.saksbehandling.innsending.Innsending
import java.util.UUID

class PostgresInnsendingRepository(
    private val databaseSession: DatabaseSession,
) : InnsendingRepository {
    private val personRepository = PostgresPersonRepository(databaseSession)

    override fun lagre(
        innsending: Innsending,
        ctx: Transaksjonskontekst,
    ) {
        databaseSession.inContext(ctx) {
            val innsendingResultat = innsending.innsendingResultat()
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        INSERT INTO innsending_v1 (
                            id, 
                            person_id, 
                            journalpost_id, 
                            skjema_kode, 
                            kategori, 
                            mottatt, 
                            soknad_id, 
                            vurdering, 
                            tilstand, 
                            resultat_type, 
                            resultat_behandling_id,
                            valgt_sak_id
                        )
                        VALUES (
                            :id, 
                            :person_id, 
                            :journalpost_id, 
                            :skjema_kode, 
                            :kategori, 
                            :mottatt, 
                            :soknad_id, 
                            :vurdering, 
                            :tilstand, 
                            :resultat_type, 
                            :resultat_behandling_id,
                            :valgt_sak_id
                        )
                        ON CONFLICT (id) 
                        DO UPDATE 
                        SET vurdering = :vurdering ,
                         tilstand = :tilstand ,
                         resultat_type = :resultat_type ,
                         resultat_behandling_id = :resultat_behandling_id,
                         valgt_sak_id = :valgt_sak_id
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "id" to innsending.innsendingId,
                            "person_id" to innsending.person.id,
                            "journalpost_id" to innsending.journalpostId,
                            "skjema_kode" to innsending.skjemaKode,
                            "kategori" to innsending.kategori.name,
                            "mottatt" to innsending.mottatt,
                            "soknad_id" to innsending.søknadId,
                            "vurdering" to innsending.vurdering(),
                            "tilstand" to innsending.tilstand(),
                            "valgt_sak_id" to innsending.valgtSakId(),
                            "resultat_type" to innsendingResultat?.javaClass?.simpleName,
                            "resultat_behandling_id" to
                                    when (innsendingResultat) {
                                        Innsending.InnsendingResultat.Ingen -> null
                                        is Innsending.InnsendingResultat.Klage -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.RettTilDagpenger -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.Oppfølging -> innsendingResultat.behandlingId
                                        null -> null
                                    },
                        ),
                ).asUpdate,
            )
        }
    }

    override fun hent(innsendingId: UUID): Innsending =
        finnInnsending(innsendingId)
            ?: throw DataNotFoundException("Kan ikke finne innsending med id $innsendingId")

    override fun finnInnsendingerForPerson(ident: String): List<Innsending> =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT  inns.id as innsending_id, 
                                inns.journalpost_id, 
                                inns.skjema_kode, 
                                inns.kategori,
                                inns.mottatt, 
                                inns.soknad_id,
                                inns.vurdering,
                                inns.tilstand,
                                inns.resultat_type, 
                                inns.resultat_behandling_id,
                                inns.valgt_sak_id,
                                inns.person_id
                        FROM    innsending_v1 inns
                        JOIN    person_v1 pers ON pers.id = inns.person_id
                        WHERE   pers.ident = :ident
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "ident" to ident,
                        ),
                ).map { row ->
                    row.innsending()
                }.asList,
            )
        }

    override fun oppdaterInnsending(
        innsending: Innsending,
        ctx: Transaksjonskontekst,
    ) =
        databaseSession.inContext(ctx) {
            val innsendingResultat = innsending.innsendingResultat()
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        UPDATE innsending_v1
                        SET vurdering              = :vurdering,
                            tilstand               = :tilstand,
                            resultat_type          = :resultat_type,
                            resultat_behandling_id = :resultat_behandling_id,
                            valgt_sak_id           = :valgt_sak_id
                        WHERE id = :id
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "id" to innsending.innsendingId,
                            "vurdering" to innsending.vurdering(),
                            "tilstand" to innsending.tilstand(),
                            "valgt_sak_id" to innsending.valgtSakId(),
                            "resultat_type" to innsendingResultat?.javaClass?.simpleName,
                            "resultat_behandling_id" to
                                    when (innsendingResultat) {
                                        Innsending.InnsendingResultat.Ingen -> null
                                        is Innsending.InnsendingResultat.Klage -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.RettTilDagpenger -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.Oppfølging -> innsendingResultat.behandlingId
                                        null -> null
                                    },
                        ),
                ).asUpdate,
            ).let {
                if (it != 1) {
                    throw DataNotFoundException("Fant ikke innsending med ${innsending.innsendingId} for oppdatering")
                }
            }
        }

    override fun opprett(
        innsending: Innsending,
        ctx: Transaksjonskontekst,
    ) =
        databaseSession.inContext(ctx) {
            val innsendingResultat = innsending.innsendingResultat()
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        INSERT INTO innsending_v1 (
                            id, 
                            person_id, 
                            journalpost_id, 
                            skjema_kode, 
                            kategori, 
                            mottatt, 
                            soknad_id, 
                            vurdering, 
                            tilstand, 
                            resultat_type, 
                            resultat_behandling_id,
                            valgt_sak_id
                        )
                        VALUES (
                            :id, 
                            :person_id, 
                            :journalpost_id, 
                            :skjema_kode, 
                            :kategori, 
                            :mottatt, 
                            :soknad_id, 
                            :vurdering, 
                            :tilstand, 
                            :resultat_type, 
                            :resultat_behandling_id,
                            :valgt_sak_id
                        )
                        ON CONFLICT (journalpost_id) 
                        DO NOTHING 
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "id" to innsending.innsendingId,
                            "person_id" to innsending.person.id,
                            "journalpost_id" to innsending.journalpostId,
                            "skjema_kode" to innsending.skjemaKode,
                            "kategori" to innsending.kategori.name,
                            "mottatt" to innsending.mottatt,
                            "soknad_id" to innsending.søknadId,
                            "vurdering" to innsending.vurdering(),
                            "tilstand" to innsending.tilstand(),
                            "valgt_sak_id" to innsending.valgtSakId(),
                            "resultat_type" to innsendingResultat?.javaClass?.simpleName,
                            "resultat_behandling_id" to
                                    when (innsendingResultat) {
                                        Innsending.InnsendingResultat.Ingen -> null
                                        is Innsending.InnsendingResultat.Klage -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.RettTilDagpenger -> innsendingResultat.behandlingId
                                        is Innsending.InnsendingResultat.Oppfølging -> innsendingResultat.behandlingId
                                        null -> null
                                    },
                        ),
                ).asUpdate,
            )
        }.let {
            if (it != 1) {
                throw IllegalStateException(
                    "Kunne ikke opprette innsending med ${innsending.innsendingId}.  " +
                            "En innsending med journalpost: ${innsending.journalpostId} finnes allerede."
                )
            }
        }

    private fun finnInnsending(innsendingId: UUID): Innsending? =
        databaseSession.session { session ->
            session.run(
                queryOf(
                    //language=PostgreSQL
                    statement =
                        """
                        SELECT inns . id as innsending_id,
                        inns.journalpost_id,
                        inns.skjema_kode,
                        inns.kategori,
                        inns.mottatt,
                        inns.soknad_id,
                        inns.vurdering,
                        inns.tilstand,
                        inns.resultat_type,
                        inns.resultat_behandling_id,
                        inns.valgt_sak_id,
                        inns.person_id
                        FROM innsending_v1 inns
                        WHERE inns . id = :innsending_id
                        """.trimIndent(),
                    paramMap =
                        mapOf(
                            "innsending_id" to innsendingId,
                        ),
                ).map { row ->
                    row.innsending()
                }.asSingle,
            )
        }

    private fun Row.innsending(): Innsending =
        Innsending.rehydrer(
            innsendingId = this.uuid("innsending_id"),
            person = personRepository.hentPerson(this.uuid("person_id")),
            journalpostId = this.string("journalpost_id"),
            mottatt = this.localDateTime("mottatt"),
            skjemaKode = this.string("skjema_kode"),
            kategori = Kategori.valueOf(this.string("kategori")),
            søknadId = this.uuidOrNull("soknad_id"),
            tilstand = this.string("tilstand"),
            vurdering = this.stringOrNull("vurdering"),
            valgtSakId = this.uuidOrNull("valgt_sak_id"),
            innsendingResultat =
                when (this.stringOrNull("resultat_type")) {
                    "Ingen" -> Innsending.InnsendingResultat.Ingen
                    "Klage" -> Innsending.InnsendingResultat.Klage(this.uuid("resultat_behandling_id"))
                    "RettTilDagpenger" -> Innsending.InnsendingResultat.RettTilDagpenger(this.uuid("resultat_behandling_id"))
                    "Oppfølging" -> Innsending.InnsendingResultat.Oppfølging(this.uuid("resultat_behandling_id"))
                    else -> null
                },
        )
}
