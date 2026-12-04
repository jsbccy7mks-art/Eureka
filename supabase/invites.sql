-- Axon sign-up invite codes: run once in Supabase → SQL Editor → New query → Run.
-- Afterwards, new accounts can only be made with a code from this table (the website's sign-up form
-- asks for one). The last line makes a code and shows it in the results below: that's the one to
-- give your family. Each code works 20 times.

create table if not exists public.invites (
  code       text primary key,
  uses_left  int  not null default 20,
  created_at timestamptz not null default now()
);

-- Nobody can read or change codes through the app; only this database (and you, in the dashboard).
alter table public.invites enable row level security;
revoke all on public.invites from anon, authenticated;

create or replace function public.check_invite() returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  given text := upper(trim(coalesce(new.raw_user_meta_data ->> 'invite', '')));
begin
  update public.invites set uses_left = uses_left - 1
    where code = given and uses_left > 0;
  if not found then
    raise exception 'invite code not recognised';
  end if;
  new.raw_user_meta_data := new.raw_user_meta_data - 'invite';
  return new;
end;
$$;

drop trigger if exists check_invite on auth.users;
create trigger check_invite
  before insert on auth.users
  for each row execute function public.check_invite();

-- Your first code.
insert into public.invites (code)
values (upper(substr(md5(random()::text || clock_timestamp()::text), 1, 8)))
returning code as your_invite_code;
