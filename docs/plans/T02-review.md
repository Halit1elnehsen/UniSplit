# T02 — PostgreSQL Çekirdek Şema Geliştirme ve Doğrulama Raporu

**Tarih:** 2026-12-15
**Geliştirici:** Antigravity
**Reviewer:** Codex
**Dal:** `task/T02` (Taban: `main` @ `8f6b4a1`)

---

## 1. Uygulanan Şema Özeti (`supabase/migrations/20261215000002_create_core_schema.sql`)

### 18 Çekirdek Tablo
- Kimlik & Ev: `profiles`, `households`, `household_members`, `invitations`
- Kategoriler: `categories`, `category_translations` (6 sabit temel kategori: `groceries`, `utilities`, `rent`, `internet`, `cleaning`, `other` — her biri için `tr`, `ar`, `en` çevirileri; görsel ikon yok)
- Gider & Revizyon: `expenses`, `expense_revisions`, `expense_splits`
- Ödeme & Çift Onaylı Düzeltme: `settlements`, `settlement_corrections`, `correction_approvals`, `settlement_reversals`
- Dönem Raporlama: `report_periods`, `expense_period_postings`
- İzlenebilirlik & Güvenlik: `audit_logs`, `idempotency_keys`, `notifications`

### Bütünlük, Sınır ve Güvenlik Kısıtları
- **Onaylı sınırlar:**
  - Ev başına en fazla **20 aktif üye** (`trg_household_members_rules`, `households` satır kilidi + `left_at IS NULL` sayımı).
  - Tek gider tutarı **`1` kuruş ile `10.000.000` kuruş (`100.000 TL`)** arası (`bigint`, `Float`/`Double` yok).
  - Pay tutarı `0..10.000.000` kuruş; aktif revizyon pay toplamı ertelenebilir tetikleyiciyle (`DEFERRABLE INITIALLY DEFERRED`) `bigint` taşma kontrollü toplanıp `expense_revisions.amount_minor` ile eşitlenir.
  - Sayısal taşma (`bigint` sınır aşımı) PostgreSQL `SQLSTATE 22003` ile reddedilir (`safe_add_minor` ile testli).
- **Evler arası izolasyon:** Tüm ev içi ilişkiler `(household_id, <entity_id>)` composite FK ile aynı eve kilitlenmiştir; `expenses.current_revision_id` `(household_id, expense_id, id)` ertelenebilir composite FK ile yalnızca kendi giderinin revizyonunu gösterebilir.
- **Finansal geçmiş koruması:** `expense_revisions`, `expense_splits`, `settlement_corrections`, `correction_approvals`, `settlement_reversals`, `expense_period_postings`, `audit_logs` ve `idempotency_keys` append-only (`BEFORE UPDATE OR DELETE` reddi); `household_members`, `expenses`, `settlements` ve `report_periods` silinemez; onaylanmış/sonuçlanmış `settlements` ve kapalı `report_periods` güncellenemez; ayrılmış üyelik (`left_at IS NOT NULL`) yeniden etkinleştirilemez.
- **Varsayılan red (T03 öncesi):** 18 tablonun tamamında `ENABLE ROW LEVEL SECURITY` etkinleştirilmiş ve tüm tablo ile yardımcı fonksiyonların `PUBLIC`, `anon`, `authenticated` yetkileri açıkça `REVOKE ALL` ile kaldırılmıştır. RLS politikaları ve RPC'ler T03+ kapsamındadır.
- **Açık ürün kararları:** Davet kullanım/süre eşikleri, geçmiş üye erişimi, kısmi ters düzeltme, ay kapanış zamanı ve gider düzenleme yetkisi varsayımla kilitlenmemiştir.

---

## 2. Doğrulama Kanıtları (T02-R02 Güncel)

| Kontrol | Komut | Exit Code | Sonuç |
|---|---|---|---|
| Temiz Migration Uygulaması | `supabase db reset` | `0` | `20261215000001` ve `20261215000002` temiz uygulandı |
| pgTAP Bütünlük Testleri | `supabase test db` | `0` | `supabase/tests/001_core_schema_pgtap.sql` — **57/57 PASS** (`38` temel + `13` T02-R01 + `6` T02-R02 lineer revizyon zinciri regresyon testi) |
| İzole Eş Zamanlılık Testleri (`REPEATABLE READ`) | `.\supabase\scripts\test-t02-concurrency.ps1` | `0` | **4/4 PASS** (`--network none` geçici Postgres 17.12: 20 üye sınırı, dönem kapatma vs posting, tekrarlanan ters kayıt, dallanan düzeltme posting yarışı) |
| Yapılandırma Doğrulaması | `supabase config validate` | `0` | `valid: true`, `0` hata, `0` uyarı |
| Satır Sonu / Diff Kontrolü | `git diff --check` | `0` | Temiz |

### T02-R02 Ek P0 Düzeltmesi (Lineer Revizyon Posting Zinciri)
- `expenses.posting_lock_version` ile aynı giderin eş zamanlı posting işlemleri tüm izolasyon seviyelerinde seri hale getirildi; `uq_expense_period_postings_one_initial_per_expense` ve `uq_expense_period_postings_prev_revision` kısmi benzersiz indeksleri eklendi.
- `enforce_expense_period_posting_rules` artık her `adjustment` kaydının `previous_revision_id` değerinin o giderin **son işlenmiş revizyonuna** eşit olmasını zorunlu kılar; artan (`+50`), azalan (`-180`), değişmeyen (`0`) tutarlarda kümülatif toplamın son işlenmiş revizyon tutarına bire bir eşit olduğu (`120 == 120`) ve dallanan revizyonların reddedildiği kanıtlandı.

### T02-R01 Düzeltilen 4 Bulgu
1. **P0 — Ters ödeme bütünlüğü:** `settlement_reversals` → `settlement_corrections` `(household_id, correction_id, original_settlement_id)` composite FK ile bağlandı; düzeltme yalnızca `confirmed` ödemede, onay yalnızca `payer`/`receiver` taraflarınca, ters kayıt yalnızca her iki tarafın onayıyla ve toplam ters tutar `<= original_settlement.amount_minor` sınırı altında kabul edilir (kısmi düzeltme politikası açık bırakıldı).
2. **P0 — Kapalı dönem koruması:** `expense_period_postings` tablosuna `expense_id` ve `(household_id, expense_id, previous_revision_id)` composite FK eklendi; `BEFORE INSERT` tetikleyicisi `report_periods.posting_lock_version` güncelleyerek dönem kapatmayla sıralanır, kapalı döneme yeni kaydı reddeder (`55000`) ve `delta_amount_minor` değerini revizyon farkıyla doğrular.
3. **P1 — `REPEATABLE READ` 20 üye sınırı:** `households.lock_version` güncellemesiyle eş zamanlı işlemler tüm izolasyon seviyelerinde seri hale getirildi (`active_members = 20` garantili).
4. **P1 — `expenses.current_revision_id` ileri yönlü & boşaltılamaz:** `BEFORE UPDATE` tetikleyicisi `NULL`'a çekmeyi ve eski/aynı sürüme geri dönmeyi reddeder (`23514`); ertelenebilir `AFTER INSERT OR UPDATE` tetikleyicisi commit anında `current_revision_id IS NOT NULL` olmasını zorunlu kılar.

---

## 3. Kapsam Dışı / Sonraki Adım

- RLS politikaları (T03), Auth entegrasyonu (T04) ve Supabase Cloud işlemleri kapsam dışıdır.
- Kendi PR'ım merge edilmeyecektir; Codex bağımsız review beklenmektedir.
