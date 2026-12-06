begin;

-- The Android operator cache only needs operational fields from non-archived orders.
create view maxwash_private.operator_order_rows as
    select id, order_code, service_id, outlet_id, status, created_at, pickup_starts_at, pickup_ends_at,
           picked_up_at, is_deleted, sync_version
    from public.orders
    where not is_legacy;

create function maxwash_private.require_operator() returns void
language plpgsql stable set search_path = ''
as $$
begin
    if not maxwash_private.is_operator() then
        raise exception 'OPERATOR_REQUIRED' using errcode = '42501';
    end if;
end;
$$;

create function maxwash_private.operator_orders(after_version bigint) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
begin
    perform maxwash_private.require_operator();
    return (
        select coalesce(jsonb_agg(to_jsonb(page) order by page.sync_version), '[]'::jsonb)
        from (
            select * from maxwash_private.operator_order_rows
            where sync_version > after_version
            order by sync_version
            limit 100
        ) as page
    );
end;
$$;

create function maxwash_private.advance_order(order_id uuid, expected_status public.laundry_status) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    saved public.orders;
    next_status public.laundry_status;
begin
    perform pg_catalog.pg_advisory_xact_lock(570, 3);
    perform maxwash_private.require_operator();
    select * into saved from public.orders where id = order_id and not is_legacy for update;
    if not found then
        raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
    end if;
    if saved.is_deleted then
        raise exception 'ORDER_CANCELLED' using errcode = '23514';
    end if;

    next_status := (case expected_status
        when 'RECEIVED' then 'PROCESSING'
        when 'PROCESSING' then 'FINISHED'
        when 'FINISHED' then 'PACKED'
        when 'PACKED' then 'READY'
        when 'READY' then 'COLLECTED'
        else null end)::public.laundry_status;
    if next_status is null then
        raise exception 'ORDER_STATUS_FINAL' using errcode = '23514';
    end if;
    if saved.status = expected_status then
        update public.orders
        set status = next_status,
            picked_up_at = coalesce(saved.picked_up_at, greatest(saved.created_at, maxwash_private.epoch_ms()))
        where id = saved.id;
    elsif saved.status <> next_status then
        raise exception 'ORDER_STATUS_CHANGED' using errcode = '23514';
    end if;
    -- A retry for the same source status returns the existing next stage without adding an event.
    return (select to_jsonb(item) from maxwash_private.operator_order_rows as item where item.id = saved.id);
end;
$$;

create function public.maxwash_operator_orders(p_after_version bigint) returns jsonb
language sql stable security invoker set search_path = ''
as $$ select maxwash_private.operator_orders(p_after_version) $$;

create function public.maxwash_advance_order(p_order_id uuid, p_expected_status public.laundry_status) returns jsonb
language sql security invoker set search_path = ''
as $$ select maxwash_private.advance_order(p_order_id, p_expected_status) $$;

revoke all on maxwash_private.operator_order_rows from public, anon, authenticated;
revoke all on function maxwash_private.require_operator(), maxwash_private.operator_orders(bigint),
    maxwash_private.advance_order(uuid, public.laundry_status), public.maxwash_operator_orders(bigint),
    public.maxwash_advance_order(uuid, public.laundry_status) from public, anon, authenticated;
grant execute on function maxwash_private.operator_orders(bigint), maxwash_private.advance_order(uuid, public.laundry_status),
    public.maxwash_operator_orders(bigint), public.maxwash_advance_order(uuid, public.laundry_status) to authenticated;

commit;
