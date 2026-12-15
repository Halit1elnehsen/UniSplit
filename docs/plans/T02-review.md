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

## 2. Doğrulama Kanıtları

| Kontrol | Komut | Exit Code | Sonuç |
|---|---|---|---|
| Temiz Migration Uygulaması | `supabase db reset` | `0` | `20261215000001` ve `20261215000002` hatasız uygulandı |
| pgTAP Bütünlük Testleri | `supabase test db` | `0` | `supabase/tests/001_core_schema_pgtap.sql` — **38/38 geçti** (`Result: PASS`) |
| Yapılandırma Doğrulaması | `supabase config validate` | `0` | `valid: true`, `0` hata, `0` uyarı |
| Satır Sonu / Diff Kontrolü | `git diff --check` | `0` | Temiz |

---

## 3. Kapsam Dışı / Sonraki Adım

- RLS politikaları (T03), Auth entegrasyonu (T04) ve Supabase Cloud işlemleri kapsam dışıdır.
- Kendi PR'ım merge edilmeyecektir; Codex bağımsız review beklenmektedir.
