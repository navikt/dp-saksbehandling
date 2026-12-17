-- Retter feil journalpost_id for spesifikke klager, siden de foreløpig tastes inn manuelt
UPDATE klage_v1
SET    journalpost_id = '775847497'
WHERE  id             = '01a235ea-f897-73c8-850a-73e94d886cc9'
;

UPDATE klage_v1
SET    journalpost_id = '774855796'
WHERE  id             = '01a21804-c0e0-7505-afcf-7a27e89fbae3'
;
