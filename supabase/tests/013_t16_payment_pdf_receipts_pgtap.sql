BEGIN;

SELECT plan(17);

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

-- u1 pays 300 TL split equally with u2 -> u2 owes u1 150 TL (15000 kurus)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT (SELECT id FROM public.categories WHERE code = 'groceries') AS cat_id \gset
SELECT (clock_timestamp() AT TIME ZONE 'Europe/Istanbul')::date AS today_ist \gset
SELECT public.create_expense(
    :'h1_id'::uuid, :'m1_id'::uuid, :'cat_id'::uuid, 30000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m2_id'::text), 'Market', 't16-exp-1'
) AS r_exp \gset

-- u2 requests 100 TL settlement WITH receipt (expects_receipt = true)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.request_settlement_with_receipt(:'h1_id'::uuid, :'m1_id'::uuid, 10000, 'Havale', 't16-set-1') AS r_set \gset
SELECT (:'r_set'::jsonb #>> '{data,settlement_id}')::uuid AS s1_id \gset
SELECT lower(:'h1_id'::text) || '/' || lower(:'s1_id'::text) || '/11111111-1111-4111-8111-111111111111.pdf' AS valid_path \gset
SELECT lower(:'h1_id'::text) || '/' || lower(:'s1_id'::text) || '/22222222-2222-4222-8222-222222222222.pdf' AS second_path \gset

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

-- T05: Receiver CANNOT confirm settlement while expected receipt is not yet attached (RECEIPT_UPLOAD_PENDING)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s1_id'::uuid, 't16-early-conf') AS r_early_conf \gset
SELECT (public.list_household_settlements(:'h1_id'::uuid, 20, 0) #>> '{data,settlements,0,receipt_pending}') AS early_pending \gset
SELECT ok(
    (:'r_early_conf'::jsonb ->> 'ok') = 'false'
    AND (:'r_early_conf'::jsonb ->> 'code') = 'RECEIPT_UPLOAD_PENDING'
    AND :'early_pending' = 'true'
    AND (SELECT status FROM public.settlements WHERE id = :'s1_id'::uuid) = 'pending',
    'T05 receiver cannot confirm expects_receipt settlement before PDF upload and attach complete'
);

-- Simulate payer uploading two PDFs to private bucket
INSERT INTO storage.objects (bucket_id, name, owner, owner_id)
VALUES
    ('settlement-receipts', :'valid_path', 'b6000000-0000-4000-8000-000000000002'::uuid, 'b6000000-0000-4000-8000-000000000002'),
    ('settlement-receipts', :'second_path', 'b6000000-0000-4000-8000-000000000002'::uuid, 'b6000000-0000-4000-8000-000000000002');

-- T06: Receiver and third-party member cannot attach payer receipt
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'dekont.pdf') AS r_recv_att \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000003'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'dekont.pdf') AS r_third_att \gset
SELECT ok(
    (:'r_recv_att'::jsonb ->> 'code') = 'FORBIDDEN'
    AND (:'r_third_att'::jsonb ->> 'code') = 'FORBIDDEN',
    'T06 only settlement payer can attach PDF receipt (receiver and third-party denied)'
);

-- T07: Payer attaches PDF -> succeeds, settlement remains pending (never auto-approved), same-path retry is idempotent
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'banka_dekont.pdf') AS r_att1 \gset
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'banka_dekont.pdf') AS r_att2 \gset
SELECT (public.list_household_settlements(:'h1_id'::uuid, 20, 0) #>> '{data,settlements,0,receipt_pending}') AS after_pending \gset
SELECT ok(
    (:'r_att1'::jsonb ->> 'ok') = 'true'
    AND (:'r_att2'::jsonb ->> 'ok') = 'true'
    AND :'after_pending' = 'false'
    AND (SELECT status FROM public.settlements WHERE id = :'s1_id'::uuid) = 'pending'
    AND (SELECT count(*) = 1 FROM unisplit_security.settlement_receipts WHERE settlement_id = :'s1_id'::uuid),
    'T07 payer attaches PDF receipt idempotently and settlement remains pending (no auto-approval)'
);

-- T08: Attaching a DIFFERENT PDF path fails with RECEIPT_ALREADY_ATTACHED (never falsely succeeds)
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'second_path', 'baska_dekont.pdf') AS r_diff_att \gset
SELECT ok(
    (:'r_diff_att'::jsonb ->> 'ok') = 'false'
    AND (:'r_diff_att'::jsonb ->> 'code') = 'RECEIPT_ALREADY_ATTACHED'
    AND (SELECT storage_path FROM unisplit_security.settlement_receipts WHERE settlement_id = :'s1_id'::uuid) = :'valid_path',
    'T08 attaching a different PDF path returns RECEIPT_ALREADY_ATTACHED and preserves original receipt'
);

