-- T04-R01 / T04-R02: Automatic, least-privilege profile provisioning on permanent auth.users creation.
-- Preserves T03 RLS and write revocations: clients still have zero direct INSERT/UPDATE/DELETE
-- privileges on public.profiles. Anonymous auth users are intentionally skipped.
-- Privacy: email addresses (whether from auth.users.email or raw_user_meta_data) are never
-- copied into public.profiles.display_name because display_name is readable by active household members.

CREATE OR REPLACE FUNCTION unisplit_security.safe_profile_display_name(
    p_user_id uuid,
    p_email text,
    p_meta jsonb
)
RETURNS text
LANGUAGE plpgsql
IMMUTABLE
SET search_path = ''
AS $$
DECLARE
    v_email_norm text := lower(trim(COALESCE(p_email, '')));
    v_raw text;
    v_trimmed text;
BEGIN
    FOREACH v_raw IN ARRAY ARRAY[
        p_meta ->> 'display_name',
        p_meta ->> 'full_name',
        p_meta ->> 'name'
    ] LOOP
        v_trimmed := trim(COALESCE(v_raw, ''));
        IF v_trimmed = '' THEN
            CONTINUE;
        END IF;

        -- Reject any candidate containing '@' or matching/embedding the auth email.
        IF position('@' IN v_trimmed) > 0 THEN
            CONTINUE;
        END IF;

        IF v_email_norm <> '' AND position(v_email_norm IN lower(v_trimmed)) > 0 THEN
            CONTINUE;
        END IF;

        RETURN left(v_trimmed, 80);
    END LOOP;

    RETURN 'Member ' || left(replace(p_user_id::text, '-', ''), 8);
END;
$$;

ALTER FUNCTION unisplit_security.safe_profile_display_name(uuid, text, jsonb) OWNER TO postgres;
REVOKE ALL ON FUNCTION unisplit_security.safe_profile_display_name(uuid, text, jsonb) FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION unisplit_security.provision_profile_for_auth_user()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE
    v_display_name text;
    v_raw_lang text;
    v_language text;
BEGIN
    -- Reject/skip anonymous auth users (aligned with T03 permanent_session policy).
    IF COALESCE(NEW.is_anonymous, false) THEN
        RETURN NEW;
    END IF;

    v_display_name := unisplit_security.safe_profile_display_name(
        NEW.id,
        NEW.email,
        NEW.raw_user_meta_data
    );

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
-- Uses the exact same email-safe display_name sanitizer as the trigger.
INSERT INTO public.profiles (id, display_name, language)
SELECT
    u.id,
    unisplit_security.safe_profile_display_name(u.id, u.email, u.raw_user_meta_data),
    CASE
        WHEN lower(trim(COALESCE(u.raw_user_meta_data ->> 'language', ''))) IN ('tr', 'ar', 'en')
            THEN lower(trim(u.raw_user_meta_data ->> 'language'))
        ELSE 'tr'
    END
FROM auth.users u
WHERE COALESCE(u.is_anonymous, false) = false
ON CONFLICT (id) DO NOTHING;
