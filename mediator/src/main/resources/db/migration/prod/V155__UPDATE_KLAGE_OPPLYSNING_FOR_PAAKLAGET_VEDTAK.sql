UPDATE klage_v1 AS k
SET opplysninger = (
    SELECT jsonb_agg(
                   CASE
                       WHEN o ->> 'type' = 'KLAGEN_GJELDER_VEDTAK'
                           AND  o #>> '{verdi,value}' = '019aa07c-607e-7a9f-ad7f-5b0b4b08a340'
                           THEN jsonb_set(o, '{verdi,value}', '"019aa07c-6022-7ffe-a136-ca23b600a718"')
                       ELSE o
                       END ORDER BY pos
           )
    FROM jsonb_array_elements(k.opplysninger) WITH ORDINALITY AS e(o, pos)
)
WHERE k.id IN(
    '019ef8c3-4912-7189-853a-5fd12344cc9d',
    '019fcbf4-eb8f-769b-a44a-c2caf311c2cc'
    )
;