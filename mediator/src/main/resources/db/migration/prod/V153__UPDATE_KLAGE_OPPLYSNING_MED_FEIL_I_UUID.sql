UPDATE klage_v1 AS k
SET opplysninger = (
    SELECT jsonb_agg(
                   CASE
                       WHEN o ->> 'type' = 'KLAGEN_GJELDER_VEDTAK'
                       AND  o #>> '{verdi,value}' = ' 019e3bab-1238-76d6-8b4c-ca4422e5b2ea'
                       THEN jsonb_set(o, '{verdi,value}', '"019e3bab-1238-76d6-8b4c-ca4422e5b2ea"')
                       ELSE o
                       END ORDER BY pos
           )
    FROM jsonb_array_elements(k.opplysninger) WITH ORDINALITY AS e(o, pos)
)
WHERE k.id = '019f364f-e161-7770-adc6-3ef262ac9f34'
;