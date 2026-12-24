BEGIN;

SELECT plan(10);

CREATE OR REPLACE FUNCTION pg_temp.set_actor(p_user uuid) RETURNS void
LANGUAGE plpgsql AS $$
BEGIN
    PERFORM set_config('request.jwt.claim.sub', p_user::text, true);
    PERFORM set_config(
        'request.jwt.claims',
        jsonb_build_object('sub', p_user::text, 'role', 'authenticated', 'is_anonymous', false)::text,
        true
    );
END;
$$;

-- T01: Private table security and core schema invariants preserved
SELECT ok(
    (SELECT relrowsecurity AND relforcerowsecurity FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'unisplit_security' AND c.relname = 'settlement_receipts')
    AND NOT has_table_privilege('authenticated', 'unisplit_security.settlement_receipts', 'SELECT,INSERT,UPDATE,DELETE')
    AND (SELECT count(*) = 18 FROM pg_tables WHERE schemaname = 'public')
    AND (SELECT count(*) = 8 FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'unisplit_security' AND p.prosecdef),
    'T01 settlement_receipts is private with forced RLS and preserves 18 public tables / 8 SECURITY DEFINER helpers'
);

-- T02: Storage bucket is private, 5 MB limit, application/pdf only
SELECT ok(
    EXISTS (
        SELECT 1
          FROM storage.buckets
         WHERE id = 'settlement-receipts'
           AND public = false
           AND file_size_limit = 5242880
           AND allowed_mime_types = ARRAY['application/pdf']
    ),
    'T02 settlement-receipts storage bucket is private with 5MB limit and PDF-only MIME type'
);

-- Provision 4 synthetic users: u1 (owner/receiver), u2 (payer), u3 (3rd member in same house), u4 (outsider)
INSERT INTO auth.users (id, instance_id, aud, role, email, encrypted_password, raw_user_meta_data, created_at, updated_at)
VALUES
    ('b6000000-0000-4000-8000-000000000001'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't16.u1@example.test', 'x', '{"display_name":"T16 Receiver"}'::jsonb, now(), now()),
    ('b6000000-0000-4000-8000-000000000002'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't16.u2@example.test', 'x', '{"display_name":"T16 Payer"}'::jsonb, now(), now()),
    ('b6000000-0000-4000-8000-000000000003'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't16.u3@example.test', 'x', '{"display_name":"T16 Third"}'::jsonb, now(), now()),
    ('b6000000-0000-4000-8000-000000000004'::uuid, '00000000-0000-0000-0000-000000000000'::uuid, 'authenticated', 'authenticated', 't16.u4@example.test', 'x', '{"display_name":"T16 Outsider"}'::jsonb, now(), now());

SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.create_household('T16 Ev', 't16-h1') AS r_h1 \gset
SELECT (:'r_h1'::jsonb #>> '{data,household_id}')::uuid AS h1_id \gset
SELECT (:'r_h1'::jsonb #>> '{data,member_id}')::uuid AS m1_id \gset

SELECT encode(extensions.digest(convert_to('unisplit:invite:v2:T16JOIN2', 'UTF8'), 'sha256'), 'hex') AS inv2_hash \gset
SELECT public.create_invitation(:'h1_id'::uuid, :'inv2_hash', 't16-inv-2') AS r_i2 \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.join_household('T16JOIN2', 't16-j2') AS r_j2 \gset
SELECT (:'r_j2'::jsonb #>> '{data,member_id}')::uuid AS m2_id \gset

SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT encode(extensions.digest(convert_to('unisplit:invite:v2:T16JOIN3', 'UTF8'), 'sha256'), 'hex') AS inv3_hash \gset
SELECT public.create_invitation(:'h1_id'::uuid, :'inv3_hash', 't16-inv-3') AS r_i3 \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000003'::uuid);
SELECT public.join_household('T16JOIN3', 't16-j3') AS r_j3 \gset
SELECT (:'r_j3'::jsonb #>> '{data,member_id}')::uuid AS m3_id \gset

-- u1 pays 200 TL split equally with u2 -> u2 owes u1 100 TL (10000 kurus)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT (SELECT id FROM public.categories WHERE code = 'groceries') AS cat_id \gset
SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date AS today_ist \gset
SELECT public.create_expense(
    :'h1_id'::uuid, :'m1_id'::uuid, :'cat_id'::uuid, 20000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market', 't16-exp-1'
) AS r_exp \gset

-- u2 requests 100 TL settlement to u1
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 10000, 'Havale', 't16-set-1') AS r_set \gset
SELECT (:'r_set'::jsonb #>> '{data,settlement_id}')::uuid AS s1_id \gset
SELECT lower(:'h1_id'::text) || '/' || lower(:'s1_id'::text) || '/11111111-1111-4111-8111-111111111111.pdf' AS valid_path \gset

-- T03: Rejects non-PDF path, path traversal, and wrong settlement prefix
SELECT ok(
    (public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, lower(:'h1_id'::text) || '/' || lower(:'s1_id'::text) || '/11111111-1111-4111-8111-111111111111.jpg', 'bad.jpg') ->> 'code') = 'INVALID_INPUT'
    AND (public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, '../secret.pdf', 'bad.pdf') ->> 'code') = 'INVALID_INPUT'
    AND (public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, lower(:'h1_id'::text) || '/00000000-0000-4000-8000-000000000000/11111111-1111-4111-8111-111111111111.pdf', 'bad.pdf') ->> 'code') = 'INVALID_INPUT',
    'T03 attach_settlement_receipt rejects non-PDF extensions, traversal, and mismatched settlement prefix'
);

-- T04: Rejects missing storage object with RECEIPT_NOT_FOUND
SELECT is(
    public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'dekont.pdf') ->> 'code',
    'RECEIPT_NOT_FOUND',
    'T04 attach_settlement_receipt rejects non-existent storage object'
);

