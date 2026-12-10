-- 1) Notifications in the user's language (English / French), naming who did it
-- 2) Product views / contact taps for Business Insights
-- 3) Admin AI usage report
-- 4) Weekly business summary notification for sellers (Monday 07:00 UTC; pushed like any notification)

-- ===== 1. Language =====
alter table public.profiles add column if not exists preferred_language text not null default 'en';

create or replace function public.user_lang(p_user uuid)
returns text
language sql
stable
security definer
set search_path = public
as $$
  select case when lower(coalesce((select preferred_language from public.profiles where id = p_user), 'en')) = 'fr' then 'fr' else 'en' end;
$$;

create or replace function public.display_name_of(p_user uuid)
returns text
language sql
stable
security definer
set search_path = public
as $$
  select coalesce(nullif(trim(full_name), ''), nullif(trim(username), ''), 'Someone') from public.profiles where id = p_user;
$$;

create or replace function public.notify_on_post_reaction()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  post_owner uuid;
  who text;
  lang text;
  is_applause boolean := tg_table_name = 'post_applause';
begin
  select user_id into post_owner from public.posts where id = new.post_id;
  if post_owner is null or post_owner = new.user_id then
    return new;
  end if;
  who := coalesce(public.display_name_of(new.user_id), 'Someone');
  lang := public.user_lang(post_owner);
  if lang = 'fr' then
    insert into public.notifications (user_id, title, message) values (
      post_owner,
      case when is_applause then 'Nouvel applaudissement' else 'Nouvelle réaction' end,
      case when is_applause then who || ' a applaudi votre Echo' else who || ' a réagi à votre Echo' end
    );
  else
    insert into public.notifications (user_id, title, message) values (
      post_owner,
      case when is_applause then 'New applause' else 'New reaction' end,
      case when is_applause then who || ' applauded your Echo' else who || ' reacted to your Echo' end
    );
  end if;
  return new;
end;
$$;

create or replace function public.notify_on_post_comment()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  post_owner uuid;
  who text;
  body text;
begin
  select user_id into post_owner from public.posts where id = new.post_id;
  if post_owner is null or post_owner is not distinct from new.user_id then
    return new;
  end if;
  who := coalesce(public.display_name_of(new.user_id), 'Someone');
  body := left(coalesce(new.text, ''), 100);
  if public.user_lang(post_owner) = 'fr' then
    insert into public.notifications (user_id, title, message)
    values (post_owner, who || ' a commenté votre Echo', coalesce(nullif(body, ''), 'Nouveau commentaire'));
  else
    insert into public.notifications (user_id, title, message)
    values (post_owner, who || ' commented on your Echo', coalesce(nullif(body, ''), 'New comment'));
  end if;
  return new;
end;
$$;

create or replace function public.notify_on_pulse_like()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  pulse_owner uuid;
  who text;
begin
  select user_id into pulse_owner from public.pulses where id = new.pulse_id;
  if pulse_owner is null or pulse_owner = new.user_id then
    return new;
  end if;
  who := coalesce(public.display_name_of(new.user_id), 'Someone');
  if public.user_lang(pulse_owner) = 'fr' then
    insert into public.notifications (user_id, title, message) values (pulse_owner, 'Nouveau j''aime sur votre Pulse', who || ' a aimé votre Pulse');
  else
    insert into public.notifications (user_id, title, message) values (pulse_owner, 'New like on your Pulse', who || ' liked your Pulse');
  end if;
  return new;
end;
$$;

create or replace function public.notify_on_badge_award()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  label_en text;
  label_fr text;
