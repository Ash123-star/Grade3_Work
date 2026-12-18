-- Annual V7 is immutable. Adapt its legacy rows only inside the scenario migration transaction.
CREATE OR REPLACE FUNCTION annual_legacy_customer_tier() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.tier IN ('SILVER','GOLD','BLACK_VIP','STRATEGIC') THEN NEW.tier='VIP'; END IF;
    RETURN NEW;
END $$;
DO $$
BEGIN
    IF to_regclass('customer_owners') IS NOT NULL THEN
        CREATE TRIGGER annual_legacy_tier BEFORE INSERT ON customers
            FOR EACH ROW EXECUTE FUNCTION annual_legacy_customer_tier();
    END IF;
END $$;
