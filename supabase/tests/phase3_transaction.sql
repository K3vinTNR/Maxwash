-- Run on a development project as postgres. All fixtures are rolled back.
begin;

insert into auth.users (id, email, raw_user_meta_data) values
    ('a3000000-0000-4000-8000-000000000001', 'phase3-a@example.test', '{"full_name": "Pelanggan A", "role": "OPERATOR"}'),
    ('a3000000-0000-4000-8000-000000000002', 'phase3-b@example.test', '{"full_name": "Pelanggan B"}'),
    ('a3000000-0000-4000-8000-000000000003', 'phase3-operator@example.test', '{"full_name": "Operator Uji"}');

update public.profiles set role = 'OPERATOR' where id = 'a3000000-0000-4000-8000-000000000003';

create function pg_temp.assert_true(condition boolean, reason text) returns void
language plpgsql as $$
begin
    if condition is distinct from true then raise exception 'Assertion failed: %', reason; end if;
end;
$$;

create function pg_temp.checkout_payload(order_id uuid, order_code text, receipt_id uuid) returns jsonb
language sql as $$
    select jsonb_build_object(
        'initial_history_id', gen_random_uuid(), 'initial_notification_id', gen_random_uuid(),
        'order', jsonb_build_object(
            'id', order_id, 'user_id', auth.uid(), 'order_code', order_code, 'service_id', 'SVC-001',
            'outlet_id', 'OUT-001', 'weight_kg', 2.0, 'total', 14000, 'payment_status', 'PAID',
            'created_at', 1700000000000, 'updated_at', 1700000000000, 'estimated_collection_at', 1700086400000,
            'pickup_address', 'Jalan Awal', 'pickup_starts_at', 1700010000000, 'pickup_ends_at', 1700017200000
        ),
        'receipt', jsonb_build_object(
            'id', receipt_id, 'order_id', order_id, 'user_id', auth.uid(), 'number', 'NT-' || order_code,
            'ordered_at', 1700000000000, 'paid_at', 1700000000000, 'outlet_name', 'Outlet Uji',
            'outlet_address', 'Jalan Outlet', 'customer_name', 'Pelanggan Uji', 'customer_phone', '',
            'customer_email', 'receipt@example.test', 'customer_address', 'Jalan Awal', 'service_name', 'Wash & Fold',
            'weight_kg', 2.0, 'price_per_kg', 7000, 'fragrance', '', 'clothing_notes', '', 'subtotal', 14000,
            'detergent', 0, 'discount', 0, 'promo_code', '', 'payment_method', 'QRIS', 'total', 14000
        )
    )
$$;

set local role anon;
do $$
begin
    begin
        perform count(*) from public.orders;
        raise exception 'Anonymous read was allowed';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.maxwash_mutate('CHECKOUT', '{}'::jsonb);
        raise exception 'Anonymous write was allowed';
    exception when insufficient_privilege then null;
    end;
end;
$$;

set local role authenticated;
select set_config('request.jwt.claim.sub', 'a3000000-0000-4000-8000-000000000001', true);

do $$
declare
    first_order constant uuid := 'a3000000-0000-4000-8000-000000000101';
    first_receipt constant uuid := 'a3000000-0000-4000-8000-000000000201';
    cancel_order constant uuid := 'a3000000-0000-4000-8000-000000000102';
    payload jsonb := pg_temp.checkout_payload(first_order, 'MW-PHASE3-A', first_receipt);
    saved jsonb;
    first_version bigint;
    conflict_constraint text;
