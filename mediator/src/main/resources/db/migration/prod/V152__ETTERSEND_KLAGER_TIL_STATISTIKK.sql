DO $$
    DECLARE
        tilstand RECORD;
    BEGIN
        FOR tilstand IN
            SELECT   logg.id
            FROM     klage_v1                 klag
            JOIN     oppgave_v1               oppg ON oppg.behandling_id = klag.id
            JOIN     oppgave_tilstand_logg_v1 logg ON logg.oppgave_id = oppg.id
            WHERE    klag.id <= '01a01292-a2da-70a7-9c0c-d0ddc1db3888'
            ORDER BY klag.id, logg.id
            LOOP
                -- Slett fra kandidat og legg inn på nytt, slik at tilstanden blir sendt til statistikk
                DELETE
                FROM    statistikk_kandidat_v1
                WHERE   tilstand_id = tilstand.id
                ;
                INSERT
                INTO    statistikk_kandidat_v1
                    (tilstand_id)
                VALUES
                    (tilstand.id)
                ;
            END LOOP;
    END $$;