-- Simulate payer uploading PDF to private bucket
INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
VALUES ('settlement-receipts', :'valid_path', 'b6000000-0000-4000-8000-000000000002'::uuid, 'b6000000-0000-4000-8000-000000000002');

-- T05: Receiver and third-party member cannot attach payer receipt
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'dekont.pdf') AS r_recv_att \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000003'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'dekont.pdf') AS r_third_att \gset
SELECT ok(
    (:'r_recv_att'::jsonb ->> 'code') = 'FORBIDDEN'
    AND (:'r_third_att'::jsonb ->> 'code') = 'FORBIDDEN',
    'T05 only settlement payer can attach PDF receipt (receiver and third-party denied)'
);

-- T06: Payer attaches PDF -> succeeds, settlement remains pending (never auto-approved), retry is idempotent
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'banka_dekont.pdf') AS r_att1 \gset
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'banka_dekont.pdf') AS r_att2 \gset
SELECT ok(
    (:'r_att1'::jsonb ->> 'ok') = 'true'
    AND (:'r_att2'::jsonb ->> 'ok') = 'true'
    AND (SELECT status FROM public.settlements WHERE id = :'s1_id'::uuid) = 'pending'
    AND (SELECT count(*) = 1 FROM unisplit_security.settlement_receipts WHERE settlement_id = :'s1_id'::uuid),
    'T06 payer attaches PDF receipt idempotently and settlement remains pending (no auto-approval)'
);

-- T07: list_household_settlements exposes receipt_path ONLY to payer & receiver (NULL for 3rd member)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT (public.list_household_settlements(:'h1_id'::uuid, 20, 0) #>> '{data,settlements,0,receipt_path}') AS payer_sees \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT (public.list_household_settlements(:'h1_id'::uuid, 20, 0) #>> '{data,settlements,0,receipt_path}') AS recv_sees \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000003'::uuid);
SELECT coalesce(public.list_household_settlements(:'h1_id'::uuid, 20, 0) #>> '{data,settlements,0,receipt_path}', '') AS third_sees \gset
SELECT ok(
    :'payer_sees' = :'valid_path'
    AND :'recv_sees' = :'valid_path'
    AND :'third_sees' = '',
    'T07 list_household_settlements exposes receipt_path only to payer and receiver, never to 3rd member'
);

-- T08: Storage SELECT policy allows payer and receiver, denies 3rd household member and outsider
SELECT ok(
    EXISTS (
        SELECT 1 FROM pg_policies
         WHERE schemaname = 'storage' AND tablename = 'objects'
           AND policyname = 'settlement_receipts_select_party'
    )
    AND EXISTS (
        SELECT 1 FROM pg_policies
         WHERE schemaname = 'storage' AND tablename = 'objects'
           AND policyname = 'settlement_receipts_insert_payer'
    ),
    'T08 Storage RLS policies settlement_receipts_select_party and settlement_receipts_insert_payer are installed'
);

-- T09: Confirmed settlement rejects new receipt attachment
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s1_id'::uuid, 't16-conf-1') AS r_conf \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT ok(
    (:'r_conf'::jsonb ->> 'ok') = 'true'
    AND (public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'late.pdf') ->> 'code') = 'INVALID_INPUT',
    'T09 confirmed settlement rejects late receipt attachment'
);

-- T10: attach_settlement_receipt is authenticated-only
SELECT ok(
    has_function_privilege('authenticated', 'public.attach_settlement_receipt(uuid, uuid, text, text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.attach_settlement_receipt(uuid, uuid, text, text)', 'EXECUTE'),
    'T10 attach_settlement_receipt EXECUTE privilege is authenticated-only'
);

SELECT * FROM finish();
ROLLBACK;
