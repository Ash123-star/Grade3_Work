DO $$
BEGIN
    IF to_regclass('customer_owners') IS NOT NULL THEN
        DROP TRIGGER annual_legacy_tier ON customers;
        INSERT INTO customer_owners(company_id,customer_id,user_id,position,created_at)
        SELECT company_id,id,owner_id,0,created_at FROM customers
        WHERE owner_id IS NOT NULL AND id LIKE 'annual-ops-c%' ON CONFLICT DO NOTHING;
    END IF;
END $$;
DROP FUNCTION annual_legacy_customer_tier();
