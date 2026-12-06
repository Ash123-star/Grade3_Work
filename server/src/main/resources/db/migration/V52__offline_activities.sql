CREATE TABLE offline_activity_imports (
    id text PRIMARY KEY, company_id text NOT NULL, actor_id text NOT NULL,
    file_sha256 char(64) NOT NULL, applied integer NOT NULL DEFAULT 0, skipped integer NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(), UNIQUE(company_id,id), UNIQUE(company_id,file_sha256),
    FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE TABLE offline_activity_import_previews (
    id text PRIMARY KEY, company_id text NOT NULL, actor_id text NOT NULL, filename text NOT NULL,
    file_sha256 char(64) NOT NULL, rows jsonb NOT NULL, result jsonb,
    expires_at timestamptz NOT NULL DEFAULT now()+interval '1 hour', created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY(company_id,actor_id) REFERENCES users(company_id,id)
);
CREATE TABLE offline_activities (
    id text PRIMARY KEY, company_id text NOT NULL, activity_code varchar(128),
    kind text NOT NULL CHECK(kind IN ('PERFORMANCE','PRIVATE_BANQUET','COMPANY_VISIT','SALON')),
    title varchar(200) NOT NULL, business_date date NOT NULL, location text, description text,
    status text NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE','ARCHIVED')),
    import_id text, version integer NOT NULL DEFAULT 1, created_by text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE(company_id,id), FOREIGN KEY(company_id,created_by) REFERENCES users(company_id,id),
    FOREIGN KEY(company_id,import_id) REFERENCES offline_activity_imports(company_id,id)
);
CREATE UNIQUE INDEX offline_activities_code_uidx ON offline_activities(company_id,activity_code)
    WHERE activity_code IS NOT NULL AND status='ACTIVE';
CREATE INDEX offline_activities_lookup_idx ON offline_activities(company_id,status,business_date DESC);
ALTER TABLE offline_deliveries ADD COLUMN activity_id text,
    ADD FOREIGN KEY(company_id,activity_id) REFERENCES offline_activities(company_id,id);
