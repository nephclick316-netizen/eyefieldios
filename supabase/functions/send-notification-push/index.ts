// Sends a push notification (Android status bar) for a row in public.notifications:
// badges awarded, reactions, comments... Called by the database trigger trg_push_notification.
//
// Safe to expose: it only accepts a notification id, reads the real content itself, pushes only
// recent notifications, and each notification at most once (pushed_at), so it can't be used to
// send arbitrary messages or to spam.
import { serve } from "https://deno.land/std@0.190.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });

async function getFirebaseAccessToken(serviceAccountJson: string): Promise<string> {
  const sa = JSON.parse(serviceAccountJson);
  const now = Math.floor(Date.now() / 1000);
  const b64url = (str: string) => btoa(str).replace(/\+/g, "-").replace(/\//g, "_").replace(/=/g, "");
  const header = b64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = b64url(JSON.stringify({
    iss: sa.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  }));
  const signingInput = `${header}.${payload}`;
  const pem = sa.private_key
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\n/g, "");
  const key = await crypto.subtle.importKey(
    "pkcs8",
    Uint8Array.from(atob(pem), (c) => c.charCodeAt(0)),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(signingInput));
  const jwt = `${signingInput}.${b64url(String.fromCharCode(...new Uint8Array(sig)))}`;
  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: `grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer&assertion=${jwt}`,
  });
  const data = await res.json();
  if (!data.access_token) throw new Error(`Firebase token error: ${JSON.stringify(data)}`);
  return data.access_token;
}

serve(async (req) => {
  try {
    const { notification_id } = await req.json().catch(() => ({}));
    if (!notification_id || typeof notification_id !== "string") return json({ error: "notification_id required" }, 400);

    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);

    // Claim it: only a recent, not-yet-pushed notification is sent, and only once
    const since = new Date(Date.now() - 10 * 60 * 1000).toISOString();
    const { data: claimed, error: claimError } = await supabase
      .from("notifications")
      .update({ pushed_at: new Date().toISOString() })
      .eq("id", notification_id)
      .is("pushed_at", null)
      .gte("created_at", since)
      .select("id, user_id, title, message")
      .maybeSingle();
    if (claimError) return json({ error: claimError.message }, 500);
    if (!claimed) return json({ skipped: true });

    const { data: devices } = await supabase
      .from("device_tokens")
      .select("fcm_token")
      .eq("user_id", claimed.user_id)
      .order("updated_at", { ascending: false })
      .limit(3);
    const tokens = [...new Set((devices ?? []).map((d) => d.fcm_token).filter(Boolean))];
    if (tokens.length === 0) return json({ skipped: "no device" });

    const serviceAccountJson = Deno.env.get("FIREBASE_SERVICE_ACCOUNT_JSON");
    if (!serviceAccountJson) throw new Error("FIREBASE_SERVICE_ACCOUNT_JSON not set");
    const accessToken = await getFirebaseAccessToken(serviceAccountJson);

    let sent = 0;
    for (const token of tokens) {
      const res = await fetch("https://fcm.googleapis.com/v1/projects/eyefield-38de6/messages:send", {
        method: "POST",
        headers: { "Content-Type": "application/json", Authorization: `Bearer ${accessToken}` },
        body: JSON.stringify({
          message: {
            token,
            // Data message: the app shows it on its own "EyeField notifications" channel
            data: {
              type: "app_notification",
              notification_id: claimed.id,
              title: claimed.title ?? "EyeField",
              body: claimed.message ?? "",
            },
            android: { priority: "high", ttl: "86400s" },
          },
        }),
      });
      if (res.ok) sent++;
      else console.error("FCM error", await res.text());
    }
    return json({ sent });
  } catch (e) {
    console.error("send-notification-push error:", e);
    return json({ error: e instanceof Error ? e.message : "unknown" }, 500);
  }
});
