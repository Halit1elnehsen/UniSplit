import test from "node:test";
import assert from "node:assert/strict";
import {
  handlePushRequest,
  parseRetryAfterMs,
  type HandlerDeps,
  type RpcClient,
} from "./handler.ts";

const TEST_ENV: Record<string, string> = {
  PUSH_WEBHOOK_SECRET: "test-webhook-secret-32-bytes-minimum",
  SUPABASE_URL: "http://127.0.0.1:55321",
  SUPABASE_SERVICE_ROLE_KEY: "test-service-role-placeholder",
  FCM_SERVICE_ACCOUNT_JSON: JSON.stringify({
    project_id: "unisplit-test",
    client_email: "fcm@unisplit-test.iam.gserviceaccount.com",
    private_key: "unused-in-mocked-oauth-tests",
  }),
};

function makeRequest(body: unknown, secret = TEST_ENV.PUSH_WEBHOOK_SECRET): Request {
  return new Request("http://127.0.0.1/send-push-notification", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "X-UniSplit-Webhook-Secret": secret,
    },
    body: typeof body === "string" ? body : JSON.stringify(body),
  });
}

function makeDeps(
  rpcImpl: RpcClient["rpc"],
  fetchFn: typeof fetch,
  overrides: Partial<HandlerDeps> = {}
): HandlerDeps {
  return {
    getEnv: (name) => TEST_ENV[name],
    createRpcClient: () => ({ rpc: rpcImpl }),
    getOAuthToken: async () => "mock-access-token",
    fetchFn,
    sleepFn: async () => {},
    ...overrides,
  };
}

const SAMPLE_INSERT_PAYLOAD = {
  type: "INSERT",
  table: "notifications",
  record: {
    id: "notif-1",
    household_id: "house-1",
    recipient_member_id: "member-1",
    event_type: "expense_created",
    entity_id: "exp-1",
    event_key: "expense_created:exp-1",
    created_at: "2026-12-22T00:00:00Z",
  },
};

test("rejects missing or wrong webhook secret with 401", async () => {
  const res = await handlePushRequest(
    makeRequest(SAMPLE_INSERT_PAYLOAD, "wrong-secret"),
    makeDeps(
      async () => ({ data: null, error: null }),
      async () => new Response("ok")
    )
  );
  assert.equal(res.status, 401);
});

test("returns HTTP 502 when complete_push_delivery returns ok=false or RPC error", async () => {
  const rpcCalls: string[] = [];
  const res = await handlePushRequest(
    makeRequest(SAMPLE_INSERT_PAYLOAD),
    makeDeps(
      async (name) => {
        rpcCalls.push(name);
        if (name === "get_push_targets_for_notification") {
          return {
            data: {
              active: true,
              user_id: "user-1",
              tokens: [{ id: "tok-1", token: "fcm_tok_0123456789abcdefgh", locale: "tr" }],
            },
            error: null,
          };
        }
        if (name === "claim_push_delivery") {
          return { data: { claimed: true, attempt_count: 1 }, error: null };
        }
        if (name === "complete_push_delivery") {
          return { data: { ok: false, error: "not_found" }, error: null };
        }
        return { data: null, error: null };
      },
      async () => new Response("{}", { status: 200 })
    )
  );

  assert.equal(res.status, 502);
  const body = (await res.json()) as Record<string, unknown>;
  assert.equal(body.ok, false);
  assert.equal(body.failed, 1);
  assert.equal(body.sent, 0);
  assert.deepEqual(rpcCalls, [
    "get_push_targets_for_notification",
    "claim_push_delivery",
    "complete_push_delivery",
  ]);
});

test("honors large FCM Retry-After by deferring immediately and persisting p_retry_after_seconds", async () => {
  let fetchAttempts = 0;
  let completionParams: Record<string, unknown> | null = null;

  const res = await handlePushRequest(
    makeRequest(SAMPLE_INSERT_PAYLOAD),
    makeDeps(
      async (name, params) => {
        if (name === "get_push_targets_for_notification") {
          return {
            data: {
              active: true,
              user_id: "user-1",
              tokens: [{ id: "tok-1", token: "fcm_tok_0123456789abcdefgh", locale: "tr" }],
            },
            error: null,
          };
        }
        if (name === "claim_push_delivery") {
          return { data: { claimed: true, attempt_count: 1 }, error: null };
        }
        if (name === "complete_push_delivery") {
          completionParams = params;
          return { data: { ok: true }, error: null };
        }
        return { data: null, error: null };
      },
      async () => {
        fetchAttempts += 1;
        return new Response("rate limited", {
          status: 429,
          headers: { "Retry-After": "120" },
        });
      }
    )
  );

  assert.equal(fetchAttempts, 1, "Must not sleep/retry in-process when Retry-After > 10s");
  assert.equal(res.status, 502);
  assert.equal(completionParams?.p_status, "failed");
  assert.equal(completionParams?.p_retry_after_seconds, 120);
});