begin
    perform pg_temp.assert_true((select count(*) = 1 from public.profiles), 'RLS limits profile reads to the caller');
    perform pg_temp.assert_true((select role = 'CUSTOMER' and full_name = 'Pelanggan A' from public.profiles),
        'signup metadata cannot grant the operator role');
    perform pg_temp.assert_true((select count(*) = 4 from public.services where id in
        ('SVC-001', 'SVC-002', 'SVC-003', 'SVC-004')), 'catalog is available after login');

    payload := jsonb_set(payload, '{order}', payload -> 'order' || '{"status":"COLLECTED","is_legacy":true}'::jsonb);
    saved := public.maxwash_mutate('CHECKOUT', payload);
    perform pg_temp.assert_true(saved ->> 'status' = 'RECEIVED' and not (saved ->> 'is_legacy')::boolean,
        'server assigns initial status and restricts the legacy flag');
    perform pg_temp.assert_true((select id::text = payload ->> 'initial_history_id' from public.order_status_history),
        'initial history UUID matches the client projection');
    perform pg_temp.assert_true((select id::text = payload ->> 'initial_notification_id' from public.notifications),
        'initial notification UUID matches the client projection');
    perform pg_temp.assert_true(public.maxwash_mutate('CHECKOUT', payload) = saved, 'checkout retries return the same row');
    perform pg_temp.assert_true((select count(*) = 1 from public.receipts), 'checkout retries retain one receipt');

    begin
        perform public.maxwash_mutate('CHECKOUT', pg_temp.checkout_payload(
            'a3000000-0000-4000-8000-000000000103', 'MW-PHASE3-ROLLBACK', first_receipt));
        raise exception 'Duplicate receipt UUID was accepted';
    exception when unique_violation then
        get stacked diagnostics conflict_constraint = constraint_name;
        perform pg_temp.assert_true(conflict_constraint = 'receipts_pkey', 'failure occurred after order insert');
    end;
    perform pg_temp.assert_true((select count(*) = 1 from public.orders), 'failed checkout rolled back the order');
    perform pg_temp.assert_true((select count(*) = 1 from public.order_status_history), 'failed checkout rolled back history');
    perform pg_temp.assert_true((select count(*) = 1 from public.notifications), 'failed checkout rolled back notifications');

    begin
        perform public.maxwash_mutate('CHECKOUT', pg_temp.checkout_payload(
            'a3000000-0000-4000-8000-000000000103', 'MW-PHASE3-A', gen_random_uuid()));
        raise exception 'Duplicate order code was accepted';
    exception when unique_violation then
        get stacked diagnostics conflict_constraint = constraint_name;
        perform pg_temp.assert_true(conflict_constraint = 'orders_order_code_key', 'client can identify a code collision');
    end;

    first_version := (saved ->> 'sync_version')::bigint;
    saved := public.maxwash_mutate('EDIT_PICKUP', jsonb_build_object('id', first_order,
        'updated_at', 1700000000010, 'pickup_address', 'Jalan Baru', 'pickup_starts_at', 1700010000000,
        'pickup_ends_at', 1700017200000));
    perform pg_temp.assert_true(saved ->> 'pickup_address' = 'Jalan Baru' and
        (saved ->> 'sync_version')::bigint > first_version, 'a newer edit advances the sync cursor');
    perform pg_temp.assert_true(public.maxwash_mutate('EDIT_PICKUP', jsonb_build_object(
        'id', first_order, 'updated_at', 1700000000010, 'pickup_address', 'Alamat Kembar')) = saved,
        'server wins ties');
    perform pg_temp.assert_true((select customer_address = 'Jalan Awal' from public.receipts), 'edit leaves the snapshot intact');

    perform public.maxwash_mutate('CHECKOUT', pg_temp.checkout_payload(cancel_order, 'MW-PHASE3-C', gen_random_uuid()));
    perform public.maxwash_mutate('EDIT_PICKUP', jsonb_build_object('id', cancel_order, 'updated_at', 1700000000010,
        'pickup_address', 'Jalan Sementara', 'pickup_starts_at', 1700010000000, 'pickup_ends_at', 1700017200000));
    saved := public.maxwash_mutate('CANCEL_ORDER', jsonb_build_object('id', cancel_order, 'updated_at', 1700000000001));
    perform pg_temp.assert_true((saved ->> 'is_deleted')::boolean and (saved ->> 'updated_at')::bigint = 1700000000010,
        'cancellation wins over a newer edit and provides a tombstone');
    perform pg_temp.assert_true(public.maxwash_mutate('CANCEL_ORDER', jsonb_build_object(
        'id', cancel_order, 'updated_at', 1700000000020)) = saved, 'cancel retry keeps the same version');
    perform pg_temp.assert_true(exists (select 1 from public.receipts where order_id = cancel_order),
        'cancelled order keeps its receipt');

    saved := public.maxwash_mutate('UPDATE_PROFILE', jsonb_build_object('full_name', 'Nama Baru', 'phone', '081234567890',
        'address', 'Jalan Profil', 'fragrance', '', 'notes', '', 'notification_enabled', false,
        'updated_at', 1700000000050, 'role', 'OPERATOR', 'email', 'arbitrary@example.test'));
    perform pg_temp.assert_true(saved ->> 'full_name' = 'Nama Baru' and saved ->> 'role' = 'CUSTOMER'
        and saved ->> 'email' = 'phase3-a@example.test', 'update edits profile fields and preserves Auth fields');

    begin
        update public.orders set status = 'COLLECTED' where id = first_order;
        raise exception 'Customer changed status directly';
    exception when insufficient_privilege then null;
    end;
    begin
        update public.receipts set total = 0 where order_id = first_order;
        raise exception 'Customer overwrote a receipt';
    exception when insufficient_privilege then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub', 'a3000000-0000-4000-8000-000000000002', true);
