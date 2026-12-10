begin;

insert into auth.users (id, email, raw_user_meta_data) values
    ('a8000000-0000-4000-8000-000000000001', 'phase8-customer@example.test', '{"full_name":"Pelanggan Uji"}'),
    ('a8000000-0000-4000-8000-000000000003', 'phase8-customer-no-orders@example.test', '{}'),
    ('a8000000-0000-4000-8000-000000000002', 'phase8-operator@example.test', '{}');
update public.profiles set role = 'OPERATOR' where id = 'a8000000-0000-4000-8000-000000000002';

insert into public.orders (id, user_id, order_code, service_id, outlet_id, weight_kg, total, payment_status,
    created_at, updated_at, estimated_collection_at, is_deleted, is_legacy)
values
    ('a8000000-0000-4000-8000-000000000101', 'a8000000-0000-4000-8000-000000000001', 'MW-PHASE8-A',
        'SVC-001', 'OUT-001', 2, 14000, 'UNPAID', 1700000000000, 1700000000000, 1700086400000, false, false),
    ('a8000000-0000-4000-8000-000000000102', 'a8000000-0000-4000-8000-000000000001', 'MW-PHASE8-C',
        'SVC-001', 'OUT-001', 2, 14000, 'PAID', 1700000000000, 1700000000000, 1700086400000, true, false),
    ('a8000000-0000-4000-8000-000000000103', 'a8000000-0000-4000-8000-000000000001', 'MW-PHASE8-L',
        'SVC-001', 'OUT-001', 2, 14000, 'UNKNOWN', 1700000000000, 1700000000000, 1700086400000, true, true),
    ('a8000000-0000-4000-8000-000000000104', 'a8000000-0000-4000-8000-000000000001', 'MW-PHASE8-B',
        'SVC-001', 'OUT-002', 2, 14000, 'UNPAID', 1700000000000, 1700000000000, 1700086400000, false, false);

insert into public.receipts (id, user_id, order_id, number, ordered_at, paid_at, outlet_name, outlet_address,
    customer_name, customer_phone, customer_email, customer_address, service_name, weight_kg, price_per_kg,
    fragrance, clothing_notes, subtotal, detergent, discount, promo_code, payment_method, total, updated_at)
values ('a8000000-0000-4000-8000-000000000201', 'a8000000-0000-4000-8000-000000000001',
    'a8000000-0000-4000-8000-000000000102', 'NT-PHASE8-C', 1700000000000, 1700000000000, 'Outlet Uji', 'Alamat Outlet',
    'Nama di Nota', '081234567890', 'phase8-customer@example.test', 'Alamat Pelanggan', 'Cuci', 2, 7000,
    '', '', 14000, 0, 0, '', 'QRIS', 14000, 1700000000000);

set local role anon;
do $$ begin
    begin
        perform public.maxwash_operator_order_details('a8000000-0000-4000-8000-000000000102');
        raise exception 'Unauthenticated history details were allowed';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.maxwash_operator_summary();
        raise exception 'Unauthenticated summary was allowed';
    exception when insufficient_privilege then null;
    end;
    begin
        perform public.maxwash_operator_orders(0);
        raise exception 'Unauthenticated queue was allowed';
    exception when insufficient_privilege then null;
    end;
end $$;

set local role authenticated;
select set_config('request.jwt.claim.sub', 'a8000000-0000-4000-8000-000000000001', true);
do $$ begin
    begin
        perform public.maxwash_operator_order_details('a8000000-0000-4000-8000-000000000102');
        raise exception 'Customer could access the operator history details';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
    begin
        perform public.maxwash_operator_summary();
        raise exception 'Customer could access the operator summary';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
    begin
        perform public.maxwash_operator_orders(0);
        raise exception 'Customer could access the operator queue';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
    begin
        perform public.maxwash_advance_order('a8000000-0000-4000-8000-000000000101', 'RECEIVED');
        raise exception 'Customer could advance their own order';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
end $$;

select set_config('request.jwt.claim.sub', 'a8000000-0000-4000-8000-000000000002', true);
do $$
declare
    target_id constant uuid := 'a8000000-0000-4000-8000-000000000101';
    cancelled_id constant uuid := 'a8000000-0000-4000-8000-000000000102';
    cache jsonb := public.maxwash_operator_orders(0);
    summary jsonb := public.maxwash_operator_summary();
    first_change jsonb;
    latest jsonb;
    status_before public.laundry_status;
