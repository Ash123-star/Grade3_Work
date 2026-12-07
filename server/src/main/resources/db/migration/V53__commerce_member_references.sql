-- A sheet may establish an order's member identity, but never an active membership.
ALTER TABLE commerce_members ADD COLUMN reference_only boolean NOT NULL DEFAULT false,
    ADD CHECK (NOT reference_only OR (status='DISABLED' AND level='' AND joined_at IS NULL AND expires_at IS NULL));
ALTER TABLE commerce_members DROP CONSTRAINT commerce_members_source_row_check;
ALTER TABLE commerce_members ADD CHECK (source_row BETWEEN 1 AND CASE WHEN reference_only THEN 501 ELSE 500 END);
CREATE INDEX commerce_sheet_history_idx ON commerce_import_previews(company_id,file_sha256) WHERE result IS NOT NULL;
