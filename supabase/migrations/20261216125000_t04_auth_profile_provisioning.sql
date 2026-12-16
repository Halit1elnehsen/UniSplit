-- T04-R01: Automatic, least-privilege profile provisioning on permanent auth.users creation.
-- Preserves T03 RLS and write revocations: clients still have zero direct INSERT/UPDATE/DELETE
-- privileges on public.profiles. Anonymous auth users are intentionally skipped.
-- Privacy: raw email addresses are never copied into public.profiles.display_name because
-- display_name is readable by active household members.

CREATE OR REPLACE FUNCTION unisplit_security.provision_profile_for_auth_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_candidate_name text;
    v_display_name text;
    v_raw_lang text;
    v_language text;
BEGIN
    -- Reject/skip anonymous auth users (aligned with T03 permanent_session policy).
    IF COALESCE(NEW.is_anonymous, false) THEN
        RETURN NEW;
    END IF;

    -- Prefer explicit non-blank display metadata if provided; otherwise fall back to a
    -- neutral non-PII placeholder so email addresses are never exposed via display_name.
    v_candidate_name := COALESCE(
        NULLIF(trim(COALESCE(NEW.raw_user_meta_data ->> 'display_name', '')), ''),
        NULLIF(trim(COALESCE(NEW.raw_user_meta_data ->> 'full_name', '')), ''),
        NULLIF(trim(COALESCE(NEW.raw_user_meta_data ->> 'name', '')), '')
    );

    IF v_candidate_name IS NOT NULL THEN
        v_display_name := left(v_candidate_name, 80);
    ELSE
        v_display_name := 'Member ' || left(replace(NEW.id::text, '-', ''), 8);
    END IF;

    v_raw_lang := lower(trim(COALESCE(NEW.raw_user_meta_data ->> 'language', '')));
    IF v_raw_lang IN ('tr', 'ar', 'en') THEN
        v_language := v_raw_lang;
    ELSE
        v_language := 'tr';
    END IF;

    INSERT INTO public.profiles (id, display_name, language)
    VALUES (NEW.id, v_display_name, v_language)
    ON CONFLICT (id) DO NOTHING;

    RETURN NEW;
END;
$$;

ALTER FUNCTION unisplit_security.provision_profile_for_auth_user() OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.provision_profile_for_auth_user() FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE TRIGGER trg_auth_users_provision_profile
    AFTER INSERT ON auth.users
    FOR EACH ROW
    EXECUTE FUNCTION unisplit_security.provision_profile_for_auth_user();

-- Idempotent backfill for any pre-existing permanent auth.users rows missing a profile.
INSERT INTO public.profiles (id, display_name, language)
SELECT
    u.id,
    COALESCE(
        left(
            COALESCE(
                NULLIF(trim(COALESCE(u.raw_user_meta_data ->> 'display_name', '')), ''),
                NULLIF(trim(COALESCE(u.raw_user_meta_data ->> 'full_name', '')), ''),
                NULLIF(trim(COALESCE(u.raw_user_meta_data ->> 'name', '')), '')
            ),
            80
        ),
        'Member ' || left(replace(u.id::text, '-', ''), 8)
    ),
    CASE
        WHEN lower(trim(COALESCE(u.raw_user_meta_data ->> 'language', ''))) IN ('tr', 'ar', 'en')
            THEN lower(trim(u.raw_user_meta_data ->> 'language'))
        ELSE 'tr'
    END
FROM auth.users u
WHERE COALESCE(u.is_anonymous, false) = false
ON CONFLICT (id) DO NOTHING;
