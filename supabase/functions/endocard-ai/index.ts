// Endocard AI: the only place EyeField talks to OpenRouter.
//
// Why server-side: the OpenRouter key set in the Admin Dashboard (table api_keys, admins only) never
// leaves the server, so it can't be extracted from the app, and every signed-in user can use
// Endocard (before, only admins could read the key, so the AI only worked for them).
//
// The app sends the conversation (+ the tools it can run on the phone); this function adds the
// key and the admin-chosen model, enforces a daily per-user limit, and returns the model's reply,
// which may ask the app to run tools (search products, open a screen, send a message after the
// user confirms...).
import { serve } from "https://deno.land/std@0.190.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const DAILY_LIMIT = 150;          // requests per user per day (each agent step counts)
const DAILY_IMAGE_LIMIT = 20;     // try-on / room pictures per user per day (images cost much more)
const MAX_MESSAGES = 60;
const MAX_TOTAL_CHARS = 120_000;  // text; images are sent as data URLs and checked separately
const MAX_IMAGE_CHARS = 2_500_000;

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};
const reply = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { ...cors, "Content-Type": "application/json" } });

function sizeOf(messages: any[]): { text: number; image: number } {
  let text = 0, image = 0;
  for (const m of messages) {
    if (typeof m?.content === "string") text += m.content.length;
    else if (Array.isArray(m?.content)) {
      for (const part of m.content) {
        if (part?.type === "text") text += String(part.text ?? "").length;
        if (part?.type === "image_url") image += String(part.image_url?.url ?? "").length;
      }
    }
    if (m?.tool_calls) text += JSON.stringify(m.tool_calls).length;
  }
  return { text, image };
}

async function callModel(key: string, model: string, messages: any[], tools: any[] | null, maxTokens: number) {
  const payload: Record<string, unknown> = { model, messages, max_tokens: maxTokens, temperature: 0.4 };
  if (tools && tools.length) {
    payload.tools = tools;
    payload.tool_choice = "auto";
  }
  const res = await fetch("https://openrouter.ai/api/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${key}`,
      "HTTP-Referer": "https://eyefield.pro",
      "X-Title": "EyeField Endocard",
    },
    body: JSON.stringify(payload),
  });
  const text = await res.text();
  let data: any = null;
  try { data = JSON.parse(text); } catch { /* not JSON */ }
  if (!res.ok) {
    const msg = data?.error?.message ?? text.slice(0, 200);
    return { ok: false as const, status: res.status, error: String(msg) };
  }
  const message = data?.choices?.[0]?.message;
  if (!message) return { ok: false as const, status: 502, error: "Empty response" };
  return { ok: true as const, message };
}

// ===== Try it on / See it in your space =====

const OUTFIT_PROMPT = (name: string, details: string) => `The FIRST image is a photo of a person. The other image(s) show a product for sale: "${name}". ${details}
Create a realistic photo of THE SAME PERSON wearing or using this exact product, as if they put it on: keep their face, body, skin tone, hair, pose and background unchanged; replace or add only the matching garment / shoes / accessory; keep the product's real colour, pattern, material and shape; natural fit, lighting and shadows. Do not change anything else. Do not add text.`;

const ROOM_PROMPT = (name: string, details: string) => `The FIRST image is a photo of a room (home or office). The other image(s) show a product for sale: "${name}". ${details}
Create a realistic photo of THE SAME ROOM with this exact product placed in a natural, sensible spot at its real-world size (use the dimensions above if given, judging scale from doors, chairs, tables and other objects in the room): keep the room's walls, floor, furniture, light and camera angle unchanged; keep the product's real colour, material and shape; matching perspective, lighting and soft shadows. Do not remove the room's existing furniture unless the product must stand there. Do not add text.`;

function adviceSystem(mode: string, language: string) {
  const lang = language === "fr" ? "French" : "English";
  const what = mode === "room"
    ? "an interior stylist judging how this furniture / decor item fits the user's room (style, colours, size, space, practicality)"
    : "a friendly fashion stylist judging how this item suits the user and matches their current outfit (colours, style, occasion, fit)";
  return `You are Endocard, ${what}. The first image is the user's photo; the other image(s) are the product. Be honest but kind. Write in ${lang}.
Return ONLY JSON: {"match_score": 0-100, "verdict": "one short sentence", "tips": ["2-4 practical tips"], "pairs_with": ["2-4 items or colours that go well with it"], "size_note": "fit / size / dimensions advice, or empty"}`;
}

