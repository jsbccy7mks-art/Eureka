-- Axon account sync: run this once in Supabase → SQL Editor → New query → Run.
-- Safe to run again (it only creates what's missing).
--
-- Everything a device syncs is one row: a kind (profile, addon, setting, progress, watched,
-- library, playlist, secret…), a key within that kind, and its data. Each account only ever sees
-- its own rows (row level security), and the server stamps every change with a number that only
-- goes up, so a device asks "what changed since number N?".

create sequence if not exists public.sync_rev;

create table if not exists public.sync_items (
  user_id    uuid        not null default auth.uid() references auth.users (id) on delete cascade,
  kind       text        not null check (char_length(kind) between 1 and 32),
  key        text        not null check (char_length(key) between 1 and 512),
  data       jsonb,
  deleted    boolean     not null default false,
  device     text        check (device is null or char_length(device) <= 64),
  rev        bigint      not null default nextval('public.sync_rev'),
  updated_at timestamptz not null default now(),
  primary key (user_id, kind, key),
  constraint sync_items_size check (data is null or pg_column_size(data) < 262144)
);

create index if not exists sync_items_user_rev on public.sync_items (user_id, rev);

-- The server, not the device, decides the owner, the change number and the time.
create or replace function public.sync_items_stamp() returns trigger
language plpgsql
set search_path = ''
as $$
begin
  new.user_id := auth.uid();
  new.rev := nextval('public.sync_rev');
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists sync_items_stamp on public.sync_items;
create trigger sync_items_stamp
  before insert or update on public.sync_items
  for each row execute function public.sync_items_stamp();

alter table public.sync_items enable row level security;

drop policy if exists "own rows: read" on public.sync_items;
drop policy if exists "own rows: add" on public.sync_items;
drop policy if exists "own rows: change" on public.sync_items;
drop policy if exists "own rows: remove" on public.sync_items;

create policy "own rows: read" on public.sync_items
  for select to authenticated using (user_id = (select auth.uid()));
create policy "own rows: add" on public.sync_items
  for insert to authenticated with check (user_id = (select auth.uid()));
create policy "own rows: change" on public.sync_items
  for update to authenticated using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()));
create policy "own rows: remove" on public.sync_items
  for delete to authenticated using (user_id = (select auth.uid()));

-- Signed-out visitors get nothing at all.
revoke all on public.sync_items from anon;
revoke all on sequence public.sync_rev from anon;
grant select, insert, update, delete on public.sync_items to authenticated;
grant usage, select on sequence public.sync_rev to authenticated;
