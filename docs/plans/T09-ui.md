# T09 — Compose dashboard and core flows

## Goal

Port the owner-approved warm earthy HomeLedger-inspired visual language and supported screens from `unisplit_s_cak_tema_prototip (2).html` into native Compose. Use existing authenticated repositories and server RPCs for all household and financial data.

## Scope

- Restyle the existing authentication form to match the approved palette and Fraunces / Plus Jakarta Sans typography.
- Preserve the approved authentication reference structure: dark rounded brand header, two-line headline, original hero photograph, pill segmented sign-in/sign-up tabs, labeled rounded fields, password visibility control, warm action button, and privacy footer. The registration form includes full name, email, password, and password confirmation and remains scrollable on short screens.
- Implement Supabase email-signup verification with a six-digit email OTP, resend cooldown, and verification feedback; keep unsupported password recovery and Google actions visibly unavailable.
- Preserve the HTML sample's actual JPEG hero asset without importing its demo behavior or financial JavaScript.
- Implement dashboard, household empty/create/join, expenses list/create, pairwise debts, settlement list/request/confirm/reject/cancel, and a basic profile/sign-out view.
- Preserve the reference palette, type hierarchy, rounded cards, bottom navigation, FAB, screen entrance and press animations.
- Add `current_member_id` to the caller-only `get_my_household` response. The authenticated client needs its membership ID to identify its own server-calculated balance pairs and settlement actions. Keep existing fields and access grants unchanged.
- Parse and format amounts with integer kuruş and decimal arithmetic. PostgreSQL RPC responses remain authoritative.
- Display real loading, empty, error and success states. Do not seed preview or demo records.

## Out of scope

- Monthly reports, notification center / realtime, account deletion, email changes, profile editing, receipts, Google sign-in wiring, payment correction approvals, member removal, and household archival. Controls for unsupported actions are omitted or visibly disabled.
- Copying HTML JavaScript state, demo fixtures, or financial calculation helpers.
- Changing backend authorization or direct table grants. No production database access.

## Files

- `app/src/main/kotlin/com/unisplit/presentation/dashboard/**`
- `app/src/main/kotlin/com/unisplit/presentation/designsystem/**`
- `app/src/main/kotlin/com/unisplit/MainActivity.kt`
- `app/src/main/res/font/**`, `app/src/main/res/values*/strings.xml`
- `app/src/androidTest/**`, `app/src/test/kotlin/com/unisplit/presentation/dashboard/**`
- `app/build.gradle.kts`, `gradle/libs.versions.toml`
- `domain/src/main/kotlin/com/unisplit/domain/household/Household.kt`
- `data/src/main/kotlin/com/unisplit/data/household/RemoteHouseholdRepository.kt`
- `supabase/migrations/*t09_household_context.sql`
- `supabase/tests/004_household_management_pgtap.sql`
- `supabase/scripts/test-t05-security.ps1`, `supabase/scripts/test-t05-http.ps1`
- `docs/API_CONTRACT.md`, `docs/PROJECT_STATUS.md`, `docs/plans/T09-ui.md`, `docs/fonts/**`

## Interfaces

- `MainActivity` routes authenticated `AuthState` into `DashboardViewModel.start(userId, email)`; the view model consumes the existing `HouseholdRepository`, `HouseholdBalanceRepository`, `ExpenseRepository`, and `SettlementRepository` interfaces.
- UI emits typed actions. It never calls Supabase or computes authoritative balances.
- The displayed pairwise balances and net position come from the backend RPC. Payment input may be prefilled/limited using those results and pending requests, but the settlement RPC remains the final authority.
- `get_my_household()` adds only `current_member_id` for the authenticated caller, while retaining the existing household and member fields.
- Settlement requests, approvals, rejections and cancellations call existing RPC-backed repositories with stable per-action idempotency keys.

## Validation

- `MoneyTextTest` covers exact kuruş parse/format and invalid inputs; Compose UI tests cover empty-household and dashboard/backend-model states plus real navigation callback behavior.
- `AuthScreenTest` covers the hero image, headline, segmented tabs, registration fields, six OTP digit cells, countdown, and invalid-code feedback. Domain tests reject anything except six ASCII digits; repository and ViewModel tests cover verification, resend, and session policy.
- Android test sources compile locally; actual device execution is delegated to the PR CI emulator because no local AVD/device is installed or connected.
- Local isolated PostgreSQL/Auth/PostgREST tests verify the membership-context response and rerun T03–T08 security regressions. `supabase/scripts/test-t09-auth-otp.ps1` starts isolated GoTrue, Mailpit, a temporary confirmation-template server, and PostgreSQL; it verifies six-digit signup OTP delivery, invalid-code rejection, resend, successful confirmation, and one-time use. The template is local test data only.
- `:app:assembleDebug`, unit tests, `:app:lintDebug`, Detekt, Ktlint, connected UI tests where an Android device is available, and GitHub Actions CI.
- Scan changed files and commit contents for secrets, personal data, copied HTML demo fixtures, and floating-point financial arithmetic.

