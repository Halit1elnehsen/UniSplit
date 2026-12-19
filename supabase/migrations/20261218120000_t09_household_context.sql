-- T09 app context: return only the authenticated caller's active membership ID.
-- This is needed to associate server-computed balances with the signed-in member.
CREATE OR REPLACE FUNCTION public.get_my_household() RETURNS jsonb
LANGUAGE plpgsql STABLE SECURITY DEFINER SET search_path = '' AS $$
DECLARE
    v_user uuid := unisplit_security.household_actor();
    v_house uuid;
    v_current_member uuid;
    v_name text;
    v_members jsonb;
BEGIN
    IF v_user IS NULL OR NOT EXISTS (SELECT 1 FROM public.profiles WHERE id = v_user) THEN
        RETURN unisplit_security.household_error('AUTH_REQUIRED');
    END IF;

    SELECT h.id, m.id, h.name
      INTO v_house, v_current_member, v_name
      FROM public.household_members m
      JOIN public.households h ON h.id = m.household_id
     WHERE m.user_id = v_user
       AND m.left_at IS NULL
       AND h.archived_at IS NULL;
    IF NOT FOUND THEN
        RETURN unisplit_security.household_error('NOT_FOUND');
    END IF;

    SELECT coalesce(jsonb_agg(jsonb_build_object(
        'member_id', m.id,
        'display_name', p.display_name,
        'role', m.role
    ) ORDER BY (m.role = 'owner') DESC, m.joined_at, m.id), '[]'::jsonb)
      INTO v_members
      FROM public.household_members m
      JOIN public.profiles p ON p.id = m.user_id
     WHERE m.household_id = v_house
       AND m.left_at IS NULL;

    RETURN jsonb_build_object('ok', true, 'data', jsonb_build_object(
        'household_id', v_house,
        'current_member_id', v_current_member,
        'name', v_name,
        'members', v_members
    ));
END;
$$;

ALTER FUNCTION public.get_my_household() OWNER TO postgres;
REVOKE ALL ON FUNCTION public.get_my_household() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.get_my_household() TO authenticated;
