-- =====================================================================
-- Fix: "Failed: Could not find the content column of post_comments"
-- =====================================================================
-- The insert itself works (tested in the SQL Editor), so the app was being
-- refused by permissions (Row Level Security) for signed-in users. The app
-- then retried with a non-existent "content" column and showed that error
-- instead of the real one.
--
-- This gives post_comments a complete, standard set of permissions.
-- Run once in Supabase -> SQL Editor. Safe to re-run.

alter table public.post_comments enable row level security;

grant select on public.post_comments to anon, authenticated;
grant insert, delete on public.post_comments to authenticated;

-- Everyone can read comments
drop policy if exists "Anyone can read comments" on public.post_comments;
create policy "Anyone can read comments"
  on public.post_comments for select
  using (true);

-- Signed-in users can comment as themselves
drop policy if exists "Users can comment as themselves" on public.post_comments;
create policy "Users can comment as themselves"
  on public.post_comments for insert
  to authenticated
  with check (auth.uid()::text = user_id::text);

-- Comment author or an EyeField admin can delete a comment
-- (is_eyefield_admin() comes from admin_delete_policies.sql, already run)
drop policy if exists "Owner or admin can delete comments" on public.post_comments;
create policy "Owner or admin can delete comments"
  on public.post_comments for delete
  using (auth.uid()::text = user_id::text or public.is_eyefield_admin());

-- Refresh PostgREST's cached view of the database
notify pgrst, 'reload schema';

-- Show the final policies so you can confirm
select policyname, cmd, permissive, roles, qual, with_check
from pg_policies
where schemaname = 'public' and tablename = 'post_comments'
order by cmd, policyname;