- CI screenshot extraction calls the Android SDK `platform-tools/adb` by absolute SDK path and rejects empty PNGs. A fresh GitHub Actions run must verify artifact collection; the fix is not treated as CI-verified until that run succeeds.

## Acceptance

- Supported screens reflect the approved visual reference and consume authenticated backend results only.
- Failed or unavailable calls are never shown as successful. Financial amounts remain exact to the kuruş.
- Disabled/unimplemented features do not navigate into a fake working flow.
- Backend and client regression tests, available Android tests, build, lint, and CI pass.
- Open a main-targeted PR and request Antigravity review. Codex does not merge its own PR.

## Review düzeltmeleri — R01

- Dashboard ödeme geçmişine bekleyen talep olmasa da ana ekrandaki "Payments and history" kartından erişilir; bekleyen talepler varsa aynı kart mevcut bekleyen talep sayısını gösterir.
- Success feedback yalnız toast'ın kendi 2,2 saniyelik zamanlayıcısı tarafından temizlenir.
- Ev oluşturma, davetle katılma, gider oluşturma ve ödeme talebi formlarındaki payload alanı değişince ilgili idempotency anahtarı sıfırlanır; aynı form payload'ı için ağ retry'si aynı anahtarı korur.
- `DashboardViewModelTest` bu dört işlem için retry anahtarını ve payload değişimini doğrular.
- Compose UI testleri başarı bildirimi süresini, boş ödeme geçmişine navigasyonu ve onaylı Auth/Dashboard görünümünün açık/koyu PNG görüntülerini doğrular. CI iş akışı dört PNG'yi commit'e özel GitHub Actions artefaktı olarak yükleyecek şekilde yapılandırıldı; gerçek artefakt henüz CI koşusunda doğrulanmadı.
- Yerel Auth entegrasyon kanıtı `supabase/scripts/test-t04-auth.ps1` ile gerçek GoTrue/PostgREST servislerinde 11/11 pgTAP ve 22/22 Auth/profil/oturum kontrolüdür. Google OAuth bu doğrulamaya dahil değildir; kapalı yapılandırma senaryosu fail-closed kontrolüdür.
- Doğrulama: `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug`, Detekt, Ktlint ve Android test kaynak derlemesi. Bu çalışma ağacında AVD/bağlı cihaz yok; instrumentation testleri CI Android emülatöründe koşar. Cihaz üzerinde yerel başarılı test sonucu iddia edilmez.


## T09-R02 — Email OTP and CI screenshot collection

- The failing screenshot artifact step used bare `adb`, which was absent from the runner PATH. It now uses `$ANDROID_HOME/platform-tools/adb`, checks the executable, removes stale PNGs before collection, and rejects missing/empty screenshots. CI has not yet rerun against this revision.
- The signup verification state now accepts a six-digit ASCII code and calls Supabase Kotlin `verifyEmailOtp(type = OtpType.Email.EMAIL, email, token)`. Signup resend calls `resendEmail(OtpType.Email.SIGNUP, email)`. Invalid/expired codes are mapped to a sanitized domain error; anonymous sessions remain rejected.
- The UI follows the approved warm palette, with a pulsing envelope, six LTR digit cells, digit pop, invalid-code shake, countdown, resend status, and success check animation. TR/EN/AR copy is added. OTP and password values are not logged.
- The local GoTrue integration explicitly serves an OTP template containing `{{ .Token }}` to a disposable stack. The Supabase Cloud template was not accessed or changed; the real signup confirmation template must render `{{ .Token }}` (rather than only `{{ .ConfirmationURL }}`) for users to receive the six-digit code. Cloud readiness remains unverified.
- Test evidence on 2026-12-19: domain+data tests passed; app unit tests and Android test-source compilation passed; assembleDebug and lintDebug passed; the local T04 GoTrue/PostgREST suite passed (11 pgTAP + 22 Auth/security checks); local T09 OTP integration passed 7/7. No local Android device/emulator is connected, so Compose instrumentation execution and screenshot artifact upload await CI.

## T09-R03 — Antigravity review corrections

- OTP title, digits, placeholders, borders, resend links, and success feedback now use the approved light/dark Compose theme tokens. Recovery is labeled “coming soon” in each locale and has no click action.
- Sign-out and return-to-sign-in clear all OTP state and cancel the resend timer/request. A generation guard prevents a late resend result from restoring cleared UI state.
- CI captures six Compose images, including OTP in light and dark modes. Instrumentation writes them to the shared Pictures collection so they remain retrievable after the test runner exits. CI pulls each exact file; a standard-library PNG validator requires the full set, validates PNG signature, chunk CRCs/order, image data decoding, and scanline structure, and fails on missing or corrupt screenshots.
- First CI run confirmed the validator correctly rejects `run-as` error text, but revealed that the target package is unavailable after the test runner exits. Screenshot storage/extraction was changed to use the shared Pictures collection. CI run 50406971509 passed all steps, including Compose instrumentation, screenshot collection, PNG validation, artifact upload, Detekt, and Ktlint. The downloaded artifact contained exactly six decodable 1080×1920 PNGs (Auth, OTP, Dashboard; light and dark); the validator also passed against the downloaded files.
