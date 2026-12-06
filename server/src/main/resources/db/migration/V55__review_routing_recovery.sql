-- Pending requests themselves are the durable retry queue. A skipped row stays due.
ALTER TABLE review_requests ADD COLUMN routing_checked_at timestamptz;
CREATE INDEX review_route_due_idx ON review_requests(routing_checked_at NULLS FIRST,id)
    WHERE status='PENDING' AND kind<>'LOG' AND approval_mode NOT IN ('TASK_RECIPIENT','FOUNDER_PEER');

CREATE TABLE review_routing_incidents (
    request_id text NOT NULL REFERENCES review_requests(id) ON DELETE CASCADE,
    position integer NOT NULL,
    cause text NOT NULL,
    opened_at timestamptz NOT NULL DEFAULT now(),
    resolved_at timestamptz,
    PRIMARY KEY(request_id,position)
);
CREATE INDEX open_review_routing_incidents ON review_routing_incidents(opened_at,request_id)
    WHERE resolved_at IS NULL;
ALTER TABLE review_steps ADD COLUMN recovery_source text CHECK (recovery_source IN ('CONFIGURATION','SCHEDULED')),
    ADD COLUMN recovery_actor text REFERENCES users(id),
    ADD CHECK ((recovery_source IS NOT DISTINCT FROM 'CONFIGURATION') = (recovery_actor IS NOT NULL));
