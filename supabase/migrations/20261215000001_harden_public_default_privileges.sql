-- T01-03-R01: Infrastructure-only least-privilege default ACL hardening for future
-- application objects created by the `postgres` migration role.
-- Does NOT create T02 application tables/schema and does NOT alter Supabase system schemas
-- (`auth`, `storage`, `realtime`, `extensions`, `graphql`, `supabase_functions`) or `supabase_admin`.

-- 1. Remove PostgreSQL's built-in global PUBLIC EXECUTE default for future functions created by `postgres`.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres
    REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

ALTER DEFAULT PRIVILEGES FOR ROLE postgres
    REVOKE EXECUTE ON FUNCTIONS FROM anon, authenticated;

-- 2. Remove remaining broad default privileges in `public` for future objects created by `postgres`.
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
    REVOKE ALL ON TABLES FROM PUBLIC, anon, authenticated;

ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
    REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated;

ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA public
    REVOKE ALL ON FUNCTIONS FROM PUBLIC, anon, authenticated;
