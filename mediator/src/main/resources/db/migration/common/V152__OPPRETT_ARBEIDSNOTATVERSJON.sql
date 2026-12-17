CREATE TABLE arbeidsnotatversjon_v1
(
    oppgave_id UUID                        NOT NULL REFERENCES oppgave_v1 (id) ON DELETE CASCADE,
    versjon    INTEGER                     NOT NULL CHECK (versjon > 0),
    tekst      TEXT                        NOT NULL,
    skrevet_av TEXT                        NOT NULL,
    opprettet  TIMESTAMP WITHOUT TIME ZONE NOT NULL DEFAULT timezone('Europe/Oslo', clock_timestamp()),
    PRIMARY KEY (oppgave_id, versjon)
);
