# T08 — Ödeme Yönetimi ve T05/T06 Finansal Kapı Doğrulama Raporu

- **Görev ID:** T08 (Ödeme Yönetimi + T05/T06 Kapıları)
- **Geliştirici:** Antigravity
- **Bağımsız Reviewer:** Codex
- **Dal / Base:** `task/T08` (base: `main` @ `5f763f94`)

## Onaylanan T08 Ürün Kararları
1. **Düzeltme başlatma:** Onaylı (`CONFIRMED`) ödeme için her iki aktif taraf (ödeyen veya alıcı) düzeltme talebi başlatabilir; başlatanın ilk onayı kaydedilir (finansal etki yok), diğer ayrı aktif taraf onayladığında tek tam ters kayıt oluşur.
2. **Ters düzeltme ve süre:** Yalnız tam ters düzeltme (full reversal) desteklenir; onay süresi sınırı yoktur.
3. **Ayrılmış taraflar ve T05/T06 kapıları:** Taraflardan biri ayrılmışsa düzeltme engellenir (`MEMBERSHIP_CONFLICT`). `leave_household`, `update_expense` ve `cancel_expense` ortak bütünlük ve eşzamanlılık testleriyle doğrulanarak açıldı. Gerçek para transferi yoktur.

## Doğrulama Kanıtları
- **TDD RED aşaması:** `:domain:test` / `:data:test` (exit 1) uygulama kodu öncesinde başarısız doğrulandı.
- **Veritabanı / Auth / PostgREST / Eşzamanlılık Testleri (tamamı exit 0):**
  - `supabase/scripts/test-t08-settlements.ps1`: **25/25 pgTAP + 10/10 HTTP RPC & ortak yarış testi PASS** (`T08-R01`/`T08-R02`: rezervasyon bütünlüğü + reddedilen `create_expense` sonrası sıfır `report_periods`/yan etki regresyon testleri dahil)
  - `supabase/scripts/test-t07-security.ps1`: **29/29 pgTAP + 4/4 yarış testi PASS**
  - `supabase/scripts/test-t06-expenses.ps1`: **20/20 pgTAP + 8/8 HTTP & yarış testi PASS**
  - `supabase/scripts/test-t05-security.ps1`: **49/49 pgTAP + 7/7 yarış testi PASS**
  - `supabase/scripts/test-t03-auth.ps1` (+ `test-t05-http` + `test-t07-http`): **57/57 + 28/28 pgTAP + 34/34 Auth/PostgREST + 9/9 T05 HTTP + 6/6 T07 HTTP PASS**
  - `supabase/scripts/test-t04-auth.ps1`: **11/11 pgTAP + 22/22 GoTrue/PostgREST profil & oturum testi PASS**
- **Android CI paketi (exit 0):** `:domain:dependencies` saf Kotlin/JVM (`kotlin-stdlib` + `kotlinx-coroutines-core`); `:domain:test` (**23/23**), `:data:test` (**26/26**), `:app:testDebugUnitTest` (**7/7**) — **56/56 PASS**; `:app:assembleDebug`, `:app:lintDebug`, 3 modül `detekt` ve `ktlintCheck` **PASS**.