begin
  if new.badge is not null and new.badge is distinct from old.badge then
    label_en := case lower(new.badge) when 'verified' then 'Verified' when 'seller' then 'Trusted Seller' when 'creator' then 'Top Creator' when 'vip' then 'EyeField VIP' else initcap(new.badge) end;
    label_fr := case lower(new.badge) when 'verified' then 'Vérifié' when 'seller' then 'Vendeur de confiance' when 'creator' then 'Créateur vedette' when 'vip' then 'EyeField VIP' else initcap(new.badge) end;
    if public.user_lang(new.id) = 'fr' then
      insert into public.notifications (user_id, title, message) values (
        new.id,
        'Vous avez reçu le badge ' || label_fr,
        'Félicitations ! EyeField vous a attribué le badge ' || label_fr || '. Il apparaît maintenant à côté de votre nom sur votre profil.'
      );
    else
      insert into public.notifications (user_id, title, message) values (
        new.id,
        'You received the ' || label_en || ' badge',
        'Congratulations! EyeField gave you the ' || label_en || ' badge. It now shows next to your name on your profile.'
      );
    end if;
  end if;
  return new;
end;
$$;

-- ===== 2. Product events (views, contact taps) =====
create table if not exists public.product_events (
  id bigint generated always as identity primary key,
  product_id uuid not null references public.products(id) on delete cascade,
  seller_id uuid not null,
  viewer_id uuid,
  event text not null check (event in ('view', 'contact', 'share', 'save')),
  created_at timestamptz not null default now()
);
create index if not exists product_events_seller_time_idx on public.product_events (seller_id, created_at desc);
create index if not exists product_events_product_idx on public.product_events (product_id, event, created_at desc);
alter table public.product_events enable row level security;
-- No direct access: written through record_product_event, read through product_event_stats.

