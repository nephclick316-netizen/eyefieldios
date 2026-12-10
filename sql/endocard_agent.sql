-- Endocard AI agent + Business Insights
--
-- * ai_usage: per-user daily request counter for the endocard-ai Edge Function (cost control).
--   Only the Edge Function (service role) touches it.
-- * business_ai_context: what a seller tells Endocard about their business (goals, customers,
--   costs...) and their latest Business Insights report. Private to its owner.

create table if not exists public.ai_usage (
  user_id uuid not null references public.profiles(id) on delete cascade,
  day date not null default (now() at time zone 'utc')::date,
  requests integer not null default 0,
  primary key (user_id, day)
);
alter table public.ai_usage enable row level security;

-- Counts one request; returns the new count, or -1 when the daily limit is reached.
create or replace function public.ai_usage_bump(p_user uuid, p_limit integer)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  n integer;
begin
  insert into public.ai_usage (user_id, day, requests)
  values (p_user, (now() at time zone 'utc')::date, 1)
  on conflict (user_id, day) do update set requests = public.ai_usage.requests + 1
  returning requests into n;
  if n > p_limit then
    return -1;
  end if;
  return n;
end;
$$;
revoke all on function public.ai_usage_bump(uuid, integer) from public, anon, authenticated;

create table if not exists public.business_ai_context (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  info text not null default '',
  last_report text,
  last_report_at timestamptz,
  updated_at timestamptz not null default now()
);
alter table public.business_ai_context enable row level security;

drop policy if exists "Owner manages business AI context" on public.business_ai_context;
create policy "Owner manages business AI context" on public.business_ai_context
  for all using (auth.uid() = user_id) with check (auth.uid() = user_id);

-- The Admin Dashboard edits a free and a paid model, but these columns never existed, so saving
-- the AI settings failed. endocard-ai reads them to pick the model.
alter table public.api_keys add column if not exists free_model text default 'openrouter/free';
alter table public.api_keys add column if not exists paid_model text;