-- T09: list_household_settlements exposes receipt_path ONLY to payer & receiver (NULL for 3rd member)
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
    'T09 list_household_settlements exposes receipt_path only to payer and receiver, never to 3rd member'
);

-- T10: Storage SELECT & INSERT RLS policies are installed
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
    'T10 Storage RLS policies settlement_receipts_select_party and settlement_receipts_insert_payer are installed'
);

-- T11: After PDF attach, receiver confirms cleanly; same-path re-attach stays ok=true even after confirmation,
-- while attaching a different path returns RECEIPT_ALREADY_ATTACHED
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s1_id'::uuid, 't16-conf-1') AS r_conf \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'valid_path', 'banka_dekont.pdf') AS r_same_after_conf \gset
SELECT public.attach_settlement_receipt(:'h1_id'::uuid, :'s1_id'::uuid, :'second_path', 'late_diff.pdf') AS r_diff_after_conf \gset
SELECT ok(
    (:'r_conf'::jsonb ->> 'ok') = 'true'
    AND (:'r_same_after_conf'::jsonb ->> 'ok') = 'true'
    AND (:'r_diff_after_conf'::jsonb ->> 'code') = 'RECEIPT_ALREADY_ATTACHED',
    'T11 confirmed settlement replays ok=true for same attached PDF and rejects different PDF with RECEIPT_ALREADY_ATTACHED'
);

-- T12: Standard settlement without PDF (expects_receipt = false) confirms immediately, and late new attachment is rejected
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 2500, 'Nakit', 't16-set-2') AS r_set2 \gset
SELECT (:'r_set2'::jsonb #>> '{data,settlement_id}')::uuid AS s2_id \gset
SELECT lower(:'h1_id'::text) || '/' || lower(:'s2_id'::text) || '/33333333-3333-4333-8333-333333333333.pdf' AS late_s2_path \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s2_id'::uuid, 't16-conf-2') AS r_conf2 \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT ok(
    (:'r_set2'::jsonb ->> 'ok') = 'true'
    AND (:'r_conf2'::jsonb ->> 'ok') = 'true'
    AND (public.attach_settlement_receipt(:'h1_id'::uuid, :'s2_id'::uuid, :'late_s2_path', 'late.pdf') ->> 'code') = 'INVALID_INPUT',
    'T12 standard settlement confirms immediately and rejects late new receipt attachment'
);

