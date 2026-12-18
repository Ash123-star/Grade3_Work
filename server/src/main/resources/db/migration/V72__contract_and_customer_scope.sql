-- Qualify trigger lookups even when migration and seed jobs use separate schemas.
ALTER FUNCTION link_customer_label() SET search_path FROM CURRENT;
ALTER FUNCTION guard_member_period() SET search_path FROM CURRENT;
