-- Endocard "Try it on" / "See it in your space" (mobile app)
-- * api_keys.image_model: the OpenRouter model that edits/creates images (set in the Admin Dashboard)
-- * ai_usage.images: images created per user per day (images cost far more than text, so they
--   have their own, lower daily limit, enforced by the endocard-ai Edge Function)

alter table public.api_keys add column if not exists image_model text default 'google/gemini-2.5-flash-image';
alter table public.ai_usage add column if not exists images integer not null default 0;

-- Counts one created image; returns the new count, or -1 when the daily limit is reached.
create or replace function public.ai_image_usage_bump(p_user uuid, p_limit integer)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  n integer;
begin
  insert into public.ai_usage (user_id, day, requests, images)
  values (p_user, (now() at time zone 'utc')::date, 0, 1)
  on conflict (user_id, day) do update set images = public.ai_usage.images + 1
  returning images into n;
  if n > p_limit then
    return -1;
  end if;
  return n;
end;
$$;
revoke all on function public.ai_image_usage_bump(uuid, integer) from public, anon, authenticated;

-- Admin usage report now also shows images
drop function if exists public.admin_ai_usage(integer);
create or replace function public.admin_ai_usage(p_days integer default 30)
returns table (user_id uuid, name text, username text, requests bigint, images bigint, active_days bigint, last_day date)
language plpgsql
stable
security definer
set search_path = public
as $$
begin
  if not public.is_eyefield_admin() then
    raise exception 'admins only';
  end if;
  return query
    select u.user_id, p.full_name, p.username, sum(u.requests)::bigint, sum(u.images)::bigint, count(*)::bigint, max(u.day)
    from public.ai_usage u
    left join public.profiles p on p.id = u.user_id
    where u.day > (now() at time zone 'utc')::date - greatest(1, least(p_days, 365))
    group by u.user_id, p.full_name, p.username
    order by 4 desc
    limit 200;
end;
$$;
revoke all on function public.admin_ai_usage(integer) from public, anon;
grant execute on function public.admin_ai_usage(integer) to authenticated;

-- Sellers can give real dimensions (so "See it in your space" draws the item at its true size)
-- and choose whether their listing offers an Endocard preview:
--   try_on null = automatic (from category / name), 'outfit' = Try it on, 'room' = See it in your space, 'off' = none
alter table public.products add column if not exists dimensions text;
alter table public.products add column if not exists try_on text;
alter table public.products drop constraint if exists products_try_on_check;
alter table public.products add constraint products_try_on_check check (try_on is null or try_on in ('outfit', 'room', 'off'));