create or replace function public.record_product_event(p_product uuid, p_event text)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  seller uuid;
begin
  if p_event not in ('view', 'contact', 'share', 'save') then
    return;
  end if;
  select seller_id into seller from public.products where id = p_product;
  if seller is null or seller = auth.uid() then
    return; -- unknown product, or the seller looking at their own listing
  end if;
  -- One view per person per product per hour (refreshing the page doesn't inflate it)
  if p_event = 'view' and auth.uid() is not null and exists (
    select 1 from public.product_events
    where product_id = p_product and viewer_id = auth.uid() and event = 'view' and created_at > now() - interval '1 hour'
  ) then
    return;
  end if;
  insert into public.product_events (product_id, seller_id, viewer_id, event) values (p_product, seller, auth.uid(), p_event);
end;
$$;
revoke all on function public.record_product_event(uuid, text) from public, anon;
grant execute on function public.record_product_event(uuid, text) to authenticated;

-- The signed-in seller's numbers per product over the last p_days days
create or replace function public.product_event_stats(p_days integer default 30)
returns table (product_id uuid, views bigint, unique_viewers bigint, contacts bigint, shares bigint, saves bigint)
language sql
stable
security definer
set search_path = public
as $$
  select e.product_id,
    count(*) filter (where e.event = 'view'),
    count(distinct e.viewer_id) filter (where e.event = 'view'),
    count(*) filter (where e.event = 'contact'),
    count(*) filter (where e.event = 'share'),
    count(*) filter (where e.event = 'save')
  from public.product_events e
  where e.seller_id = auth.uid() and e.created_at > now() - make_interval(days => greatest(1, least(p_days, 365)))
  group by e.product_id;
$$;
revoke all on function public.product_event_stats(integer) from public, anon;
grant execute on function public.product_event_stats(integer) to authenticated;

-- ===== 3. Admin AI usage =====
create or replace function public.admin_ai_usage(p_days integer default 30)
returns table (user_id uuid, name text, username text, requests bigint, active_days bigint, last_day date)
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
    select u.user_id, p.full_name, p.username, sum(u.requests)::bigint, count(*)::bigint, max(u.day)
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

-- ===== 4. Weekly business summary =====
create or replace function public.send_weekly_business_summaries()
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  r record;
  sent integer := 0;
begin
  for r in
    select s.seller_id,
      (select count(*) from public.product_events e where e.seller_id = s.seller_id and e.event = 'view' and e.created_at > now() - interval '7 days') as views,
      (select count(*) from public.product_events e where e.seller_id = s.seller_id and e.event = 'contact' and e.created_at > now() - interval '7 days') as contacts,
      (select count(*) from public.product_likes l join public.products p on p.id = l.product_id where p.seller_id = s.seller_id and l.created_at > now() - interval '7 days') as likes,
      (select count(*) from public.product_reviews rv join public.products p on p.id = rv.product_id where p.seller_id = s.seller_id and rv.created_at > now() - interval '7 days') as reviews
    from (select distinct seller_id from public.products where seller_id is not null) s
  loop
    if public.user_lang(r.seller_id) = 'fr' then
      insert into public.notifications (user_id, title, message) values (
        r.seller_id,
        'Votre semaine sur Cascadea',
        r.views || ' vues, ' || r.contacts || ' contacts, ' || r.likes || ' j''aime et ' || r.reviews || ' avis cette semaine. Ouvrez l''analyse de votre activité pour les conseils d''Endocard.'
      );
    else
      insert into public.notifications (user_id, title, message) values (
        r.seller_id,
        'Your week on Cascadea',
        r.views || ' views, ' || r.contacts || ' contacts, ' || r.likes || ' likes and ' || r.reviews || ' reviews this week. Open Business insights for Endocard''s tips.'
      );
    end if;
    sent := sent + 1;
  end loop;
  return sent;
end;
$$;
revoke all on function public.send_weekly_business_summaries() from public, anon, authenticated;

select cron.unschedule('eyefield_weekly_business_summary')
where exists (select 1 from cron.job where jobname = 'eyefield_weekly_business_summary');
select cron.schedule('eyefield_weekly_business_summary', '0 7 * * 1', 'select public.send_weekly_business_summaries()');

-- Correct singular / plural in the weekly summary ("1 like", "2 likes")
create or replace function public.count_words(n bigint, one_word text, many_word text)
returns text language sql immutable as $$ select n || ' ' || case when n = 1 then one_word else many_word end $$;

create or replace function public.send_weekly_business_summaries()
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  r record;
  sent integer := 0;
begin
  for r in
    select s.seller_id,
      (select count(*) from public.product_events e where e.seller_id = s.seller_id and e.event = 'view' and e.created_at > now() - interval '7 days') as views,
      (select count(*) from public.product_events e where e.seller_id = s.seller_id and e.event = 'contact' and e.created_at > now() - interval '7 days') as contacts,
      (select count(*) from public.product_likes l join public.products p on p.id = l.product_id where p.seller_id = s.seller_id and l.created_at > now() - interval '7 days') as likes,
      (select count(*) from public.product_reviews rv join public.products p on p.id = rv.product_id where p.seller_id = s.seller_id and rv.created_at > now() - interval '7 days') as reviews
    from (select distinct seller_id from public.products where seller_id is not null) s
  loop
    if public.user_lang(r.seller_id) = 'fr' then
      insert into public.notifications (user_id, title, message) values (
        r.seller_id,
        'Votre semaine sur Cascadea',
        public.count_words(r.views, 'vue', 'vues') || ', ' || public.count_words(r.contacts, 'contact', 'contacts') || ', ' ||
          public.count_words(r.likes, 'j''aime', 'j''aime') || ' et ' || public.count_words(r.reviews, 'avis', 'avis') ||
          ' cette semaine. Ouvrez l''analyse de votre activité pour les conseils d''Endocard.'
      );
    else
      insert into public.notifications (user_id, title, message) values (
        r.seller_id,
        'Your week on Cascadea',
        public.count_words(r.views, 'view', 'views') || ', ' || public.count_words(r.contacts, 'contact', 'contacts') || ', ' ||
          public.count_words(r.likes, 'like', 'likes') || ' and ' || public.count_words(r.reviews, 'review', 'reviews') ||
          ' this week. Open Business insights for Endocard''s tips.'
      );
    end if;
    sent := sent + 1;
  end loop;
  return sent;
end;
$$;
revoke all on function public.send_weekly_business_summaries() from public, anon, authenticated;
