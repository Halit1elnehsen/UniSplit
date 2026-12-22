// UniSplit T11-NOTIFICATIONS: Pure, runtime-agnostic Edge Function handler for FCM HTTP v1.
// Imported by index.ts (Supabase Edge Runtime / Deno) and tested directly via Node 24 node:test.

export interface NotificationRecord {
  id: string;
  household_id: string;
  recipient_member_id: string;
  event_type: string;
  entity_id: string | null;
  event_key: string;
  created_at: string;
}

export interface WebhookPayload {
  type?: string;
  table?: string;
  schema?: string;
  record?: NotificationRecord;
}

export interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

export interface SendOutcome {
  status: "sent" | "unregistered" | "failed";
  error?: string;
  retryAfterSeconds?: number;
}

export interface DeliveryJob {
  notification_id: string;
  token_id: string;
  household_id: string;
  event_type: string;
  entity_id: string | null;
  user_id: string;
  token: string;
  locale: string;
}

export interface RpcClient {
  rpc(
    name: string,
    params: Record<string, unknown>
  ): Promise<{ data: Record<string, unknown> | null; error: unknown }>;
}

export interface HandlerDeps {
  getEnv: (name: string) => string | undefined;
  createRpcClient: (url: string, key: string) => RpcClient;
  getOAuthToken: (sa: ServiceAccount) => Promise<string>;
  fetchFn?: typeof fetch;
  sleepFn?: (ms: number) => Promise<void>;
  nowMs?: () => number;
}

export const SUPPORTED_EVENTS = new Set([
  "expense_created",
  "member_joined",
  "settlement_requested",
  "settlement_confirmed",
  "settlement_rejected",
]);

export const MAX_TRANSIENT_ATTEMPTS = 3;
export const RETRY_BASE_DELAY_MS = 300;
export const MAX_IN_PROCESS_RETRY_DELAY_MS = 10_000;

