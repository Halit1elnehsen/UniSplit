# T11-NOTIFICATIONS — Firebase FCM & In-App Notifications

## Scope & Architecture

- **Supported Events:**
  - `expense_created` → Deep links to `EXPENSE_DETAIL` (or `EXPENSES`)
  - `member_joined` → Deep links to `HOUSE_MANAGE`
  - `settlement_requested` → Deep links to `PAYMENTS`
  - `settlement_confirmed` → Deep links to `PAYMENTS`
  - `settlement_rejected` → Deep links to `PAYMENTS`
- **Free-Tier Architecture:**
  1. PostgreSQL RPCs (`create_expense`, `join_household`, `request_settlement`, `confirm_settlement`, `reject_settlement`) atomically insert rows into `public.notifications` with `UNIQUE (recipient_member_id, event_key)`.
  2. `supabase/migrations/20261221233000_t11_notifications_and_fcm.sql` adds:
     - `public.device_push_tokens` (RLS + `FORCE ROW LEVEL SECURITY`, zero direct `authenticated` grants, `UNIQUE (token)` for atomic account reassignment on shared devices).
     - `public.notification_push_deliveries` + `public.claim_push_delivery` (`service_role` only, persistent delivery deduplication & bounded retry ledger).
     - `register_push_token`, `unregister_push_token`, `list_my_notifications`, `mark_notification_read` (returns `newly_marked` for accurate paginated unread counts), `mark_all_notifications_read`.
     - `member_joined` notification emission in `join_household` (preserving T09-INVITE-08 8-char & legacy 64-hex support).
     - `public.notifications` added to `supabase_realtime` publication (`device_push_tokens` and `notification_push_deliveries` are intentionally excluded).
  3. Supabase Database Webhook (`INSERT` on `public.notifications`) triggers Edge Function `supabase/functions/send-push-notification/index.ts`.
  4. Edge Function verifies `X-UniSplit-Webhook-Secret` (constant-time), checks recipient is still an active member of `household_id`, claims `(notification_id, token_id)` via `claim_push_delivery` (persistent deduplication), sends **data-only** FCM HTTP v1 messages with bounded exponential backoff retries for transient errors (429/5xx/network), cleans up `UNREGISTERED` tokens, and returns HTTP 502 (`ok: false`) if any claimed delivery fails.
  5. Android uses approved **UniSplit Logo 02** (`ic_notification_unisplit.xml`), receives data-only FCM in foreground/background/terminated states via `UniSplitFirebaseMessagingService`, verifies `active_user_id == recipient_user_id` via `NotificationSessionStore` (fail-closed on offline sign-out, account switch, or token refresh while signed out), deep-links on tap, ignores cross-household push targets, connects `NotificationsFidelityScreen` to real backend data with accurate paginated unread counts, and immediately clears session + unregisters/deletes the FCM token on sign-out.

## Security & Public Repository Rules

- `google-services.json`, `**/google-services.json`, and `*firebase-adminsdk*.json` are listed in `.gitignore`.
- `app/build.gradle.kts` applies `com.google.gms.google-services` **only** when a local `app/google-services.json` file exists, so public CI and contributor builds succeed cleanly without committing Firebase configuration.
- Firebase service account private keys (`FCM_SERVICE_ACCOUNT_JSON`) and `PUSH_WEBHOOK_SECRET` are NEVER placed in the Android APK or GitHub repository; they live solely in Supabase Edge Function secrets.

## Project Owner Setup Checklist (Firebase + Supabase Cloud)

Perform these steps manually when ready to enable live push delivery on Supabase Cloud (all free-tier):

1. **Firebase Console (Spark Plan — Free):**
   - Create a Firebase project (e.g. `UniSplit`) on the free **Spark** plan.
   - Add an Android app with package name **`com.unisplit`**.
   - Download `google-services.json` and place it locally at `app/google-services.json` (git-ignored; never commit).
   - Go to **Project Settings → Service accounts → Generate new private key** and save the JSON safely outside the repository.
2. **Supabase Cloud — Migration:**
   - Apply `supabase/migrations/20261221233000_t11_notifications_and_fcm.sql` to your Supabase Cloud project (after PR merge).
3. **Supabase Cloud — Edge Function & Secrets:**
   - Generate a random 32+ byte hex secret for `PUSH_WEBHOOK_SECRET`.
   - Set Edge Function secrets:
     - `supabase secrets set PUSH_WEBHOOK_SECRET="<your-random-secret>"`
     - `supabase secrets set FCM_SERVICE_ACCOUNT_JSON='<contents-of-service-account-json>'`
   - Deploy the Edge Function:
     - `supabase functions deploy send-push-notification --no-verify-jwt`
     - *(Note: `--no-verify-jwt` is safe here because the function enforces constant-time verification of `X-UniSplit-Webhook-Secret` on every request.)*
4. **Supabase Cloud — Database Webhook:**
   - In Supabase Dashboard → **Database → Webhooks → Create a new hook**:
     - **Table:** `public.notifications`
     - **Events:** `INSERT`
     - **Type:** `Supabase Edge Functions` → `send-push-notification`
     - **HTTP Headers:** `X-UniSplit-Webhook-Secret: <same-secret-as-above>`
5. **Free Automatic Retry Scheduler (GitHub Actions — Free on Public Repos):**
   - `.github/workflows/push-retry-scheduler.yml` runs every 5 minutes (and via manual `workflow_dispatch`) to reprocess `failed` (respecting persisted `next_retry_at` / `Retry-After`) and lease-expired `processing` deliveries.
   - In GitHub Repository **Settings → Secrets and variables → Actions**, add:
     - `SUPABASE_PUSH_FUNCTION_URL`: `https://<project-ref>.supabase.co/functions/v1/send-push-notification`
     - `PUSH_WEBHOOK_SECRET`: `<same-secret-as-above>`
   - Until these two secrets are configured, the workflow safely exits `0` without errors.
6. **Build & Test on Device:**
   - Rebuild the Android APK locally with `app/google-services.json` present.
   - Sign in on two accounts in the same household and verify foreground, background, and app-closed push notifications with UniSplit Logo 02.
