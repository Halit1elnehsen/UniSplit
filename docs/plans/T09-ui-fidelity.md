# T09 — UI Fidelity (Approved HTML Prototype → Jetpack Compose)

## Goal
Implement high-fidelity Jetpack Compose screens, theme tokens, custom SVG-path vector icons, spring/ripple/skeleton/toast animations, Light/Dark palettes, and TR/EN/AR RTL localization matching the owner-approved HTML prototype (`unisplit_s_cak_tema_prototip (2).html`), strictly isolated on branch `antigravity/T09-ui-fidelity` without interfering with Codex's active Auth/OTP, CI, or PR #12 work.

## Scope & Conflict Isolation
- **Included (New conflict-free package `com.unisplit.presentation.uifidelity`):**
  - `theme/UniSplitFidelityTheme.kt`: Exact Warm Earthy Material 3 Light & Dark palettes, extended semantic tokens (`surfaceFlat`, `success/Bg`, `warning/Bg`, `errorBg`, `neutral/Bg`, `navBg`, `navIndicator`), `Fraunces` + `Plus Jakarta Sans` variable fonts with `tabular-nums`, category & avatar color palettes, and RTL `LocalLayoutDirection`.
  - `components/UniSplitIcons.kt`: 24 custom stroke-1.9 `ImageVector` icons ported directly from HTML `SVG_ICONS` and bottom navigation SVG paths.
  - `components/UniSplitMotion.kt`: Spring press feedback (`0.96f`, damping `0.55f`), Material ripple, `WarmScreenTransition` (`220ms` fade + `6dp` vertical slide), `WarmSkeletonDashboard` shimmer, `WarmToastBanner` (`3200ms` auto-dismiss + close), `WarmStateOverlay` (`EMPTY`, `OFFLINE`, `ERROR`, `UNAUTHORIZED`, `SESSION_EXPIRED`, `FINANCIAL_BLOCKED`), `WarmTopBar`, `WarmBottomNavBar`, `WarmQuickExpenseFab`.
  - `model/FidelityMoneyFormatter.kt` & `model/UiFidelityModels.kt`: Exact `BigDecimal`/`Long` kuruş formatting/parsing (zero `Float`/`Double`) and immutable backend-driven UI models (zero demo data, zero fake client-side financial calculations).
  - `screens/HouseholdFidelityScreens.kt`: `NoHousehold`, `CreateHousehold`, `JoinHousehold`, `HouseholdManage` (admin-only invite controls, member list, transfer confirmation dialog, leave button).
  - `screens/DashboardFidelityScreen.kt`: Greeting + household header, notification bell with badge, Net Balance hero card, Total Debt / Total Receivable summary tiles, Monthly House Total & My Share tiles, Record Payment quick action, Pending Payment Requests banner (always reachable), Recent Activity list, FAB, Bottom Nav.
  - `screens/ExpensesFidelityScreens.kt`: `ExpensesList` (category filter chips), `ExpenseForm` (add/edit, 3-column category grid, equal/custom split powered by `:domain` `ExpenseSplitCalculator`, exact-match indicator, honest "Coming Soon" receipt card, cancel confirmation dialog), `ExpenseDetail` (share breakdown + immutable revision history).
  - `screens/DebtsFidelityScreens.kt`: `DebtsList` (`Who I Owe` / `Who Owes Me` segmented tabs, Leaf empty state), `DebtDetail` (rollover, pending reserved, max payable).
  - `screens/PaymentsFidelityScreens.kt`: `PaymentsList` (no-transfer notice, receiver approve/reject, payer cancel, payment history, reversal entry point), `PaymentForm` (creditor selector, debt breakdown, full/partial toggle), `PaymentCorrection` (immutable original notice, dual-sided approval statuses).
  - `screens/ReportsFidelityScreen.kt`: Exact HTML report layout (period pill, GMT+3 note, category bars, member expenses, reconciliation) + honest unavailable state when server report data is not yet enabled (T10).
  - `screens/NotificationsFidelityScreen.kt`: Exact HTML notifications list + honest empty state when realtime/notifications feed is not yet connected.
  - `screens/ProfileFidelityScreen.kt`: Account card, working TR/EN/AR language & Light/Dark theme switchers, Sign Out confirmation dialog, and honestly disabled Email Change & Delete Account rows until backend support exists.
  - Dedicated localized resources: `values/`, `values-tr/`, `values-en/`, `values-ar/uifidelity_strings.xml`.
- **Excluded (Left for Codex / Integration Stage):**
  - Auth/OTP screens (`AuthScreen.kt`, `AuthViewModel.kt`, `data/auth/**`, `domain/auth/**`).
  - `MainActivity.kt` integration wiring (avoiding merge conflicts with PR #12).
  - `.github/workflows/android-ci.yml`.
  - Backend migrations, RLS, and financial rules (`supabase/**`, `domain/**`, `data/**`).

## Visual Comparison Matrix (HTML Prototype vs Compose Implementation)

| Prototype Module | HTML Screen | Compose Screen | Status |
|---|---|---|---|
| A. Auth | Splash / Login / OTP / Profile Setup | *Not modified (Codex active scope)* | Deferred to integration |
| B. Household | `house-none`, `house-create`, `house-join`, `house-manage` | `HouseholdFidelityScreens.kt` | Completed |
| C. Dashboard | `dashboard` | `DashboardFidelityScreen.kt` | Completed |
| D. Expenses | `expenses`, `expense-add`, `expense-detail` | `ExpensesFidelityScreens.kt` | Completed |
| E. Debts | `debts`, `debt-detail` | `DebtsFidelityScreens.kt` | Completed |
| F. Payments | `payments`, `payment-add`, `payment-correction` | `PaymentsFidelityScreens.kt` | Completed |
| G. Reports | `reports` | `ReportsFidelityScreen.kt` (honest empty state until T10) | Completed |
| H. Notifications | `notifications` | `NotificationsFidelityScreen.kt` (honest empty state until T10) | Completed |
| I. Profile | `profile` | `ProfileFidelityScreen.kt` (email change & delete honestly disabled) | Completed |
| States & Motion | Skeleton, Toast, Empty/Offline/Error/Blocked overlays, Spring & Ripple | `UniSplitMotion.kt` | Completed |

## PNG Screenshot & Color Verification Note
- `UniSplitFidelityThemeTest.kt` guards 1:1 Light/Dark color token parity against every CSS variable in `.m3-theme-light` and `.m3-theme-dark` of the approved HTML prototype plus the 6 category colors.
- `UiFidelityScreenshotTest.kt` follows Compose's single-`setContent`-per-test contract, saves real PNGs via `MediaStore` (`Pictures/UniSplit Fidelity CI`), covers all 16 screens in Light & Dark themes + 4 Arabic RTL layouts + controlled-clock shimmer skeleton + Toast/Overlay/Transition animation verification (38 PNGs total).
- Dedicated conflict-free CI workflow `.github/workflows/ui-fidelity-ci.yml` + `.github/scripts/validate_ui_fidelity_png.py` runs `UiFidelityScreenshotTest` on an Android 35 emulator, validates every PNG signature/dimensions/trailer, and uploads the verified PNG artifact without touching `.github/workflows/android-ci.yml`.
