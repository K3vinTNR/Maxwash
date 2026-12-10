begin;

create function maxwash_private.operator_order_details(order_id uuid) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    details jsonb;
begin
    perform maxwash_private.require_operator();
    select jsonb_build_object(
        'customer_name', coalesce(nullif(btrim(r.customer_name), ''), nullif(btrim(p.full_name), '')),
        'total', o.total
    ) into details
    from public.orders as o
    join public.profiles as p on p.id = o.user_id
    left join public.receipts as r on r.order_id = o.id
    where o.id = $1 and not o.is_legacy and (o.is_deleted or o.status = 'COLLECTED');

    if not found then
        raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
    end if;
    return details;
end;
$$;

create function public.maxwash_operator_order_details(p_order_id uuid) returns jsonb
language sql stable security invoker set search_path = ''
as $$ select maxwash_private.operator_order_details(p_order_id) $$;

revoke all on function maxwash_private.operator_order_details(uuid), public.maxwash_operator_order_details(uuid)
    from public, anon, authenticated;
grant execute on function maxwash_private.operator_order_details(uuid), public.maxwash_operator_order_details(uuid)
    to authenticated;

commit;
