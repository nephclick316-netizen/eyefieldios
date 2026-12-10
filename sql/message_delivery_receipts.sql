-- True message receipts (like WhatsApp):
--   one grey tick   = sent (on the server)
--   two grey ticks  = delivered (the recipient's phone downloaded it)
--   two blue ticks  = read (the recipient opened the chat)
-- Before this, only "read" was stored and "delivered" was guessed from whether the other person
-- was online, so ticks could be wrong.

alter table public.chat_messages add column if not exists delivered_at timestamptz;

create index if not exists chat_messages_room_created_idx
  on public.chat_messages (room_id, created_at desc);

-- Called by the recipient's phone whenever it syncs (app open, background check, push received):
-- marks every message sent TO this user as delivered.
create or replace function public.mark_messages_delivered()
returns void
language sql
security definer
set search_path = public
as $$
  update public.chat_messages m
  set delivered_at = now()
  where m.delivered_at is null
    and m.sender_id <> auth.uid()
    and m.room_id in (
      select r.id from public.chat_rooms r
      where r.user1_id = auth.uid() or r.user2_id = auth.uid()
    );
$$;

revoke all on function public.mark_messages_delivered() from public, anon;
grant execute on function public.mark_messages_delivered() to authenticated;

-- A message that was read was necessarily delivered.
create or replace function public.chat_messages_read_implies_delivered()
returns trigger
language plpgsql
as $$
begin
  if new.is_read and new.delivered_at is null then
    new.delivered_at := now();
  end if;
  return new;
end;
$$;

drop trigger if exists chat_messages_read_implies_delivered on public.chat_messages;
create trigger chat_messages_read_implies_delivered
  before update of is_read on public.chat_messages
  for each row execute function public.chat_messages_read_implies_delivered();

-- Chat list: status of the last message in each room (row-level security still applies).
create or replace function public.chat_last_message_status(p_room_ids uuid[])
returns table (room_id uuid, sender_id uuid, is_read boolean, delivered_at timestamptz, created_at timestamptz)
language sql
stable
security invoker
set search_path = public
as $$
  select distinct on (m.room_id) m.room_id, m.sender_id, m.is_read, m.delivered_at, m.created_at
  from public.chat_messages m
  where m.room_id = any (p_room_ids)
  order by m.room_id, m.created_at desc;
$$;

revoke all on function public.chat_last_message_status(uuid[]) from public, anon;
grant execute on function public.chat_last_message_status(uuid[]) to authenticated;
