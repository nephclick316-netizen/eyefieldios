-- Applause and emoji reactions were counted twice: each table had two counting triggers
-- (update_post_* and sync_*). Keep sync_* (never goes below zero, SECURITY DEFINER so it works for
-- any user under RLS), drop the duplicates, and recompute every post's counts from the real rows.

drop trigger if exists post_applause_trigger on public.post_applause;
drop trigger if exists post_emojis_trigger on public.post_emojis;

update public.posts p set
  applause_count = (select count(*) from public.post_applause a where a.post_id = p.id),
  emojis_count   = (select count(*) from public.post_emojis e where e.post_id = p.id),
  comments_count = (select count(*) from public.post_comments c where c.post_id = p.id);
