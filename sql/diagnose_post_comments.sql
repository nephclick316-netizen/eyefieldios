-- Reproduces the failing comment insert and shows the REAL database error.
-- Nothing is saved: the test insert is always rolled back.
-- Run it in Supabase -> SQL Editor. It always ends with an error box that
-- starts with "RESULT:" — copy that whole message (including CONTEXT).
do $$
declare
  m text;
  ctx text;
begin
  begin
    insert into public.post_comments (post_id, user_id, text)
    select p.id, p.user_id, 'diagnostic test'
    from public.posts p
    limit 1;
    m := 'INSERT WORKED (problem is not in the database triggers)';
  exception when others then
    get stacked diagnostics m = message_text, ctx = pg_exception_context;
    m := m || ' | CONTEXT: ' || coalesce(ctx, '');
  end;
  raise exception 'RESULT: %', m;  -- forces a rollback so nothing is kept
end $$;
