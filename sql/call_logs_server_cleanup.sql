-- Server-side call log housekeeping (runs every minute with pg_cron).
--
-- 1. Privacy Mode: finished call logs between two people whose chat has Privacy Mode on (for either
--    of them) are deleted 1 minute after the call ended, even if nobody opens the chat. The app
--    already deletes them 5 seconds after the call when the chat is open; this covers the Calls tab
--    and chats nobody opens.
-- 2. Abandoned calls: a call still "initiated"/"ringing" after 90 seconds (the caller's app was
--    killed or lost network) is marked "missed", so the other phone stops showing it as incoming.
-- 3. Live updates: call_logs is added to Supabase Realtime so call status changes (ringing,
--    accepted, declined, ended) reach both phones instantly instead of by polling.

create or replace function public.eyefield_cleanup_call_logs()
returns void
language sql
security definer
set search_path = public
as $$
  delete from public.call_logs cl
  where cl.call_status in ('ended', 'completed', 'missed', 'declined')
    and coalesce(cl.ended_at, cl.created_at) < now() - interval '1 minute'
    and exists (
      select 1 from public.chat_rooms r
      where ((r.user1_id = cl.caller_id and r.user2_id = cl.receiver_id)
          or (r.user1_id = cl.receiver_id and r.user2_id = cl.caller_id))
        and (coalesce(r.user1_privacy, false) or coalesce(r.user2_privacy, false))
    );

  update public.call_logs
  set call_status = 'missed', ended_at = coalesce(ended_at, now())
  where call_status in ('initiated', 'ringing')
    and created_at < now() - interval '90 seconds';
$$;

revoke all on function public.eyefield_cleanup_call_logs() from public, anon, authenticated;

select cron.unschedule('eyefield_cleanup_call_logs')
where exists (select 1 from cron.job where jobname = 'eyefield_cleanup_call_logs');

select cron.schedule('eyefield_cleanup_call_logs', '* * * * *', 'select public.eyefield_cleanup_call_logs()');

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'call_logs'
  ) then
    alter publication supabase_realtime add table public.call_logs;
  end if;
end $$;
