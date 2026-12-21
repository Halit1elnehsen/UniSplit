// UniSplit T11-NOTIFICATIONS: Supabase Edge Function for Firebase Cloud Messaging (FCM HTTP v1).
// Triggered by a Supabase Database Webhook on INSERT into public.notifications.
// Uses only free-tier services (Supabase Edge Functions + Firebase Spark FCM HTTP v1).
// Secrets are injected exclusively via Supabase Edge Function environment secrets:
//   - SUPABASE_URL (provided automatically by Supabase)
//   - SUPABASE_SERVICE_ROLE_KEY (provided automatically by Supabase)
//   - PUSH_WEBHOOK_SECRET (shared secret header X-UniSplit-Webhook-Secret)
//   - FCM_SERVICE_ACCOUNT_JSON (Firebase service account JSON with project_id, client_email, private_key)

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.49.1";

interface NotificationRecord {
  id: string;
  household_id: string;
  recipient_member_id: string;
  event_type: string;
  entity_id: string | null;
  event_key: string;
  created_at: string;
}

interface WebhookPayload {
  type?: string;
  table?: string;
  schema?: string;
  record?: NotificationRecord;
}

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

const SUPPORTED_EVENTS = new Set([
  "expense_created",
  "member_joined",
  "settlement_requested",
  "settlement_confirmed",
  "settlement_rejected",
]);

function constantTimeEquals(a: string, b: string): boolean {
  const enc = new TextEncoder();
  const ab = enc.encode(a);
  const bb = enc.encode(b);
  if (ab.length !== bb.length) return false;
  let diff = 0;
  for (let i = 0; i < ab.length; i++) {
    diff |= ab[i] ^ bb[i];
  }
  return diff === 0;
}

function routeForEvent(eventType: string): string {
  switch (eventType) {
    case "expense_created":
      return "EXPENSE_DETAIL";
    case "member_joined":
      return "HOUSE_MANAGE";
    case "settlement_requested":
    case "settlement_confirmed":
    case "settlement_rejected":
      return "PAYMENTS";
    default:
      return "NOTIFICATIONS";
  }
}

function localizedCopy(
  locale: string,
  eventType: string
): { title: string; body: string } {
  const lang = locale === "en" || locale === "ar" ? locale : "tr";
  const table: Record<string, Record<string, { title: string; body: string }>> = {
    tr: {
      expense_created: {
        title: "Yeni gider eklendi",
        body: "Evinde yeni bir ortak gider kaydedildi.",
      },
      member_joined: {
        title: "Eve yeni üye katıldı",
        body: "Ortak evine yeni bir üye katıldı.",
      },
      settlement_requested: {
        title: "Ödeme talebi geldi",
        body: "Onayını bekleyen yeni bir ödeme talebi var.",
      },
      settlement_confirmed: {
        title: "Ödeme onaylandı",
        body: "Gönderdiğin ödeme talebi onaylandı.",
      },
      settlement_rejected: {
        title: "Ödeme reddedildi",
        body: "Gönderdiğin ödeme talebi reddedildi.",
      },
    },
    en: {
      expense_created: {
        title: "New expense added",
        body: "A new shared expense was recorded in your household.",
      },
      member_joined: {
        title: "New member joined",
        body: "A new roommate joined your household.",
      },
      settlement_requested: {
        title: "Payment request received",
        body: "You have a new payment request awaiting confirmation.",
      },
      settlement_confirmed: {
        title: "Payment confirmed",
        body: "Your payment request was confirmed.",
      },
      settlement_rejected: {
        title: "Payment rejected",
        body: "Your payment request was rejected.",
      },
    },
    ar: {
      expense_created: {
        title: "تمت إضافة مصروف جديد",
        body: "تم تسجيل مصروف مشترك جديد في منزلك.",
      },
      member_joined: {
        title: "انضم عضو جديد",
        body: "انضم عضو جديد إلى منزلك المشترك.",
      },
      settlement_requested: {
        title: "طلب دفع جديد",
        body: "لديك طلب دفع جديد بانتظار التأكيد.",
      },
      settlement_confirmed: {
        title: "تم تأكيد الدفع",
        body: "تم تأكيد طلب الدفع الخاص بك.",
      },
      settlement_rejected: {
        title: "تم رفض الدفع",
        body: "تم رفض طلب الدفع الخاص بك.",
      },
    },
  };
  return table[lang][eventType] ?? { title: "UniSplit", body: "" };
}