export function constantTimeEquals(a: string, b: string): boolean {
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

export function routeForEvent(eventType: string): string {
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

export function isTransientStatus(status: number): boolean {
  return status === 429 || status >= 500;
}

export function parseRetryAfterMs(
  headerValue: string | null,
  nowMs: () => number = () => Date.now()
): number | null {
  if (!headerValue) return null;
  const trimmed = headerValue.trim();
  if (!trimmed) return null;
  if (/^\d+$/.test(trimmed)) {
    return Number.parseInt(trimmed, 10) * 1000;
  }
  const parsedDate = Date.parse(trimmed);
  if (!Number.isNaN(parsedDate)) {
    return Math.max(0, parsedDate - nowMs());
  }
  return null;
}

function defaultSleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

export async function sendWithTransientRetry(
  endpoint: string,
  accessToken: string,
  fcmPayload: Record<string, unknown>,
  options: {
    fetchFn?: typeof fetch;
    sleepFn?: (ms: number) => Promise<void>;
    nowMs?: () => number;
  } = {}
): Promise<SendOutcome> {
  const fetchFn = options.fetchFn ?? fetch;
  const sleepFn = options.sleepFn ?? defaultSleep;
  const nowMs = options.nowMs ?? (() => Date.now());

  let lastError = "unknown_error";
  let lastRetryAfterSeconds: number | undefined;

  for (let attempt = 1; attempt <= MAX_TRANSIENT_ATTEMPTS; attempt++) {
    let retryAfterMs: number | null = null;
    try {
      const fcmRes = await fetchFn(endpoint, {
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

      retryAfterMs = parseRetryAfterMs(fcmRes.headers.get("retry-after"), nowMs);
      if (retryAfterMs !== null) {
        lastRetryAfterSeconds = Math.ceil(retryAfterMs / 1000);
      }

      const errBody = await fcmRes.text();
      if (fcmRes.status === 404 || errBody.includes("UNREGISTERED")) {
        return { status: "unregistered", error: `http_${fcmRes.status}_unregistered` };
      }

      lastError = `http_${fcmRes.status}`;
      if (!isTransientStatus(fcmRes.status) || attempt === MAX_TRANSIENT_ATTEMPTS) {
        return {
          status: "failed",
          error: lastError,
          retryAfterSeconds: lastRetryAfterSeconds,
        };
      }
    } catch {
      lastError = "network_error";
      if (attempt === MAX_TRANSIENT_ATTEMPTS) {
        return {
          status: "failed",
          error: lastError,
          retryAfterSeconds: lastRetryAfterSeconds,
        };
      }
    }

    // Honor FCM Retry-After header; if Retry-After exceeds in-process budget, persist
    // next_retry_at in PostgreSQL and abort immediately so the scheduler retries on time.
    if (retryAfterMs !== null && retryAfterMs > MAX_IN_PROCESS_RETRY_DELAY_MS) {
      return {
        status: "failed",
        error: `${lastError}_retry_after_deferred`,
        retryAfterSeconds: Math.ceil(retryAfterMs / 1000),
      };
    }

    const backoffMs = RETRY_BASE_DELAY_MS * Math.pow(3, attempt - 1);
    const jitterMs = Math.floor(Math.random() * 100);
    const waitMs = Math.min(
      Math.max(backoffMs + jitterMs, retryAfterMs ?? 0),
      MAX_IN_PROCESS_RETRY_DELAY_MS
    );
    await sleepFn(waitMs);
  }

  return {
    status: "failed",
    error: lastError,
    retryAfterSeconds: lastRetryAfterSeconds,
  };
}

export async function processDeliveryJobs(
  rpcClient: RpcClient,
  fcmEndpoint: string,
  accessToken: string,
  jobs: DeliveryJob[],
  options: {
    fetchFn?: typeof fetch;
    sleepFn?: (ms: number) => Promise<void>;
    nowMs?: () => number;
  } = {}
): Promise<{
  sent: number;
  failed: number;
  skippedDuplicates: number;
  cleanedStaleTokens: number;
}> {
  let sent = 0;
  let failed = 0;
  let skippedDuplicates = 0;
  let cleanedStaleTokens = 0;

  for (const job of jobs) {
    if (!SUPPORTED_EVENTS.has(job.event_type)) {
      continue;
    }

    const { data: claim, error: claimErr } = await rpcClient.rpc("claim_push_delivery", {
      p_notification_id: job.notification_id,
      p_token_id: job.token_id,
    });
    if (claimErr) {
      failed += 1;
      continue;
    }
    if (!claim?.claimed) {
      skippedDuplicates += 1;
      continue;
    }

    const fcmPayload = {
      message: {
        token: job.token,
        android: {
          priority: "HIGH",
        },
        data: {
          notification_id: job.notification_id,
          event_type: job.event_type,
          household_id: job.household_id,
          entity_id: job.entity_id ?? "",
          recipient_user_id: job.user_id,
          locale: job.locale ?? "tr",
          route: routeForEvent(job.event_type),
        },
      },
    };

    const outcome = await sendWithTransientRetry(fcmEndpoint, accessToken, fcmPayload, options);

    const { data: completion, error: completeErr } = await rpcClient.rpc(
      "complete_push_delivery",
      {
        p_notification_id: job.notification_id,
        p_token_id: job.token_id,
        p_status: outcome.status,
        p_last_error: outcome.error ?? null,
        p_retry_after_seconds: outcome.retryAfterSeconds ?? null,
      }
    );

    if (completeErr || !completion?.ok) {
      failed += 1;
      continue;
    }

    if (outcome.status === "sent") {
      sent += 1;
    } else if (outcome.status === "unregistered") {
      cleanedStaleTokens += 1;
    } else {
      failed += 1;
    }
  }

  return { sent, failed, skippedDuplicates, cleanedStaleTokens };
}

export async function handlePushRequest(req: Request, deps: HandlerDeps): Promise<Response> {
  if (req.method !== "POST") {
    return new Response("Method Not Allowed", { status: 405 });
  }

  const expectedSecret = deps.getEnv("PUSH_WEBHOOK_SECRET") ?? "";
  const providedSecret = req.headers.get("x-unisplit-webhook-secret") ?? "";
  if (!expectedSecret || !constantTimeEquals(expectedSecret, providedSecret)) {
    return new Response("Unauthorized", { status: 401 });
  }

  const fcmJson = deps.getEnv("FCM_SERVICE_ACCOUNT_JSON") ?? "";
  const supabaseUrl = deps.getEnv("SUPABASE_URL") ?? "";
  const serviceRoleKey = deps.getEnv("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  if (!fcmJson || !supabaseUrl || !serviceRoleKey) {
    return new Response("Server configuration incomplete", { status: 500 });
  }

  let payload: WebhookPayload;
  try {
    payload = await req.json();
  } catch {
    return new Response("Invalid JSON", { status: 400 });
  }

  const rpcClient = deps.createRpcClient(supabaseUrl, serviceRoleKey);
  let jobs: DeliveryJob[] = [];

  if (payload.type === "RETRY_FAILED") {
    const { data: retryData, error: retryErr } = await rpcClient.rpc(
      "list_retryable_push_deliveries",
      { p_lease_seconds: 60, p_max_attempts: 5, p_limit: 25 }
    );
    if (retryErr || !retryData?.ok) {
      return Response.json({ ok: false, error: "retry_lookup_failed" }, { status: 500 });
    }
    jobs = Array.isArray(retryData.items) ? (retryData.items as DeliveryJob[]) : [];
    if (jobs.length === 0) {
      return Response.json({ ok: true, mode: "retry", sent: 0, failed: 0 });
    }
  } else {
    const record = payload.record;
    if (
      payload.type !== "INSERT" ||
      payload.table !== "notifications" ||
      !record ||
      !SUPPORTED_EVENTS.has(record.event_type)
    ) {
      return Response.json({ ok: true, skipped: true });
    }

    const { data: targetInfo, error: targetErr } = await rpcClient.rpc(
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

    const tokens = Array.isArray(targetInfo.tokens)
      ? (targetInfo.tokens as Array<{ id: string; token: string; locale: string }>)
      : [];
    if (tokens.length === 0) {
      return Response.json({ ok: true, sent: 0, failed: 0 });
    }

    jobs = tokens.map((row) => ({
      notification_id: record.id,
      token_id: row.id,
      household_id: record.household_id,
      event_type: record.event_type,
      entity_id: record.entity_id ?? null,
      user_id: targetInfo.user_id as string,
      token: row.token,
      locale: row.locale ?? "tr",
    }));
  }

  let sa: ServiceAccount;
  let accessToken: string;
  try {
    sa = JSON.parse(fcmJson);
    accessToken = await deps.getOAuthToken(sa);
  } catch {
    return Response.json({ ok: false, error: "fcm_auth_failed" }, { status: 502 });
  }

  const fcmEndpoint = `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`;
  const result = await processDeliveryJobs(rpcClient, fcmEndpoint, accessToken, jobs, {
    fetchFn: deps.fetchFn,
    sleepFn: deps.sleepFn,
    nowMs: deps.nowMs,
  });
  const ok = result.failed === 0;

  return Response.json(
    {
      ok,
      sent: result.sent,
      failed: result.failed,
      skipped_duplicates: result.skippedDuplicates,
      cleaned_stale_tokens: result.cleanedStaleTokens,
    },
    { status: ok ? 200 : 502 }
  );
}
