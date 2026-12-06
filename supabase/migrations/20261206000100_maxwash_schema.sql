begin;

create schema maxwash_private;
revoke all on schema maxwash_private from public, anon, authenticated;
grant usage on schema maxwash_private to authenticated;

create type public.maxwash_role as enum ('CUSTOMER', 'OPERATOR');
create type public.laundry_status as enum ('RECEIVED', 'PROCESSING', 'FINISHED', 'PACKED', 'READY', 'COLLECTED');
create type public.laundry_payment_status as enum ('UNKNOWN', 'UNPAID', 'PAID');

create sequence maxwash_private.sync_version;

create table public.outlets (
    id text primary key,
    name text not null,
    address text not null,
    distance_km double precision not null check (distance_km >= 0),
    opening_hours text not null,
    is_active boolean not null default true,
    server_updated_at timestamptz not null,
    sync_version bigint not null
);

create table public.services (
    id text primary key,
    name text not null,
    price_per_kg integer not null check (price_per_kg >= 0),
    turnaround_hours integer not null check (turnaround_hours > 0),
    is_active boolean not null default true,
    server_updated_at timestamptz not null,
    sync_version bigint not null
);

create table public.fragrances (
    name text primary key,
    position integer not null check (position >= 0),
    is_active boolean not null default true,
    server_updated_at timestamptz not null,
    sync_version bigint not null
);

create table public.promotions (
    id text primary key,
    title text not null,
    message text not null,
    is_active boolean not null default true,
    server_updated_at timestamptz not null,
    sync_version bigint not null
);

create table public.profiles (
    id uuid primary key references auth.users (id) on delete cascade,
    role public.maxwash_role not null default 'CUSTOMER',
    full_name text not null default '',
    phone text not null default '',
    email text not null default '',
    address text not null default '',
    fragrance text not null default '',
    notes text not null default '',
    notification_enabled boolean not null default true,
    outlet_id text references public.outlets (id),
    updated_at bigint not null default 0 check (updated_at >= 0),
    server_updated_at timestamptz not null,
    sync_version bigint not null
);

create table public.orders (
    id uuid primary key,
    user_id uuid not null references public.profiles (id) on delete cascade,
    order_code text not null constraint orders_order_code_key unique check (length(btrim(order_code)) between 1 and 64),
    service_id text not null references public.services (id),
    outlet_id text not null references public.outlets (id),
    weight_kg numeric not null check (weight_kg > 0 and weight_kg <= 100),
    total integer not null check (total >= 0),
    payment_status public.laundry_payment_status not null,
    status public.laundry_status not null default 'RECEIVED',
    created_at bigint not null check (created_at > 0),
    updated_at bigint not null check (updated_at >= created_at),
    estimated_collection_at bigint not null check (estimated_collection_at >= created_at),
    pickup_address text,
    pickup_lat double precision check (pickup_lat between -90 and 90),
    pickup_lng double precision check (pickup_lng between -180 and 180),
    pickup_starts_at bigint,
    pickup_ends_at bigint,
    pickup_notes text,
    clothing_notes text,
    picked_up_at bigint check (picked_up_at >= created_at),
    is_deleted boolean not null default false,
    is_legacy boolean not null default false,
    initial_history_id uuid not null default gen_random_uuid(),
    initial_notification_id uuid not null default gen_random_uuid(),
    server_updated_at timestamptz not null,
    sync_version bigint not null,
    unique (id, user_id),
    check ((pickup_lat is null) = (pickup_lng is null)),
    check ((pickup_starts_at is null) = (pickup_ends_at is null)),
    check (pickup_ends_at > pickup_starts_at)
);

create table public.order_status_history (
    id uuid primary key,
    user_id uuid not null,
    order_id uuid not null,
    previous_status public.laundry_status,
    status public.laundry_status not null,
    updated_by uuid references public.profiles (id) on delete set null,
    occurred_at bigint not null,
    updated_at bigint not null,
    server_updated_at timestamptz not null,
    sync_version bigint not null,
    foreign key (order_id, user_id) references public.orders (id, user_id) on delete cascade,
    unique (order_id, status),
    unique (id, order_id, user_id)
);

