CREATE INDEX offline_deliveries_activity_people_idx
    ON offline_deliveries(company_id, activity_id, customer_id, owner_id);
CREATE INDEX offline_deliveries_unlinked_kind_idx
    ON offline_deliveries(company_id, kind, business_date DESC, id) WHERE activity_id IS NULL;