begin
    if summary <> '{"total_customers":2,"outlets":[{"name":"MAXWASH Bintaro Sektor 7","transactions":1},{"name":"MAXWASH Senopati","transactions":1}]}'::jsonb then
        raise exception 'Unexpected customer and outlet totals: %', summary;
    end if;
    if jsonb_array_length(cache) <> 3 then raise exception 'Operator scope does not match operational orders'; end if;
    if not exists (select 1 from jsonb_array_elements(cache) item where item ->> 'order_code' = 'MW-PHASE8-C'
        and item ->> 'is_deleted' = 'true') then raise exception 'Cancellation missing from the queue'; end if;
    if exists (select 1 from jsonb_array_elements(cache) item where item ?| array['user_id', 'pickup_address', 'total', 'customer_name']) then
        raise exception 'Operator cache includes fields beyond the operational summary';
    end if;
    if public.maxwash_operator_order_details(cancelled_id) is distinct from '{
        "customer_name":"Nama di Nota", "total":14000, "service_name":"Cuci", "weight_kg":2, "payment_status":"PAID"
    }'::jsonb then
        raise exception 'Cancelled order details must use receipt names and the recorded order weight, total and payment';
    end if;
    begin
        perform public.maxwash_operator_order_details('a8000000-0000-4000-8000-000000000103');
        raise exception 'Operator could access private archive details';
    exception when no_data_found then
        if sqlerrm <> 'ORDER_NOT_FOUND' then raise; end if;
    end;

    first_change := public.maxwash_advance_order(target_id, 'RECEIVED');
    if first_change ->> 'status' <> 'PROCESSING' or first_change ->> 'picked_up_at' is null then
        raise exception 'Pickup and processing must be recorded together';
    end if;
    if public.maxwash_advance_order(target_id, 'RECEIVED') <> first_change then
        raise exception 'Retry changed the order a second time';
    end if;
    if (select count(*) from public.order_status_history where order_id = target_id) <> 2 then
        raise exception 'Duplicate status history';
    end if;
    if not exists (select 1 from public.order_status_history h where h.order_id = target_id
        and h.status = 'PROCESSING' and h.updated_by = auth.uid()) then raise exception 'Operator was not recorded in the history'; end if;
    if jsonb_array_length(public.maxwash_operator_orders((first_change ->> 'sync_version')::bigint)) <> 0 then
        raise exception 'Incremental queue replayed a consumed version';
    end if;

    latest := public.maxwash_advance_order(target_id, 'PROCESSING');
    if latest ->> 'status' <> 'FINISHED' then raise exception 'Second transition is incorrect'; end if;
    begin
        perform public.maxwash_operator_order_details(target_id);
        raise exception 'Order awaiting packing was included in history details';
    exception when no_data_found then
        if sqlerrm <> 'ORDER_NOT_FOUND' then raise; end if;
    end;
    begin
        perform public.maxwash_advance_order(target_id, 'RECEIVED');
        raise exception 'Out-of-date Operator advanced the order';
    exception when check_violation then
        if sqlerrm <> 'ORDER_STATUS_CHANGED' then raise; end if;
    end;
    begin
        perform public.maxwash_advance_order('a8000000-0000-4000-8000-000000000102', 'RECEIVED');
        raise exception 'Operator advanced a cancelled order';
    exception when check_violation then
        if sqlerrm <> 'ORDER_CANCELLED' then raise; end if;
    end;
    begin
        perform public.maxwash_advance_order('a8000000-0000-4000-8000-000000000103', 'RECEIVED');
        raise exception 'Operator advanced a private archive';
    exception when no_data_found then
        if sqlerrm <> 'ORDER_NOT_FOUND' then raise; end if;
    end;
    foreach status_before in array array['FINISHED', 'PACKED', 'READY']::public.laundry_status[] loop
        latest := public.maxwash_advance_order(target_id, status_before);
    end loop;
    if latest ->> 'status' <> 'COLLECTED' then raise exception 'Order never reached its final status'; end if;
    if public.maxwash_operator_order_details(target_id) is distinct from '{
        "customer_name":"Pelanggan Uji", "total":14000, "service_name":"Wash & Fold", "weight_kg":2, "payment_status":"UNPAID"
    }'::jsonb then
        raise exception 'Collected order details must use the profile and service names when no receipt exists';
    end if;
    begin
        perform public.maxwash_advance_order(target_id, 'COLLECTED');
        raise exception 'Final status advanced';
    exception when check_violation then
        if sqlerrm <> 'ORDER_STATUS_FINAL' then raise; end if;
    end;
end $$;

select set_config('request.jwt.claim.sub', 'a8000000-0000-4000-8000-000000000001', true);
do $$ begin
    if (select count(*) from public.notifications where order_id = 'a8000000-0000-4000-8000-000000000101'
        and type = 'STATUS_CHANGED') <> 5 then raise exception 'Expected exactly one notice per confirmed stage'; end if;
end $$;

reset role;
update public.profiles set role = 'CUSTOMER' where id = 'a8000000-0000-4000-8000-000000000002';
set local role authenticated;
select set_config('request.jwt.claim.sub', 'a8000000-0000-4000-8000-000000000002', true);
do $$ begin
    begin
        perform public.maxwash_operator_summary();
        raise exception 'A revoked Operator retained summary access';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
    begin
        perform public.maxwash_operator_orders(0);
        raise exception 'A revoked Operator retained access';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
    begin
        perform public.maxwash_advance_order('a8000000-0000-4000-8000-000000000101', 'READY');
        raise exception 'A revoked Operator retained write access';
    exception when insufficient_privilege then
        if sqlerrm <> 'OPERATOR_REQUIRED' then raise; end if;
    end;
end $$;

select 'MAXWASH Phase 8 operator checks passed' as result;
rollback;