create table public.receipts (
    id uuid primary key,
    user_id uuid not null,
    order_id uuid not null unique,
    number text not null check (btrim(number) <> ''),
    ordered_at bigint not null,
    paid_at bigint check (paid_at >= ordered_at),
    outlet_name text not null,
    outlet_address text not null,
    customer_name text not null,
    customer_phone text not null,
    customer_email text not null,
    customer_address text not null,
    service_name text not null,
    weight_kg numeric not null check (weight_kg > 0 and weight_kg <= 100),
    price_per_kg integer not null check (price_per_kg >= 0),
    fragrance text not null,
    clothing_notes text not null,
    subtotal integer not null check (subtotal >= 0),
    detergent integer not null check (detergent >= 0),
    discount integer not null check (discount >= 0),
    promo_code text not null,
    payment_method text not null check (payment_method in ('QRIS', 'VIRTUAL_ACCOUNT', 'AT_OUTLET')),
    total integer not null check (total >= 0 and total::bigint = subtotal::bigint + detergent - discount),
    updated_at bigint not null,
    server_updated_at timestamptz not null,
    sync_version bigint not null,
    foreign key (order_id, user_id) references public.orders (id, user_id) on delete cascade
);

create table public.notifications (
    id uuid primary key,
    user_id uuid not null,
    order_id uuid not null,
    status_history_id uuid,
    type text not null check (type in ('ORDER_CREATED', 'STATUS_CHANGED', 'LEGACY')),
    title text not null,
    message text not null,
    created_at bigint not null,
    updated_at bigint not null,
    is_read boolean not null default false,
    server_updated_at timestamptz not null,
    sync_version bigint not null,
    foreign key (order_id, user_id) references public.orders (id, user_id) on delete cascade,
    foreign key (status_history_id, order_id, user_id)
        references public.order_status_history (id, order_id, user_id) on delete cascade,
    unique (order_id, status_history_id),
    check (type = 'LEGACY' or status_history_id is not null)
);

create function maxwash_private.epoch_ms() returns bigint
language sql volatile set search_path = ''
as $$ select (extract(epoch from pg_catalog.clock_timestamp()) * 1000)::bigint $$;

-- Take the same lock before row locks on every published write. Sequence allocation then
-- follows commit order, so a paginated pull can advance past every visible sync_version.
create function maxwash_private.lock_sync_write() returns trigger
language plpgsql set search_path = ''
as $$
begin
    perform pg_catalog.pg_advisory_xact_lock(570, 3);
    return null;
end;
$$;

create function maxwash_private.stamp_sync_row() returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    new.server_updated_at := pg_catalog.clock_timestamp();
    new.sync_version := pg_catalog.nextval('maxwash_private.sync_version'::regclass);
    return new;
end;
$$;

do $$
declare
    table_name text;
