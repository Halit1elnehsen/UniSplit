// UniSplit T11-NOTIFICATIONS: Supabase Edge Function for Firebase Cloud Messaging (FCM HTTP v1).
// Triggered by a Supabase Database Webhook on INSERT into public.notifications.
// Uses only free-tier services (Supabase Edge Functions + Firebase Spark FCM HTTP v1).
//
// Security & reliability guarantees:
// - Constant-time X-UniSplit-Webhook-Secret verification.
// - Data-only FCM messages (no top-level `notification` block) so Android ALWAYS invokes
//   UniSplitFirebaseMessagingService.onMessageReceived and verifies active_user_id == recipient_user_id,
//   preventing old-account leaks after offline sign-out or account switching.
// - Persistent PostgreSQL delivery deduplication via public.claim_push_delivery +
//   public.notification_push_deliveries so webhook retries never re-send delivered messages.
// - Bounded exponential backoff retries for transient FCM failures (429 / 5xx / network).
// - Never reports failed delivery as HTTP 200 ok:true (returns HTTP 502 with ok:false when any
//   claimed token fails delivery after retries).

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

interface SendOutcome {
  status: "sent" | "unregistered" | "failed";
  error?: string;
}

const SUPPORTED_EVENTS = new Set([
  "expense_created",
  "member_joined",
  "settlement_requested",
  "settlement_confirmed",
  "settlement_rejected",
]);

const MAX_TRANSIENT_ATTEMPTS = 3;
const RETRY_BASE_DELAY_MS = 300;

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

function base64UrlEncode(input: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < input.length; i++) {
    binary += String.fromCharCode(input[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function isTransientStatus(status: number): boolean {
  return status === 429 || status >= 500;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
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

async function sendWithTransientRetry(
  endpoint: string,
  accessToken: string,
  fcmPayload: Record<string, unknown>
): Promise<SendOutcome> {
  let lastError = "unknown_error";
  for (let attempt = 1; attempt <= MAX_TRANSIENT_ATTEMPTS; attempt++) {
    try {
      const fcmRes = await fetch(endpoint, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(fcmPayload),
      });

      if (fcmRes.ok) {
        return { status: "sent" };
      }

      const errBody = await fcmRes.text();
      if (fcmRes.status === 404 || errBody.includes("UNREGISTERED")) {
        return { status: "unregistered", error: `http_${fcmRes.status}_unregistered` };
      }

      lastError = `http_${fcmRes.status}`;
      if (!isTransientStatus(fcmRes.status) || attempt === MAX_TRANSIENT_ATTEMPTS) {
        return { status: "failed", error: lastError };
      }
    } catch {
      lastError = "network_error";
      if (attempt === MAX_TRANSIENT_ATTEMPTS) {
        return { status: "failed", error: lastError };
      }
    }

    const backoffMs = RETRY_BASE_DELAY_MS * Math.pow(3, attempt - 1);
    const jitterMs = Math.floor(Math.random() * 100);
    await sleep(backoffMs + jitterMs);
  }
  return { status: "failed", error: lastError };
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

  // Resolve active recipient user and Android push tokens via service_role-only RPC.
  const { data: targetInfo, error: targetErr } = await supabase.rpc(
    "get_push_targets_for_notification",
    {
      p_notification_id: record.id,
      p_platform: "android",
    }
  );

  if (targetErr) {
    return Response.json({ ok: false, error: "target_lookup_failed" }, { status: 500 });
  }
  if (!targetInfo?.active || !targetInfo?.user_id) {
    return Response.json({ ok: true, skipped: "inactive_recipient" });
  }

  const tokens: Array<{ id: string; token: string; locale: string }> =
    Array.isArray(targetInfo.tokens) ? targetInfo.tokens : [];
  if (tokens.length === 0) {
    return Response.json({ ok: true, sent: 0, failed: 0 });
  }

  let sa: ServiceAccount;
  let accessToken: string;
  try {
    sa = JSON.parse(fcmJson);
    accessToken = await createGoogleOAuthToken(sa);
  } catch {
    return Response.json({ ok: false, error: "fcm_auth_failed" }, { status: 502 });
  }

  const fcmEndpoint = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;
  const route = routeForEvent(record.event_type);

  let sent = 0;
  let failed = 0;
  let skippedDuplicates = 0;
  let cleanedStaleTokens = 0;

  for (const row of tokens) {
    const { data: claim, error: claimErr } = await supabase.rpc("claim_push_delivery", {
      p_notification_id: record.id,
      p_token_id: row.id,
    });
    if (claimErr) {
      failed += 1;
      continue;
    }
    if (!claim?.claimed) {
      skippedDuplicates += 1;
      continue;
    }

    // Data-only payload: Android ALWAYS invokes UniSplitFirebaseMessagingService.onMessageReceived
    // to verify active_user_id == recipient_user_id before displaying a localized Logo 02 notification.
    const fcmPayload = {
      message: {
        token: row.token,
        android: {
          priority: "HIGH",
        },
        data: {
          notification_id: record.id,
          event_type: record.event_type,
          household_id: record.household_id,
          entity_id: record.entity_id ?? "",
          recipient_user_id: targetInfo.user_id as string,
          locale: row.locale ?? "tr",
          route,
        },
      },
    };

    const outcome = await sendWithTransientRetry(fcmEndpoint, accessToken, fcmPayload);

    await supabase.rpc("complete_push_delivery", {
      p_notification_id: record.id,
      p_token_id: row.id,
      p_status: outcome.status,
      p_last_error: outcome.error ?? null,
    });

    if (outcome.status === "sent") {
      sent += 1;
    } else if (outcome.status === "unregistered") {
      cleanedStaleTokens += 1;
    } else {
      failed += 1;
    }
  }

  const ok = failed === 0;
  return Response.json(
    {
      ok,
      sent,
      failed,
      skipped_duplicates: skippedDuplicates,
      cleaned_stale_tokens: cleanedStaleTokens,
    },
    { status: ok ? 200 : 502 }
  );
});
