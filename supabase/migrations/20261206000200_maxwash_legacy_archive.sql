begin;

-- An imported order is a private customer archive. It never enters the operational queue.
drop policy order_read on public.orders;
create policy order_read on public.orders for select to authenticated
    using (user_id = (select auth.uid()) or (not is_legacy and (select maxwash_private.is_operator())));
drop policy status_history_read on public.order_status_history;
create policy status_history_read on public.order_status_history for select to authenticated
    using (user_id = (select auth.uid()) or ((select maxwash_private.is_operator()) and exists (
        select 1 from public.orders where id = order_id and not is_legacy
    )));

create function maxwash_private.import_legacy(payload jsonb) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    owner_id uuid := auth.uid();
    incoming public.orders := jsonb_populate_record(null::public.orders, payload -> 'order');
    saved public.orders;
    receipt public.receipts;
    item public.order_status_history;
    notice public.notifications;
begin
    if owner_id is null or not exists (select 1 from public.profiles where id = owner_id and role = 'CUSTOMER') then
        raise exception 'CUSTOMER_REQUIRED' using errcode = '42501';
    end if;
    if incoming.id is null or incoming.user_id is distinct from owner_id then
        raise exception 'INVALID_ARCHIVE_OWNER_OR_ID' using errcode = '22023';
    end if;

    perform pg_catalog.pg_advisory_xact_lock(570, 3);
    select * into saved from public.orders where id = incoming.id;
    if found then
        if saved.user_id <> owner_id or not saved.is_legacy then
            raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
        end if;
        return to_jsonb(saved);
    end if;

    incoming.is_legacy := true;
    incoming.is_deleted := coalesce(incoming.is_deleted, false);
    incoming.initial_history_id := gen_random_uuid();
    incoming.initial_notification_id := gen_random_uuid();
    insert into public.orders select (incoming).* returning * into saved;

    if jsonb_typeof(payload -> 'receipt') = 'object' then
        receipt := jsonb_populate_record(null::public.receipts, payload -> 'receipt');
        if receipt.order_id is distinct from saved.id or receipt.user_id is distinct from owner_id
            or receipt.total is distinct from saved.total or receipt.weight_kg is distinct from saved.weight_kg then
            raise exception 'INVALID_ARCHIVE_RECEIPT' using errcode = '23514';
        end if;
        insert into public.receipts select (receipt).*;
    end if;

    for item in select * from jsonb_populate_recordset(null::public.order_status_history, payload -> 'history')
    loop
        if item.order_id is distinct from saved.id or item.user_id is distinct from owner_id then
            raise exception 'INVALID_ARCHIVE_HISTORY' using errcode = '23514';
        end if;
        item.updated_by := null;
        insert into public.order_status_history select (item).*;
    end loop;

    for notice in select * from jsonb_populate_recordset(null::public.notifications, payload -> 'notifications')
    loop
        if notice.order_id is distinct from saved.id or notice.user_id is distinct from owner_id then
            raise exception 'INVALID_ARCHIVE_NOTIFICATION' using errcode = '23514';
        end if;
        notice.type := 'LEGACY';
        notice.is_read := coalesce(notice.is_read, false);
        insert into public.notifications select (notice).*;
    end loop;
    return to_jsonb(saved);
end;
$$;

create function public.maxwash_import_legacy(p_payload jsonb) returns jsonb
language sql security invoker set search_path = ''
as $$ select maxwash_private.import_legacy(p_payload) $$;

revoke all on function maxwash_private.import_legacy(jsonb) from public, anon, authenticated;
revoke all on function public.maxwash_import_legacy(jsonb) from public, anon, authenticated;
grant execute on function maxwash_private.import_legacy(jsonb), public.maxwash_import_legacy(jsonb) to authenticated;

notify pgrst, 'reload schema';
commit;