// Quick, cheap check before spending an image: is this photo usable for a preview?
async function checkPhoto(key: string, model: string, mode: string, language: string, userImage: string) {
  const lang = language === "fr" ? "French" : "English";
  const rule = mode === "room"
    ? "It must show a room or space (home, office, shop, terrace) where furniture or decor could be placed, with enough light to see it."
    : "It must show ONE person as the clear subject (full body or at least the part where the item is worn), with enough light to see them. Mirror selfies are fine if the person is visible.";
  const r = await callModel(key, model, [
    { role: "system", content: `You check photos before a virtual preview. ${rule} Reply ONLY JSON {"ok": true} or {"ok": false, "reason": "one short, friendly sentence in ${lang} telling the user what photo to take instead"}.` },
    { role: "user", content: [{ type: "image_url", image_url: { url: userImage } }] },
  ], null, 120);
  if (!r.ok) return { ok: true }; // the check itself failed: don't block the user
  const text = String(r.message?.content ?? "");
  try {
    const parsed = JSON.parse(text.slice(text.indexOf("{"), text.lastIndexOf("}") + 1));
    return parsed?.ok === false ? { ok: false, reason: String(parsed.reason ?? "") } : { ok: true };
  } catch {
    return { ok: true };
  }
}

async function visualize(admin: any, user: any, body: any, keys: any) {
  const mode = body?.mode === "room" ? "room" : "outfit";
  const userImage = String(body?.user_image ?? "");
  const productImages = (Array.isArray(body?.product_images) ? body.product_images : [])
    .filter((u: unknown) => typeof u === "string" && /^https:\/\//.test(u as string))
    .slice(0, 3) as string[];
  const name = String(body?.product_name ?? "").slice(0, 120);
  const details = String(body?.product_details ?? "").slice(0, 500);
  const language = body?.language === "fr" ? "fr" : "en";
  if (!userImage.startsWith("data:image/") || userImage.length > MAX_IMAGE_CHARS || productImages.length === 0) {
    return reply({ error: "bad_request" }, 400);
  }

  const key = keys.openrouter_key.trim();
  const imageModel = keys?.image_model?.trim() || "google/gemini-2.5-flash-image";
  const textModel = keys?.paid_model?.trim() || keys?.free_model?.trim() || "openrouter/free";

  // Unsuitable photo (no person, several people, too dark, not a room...): say so instead of
  // spending one of the user's 20 daily previews on a bad picture
  const { data: checkCount } = await admin.rpc("ai_usage_bump", { p_user: user.id, p_limit: DAILY_LIMIT });
  if (checkCount === -1) return reply({ error: "daily_limit", limit: DAILY_LIMIT }, 429);
  if (body?.skip_photo_check !== true) {
    const check = await checkPhoto(key, textModel, mode, language, userImage);
    if (!check.ok) return reply({ error: "photo_unsuitable", reason: check.reason }, 422);
  }

  const { data: imgCount } = await admin.rpc("ai_image_usage_bump", { p_user: user.id, p_limit: DAILY_IMAGE_LIMIT });
  if (imgCount === -1) return reply({ error: "daily_image_limit", limit: DAILY_IMAGE_LIMIT }, 429);
  const images = [
    { type: "image_url", image_url: { url: userImage } },
    ...productImages.map((url) => ({ type: "image_url", image_url: { url } })),
  ];

  // 1) The picture (image model), 2) the stylist's advice (text model), in parallel
  const imageCall = fetch("https://openrouter.ai/api/v1/chat/completions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${key}`,
      "HTTP-Referer": "https://eyefield.pro",
      "X-Title": "EyeField Endocard",
    },
    body: JSON.stringify({
      model: imageModel,
      modalities: ["image", "text"],
      messages: [{
        role: "user",
        content: [{ type: "text", text: mode === "room" ? ROOM_PROMPT(name, details) : OUTFIT_PROMPT(name, details) }, ...images],
      }],
    }),
  }).then(async (res) => {
    const data = await res.json().catch(() => null);
    if (!res.ok) return { error: String(data?.error?.message ?? `HTTP ${res.status}`) };
    const url = data?.choices?.[0]?.message?.images?.[0]?.image_url?.url;
    return url ? { image: String(url) } : { error: "no_image" };
  }).catch((e) => ({ error: String(e) }));

  const adviceCall = callModel(key, textModel, [
    { role: "system", content: adviceSystem(mode, language) },
    { role: "user", content: [{ type: "text", text: `Product: ${name}. ${details}` }, ...images] },
  ], null, 700).then((r) => r.ok ? String(r.message?.content ?? "") : "");

  const [picture, advice] = await Promise.all([imageCall, adviceCall]);
  if ((picture as any).error) console.error("visualize image error", imageModel, (picture as any).error);
  if (!(picture as any).image && !advice) return reply({ error: "ai_failed" }, 502);
  // Nothing is stored: the user's photo and the result only pass through this request
  return reply({
    image: (picture as any).image ?? null,
    image_error: (picture as any).error ?? null,
    advice,
    model: imageModel,
  });
}