begin
    foreach table_name in array array['outlets', 'services', 'fragrances', 'promotions',
        'profiles', 'orders', 'order_status_history', 'receipts', 'notifications']
    loop
        execute format('alter table public.%I enable row level security', table_name);
        execute format('revoke all on table public.%I from public, anon, authenticated', table_name);
        execute format('grant select on table public.%I to authenticated', table_name);
        execute format('create index on public.%I (sync_version)', table_name);
        execute format('create trigger lock_sync_write before insert or update or delete on public.%I
            for each statement execute function maxwash_private.lock_sync_write()', table_name);
        execute format('create trigger stamp_sync_row before insert or update on public.%I
            for each row execute function maxwash_private.stamp_sync_row()', table_name);
    end loop;
end;
$$;

create index on public.orders (user_id, sync_version);
create index on public.order_status_history (user_id, sync_version);
create index on public.receipts (user_id, sync_version);
create index on public.notifications (user_id, sync_version);

create function maxwash_private.is_operator() returns boolean
language sql stable security definer set search_path = ''
as $$
    select exists (select 1 from public.profiles where id = (select auth.uid()) and role = 'OPERATOR')
$$;

create policy outlets_read on public.outlets for select to authenticated using (true);
create policy services_read on public.services for select to authenticated using (true);
create policy fragrances_read on public.fragrances for select to authenticated using (true);
create policy promotions_read on public.promotions for select to authenticated using (true);
create policy profile_read on public.profiles for select to authenticated using (id = (select auth.uid()));
create policy order_read on public.orders for select to authenticated
    using (user_id = (select auth.uid()) or (select maxwash_private.is_operator()));
create policy status_history_read on public.order_status_history for select to authenticated
    using (user_id = (select auth.uid()) or (select maxwash_private.is_operator()));
create policy receipt_read on public.receipts for select to authenticated using (user_id = (select auth.uid()));
create policy notification_read on public.notifications for select to authenticated using (user_id = (select auth.uid()));

create function maxwash_private.handle_auth_user() returns trigger
language plpgsql security definer set search_path = ''
as $$
begin
    insert into public.profiles (id, full_name, phone, email)
    values (new.id, left(btrim(coalesce(new.raw_user_meta_data ->> 'full_name', '')), 120),
        left(btrim(coalesce(new.raw_user_meta_data ->> 'phone', '')), 32), coalesce(new.email, ''))
    on conflict (id) do update set email = excluded.email
    where public.profiles.email is distinct from excluded.email;
    return new;
end;
$$;

create trigger maxwash_auth_user_profile after insert or update of email on auth.users
    for each row execute function maxwash_private.handle_auth_user();

insert into public.profiles (id, full_name, phone, email)
select id, left(btrim(coalesce(raw_user_meta_data ->> 'full_name', '')), 120),
    left(btrim(coalesce(raw_user_meta_data ->> 'phone', '')), 32), coalesce(email, '')
from auth.users
on conflict (id) do nothing;

create function maxwash_private.validate_order_change() returns trigger
language plpgsql set search_path = ''
as $$
begin
    if old.is_legacy then
        raise exception 'LEGACY_ORDER_READ_ONLY' using errcode = '23514';
    end if;
    if row(new.id, new.user_id, new.order_code, new.service_id, new.outlet_id, new.created_at,
           new.weight_kg, new.total, new.payment_status, new.initial_history_id, new.initial_notification_id, new.is_legacy)
       is distinct from
       row(old.id, old.user_id, old.order_code, old.service_id, old.outlet_id, old.created_at,
           old.weight_kg, old.total, old.payment_status, old.initial_history_id, old.initial_notification_id, old.is_legacy) then
        raise exception 'ORDER_CHECKOUT_IMMUTABLE' using errcode = '23514';
    end if;

    if old.is_deleted and new is distinct from old then
        raise exception 'ORDER_CANCELLED' using errcode = '23514';
    end if;

    if old.picked_up_at is not null and new.picked_up_at is distinct from old.picked_up_at then
        raise exception 'PICKUP_ALREADY_RECORDED' using errcode = '23514';
    end if;

    if (new.is_deleted is distinct from old.is_deleted or
        row(new.pickup_address, new.pickup_lat, new.pickup_lng, new.pickup_starts_at, new.pickup_ends_at,
            new.pickup_notes, new.clothing_notes) is distinct from
        row(old.pickup_address, old.pickup_lat, old.pickup_lng, old.pickup_starts_at, old.pickup_ends_at,
            old.pickup_notes, old.clothing_notes))
        and (old.status <> 'RECEIVED' or new.picked_up_at is not null or new.status <> 'RECEIVED') then
        raise exception 'ORDER_ALREADY_PICKED_UP' using errcode = '23514';
    end if;

    if new.is_deleted and new.picked_up_at is not null then
        raise exception 'ORDER_ALREADY_PICKED_UP' using errcode = '23514';
    end if;

    if new.status is distinct from old.status then
        if new.picked_up_at is null then
            raise exception 'PICKUP_REQUIRED_FOR_STATUS' using errcode = '23514';
        end if;
        if new.status is distinct from (case old.status
            when 'RECEIVED' then 'PROCESSING'
            when 'PROCESSING' then 'FINISHED'
            when 'FINISHED' then 'PACKED'
            when 'PACKED' then 'READY'
            when 'READY' then 'COLLECTED'
            else null end)::public.laundry_status then
            raise exception 'INVALID_STATUS_TRANSITION' using errcode = '23514';
        end if;
    end if;
    return new;
end;
$$;

create trigger orders_validate_change before update on public.orders
    for each row execute function maxwash_private.validate_order_change();

create function maxwash_private.record_order_status() returns trigger
language plpgsql security definer set search_path = ''
as $$
declare
    event_id uuid := gen_random_uuid();
    notice_id uuid := gen_random_uuid();
    former public.laundry_status;
    event_at bigint := maxwash_private.epoch_ms();
    notice_type text := 'STATUS_CHANGED';
    notice_title text := 'Status Pesanan Diperbarui';
    status_label text;
begin
    if new.is_legacy then return new; end if;
    if tg_op = 'INSERT' then
        event_id := new.initial_history_id;
        notice_id := new.initial_notification_id;
        event_at := new.created_at;
        notice_type := 'ORDER_CREATED';
        notice_title := 'Pesanan Dicatat';
    elsif new.status is not distinct from old.status then
        return new;
    else
        former := old.status;
    end if;

    status_label := case new.status
        when 'RECEIVED' then 'Pesanan Diterima'
        when 'PROCESSING' then 'Sedang Diproses'
        when 'FINISHED' then 'Sudah Selesai'
        when 'PACKED' then 'Sudah Dipacking'
        when 'READY' then 'Siap Diambil'
        when 'COLLECTED' then 'Sudah Diambil'
    end;

    insert into public.order_status_history (id, user_id, order_id, previous_status, status, updated_by, occurred_at, updated_at)
    values (event_id, new.user_id, new.id, former, new.status, auth.uid(), event_at, event_at);

    insert into public.notifications (id, user_id, order_id, status_history_id, type, title, message, created_at, updated_at)
    values (notice_id, new.user_id, new.id, event_id, notice_type, notice_title,
        format('Pesanan %s: %s.', new.order_code, status_label), event_at, event_at);
    return new;
end;
$$;

create trigger orders_record_status after insert or update of status on public.orders
    for each row execute function maxwash_private.record_order_status();

create function maxwash_private.prevent_receipt_update() returns trigger
language plpgsql set search_path = ''
as $$
begin
    raise exception 'RECEIPT_IMMUTABLE' using errcode = '23514';
end;
$$;

create trigger receipts_prevent_update before update on public.receipts
    for each row execute function maxwash_private.prevent_receipt_update();

create function maxwash_private.check_client_time(client_time bigint) returns void
language plpgsql set search_path = ''
as $$
begin
    if client_time is null or client_time < 0 or client_time > maxwash_private.epoch_ms() + 300000 then
        raise exception 'INVALID_CLIENT_TIMESTAMP' using errcode = '22023';
    end if;
end;
$$;

create function maxwash_private.checkout(owner_id uuid, payload jsonb) returns jsonb
language plpgsql set search_path = ''
as $$
declare
    incoming public.orders := jsonb_populate_record(null::public.orders, payload -> 'order');
    snapshot public.receipts := jsonb_populate_record(null::public.receipts, payload -> 'receipt');
    history_id uuid := (payload ->> 'initial_history_id')::uuid;
    notification_id uuid := (payload ->> 'initial_notification_id')::uuid;
    saved public.orders;
begin
    if incoming.id is null or incoming.user_id is distinct from owner_id then
        raise exception 'INVALID_CHECKOUT_OWNER_OR_ID' using errcode = '22023';
    end if;
    select * into saved from public.orders where id = incoming.id;
    if found then
        if saved.user_id <> owner_id then
            raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
        end if;
        return to_jsonb(saved);
    end if;

    perform maxwash_private.check_client_time(incoming.updated_at);
    if nullif(btrim(incoming.pickup_address), '') is null or incoming.pickup_starts_at is null
       or incoming.pickup_ends_at is null or incoming.pickup_starts_at < incoming.created_at then
        raise exception 'PICKUP_DETAILS_REQUIRED' using errcode = '23514';
    end if;
    if history_id is null or notification_id is null or snapshot.id is null
       or snapshot.user_id is distinct from owner_id or snapshot.order_id is distinct from incoming.id
       or snapshot.ordered_at is distinct from incoming.created_at
       or snapshot.total is distinct from incoming.total or snapshot.weight_kg is distinct from incoming.weight_kg
       or snapshot.customer_address is distinct from btrim(incoming.pickup_address)
       -- Room computes the quote from a Double and rounds to whole rupiah.
       or abs(snapshot.subtotal::numeric - snapshot.weight_kg * snapshot.price_per_kg) > 0.500001
       or incoming.payment_status is distinct from (case when snapshot.paid_at is null then 'UNPAID' else 'PAID' end)::public.laundry_payment_status
       or (snapshot.payment_method = 'AT_OUTLET') is distinct from (snapshot.paid_at is null) then
        raise exception 'INVALID_RECEIPT_SNAPSHOT' using errcode = '23514';
    end if;

    insert into public.orders (id, user_id, order_code, service_id, outlet_id, weight_kg, total, payment_status,
        created_at, updated_at, estimated_collection_at, pickup_address, pickup_lat, pickup_lng, pickup_starts_at,
        pickup_ends_at, pickup_notes, clothing_notes, initial_history_id, initial_notification_id)
    values (incoming.id, owner_id, incoming.order_code, incoming.service_id, incoming.outlet_id, incoming.weight_kg,
        incoming.total, incoming.payment_status, incoming.created_at, incoming.updated_at, incoming.estimated_collection_at,
        btrim(incoming.pickup_address), incoming.pickup_lat, incoming.pickup_lng, incoming.pickup_starts_at,
        incoming.pickup_ends_at, incoming.pickup_notes, incoming.clothing_notes, history_id, notification_id)
    returning * into saved;

    insert into public.receipts (id, user_id, order_id, number, ordered_at, paid_at, outlet_name, outlet_address,
        customer_name, customer_phone, customer_email, customer_address, service_name, weight_kg, price_per_kg,
        fragrance, clothing_notes, subtotal, detergent, discount, promo_code, payment_method, total, updated_at)
    values (snapshot.id, owner_id, saved.id, snapshot.number, snapshot.ordered_at, snapshot.paid_at, snapshot.outlet_name,
        snapshot.outlet_address, snapshot.customer_name, snapshot.customer_phone, snapshot.customer_email,
        snapshot.customer_address, snapshot.service_name, snapshot.weight_kg, snapshot.price_per_kg, snapshot.fragrance,
        snapshot.clothing_notes, snapshot.subtotal, snapshot.detergent, snapshot.discount, snapshot.promo_code,
        snapshot.payment_method, snapshot.total, coalesce(snapshot.paid_at, snapshot.ordered_at));
    return to_jsonb(saved);
end;
$$;

create function maxwash_private.change_order(owner_id uuid, payload jsonb, cancel boolean) returns jsonb
language plpgsql set search_path = ''
as $$
declare
    incoming public.orders := jsonb_populate_record(null::public.orders, payload);
    saved public.orders;
begin
    select * into saved from public.orders where id = incoming.id and user_id = owner_id for update;
    if not found then
        raise exception 'ORDER_NOT_FOUND' using errcode = 'P0002';
    end if;
    if saved.is_legacy then
        raise exception 'LEGACY_ORDER_READ_ONLY' using errcode = '23514';
    end if;
    if saved.is_deleted then
        if cancel then return to_jsonb(saved); end if;
        raise exception 'ORDER_CANCELLED' using errcode = '23514';
    end if;
    if saved.picked_up_at is not null or saved.status <> 'RECEIVED' then
        raise exception 'ORDER_ALREADY_PICKED_UP' using errcode = '23514';
    end if;
    perform maxwash_private.check_client_time(incoming.updated_at);

    if cancel then
        -- A cancellation wins over a competing edit even if the edit reached the server first.
        update public.orders set is_deleted = true, updated_at = greatest(saved.updated_at, incoming.updated_at)
        where id = saved.id returning * into saved;
    elsif incoming.updated_at > saved.updated_at then
        if nullif(btrim(incoming.pickup_address), '') is null or incoming.pickup_starts_at is null
            or incoming.pickup_ends_at is null or incoming.pickup_starts_at < saved.created_at then
            raise exception 'PICKUP_DETAILS_REQUIRED' using errcode = '23514';
        end if;
        update public.orders set pickup_address = btrim(incoming.pickup_address), pickup_lat = incoming.pickup_lat,
            pickup_lng = incoming.pickup_lng, pickup_starts_at = incoming.pickup_starts_at,
            pickup_ends_at = incoming.pickup_ends_at, pickup_notes = incoming.pickup_notes,
            clothing_notes = incoming.clothing_notes, updated_at = incoming.updated_at
        where id = saved.id returning * into saved;
    end if;
    return to_jsonb(saved);
end;
$$;

create function maxwash_private.update_profile(owner_id uuid, payload jsonb) returns jsonb
language plpgsql set search_path = ''
as $$
declare
    incoming public.profiles := jsonb_populate_record(null::public.profiles, payload);
    saved public.profiles;
begin
    perform maxwash_private.check_client_time(incoming.updated_at);
    if nullif(btrim(incoming.full_name), '') is null or length(btrim(incoming.full_name)) > 120
        or incoming.phone is null or length(btrim(incoming.phone)) > 32 then
        raise exception 'INVALID_PROFILE' using errcode = '22023';
    end if;
    update public.profiles set full_name = btrim(incoming.full_name), phone = btrim(incoming.phone),
        address = incoming.address, fragrance = incoming.fragrance, notes = incoming.notes,
        notification_enabled = incoming.notification_enabled, outlet_id = incoming.outlet_id, updated_at = incoming.updated_at
    where id = owner_id and updated_at < incoming.updated_at returning * into saved;
    if not found then
        select * into strict saved from public.profiles where id = owner_id;
    end if;
    return to_jsonb(saved);
end;
$$;

create function maxwash_private.mark_notification_read(owner_id uuid, notice_id uuid) returns jsonb
language plpgsql set search_path = ''
as $$
declare
    saved public.notifications;
begin
    update public.notifications set is_read = true, updated_at = maxwash_private.epoch_ms()
    where id = notice_id and user_id = owner_id and not is_read returning * into saved;
    if not found then
        select * into strict saved from public.notifications where id = notice_id and user_id = owner_id;
    end if;
    return to_jsonb(saved);
end;
$$;

create function maxwash_private.mutate(operation text, payload jsonb) returns jsonb
language plpgsql security definer set search_path = ''
as $$
declare
    owner_id uuid := auth.uid();
    account_role public.maxwash_role;
begin
    if owner_id is null then
        raise exception 'AUTH_REQUIRED' using errcode = '42501';
    end if;
    if jsonb_typeof(payload) is distinct from 'object' then
        raise exception 'INVALID_PAYLOAD' using errcode = '22023';
    end if;

    perform pg_catalog.pg_advisory_xact_lock(570, 3);
    select role into strict account_role from public.profiles where id = owner_id;
    if operation in ('CHECKOUT', 'EDIT_PICKUP', 'CANCEL_ORDER') and account_role <> 'CUSTOMER' then
        raise exception 'CUSTOMER_REQUIRED' using errcode = '42501';
    end if;
    case operation
        when 'CHECKOUT' then return maxwash_private.checkout(owner_id, payload);
        when 'EDIT_PICKUP' then return maxwash_private.change_order(owner_id, payload, false);
        when 'CANCEL_ORDER' then return maxwash_private.change_order(owner_id, payload, true);
        when 'UPDATE_PROFILE' then return maxwash_private.update_profile(owner_id, payload);
        when 'MARK_NOTIFICATION_READ' then return maxwash_private.mark_notification_read(owner_id, (payload ->> 'id')::uuid);
        else raise exception 'UNKNOWN_OPERATION' using errcode = '22023';
    end case;
end;
$$;

create function public.maxwash_mutate(p_operation text, p_payload jsonb) returns jsonb
language sql security invoker set search_path = ''
as $$ select maxwash_private.mutate(p_operation, p_payload) $$;

revoke all on all functions in schema maxwash_private from public, anon, authenticated;
revoke all on all sequences in schema maxwash_private from public, anon, authenticated;
revoke all on function public.maxwash_mutate(text, jsonb) from public, anon, authenticated;
grant execute on function maxwash_private.is_operator(), maxwash_private.mutate(text, jsonb) to authenticated;
grant execute on function public.maxwash_mutate(text, jsonb) to authenticated;

insert into public.outlets (id, name, address, distance_km, opening_hours) values
    ('OUT-001', 'MAXWASH Bintaro Sektor 7', 'Jl. Kasuari No. 14, Bintaro, Tangerang Selatan', 1.2, '08:00–21:00'),
    ('OUT-002', 'MAXWASH Senopati', 'Jl. Senopati No. 42, Kebayoran Baru, Jakarta Selatan', 2.5, '08:00–21:00');

insert into public.services (id, name, price_per_kg, turnaround_hours) values
    ('SVC-001', 'Wash & Fold', 7000, 24),
    ('SVC-002', 'Wash & Iron', 10000, 24),
    ('SVC-003', 'Express Laundry', 16000, 4),
    ('SVC-004', 'Iron Only', 6000, 24);

insert into public.fragrances (name, position) values ('Lavender Fresh', 0), ('Ocean Breeze', 1), ('Baby Soft', 2);
insert into public.promotions (id, title, message)
values ('PROMO-001', 'Diskon 25% Cuci Bedcover', 'Hubungi outlet untuk informasi promo dan ketersediaan layanan.');

notify pgrst, 'reload schema';
commit;
