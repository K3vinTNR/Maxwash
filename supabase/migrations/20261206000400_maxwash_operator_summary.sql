begin;

create function maxwash_private.operator_summary() returns jsonb
language plpgsql stable security definer set search_path = ''
as $$
begin
    perform maxwash_private.require_operator();
    return (
        with outlet_totals as (
            select outlet_id, count(*) as transactions
            from public.orders
            where not is_deleted and not is_legacy
            group by outlet_id
        )
        select jsonb_build_object(
            'total_customers', (select count(*) from public.profiles where role = 'CUSTOMER'),
            'outlets', coalesce((
                select jsonb_agg(jsonb_build_object(
                    'name', outlet.name,
                    'transactions', coalesce(totals.transactions, 0)
                ) order by outlet.name, outlet.id)
                from public.outlets as outlet
                left join outlet_totals as totals on totals.outlet_id = outlet.id
                where outlet.is_active or totals.transactions is not null
            ), '[]'::jsonb)
        )
    );
end;
$$;

create function public.maxwash_operator_summary() returns jsonb
language sql stable security invoker set search_path = ''
as $$ select maxwash_private.operator_summary() $$;

revoke all on function maxwash_private.operator_summary(), public.maxwash_operator_summary() from public, anon, authenticated;
grant execute on function maxwash_private.operator_summary(), public.maxwash_operator_summary() to authenticated;

commit;