do $$
begin
    perform pg_temp.assert_true((select count(*) = 0 from public.orders), 'another customer cannot read orders or tombstones');
    perform pg_temp.assert_true((select count(*) = 0 from public.receipts), 'another customer cannot read receipts');
    perform pg_temp.assert_true((select count(*) = 0 from public.notifications), 'another customer cannot read notifications');
    perform pg_temp.assert_true((select count(*) = 0 from public.order_status_history), 'another customer cannot read histories');
    begin
        perform public.maxwash_mutate('CANCEL_ORDER', '{"id":"a3000000-0000-4000-8000-000000000101","updated_at":1700000000050}');
        raise exception 'Another customer cancelled the order';
    exception when no_data_found then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub', 'a3000000-0000-4000-8000-000000000003', true);
select pg_temp.assert_true((select count(*) = 2 from public.orders where order_code in
    ('MW-PHASE3-A', 'MW-PHASE3-C')), 'operator can read orders');
select pg_temp.assert_true((select count(*) = 0 from public.receipts), 'operator does not receive customer receipts');

reset role;
select set_config('request.jwt.claim.sub', '', true);
do $$
declare
    target_order_id constant uuid := 'a3000000-0000-4000-8000-000000000101';
begin
    begin
        update public.orders set status = 'PROCESSING' where id = target_order_id;
        raise exception 'Dashboard advanced status without pickup';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'PICKUP_REQUIRED_FOR_STATUS', 'status requires pickup');
    end;
    begin
        update public.orders set status = 'FINISHED', picked_up_at = 1700010000000 where id = target_order_id;
        raise exception 'Dashboard skipped a status';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'INVALID_STATUS_TRANSITION', 'status changes must advance one stage');
    end;
    update public.orders set status = 'PROCESSING', picked_up_at = 1700010000000 where id = target_order_id;
    update public.orders set status = 'PROCESSING' where id = target_order_id;
    perform pg_temp.assert_true((select count(*) = 2 from public.notifications n where n.order_id = target_order_id),
        'one initial and one status notification');
    perform pg_temp.assert_true((select count(*) = 2 from public.order_status_history h where h.order_id = target_order_id),
        'one initial and one status history event');
    begin
        update public.receipts r set paid_at = null where r.order_id = target_order_id;
        raise exception 'Dashboard overwrote a receipt';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'RECEIPT_IMMUTABLE', 'receipt update is rejected');
    end;
end;
$$;

set local role authenticated;
select set_config('request.jwt.claim.sub', 'a3000000-0000-4000-8000-000000000001', true);
do $$
declare
    notice_id uuid;
    read_result jsonb;
begin
    begin
        perform public.maxwash_mutate('CANCEL_ORDER', '{"id":"a3000000-0000-4000-8000-000000000101","updated_at":1700000000050}');
        raise exception 'Cancellation after pickup was allowed';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'ORDER_ALREADY_PICKED_UP', 'late cancellation is rejected');
    end;
    begin
        perform public.maxwash_mutate('EDIT_PICKUP', '{"id":"a3000000-0000-4000-8000-000000000101","updated_at":1700000000050}');
        raise exception 'Edit after pickup was allowed';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'ORDER_ALREADY_PICKED_UP', 'late edit is rejected');
    end;
    select id into strict notice_id from public.notifications where type = 'STATUS_CHANGED';
    read_result := public.maxwash_mutate('MARK_NOTIFICATION_READ', jsonb_build_object('id', notice_id));
    perform pg_temp.assert_true((read_result ->> 'is_read')::boolean, 'owner may mark notification read');
    perform pg_temp.assert_true(public.maxwash_mutate('MARK_NOTIFICATION_READ', jsonb_build_object('id', notice_id))
        = read_result, 'repeated read does not advance the sync cursor');
end;
$$;

reset role;
insert into public.orders (id, user_id, order_code, service_id, outlet_id, weight_kg, total, payment_status,
    status, created_at, updated_at, estimated_collection_at, is_legacy)
values ('a3000000-0000-4000-8000-000000000104', 'a3000000-0000-4000-8000-000000000002',
    'MW-PHASE3-LEGACY', 'SVC-001', 'OUT-001', 1, 7000, 'UNKNOWN', 'COLLECTED',
    1600000000000, 1600000000000, 1600086400000, true);

select pg_temp.assert_true(not exists (select 1 from public.notifications
    where order_id = 'a3000000-0000-4000-8000-000000000104'), 'legacy import does not create a checkout notification');

set local role authenticated;
select set_config('request.jwt.claim.sub', 'a3000000-0000-4000-8000-000000000002', true);
do $$
begin
    perform pg_temp.assert_true((select is_legacy and status = 'COLLECTED' from public.orders),
        'owner can read the legacy archive with its original status');
    begin
        perform public.maxwash_mutate('CANCEL_ORDER', '{"id":"a3000000-0000-4000-8000-000000000104","updated_at":1700000000050}');
        raise exception 'Legacy archive was changed from the app';
    exception when check_violation then
        perform pg_temp.assert_true(sqlerrm = 'LEGACY_ORDER_READ_ONLY', 'legacy archive stays read-only');
    end;
end;
$$;

rollback;
select 'MAXWASH Phase 3 SQL checks passed' as result;
