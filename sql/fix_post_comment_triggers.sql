-- =====================================================================
-- Fix: comments fail on other people's posts in the Echoes screen
-- =====================================================================
-- 1. notify_on_post_comment() read NEW.content, but the column is "text".
--    Every comment on someone else's post failed with
--    "record new has no field content".
-- 2. Two triggers both incremented posts.comments_count, so each comment
--    was counted twice. Drop the duplicate and recount.
-- Run once in Supabase -> SQL Editor. Safe to re-run.

create or replace function public.notify_on_post_comment()
returns trigger language plpgsql security definer set search_path = public as $$
declare post_owner uuid;
begin
  select user_id into post_owner from public.posts where id = new.post_id;
  if post_owner is not null and post_owner is distinct from new.user_id then
    insert into public.notifications (user_id, title, message)
    values (post_owner, 'New Comment on your Echo', left(coalesce(new.text, 'Someone commented on your post'), 120));
  end if;
  return new;
end $$;

-- sync_comments_count (trg_sync_comments_count) stays; this one duplicated it.
drop trigger if exists post_comments_trigger on public.post_comments;

update public.posts p
set comments_count = (select count(*) from public.post_comments c where c.post_id = p.id);
