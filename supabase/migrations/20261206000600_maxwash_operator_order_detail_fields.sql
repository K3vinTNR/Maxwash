begin;

create or replace function maxwash_private.operator_order_details(order_id uuid) returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
declare
    details jsonb;
begin
    perform maxwash_private.require_operator();
    select jsonb_build_object(
        'customer_name', coalesce(nullif(btrim(r.customer_name), ''), nullif(btrim(p.full_name), '')),
        'total', o.total,
        'service_name', coalesce(nullif(btrim(r.service_name), ''), s.name),
        'weight_kg', o.weight_kg,
        'payment_status', o.payment_status
    ) into details
    from public.orders as o
    join public.profiles as p on p.id = o.user_id
    join public.services as s on s.id = o.service_id
    left join public.receipts as r on r.order_id = o.id
    where o.id = $1 and not o.is_legacy and (o.is_deleted or o.status = 'COLLECTED');

    if not found then
        raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
    end if;
    return details;
end;
$$;

commit;
