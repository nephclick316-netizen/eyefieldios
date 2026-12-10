-- =====================================================================
-- Privacy Mode: deleted messages are deleted on the server for good
-- =====================================================================
-- Before:
--   * The recipient's app only deleted an expired message from the database
--     when BOTH people had Privacy Mode on. Otherwise it was only hidden on
--     that phone, and came back after a reinstall, on another phone, or once
--     the local "hidden" list was cleared.
--   * The 60-second countdown lived only in the app's memory, so leaving the
--     chat restarted it.
-- After:
--   * chat_messages.seen_at records (on the server) when the recipient first
--     saw a private message. The app counts down from it, so the countdown
--     continues where it was after leaving and reopening the chat, or on
--     another device.
--   * Whenever the RECIPIENT has Privacy Mode on, the message gets
--     expires_at = seen_at + 60s. RLS hides it from that moment and the
--     existing pg_cron job deletes the row every minute.
--   * chat_rooms.user1_privacy_since / user2_privacy_since: messages sent
--     before someone turned Privacy Mode on are never deleted.
--
-- Run once in Supabase -> SQL Editor (after privacy_server_expiry.sql). Safe to re-run.

alter table public.chat_messages add column if not exists seen_at timestamptz;
alter table public.chat_rooms add column if not exists user1_privacy_since timestamptz;
alter table public.chat_rooms add column if not exists user2_privacy_since timestamptz;

-- Turn this user's Privacy Mode on/off for a room. Records when it was turned on.
create or replace function public.set_room_privacy(p_room_id text, p_enabled boolean)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  update public.chat_rooms r
     set user1_privacy = p_enabled,
         user1_privacy_since = case
           when p_enabled and r.user1_privacy = false then now()  -- explicitly switched on (default-on rooms keep null = all messages)
           when not p_enabled then null
           else r.user1_privacy_since end
   where r.id::text = p_room_id and r.user1_id = auth.uid();

  update public.chat_rooms r
     set user2_privacy = p_enabled,
         user2_privacy_since = case
           when p_enabled and r.user2_privacy = false then now()
           when not p_enabled then null
           else r.user2_privacy_since end
   where r.id::text = p_room_id and r.user2_id = auth.uid();
end;
$$;

-- Recipient opened the chat with Privacy Mode on: stamp seen_at once (never moved
-- later, so the countdown can't restart) and expire the message 60s after that.
create or replace function public.mark_private_messages_seen(p_room_id text)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  update public.chat_messages m
     set seen_at = coalesce(m.seen_at, now()),
         expires_at = least(
           coalesce(m.expires_at, 'infinity'::timestamptz),
           coalesce(m.seen_at, now()) + interval '60 seconds'
         )
    from public.chat_rooms r
   where m.room_id::text = p_room_id
     and r.id = m.room_id
     and m.sender_id <> auth.uid()
     and (
       (r.user1_id = auth.uid() and coalesce(r.user1_privacy, false)
         and (r.user1_privacy_since is null or m.created_at >= r.user1_privacy_since))
       or
       (r.user2_id = auth.uid() and coalesce(r.user2_privacy, false)
         and (r.user2_privacy_since is null or m.created_at >= r.user2_privacy_since))
     );
end;
$$;

grant execute on function public.set_room_privacy(text, boolean) to authenticated;
grant execute on function public.mark_private_messages_seen(text) to authenticated;

notify pgrst, 'reload schema';
