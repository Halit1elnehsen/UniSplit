BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap WITH SCHEMA extensions;
SET LOCAL search_path = public, extensions;
SELECT plan(11);

-- 1. Trigger function is owned by postgres, SECURITY DEFINER, and not executable by client roles.
SELECT ok(
    EXISTS (
        SELECT 1
          FROM pg_proc p
          JOIN pg_namespace n ON n.oid = p.pronamespace
         WHERE n.nspname = 'unisplit_security'
           AND p.proname = 'provision_profile_for_auth_user'
           AND p.prosecdef = true
    )
    AND NOT has_function_privilege('anon', 'unisplit_security.provision_profile_for_auth_user()', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'unisplit_security.provision_profile_for_auth_user()', 'EXECUTE'),
    'P01 profile provisioning function is SECURITY DEFINER and revoked from client roles'
);

-- 2. Trigger exists on auth.users.
SELECT ok(
    EXISTS (
        SELECT 1
          FROM pg_trigger t
          JOIN pg_class c ON c.oid = t.tgrelid
          JOIN pg_namespace n ON n.oid = c.relnamespace
         WHERE n.nspname = 'auth'
           AND c.relname = 'users'
           AND t.tgname = 'trg_auth_users_provision_profile'
           AND NOT t.tgisinternal
    ),
    'P02 AFTER INSERT trigger exists on auth.users'
);

-- 3. Plain permanent auth.users insert provisions profile with non-PII fallback (no email leakage).
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES (
    md5('t04-plain')::uuid,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    'private-student@example.invalid',
    'not_a_real_hash',
    '{}'::jsonb,
    now(),
    now()
);

SELECT ok(
    EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = md5('t04-plain')::uuid
           AND language = 'tr'
           AND length(trim(display_name)) BETWEEN 1 AND 80
           AND position('@' IN display_name) = 0
           AND display_name NOT ILIKE '%private-student%'
    ),
    'P03 plain auth signup auto-provisions profile without leaking email into display_name'
);

-- 4. Explicit metadata display_name (>80 chars truncated) and valid language are applied safely.
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES (
    md5('t04-meta')::uuid,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    'meta-student@example.invalid',
    'not_a_real_hash',
    jsonb_build_object('display_name', '  ' || repeat('A', 95) || '  ', 'language', 'ar'),
    now(),
    now()
);

SELECT ok(
    EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = md5('t04-meta')::uuid
           AND language = 'ar'
           AND length(display_name) = 80
    ),
    'P04 metadata display_name is trimmed/truncated to 80 chars and valid language applied'
);

-- 5. Invalid metadata language falls back safely to 'tr'.
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES (
    md5('t04-badlang')::uuid,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    'lang-student@example.invalid',
    'not_a_real_hash',
    jsonb_build_object('display_name', '   ', 'language', 'xx'),
    now(),
    now()
);

SELECT ok(
    EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = md5('t04-badlang')::uuid
           AND language = 'tr'
           AND length(trim(display_name)) BETWEEN 1 AND 80
    ),
    'P05 blank display_name and unsupported language fall back safely'
);

-- 6. Anonymous auth user does NOT receive a profile row.
INSERT INTO auth.users (id, instance_id, aud, role, is_anonymous, created_at, updated_at)
VALUES (
    md5('t04-anon')::uuid,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    true,
    now(),
    now()
);

SELECT ok(
    NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = md5('t04-anon')::uuid),
    'P06 anonymous auth user is skipped by profile provisioning'
);

-- 7. Auto-provisioned profile satisfies public.households(created_by) FK precondition.
SELECT lives_ok(
    format(
        'INSERT INTO public.households (id, name, created_by) VALUES (%L::uuid, %L, %L::uuid)',
        md5('t04-house')::uuid,
        'Auto Provisioned House',
        md5('t04-plain')::uuid
    ),
    'P07 auto-provisioned profile satisfies households.created_by FK'
);

-- 8. Direct client write privileges on public.profiles remain revoked.
SELECT ok(
    NOT has_table_privilege('anon', 'public.profiles', 'INSERT,UPDATE,DELETE')
    AND NOT has_table_privilege('authenticated', 'public.profiles', 'INSERT,UPDATE,DELETE'),
    'P08 client roles still have zero direct write privileges on public.profiles'
);

-- 9. Metadata carrying email addresses in display_name/full_name/name is rejected to safe placeholder.
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES (
    md5('t04-meta-email')::uuid,
    '00000000-0000-0000-0000-000000000000',
    'authenticated',
    'authenticated',
    'secret-user@example.invalid',
    'not_a_real_hash',
    jsonb_build_object(
        'display_name', 'secret-user@example.invalid',
        'full_name', 'Secret <secret-user@example.invalid>',
        'name', 'other@example.invalid'
    ),
    now(),
    now()
);

SELECT ok(
    EXISTS (
        SELECT 1
          FROM public.profiles
         WHERE id = md5('t04-meta-email')::uuid
           AND display_name = 'Member ' || left(replace(md5('t04-meta-email')::uuid::text, '-', ''), 8)
           AND position('@' IN display_name) = 0
    ),
    'P09 email-like metadata in display_name/full_name/name falls back to safe placeholder'
);

-- 10. Sanitizer helper rejects embedded emails consistently for backfill path.
SELECT is(
    unisplit_security.safe_profile_display_name(
        md5('t04-backfill')::uuid,
        'backfill@example.invalid',
        jsonb_build_object('display_name', 'Contact backfill@example.invalid', 'name', '   ')
    ),
    'Member ' || left(replace(md5('t04-backfill')::uuid::text, '-', ''), 8),
    'P10 backfill sanitizer replaces email-containing metadata with safe placeholder'
);

-- 11. Sanitizer helper is revoked from client roles.
SELECT ok(
    NOT has_function_privilege('anon', 'unisplit_security.safe_profile_display_name(uuid, text, jsonb)', 'EXECUTE')
    AND NOT has_function_privilege('authenticated', 'unisplit_security.safe_profile_display_name(uuid, text, jsonb)', 'EXECUTE'),
    'P11 display_name sanitizer helper is revoked from client roles'
);

SELECT * FROM finish();
ROLLBACK;
