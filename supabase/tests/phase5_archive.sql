-- Run after both MAXWASH migrations in a development project. Fixtures are rolled back.
begin;
insert into auth.users (id, email, raw_user_meta_data) values
    ('a5000000-0000-4000-8000-000000000001', 'phase5-owner@example.test', '{"full_name":"Pemilik Arsip"}'),
    ('a5000000-0000-4000-8000-000000000002', 'phase5-other@example.test', '{}'),
    ('a5000000-0000-4000-8000-000000000003', 'phase5-operator@example.test', '{}');
update public.profiles set role = 'OPERATOR' where id = 'a5000000-0000-4000-8000-000000000003';

set local role authenticated;
select set_config('request.jwt.claim.sub', 'a5000000-0000-4000-8000-000000000001', true);

do $$
declare
    order_uuid constant uuid := 'a5000000-0000-4000-8000-000000000101';
    event_uuid constant uuid := 'a5000000-0000-4000-8000-000000000102';
    notice_uuid constant uuid := 'a5000000-0000-4000-8000-000000000103';
    payload jsonb := jsonb_build_object(
        'order', jsonb_build_object('id', order_uuid, 'user_id', auth.uid(), 'order_code', 'MW-PHASE5-ARCHIVE',
            'service_id', 'SVC-001', 'outlet_id', 'OUT-001', 'weight_kg', 2, 'total', 14000, 'status', 'COLLECTED',
            'payment_status', 'UNKNOWN', 'created_at', 1600000000000, 'updated_at', 1600086400000,
            'estimated_collection_at', 1600086400000),
        'receipt', null,
        'history', jsonb_build_array(jsonb_build_object('id', event_uuid, 'user_id', auth.uid(),
            'order_id', order_uuid, 'status', 'COLLECTED', 'occurred_at', 1600086400000, 'updated_at', 1600086400000)),
        'notifications', jsonb_build_array(jsonb_build_object('id', notice_uuid, 'user_id', auth.uid(),
            'order_id', order_uuid, 'status_history_id', event_uuid, 'title', 'Riwayat lama', 'message', 'Catatan lama',
            'created_at', 1600086400000, 'updated_at', 1600086400000, 'is_read', true))
    );
    stored jsonb;
begin
    stored := public.maxwash_import_legacy(payload);
    if not (stored ->> 'is_legacy')::boolean or stored ->> 'status' <> 'COLLECTED' then
        raise exception 'Archive metadata or original status was lost';
    end if;
    if public.maxwash_import_legacy(payload) is distinct from stored then raise exception 'Retry changed the archive'; end if;
    if (select count(*) from public.order_status_history where order_id = order_uuid) <> 1 then
        raise exception 'Archive history was duplicated';
    end if;
    if (select count(*) from public.notifications where order_id = order_uuid and type = 'LEGACY' and is_read) <> 1 then
        raise exception 'Archive notification changed';
    end if;
    if exists (select 1 from public.receipts where order_id = order_uuid) then raise exception 'A receipt was fabricated'; end if;
    begin
        perform public.maxwash_mutate('CANCEL_ORDER', jsonb_build_object('id', order_uuid, 'updated_at', 1600086400000));
        raise exception 'Archive was mutable';
    exception when check_violation then
        if sqlerrm <> 'LEGACY_ORDER_READ_ONLY' then raise; end if;
    end;
end;
$$;

select set_config('request.jwt.claim.sub', 'a5000000-0000-4000-8000-000000000002', true);
do $$
begin
    if exists (select 1 from public.orders where order_code = 'MW-PHASE5-ARCHIVE') then raise exception 'Archive crossed accounts'; end if;
    begin
        perform public.maxwash_import_legacy(jsonb_build_object('order',
            jsonb_build_object('id', 'a5000000-0000-4000-8000-000000000101', 'user_id', auth.uid())));
        raise exception 'Archive UUID from another account was accepted';
    exception when no_data_found then null;
    end;
end;
$$;

select set_config('request.jwt.claim.sub', 'a5000000-0000-4000-8000-000000000003', true);
do $$
begin
    if exists (select 1 from public.orders where order_code = 'MW-PHASE5-ARCHIVE')
       or exists (select 1 from public.order_status_history where id = 'a5000000-0000-4000-8000-000000000102') then
        raise exception 'Operator can see a private archive';
    end if;
end;
$$;

rollback;
select 'MAXWASH Phase 5 archive checks passed' as result;
