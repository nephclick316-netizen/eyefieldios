-- =====================================================================
-- End-to-end encrypted chat (mobile apps)
-- =====================================================================
-- Each phone creates its own key pair. Only the PUBLIC key is stored here,
-- so the other person's app can encrypt messages to it. Private keys never
-- leave the phone (Android Keystore / iOS Keychain).
--
-- With this in place, chat_messages.text / media_url and
-- chat_rooms.last_message hold ciphertext ("e2e1....") for every message
-- sent between two people who both have the updated app. Older messages,
-- and messages to someone still on an old version, stay as they were.
--
-- Run once in Supabase -> SQL Editor. Safe to re-run.
-- Profiles are already only updatable by their owner ("Users can update own profile").

alter table public.profiles add column if not exists e2e_public_key text;

notify pgrst, 'reload schema';