-- T13: clear_settlement_receipt_requirement unblocks receiver when payer removes PDF after upload failure
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.request_settlement_with_receipt(:'h1_id'::uuid, :'m1_id'::uuid, 2500, 'Opt-out', 't16-set-3') AS r_set3 \gset
SELECT (:'r_set3'::jsonb #>> '{data,settlement_id}')::uuid AS s3_id \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.clear_settlement_receipt_requirement(:'h1_id'::uuid, :'s3_id'::uuid) AS r_recv_clear \gset
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s3_id'::uuid, 't16-conf-3-early') AS r_s3_blocked \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.clear_settlement_receipt_requirement(:'h1_id'::uuid, :'s3_id'::uuid) AS r_payer_clear \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.confirm_settlement(:'h1_id'::uuid, :'s3_id'::uuid, 't16-conf-3-ok') AS r_s3_confirmed \gset
SELECT ok(
    (:'r_recv_clear'::jsonb ->> 'code') = 'FORBIDDEN'
    AND (:'r_s3_blocked'::jsonb ->> 'code') = 'RECEIPT_UPLOAD_PENDING'
    AND (:'r_payer_clear'::jsonb ->> 'ok') = 'true'
    AND (:'r_s3_confirmed'::jsonb ->> 'ok') = 'true',
    'T13 payer clear_settlement_receipt_requirement unblocks receiver approval while receiver cannot clear it'
);

-- T14: can_read_settlement_receipt allows receiver ONLY for attached PDF, denying unattached upload
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT ok(
    public.can_read_settlement_receipt(:'valid_path') = true
    AND public.can_read_settlement_receipt(:'second_path') = false,
    'T14 receiver can read ONLY the attached PDF (unattached upload in same folder is denied)'
);

-- T15: Former member who leaves household loses PDF receipt read access while active party retains it
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000002'::uuid);
SELECT public.leave_household(:'h1_id'::uuid, 't16-leave-u2') AS r_leave_u2 \gset
SELECT public.can_read_settlement_receipt(:'valid_path') AS former_payer_can_read \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.can_read_settlement_receipt(:'valid_path') AS active_recv_can_read \gset
SELECT ok(
    (:'r_leave_u2'::jsonb ->> 'ok') = 'true'
    AND :'former_payer_can_read' = 'f'
    AND :'active_recv_can_read' = 't',
    'T15 former member who left household is denied PDF receipt access while active party retains access'
);

-- T16: Cross-RPC idempotency key reuse between request_settlement_with_receipt and request_settlement is rejected (no duplicate settlement)
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000001'::uuid);
SELECT public.create_expense(
    :'h1_id'::uuid, :'m1_id'::uuid, :'cat_id'::uuid, 20000, :'today_ist'::date,
    'equal', jsonb_build_array(:'m1_id'::text, :'m3_id'::text), 'Fatura', 't16-exp-cross'
) AS r_exp_cross \gset
SELECT pg_temp.set_actor('b6000000-0000-4000-8000-000000000003'::uuid);
SELECT public.request_settlement_with_receipt(:'h1_id'::uuid, :'m1_id'::uuid, 4000, 'Cross1', 't16-cross-key-1') AS r_cross_pdf \gset
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 4000, 'Cross1', 't16-cross-key-1') AS r_cross_plain \gset
SELECT public.request_settlement(:'h1_id'::uuid, :'m1_id'::uuid, 4000, 'Cross2', 't16-cross-key-2') AS r_cross_plain2 \gset
SELECT public.request_settlement_with_receipt(:'h1_id'::uuid, :'m1_id'::uuid, 4000, 'Cross2', 't16-cross-key-2') AS r_cross_pdf2 \gset
SELECT ok(
    (:'r_cross_pdf'::jsonb ->> 'ok') = 'true'
    AND (:'r_cross_plain'::jsonb ->> 'code') = 'IDEMPOTENCY_CONFLICT'
    AND (:'r_cross_plain2'::jsonb ->> 'ok') = 'true'
    AND (:'r_cross_pdf2'::jsonb ->> 'code') = 'IDEMPOTENCY_CONFLICT'
    AND (SELECT count(*) = 2 FROM public.settlements WHERE household_id = :'h1_id'::uuid AND payer_member_id = :'m3_id'::uuid),
    'T16 cross-RPC idempotency key reuse between PDF and non-PDF settlement RPCs returns IDEMPOTENCY_CONFLICT without duplicates'
);

-- T17: RPC EXECUTE privileges are authenticated-only
SELECT ok(
    has_function_privilege('authenticated', 'public.request_settlement_with_receipt(uuid, uuid, bigint, text, text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.request_settlement_with_receipt(uuid, uuid, bigint, text, text)', 'EXECUTE')
    AND has_function_privilege('authenticated', 'public.attach_settlement_receipt(uuid, uuid, text, text)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.attach_settlement_receipt(uuid, uuid, text, text)', 'EXECUTE')
    AND has_function_privilege('authenticated', 'public.clear_settlement_receipt_requirement(uuid, uuid)', 'EXECUTE')
    AND NOT has_function_privilege('anon', 'public.clear_settlement_receipt_requirement(uuid, uuid)', 'EXECUTE'),
    'T17 T16 settlement receipt RPC EXECUTE privileges are authenticated-only'
);

SELECT * FROM finish();
ROLLBACK;
