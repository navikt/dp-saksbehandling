UPDATE klage_v1 AS k
SET opplysninger = (
    SELECT COALESCE(jsonb_agg(o.opplysning ORDER BY o.posisjon), '[]'::jsonb)
    FROM jsonb_array_elements(k.opplysninger) WITH ORDINALITY
             AS o(opplysning, posisjon)
    WHERE o.opplysning ->> 'type' IS DISTINCT FROM 'INTERN_MELDING'
)
WHERE k.tilstand = 'BEHANDLES'
  AND k.opplysninger @> '[{"type": "INTERN_MELDING"}]'::jsonb
;
