-- Status-bar push for every in-app notification (badges, reactions, comments...) and a notification
-- when an admin awards a badge.
--
-- Flow: a row is inserted into public.notifications -> trg_push_notification calls the Edge
-- Function send-notification-push with only the notification id -> the function reads the row,
-- marks it pushed (pushed_at, at most once) and sends it to the user's phone with FCM.

create extension if not exists pg_net;

alter table public.notifications add column if not exists pushed_at timestamptz;

create or replace function public.push_notification_on_insert()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  begin
    perform net.http_post(
      url := 'https://fzcoljqdtmkgrswwxkyi.supabase.co/functions/v1/send-notification-push',
      headers := jsonb_build_object(
        'Content-Type', 'application/json',
        -- the app's public anon key (already shipped in the app); the function does its own checks
        'Authorization', 'Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZ6Y29sanFkdG1rZ3Jzd3d4a3lpIiwicm9sZSI6ImFub24iLCJpYXQiOjE3ODE1MzU4NzIsImV4cCI6MjA5NzExMTg3Mn0.bMO4poe2Zs_c_zTor5gFf2BFvRIWSKF6j9OtCdFnOdo'
      ),
      body := jsonb_build_object('notification_id', new.id)
    );
  exception when others then
    -- a push problem must never stop the notification from being saved
    raise warning 'push_notification_on_insert: %', sqlerrm;
  end;
  return new;
end;
$$;

drop trigger if exists trg_push_notification on public.notifications;
create trigger trg_push_notification
  after insert on public.notifications
  for each row execute function public.push_notification_on_insert();

-- Badge awarded by an admin -> notification to the user (shows in the Echoes bell and the status bar)
create or replace function public.notify_on_badge_award()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  badge_label text;
begin
  if new.badge is not null and new.badge is distinct from old.badge then
    badge_label := case lower(new.badge)
      when 'verified' then 'Verified'
      when 'seller' then 'Trusted Seller'
      when 'creator' then 'Top Creator'
      when 'vip' then 'EyeField VIP'
      else initcap(new.badge)
    end;
    insert into public.notifications (user_id, title, message)
    values (
      new.id,
      'You received the ' || badge_label || ' badge',
      'Congratulations! EyeField gave you the ' || badge_label || ' badge. It now shows next to your name on your profile.'
    );
  end if;
  return new;
end;
$$;

drop trigger if exists trg_notify_badge_award on public.profiles;
create trigger trg_notify_badge_award
  after update of badge on public.profiles
  for each row execute function public.notify_on_badge_award();
