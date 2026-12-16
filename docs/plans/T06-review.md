# T06 — Gider Yönetimi Geliştirme ve Doğrulama Raporu

- **Görev ID:** T06 (Gider Yönetimi)
- **Geliştirici:** Antigravity
- **Bağımsız Reviewer:** Codex
- **Dal / Base:** `task/T06` (base: `main` @ `401aed2e`)

## Onaylanan T06 Ürün Kararları
1. **Ödeyen (`payer`) seçimi:** Her aktif üye, evdeki herhangi bir aktif üyeyi ödeyen olarak seçebilir; ödeyen katılımcı olmak zorunda değildir.
2. **Geriye tarihli ilk gider (`expense_date`):** Yalnızca kapanmamış (açık) dönemlere izin verilir; kapanmış dönem (`PERIOD_CLOSED`) ve `Europe/Istanbul` yarın+ gelecek tarihler (`INVALID_INPUT`) reddedilir.
3. **Eşit bölme artığı ve düzenleme/iptal kapısı:** Kuruş artığı artan `member_id` (UUID) sırasıyla deterministik dağıtılır. `update_expense` ve `cancel_expense` T07/T08 doğrulanana kadar kapalı tutulmuştur (açıldığında yetki yalnız kaydı oluşturan aktif üyeye aittir).

## Mimari ve Güvenlik Özeti
- **PostgreSQL (`supabase/migrations/20261216140000_t06_expense_management.sql`):** `list_categories`, `create_expense`, `list_household_expenses`, `get_expense_revisions` (`SECURITY DEFINER`, `SET search_path = ''`, `OWNER TO postgres`, yalnız `authenticated` EXECUTE). Kilit sırası T05 ile özdeş (`lock_household_actor` → `lock_household` → `report_periods FOR UPDATE`). Atomik olarak gider + revizyon v1 + paylar + dönem kaydı (`initial`) + `audit_logs` + diğer aktif üyelere `notifications` (BR-015) oluşturur. Doğrudan tablo yazma izinleri ve `update_expense`/`cancel_expense` kapalı kalır.
- **Android `:domain` (saf Kotlin/JVM):** `ExpenseModels.kt`, `ExpenseSplitCalculator.kt` (`MinorAmount` / `Long` kuruş; `Float`/`Double` yok; `Math.addExact` taşma koruması), `ExpenseRepository.kt`. `:domain:dependencies --configuration runtimeClasspath` yalnızca `kotlin-stdlib` ve `kotlinx-coroutines-core` içerir.
- **Android `:data` & `:app` DI:** `RemoteExpenseRepository.kt`, `SupabaseKtExpenseGateway.kt`, `UnconfiguredExpenseRepository.kt`, `SupabaseServices.kt` paylaşımı, `ExpenseModule.kt`. Nihai görsel tasarıma müdahale edilmedi.

## Doğrulama Kanıtları
- **TDD RED aşaması:** `:domain:test` (exit 1), `:data:test` (exit 1) uygulama öncesi başarısız doğrulandı.
- **Veritabanı / Auth / PostgREST / Yarış testleri (tamamı exit 0):**
  - `supabase/scripts/test-t06-expenses.ps1`: **20/20 pgTAP + 8/8 HTTP RPC & eşzamanlı idempotency yarış testi PASS**
  - `supabase/scripts/test-t05-security.ps1`: **49/49 pgTAP + 7/7 yarış testi PASS**
  - `supabase/scripts/test-t03-auth.ps1` (+ `test-t05-http.ps1`): **57/57 + 28/28 pgTAP + 34/34 Auth/PostgREST + 9/9 T05 HTTP PASS**
  - `supabase/scripts/test-t04-auth.ps1`: **11/11 pgTAP + 22/22 GoTrue/PostgREST profil & oturum testi PASS**
- **Android CI paketi (exit 0):** `:app:assembleDebug`, `:domain:test` (**17/17**), `:data:test` (**19/19**), `:app:testDebugUnitTest` (**7/7**), `:app:lintDebug`, 3 modül `detekt` ve `ktlintCheck` **PASS** (0 hata, 0 atlanan).
