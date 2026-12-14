-- Accounts for a load test: one platform admin, one store operator per store, riders and customers, all with the
-- password "load-test-password" and emails at load-test.binaydungdung.example.
--
-- Signing up goes through an emailed link, so thousands of test accounts are written straight into the identity
-- tables instead. Everything else (stores, catalog, stock, riders at stores) is added through the API by seed.js.
--
-- Run after the app has started once (Flyway creates the tables):
--   docker compose -f load-tests/compose.yaml exec -T postgres \
--     psql -U quick_commerce -d quick_commerce -v customers=10000 -v riders=60 -v stores=3 < load-tests/seed/accounts.sql
--
-- Safe to run again: existing accounts are left as they are. It refuses to run on a database that has any account
-- outside the load-test domain, so it can't add a known password to a real system.

\set ON_ERROR_STOP on

\if :{?customers}
\else
\set customers 10000
\endif
\if :{?riders}
\else
\set riders 60
\endif
\if :{?stores}
\else
\set stores 3
\endif

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM identity.accounts
               WHERE email IS NULL OR email NOT LIKE '%@load-test.binaydungdung.example') THEN
        RAISE EXCEPTION 'This database has accounts that are not load-test accounts; seed a load-test database only';
    END IF;
END
$$;

-- BCrypt with strength 12 (identity.password.bcrypt-strength), so a load-test login costs what a real one does
CREATE TEMPORARY TABLE seed_accounts (email TEXT, display_name TEXT, role TEXT) ON COMMIT DROP;

INSERT INTO seed_accounts VALUES ('admin@load-test.binaydungdung.example', 'Binay Load Test Admin', 'PLATFORM_ADMIN');

INSERT INTO seed_accounts
SELECT format('operator-%s@load-test.binaydungdung.example', lpad(n::text, 2, '0')),
       format('Binay Operator %s', n), 'STORE_OPERATOR'
FROM generate_series(1, :stores) AS n;

INSERT INTO seed_accounts
SELECT format('rider-%s@load-test.binaydungdung.example', lpad(n::text, 4, '0')),
       format('Binay Rider %s', n), 'RIDER'
FROM generate_series(1, :riders) AS n;

INSERT INTO seed_accounts
SELECT format('customer-%s@load-test.binaydungdung.example', lpad(n::text, 6, '0')),
       format('Binay Customer %s', n), 'CUSTOMER'
FROM generate_series(1, :customers) AS n;

INSERT INTO identity.accounts (id, email, password_hash, display_name, status, created_at)
SELECT gen_random_uuid(), email, '$2a$12$Q6tgPvrlOumEha.sjA6oL.qmRFiqghJk3VhfXvb47VapTFitpUK5e', display_name,
       'ACTIVE', now()
FROM seed_accounts
ON CONFLICT (email) DO NOTHING;

INSERT INTO identity.account_roles (account_id, role)
SELECT a.id, s.role
FROM seed_accounts s
JOIN identity.accounts a ON a.email = s.email
ON CONFLICT DO NOTHING;

COMMIT;

SELECT r.role, count(*) AS accounts
FROM identity.account_roles r
JOIN identity.accounts a ON a.id = r.account_id
WHERE a.email LIKE '%@load-test.binaydungdung.example'
GROUP BY r.role
ORDER BY r.role;
