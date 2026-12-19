# T09-INTEGRATION — Fidelity screens and authenticated flows

## Goal

Combine the owner-approved T09 authentication and UI-fidelity changes and make the approved Fidelity screens the authenticated application experience. Existing Supabase repositories and RPCs remain the source of truth.

## Scope

- Integrate PR #12 at `40ad21c2af8168095dca3bb84660e8e79bc77912` and PR #13 at `38a368b936aaacfe76b35151e1190649810fcb40` on a separate integration branch.
- Route authenticated users through Fidelity screens for household setup/management, dashboard, expense list/create/detail, debts, payment list/request, profile, reports, notifications, and payment correction entry.
- Bind household, invite, owner transfer, expense, revisions, pairwise debt, monthly carryover, and settlement actions to existing domain repositories and RPC implementations.
- Keep Supabase OTP at six digits and retain the T09 authentication behavior.
- Keep unavailable features visibly unavailable; never invent monthly totals, reports, notifications, correction approvals, or expense cancellation/edit capability.
- Preserve T05/T06 financial operation gates and do not touch Supabase Cloud.

## Out of scope

- New logo, custom animation guide, T10 or other new feature work.
- Cloud migration/application, production data, or secret/local credential inspection.
- Enabling household leave/removal/archive, expense edit/cancel, correction approval UI, reports, notification reads, email/profile changes, or account deletion without their supported contracts and approvals.

## Files

- `app/src/main/kotlin/com/unisplit/MainActivity.kt`
- `app/src/main/kotlin/com/unisplit/presentation/dashboard/**`
- `app/src/main/kotlin/com/unisplit/presentation/uifidelity/integration/**`
- `app/src/main/kotlin/com/unisplit/presentation/uifidelity/model/**`
- `app/src/main/kotlin/com/unisplit/presentation/uifidelity/screens/**`
- `app/src/main/res/values*/uifidelity_strings.xml`
- `app/src/test/kotlin/com/unisplit/presentation/uifidelity/integration/**`
- `app/src/test/kotlin/com/unisplit/presentation/dashboard/DashboardViewModelTest.kt`
- `data/src/main/kotlin/com/unisplit/data/settlement/RemoteSettlementRepository.kt`
- `domain/src/main/kotlin/com/unisplit/domain/settlement/SettlementModels.kt`
- `docs/plans/T09-integration.md`, `docs/PROJECT_STATUS.md`

## Interfaces and rules

- `MainActivity` routes authenticated sessions to `FidelityApplication`; Auth screens and the six-digit Supabase OTP flow remain in the existing Auth feature.
- `FidelityApplication` maps typed user actions to `DashboardActions`. It does not call Supabase or compute authoritative finance values.
- `FidelityUiMapper` adapts domain results for Compose. Missing balance/report/notification data stays unavailable; it is never replaced by fabricated zero totals or demo rows.
- `DashboardViewModel` remains the application boundary to household, balance, expense, and settlement repositories. Amounts remain integer kuruş (`Long`).
- Invite token generation uses the existing secure token generator and repository hashing/RPC path. Invite controls are owner-only. Household leave is disabled because no approved leave repository/RPC exists.
- Expense detail loads real revision history. Editing and cancellation remain unavailable because the client repository has no corresponding operation.
- Payment request/confirm/reject/cancel use existing settlement RPCs. Correction entry remains unavailable because no authenticated correction-list/approval UI contract is present.
- UI language selection updates resource locale, RTL direction, and category locale. Theme selection uses the approved light/dark palette.

## Migration requirement

The approved PR #12 migration `supabase/migrations/20261218120000_t09_household_context.sql` replaces `public.get_my_household()` to return caller-only `current_member_id`. The app needs this field to match server-calculated balances to the signed-in member. The migration is required in the target Supabase environment before the integrated app can retrieve household context. Cloud application state was not inspected or changed by this task; the project owner previously reported that T09 migration had not been applied. Apply only through the separately approved deployment process.

## Verification

- RED: mapper test initially failed because the mapper had not been implemented. The implemented mapping and unavailable-balance test passed.
- Unit: `:app:testDebugUnitTest` passed 35/35, `:domain:test` 27/27, `:data:test` 30/30.
- Build: `:app:assembleDebug` passed; debug APK was produced.
- Lint: `:app:lintDebug` passed with 0 errors and 32 warnings (mostly dependency update notices and existing resource/style warnings).
- Static analysis: app/domain/data Detekt and Ktlint checks passed.
- Instrumentation source: `:app:compileDebugAndroidTestKotlin` passed, including the new authenticated household navigation smoke tests and existing Fidelity screenshot suite.
- Emulator: no local Android device or AVD is available. `:app:connectedDebugAndroidTest` has not run locally; require the post-push CI emulator result before considering emulator verification complete.
- Security regression: retain existing auth, RLS, idempotency, integer-amount, and repository/RPC tests; do not connect to Cloud.

## Acceptance

- Both approved SHAs are ancestors of the integration branch.
- Authenticated app renders the approved Fidelity screen flow and all supported actions call existing repositories/RPCs.
- No sample data, fake success, unsupported enabled operation, or client-side authoritative financial computation is introduced.
- Required local checks and CI evidence are accurately reported.
- Open a main-targeted integration PR and request Antigravity review; do not merge.
