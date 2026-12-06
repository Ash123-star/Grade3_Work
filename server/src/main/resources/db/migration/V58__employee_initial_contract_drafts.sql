-- Keep incomplete, unsigned drafts out of the legacy archive and reminder queries.
CREATE TABLE employee_contract_drafts (
    company_id text NOT NULL REFERENCES companies,
    employee_id text NOT NULL,
    template_version text NOT NULL DEFAULT 'general-draft-v1',
    version integer NOT NULL DEFAULT 1 CHECK (version > 0),
    fields jsonb NOT NULL CHECK (jsonb_typeof(fields) = 'object'),
    PRIMARY KEY (company_id, employee_id),
    FOREIGN KEY (company_id, employee_id) REFERENCES users(company_id,id)
);
CREATE TABLE employee_contract_draft_versions (
    company_id text NOT NULL, employee_id text NOT NULL, version integer NOT NULL,
    fields jsonb NOT NULL, template_version text NOT NULL,
    changed_by text, changed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (company_id, employee_id, version),
    FOREIGN KEY (company_id, employee_id) REFERENCES employee_contract_drafts,
    FOREIGN KEY (company_id, changed_by) REFERENCES users(company_id,id)
);

CREATE INDEX employee_contracts_by_employee ON employee_contracts(company_id, employee_id);
CREATE FUNCTION ensure_initial_contract_draft(tenant text, employee text) RETURNS void
LANGUAGE sql SET search_path FROM CURRENT AS $$
    WITH inserted AS (
        INSERT INTO employee_contract_drafts(company_id, employee_id, fields)
        SELECT u.company_id, u.id, jsonb_build_object('employer', c.name, 'employee', u.name)
          FROM users u JOIN companies c ON c.id = u.company_id
         WHERE u.id = employee AND u.company_id = tenant AND u.status = 'ACTIVE'
           AND NOT EXISTS (SELECT 1 FROM employee_contracts a
                            WHERE a.company_id = tenant AND a.employee_id = employee)
        ON CONFLICT DO NOTHING
        RETURNING company_id, employee_id, version, fields, template_version
    )
    INSERT INTO employee_contract_draft_versions(company_id, employee_id, version, fields, template_version)
    SELECT company_id, employee_id, version, fields, template_version FROM inserted;
$$;

CREATE FUNCTION initialize_contract_on_activation() RETURNS trigger LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
BEGIN
    PERFORM ensure_initial_contract_draft(NEW.company_id, NEW.id);
    RETURN NEW;
END;
$$;
CREATE TRIGGER employee_contract_on_insert AFTER INSERT ON users
    FOR EACH ROW WHEN (NEW.status = 'ACTIVE') EXECUTE FUNCTION initialize_contract_on_activation();
CREATE TRIGGER employee_contract_on_activation AFTER UPDATE OF status ON users
    FOR EACH ROW WHEN (NEW.status = 'ACTIVE' AND OLD.status IS DISTINCT FROM NEW.status)
    EXECUTE FUNCTION initialize_contract_on_activation();

DO $$ BEGIN
    PERFORM ensure_initial_contract_draft(company_id, id) FROM users WHERE status = 'ACTIVE';
END $$;