test("retries transient 503 with short Retry-After and succeeds on second attempt", async () => {
  let fetchAttempts = 0;
  const sleptMs: number[] = [];
  let completionParams: Record<string, unknown> | null = null;

  const res = await handlePushRequest(
    makeRequest(SAMPLE_INSERT_PAYLOAD),
    makeDeps(
      async (name, params) => {
        if (name === "get_push_targets_for_notification") {
          return {
            data: {
              active: true,
              user_id: "user-1",
              tokens: [{ id: "tok-1", token: "fcm_tok_0123456789abcdefgh", locale: "ar" }],
            },
            error: null,
          };
        }
        if (name === "claim_push_delivery") {
          return { data: { claimed: true, attempt_count: 1 }, error: null };
        }
        if (name === "complete_push_delivery") {
          completionParams = params;
          return { data: { ok: true }, error: null };
        }
        return { data: null, error: null };
      },
      async () => {
        fetchAttempts += 1;
        if (fetchAttempts === 1) {
          return new Response("unavailable", {
            status: 503,
            headers: { "Retry-After": "2" },
          });
        }
        return new Response("{}", { status: 200 });
      },
      {
        sleepFn: async (ms) => {
          sleptMs.push(ms);
        },
      }
    )
  );

  assert.equal(fetchAttempts, 2);
  assert.equal(sleptMs.length, 1);
  assert.ok(sleptMs[0] >= 2000, "Must wait at least Retry-After seconds");
  assert.equal(res.status, 200);
  assert.equal(completionParams?.p_status, "sent");
});

test("marks UNREGISTERED token without retry and cleans it via complete_push_delivery", async () => {
  let fetchAttempts = 0;
  let completionParams: Record<string, unknown> | null = null;

  const res = await handlePushRequest(
    makeRequest(SAMPLE_INSERT_PAYLOAD),
    makeDeps(
      async (name, params) => {
        if (name === "get_push_targets_for_notification") {
          return {
            data: {
              active: true,
              user_id: "user-1",
              tokens: [{ id: "tok-1", token: "fcm_tok_0123456789abcdefgh", locale: "en" }],
            },
            error: null,
          };
        }
        if (name === "claim_push_delivery") {
          return { data: { claimed: true, attempt_count: 1 }, error: null };
        }
        if (name === "complete_push_delivery") {
          completionParams = params;
          return { data: { ok: true, token_deleted: true }, error: null };
        }
        return { data: null, error: null };
      },
      async () => {
        fetchAttempts += 1;
        return new Response('{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}', {
          status: 404,
        });
      }
    )
  );

  assert.equal(fetchAttempts, 1);
  assert.equal(res.status, 200);
  assert.equal(completionParams?.p_status, "unregistered");
  const body = (await res.json()) as Record<string, unknown>;
  assert.equal(body.cleaned_stale_tokens, 1);
});

test("RETRY_FAILED sweep reprocesses retryable deliveries and skips already-claimed duplicates", async () => {
  const res = await handlePushRequest(
    makeRequest({ type: "RETRY_FAILED" }),
    makeDeps(
      async (name, params) => {
        if (name === "list_retryable_push_deliveries") {
          return {
            data: {
              ok: true,
              items: [
                {
                  notification_id: "notif-1",
                  token_id: "tok-1",
                  household_id: "house-1",
                  event_type: "settlement_requested",
                  entity_id: "set-1",
                  user_id: "user-1",
                  token: "fcm_tok_0123456789abcdefgh",
                  locale: "tr",
                },
                {
                  notification_id: "notif-2",
                  token_id: "tok-2",
                  household_id: "house-1",
                  event_type: "member_joined",
                  entity_id: "mem-2",
                  user_id: "user-2",
                  token: "fcm_tok_9876543210abcdefgh",
                  locale: "en",
                },
              ],
            },
            error: null,
          };
        }
        if (name === "claim_push_delivery") {
          return {
            data: { claimed: params.p_notification_id === "notif-1", attempt_count: 2 },
            error: null,
          };
        }
        if (name === "complete_push_delivery") {
          return { data: { ok: true }, error: null };
        }
        return { data: null, error: null };
      },
      async () => new Response("{}", { status: 200 })
    )
  );

  assert.equal(res.status, 200);
  const body = (await res.json()) as Record<string, unknown>;
  assert.equal(body.ok, true);
  assert.equal(body.sent, 1);
  assert.equal(body.skipped_duplicates, 1);
});

test("parseRetryAfterMs supports both delay-seconds and HTTP-date headers", () => {
  const fixedNow = Date.parse("2026-12-22T01:00:00Z");
  assert.equal(parseRetryAfterMs("45", () => fixedNow), 45_000);
  assert.equal(
    parseRetryAfterMs("Tue, 22 Dec 2026 01:02:00 GMT", () => fixedNow),
    120_000
  );
  assert.equal(parseRetryAfterMs("invalid-header", () => fixedNow), null);
});