serve(async (req) => {
  if (req.method === "OPTIONS") return reply("ok");
  try {
    const jwt = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
    const admin = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!);
    const { data: auth } = await admin.auth.getUser(jwt);
    const user = auth?.user;
    if (!user) return reply({ error: "not_signed_in" }, 401);

    const body = await req.json().catch(() => null);

    if (body?.task === "visualize") {
      const { data: vkeys } = await admin.from("api_keys").select("openrouter_key, free_model, paid_model, image_model").eq("id", 1).maybeSingle();
      if (!vkeys?.openrouter_key?.trim()) return reply({ error: "not_configured" }, 503);
      return await visualize(admin, user, body, vkeys);
    }

    const messages = body?.messages;
    const tools = Array.isArray(body?.tools) ? body.tools.slice(0, 32) : null;
    const task = ["chat", "vision", "business"].includes(body?.task) ? body.task : "chat";
    if (!Array.isArray(messages) || messages.length === 0 || messages.length > MAX_MESSAGES) {
      return reply({ error: "bad_request" }, 400);
    }
    const size = sizeOf(messages);
    if (size.text > MAX_TOTAL_CHARS || size.image > MAX_IMAGE_CHARS) return reply({ error: "too_large" }, 413);

    const { data: count, error: usageError } = await admin.rpc("ai_usage_bump", { p_user: user.id, p_limit: DAILY_LIMIT });
    if (usageError) console.error("usage error", usageError);
    if (count === -1) return reply({ error: "daily_limit", limit: DAILY_LIMIT }, 429);

    const { data: keys } = await admin.from("api_keys").select("openrouter_key, free_model, paid_model").eq("id", 1).maybeSingle();
    const key = keys?.openrouter_key?.trim();
    if (!key) return reply({ error: "not_configured" }, 503);
    const freeModel = keys?.free_model?.trim() || "openrouter/free";
    const paidModel = keys?.paid_model?.trim() || "";

    // Agent steps, photos and business analysis need the stronger (paid) model when one is set
    const wantsPaid = task !== "chat" || (tools && tools.length > 0);
    const models = wantsPaid && paidModel ? [paidModel, freeModel] : [freeModel];
    const maxTokens = task === "business" ? 2500 : 1200;

    let lastError = "unknown";
    for (const model of models) {
      let result = await callModel(key, model, messages, tools, maxTokens);
      // Some models can't use tools: answer without them rather than failing
      if (!result.ok && tools && /tool/i.test(result.error)) {
        result = await callModel(key, model, messages, null, maxTokens);
        if (result.ok) return reply({ message: result.message, model, tools_unsupported: true });
      }
      if (result.ok) return reply({ message: result.message, model });
      lastError = `${model}: ${result.error}`;
      console.error("OpenRouter error", lastError);
    }
    return reply({ error: "ai_failed", detail: lastError }, 502);
  } catch (e) {
    console.error("endocard-ai error", e);
    return reply({ error: "server_error" }, 500);
  }
});