function base64UrlEncode(input: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < input.length; i++) {
    binary += String.fromCharCode(input[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function createGoogleOAuthToken(sa: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(
    new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT" }))
  );
  const claims = base64UrlEncode(
    new TextEncoder().encode(
      JSON.stringify({
        iss: sa.client_email,
        scope: "https://www.googleapis.com/auth/firebase.messaging",
        aud: "https://oauth2.googleapis.com/token",
        iat: now,
        exp: now + 3600,
      })
    )
  );
  const unsigned = `${header}.${claims}`;
  const pemBody = sa.private_key
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const keyDer = Uint8Array.from(atob(pemBody), (c) => c.charCodeAt(0));
  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    keyDer.buffer,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const sig = new Uint8Array(
    await crypto.subtle.sign(
      "RSASSA-PKCS1-v1_5",
      cryptoKey,
      new TextEncoder().encode(unsigned)
    )
  );
  const assertion = `${unsigned}.${base64UrlEncode(sig)}`;

  const res = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  if (!res.ok) {
    throw new Error(`OAuth token exchange failed: ${res.status}`);
  }
  const data = await res.json();
  return data.access_token as string;
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") {
    return new Response("Method Not Allowed", { status: 405 });
  }

  const expectedSecret = Deno.env.get("PUSH_WEBHOOK_SECRET") ?? "";
  const providedSecret = req.headers.get("x-unisplit-webhook-secret") ?? "";
  if (!expectedSecret || !constantTimeEquals(expectedSecret, providedSecret)) {
    return new Response("Unauthorized", { status: 401 });
  }

  const fcmJson = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!fcmJson || !supabaseUrl || !serviceRoleKey) {
    return new Response("Server configuration incomplete", { status: 500 });
  }

  let payload: WebhookPayload;
  try {
    payload = await req.json();
  } catch {
    return new Response("Invalid JSON", { status: 400 });
  }

  const record = payload.record;
  if (
    payload.type !== "INSERT" ||
    payload.table !== "notifications" ||
    !record ||
    !SUPPORTED_EVENTS.has(record.event_type)
  ) {
    return Response.json({ ok: true, skipped: true });
  }

  const supabase = createClient(supabaseUrl, serviceRoleKey, {
    auth: { persistSession: false },
  });

  // Verify recipient is still an active member of the exact household (prevents cross-household/stale delivery).
  const { data: member, error: memberErr } = await supabase
    .from("household_members")
    .select("user_id")
    .eq("id", record.recipient_member_id)
    .eq("household_id", record.household_id)
    .is("left_at", null)
    .maybeSingle();

  if (memberErr || !member?.user_id) {
    return Response.json({ ok: true, skipped: "inactive_recipient" });
  }

  const { data: tokens, error: tokenErr } = await supabase
    .from("device_push_tokens")
    .select("id, token, locale")
    .eq("user_id", member.user_id)
    .eq("platform", "android");

  if (tokenErr || !tokens || tokens.length === 0) {
    return Response.json({ ok: true, sent: 0 });
  }

  const sa: ServiceAccount = JSON.parse(fcmJson);
  const accessToken = await createGoogleOAuthToken(sa);
  const fcmEndpoint = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;
  const route = routeForEvent(record.event_type);

  let sent = 0;
  const staleTokenIds: string[] = [];

  for (const row of tokens) {
    const copy = localizedCopy(row.locale, record.event_type);
    const fcmPayload = {
      message: {
        token: row.token,
        notification: {
          title: copy.title,
          body: copy.body,
        },
        android: {
          priority: "HIGH",
          notification: {
            channel_id: "unisplit_household_updates",
            icon: "ic_notification_unisplit",
            tag: record.id,
            click_action: "UNISPLIT_OPEN_NOTIFICATION",
          },
        },
        data: {
          notification_id: record.id,
          event_type: record.event_type,
          household_id: record.household_id,
          entity_id: record.entity_id ?? "",
          route,
        },
      },
    };

    const fcmRes = await fetch(fcmEndpoint, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${accessToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(fcmPayload),
    });

    if (fcmRes.ok) {
      sent += 1;
    } else {
      const errBody = await fcmRes.text();
      if (fcmRes.status === 404 || errBody.includes("UNREGISTERED")) {
        staleTokenIds.push(row.id);
      }
    }
  }

  if (staleTokenIds.length > 0) {
    await supabase.from("device_push_tokens").delete().in("id", staleTokenIds);
  }

  return Response.json({
    ok: true,
    sent,
    cleaned_stale_tokens: staleTokenIds.length,
  });
});
