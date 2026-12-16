# T05 Ev ve Üye Yönetimi Implementation Plan

**Goal:** Ev oluşturma, davet, katılma ve yönetici devrini güvenli ve atomik hale getirmek.
**Architecture:** PostgreSQL RPC'leri auth.uid() ile kimlik doğrular, ortak ev kilidini kullanır. Android saf Kotlin sözleşmeleri üzerinden mevcut Supabase istemcisine bağlanır.
**Tech Stack:** Kotlin, Supabase, PostgreSQL, pgTAP, JUnit.
**Spec:** [Master Plan](../MASTER_PLAN.md), [iş kuralları](../BUSINESS_RULES.md), [güvenlik](../SECURITY.md), [RPC](../API_CONTRACT.md).

## Global Constraints
- Tek aktif ev, evde en fazla 20 aktif üye ve tek yönetici.
- Davet 24 saatlik ve tek kullanımlık. Ham token saklanmaz veya loglanmaz.
- 15 dakikada en fazla 5 başarısız deneme. Kapsam proje sahibi kararıyla kullanıcı bazındadır.
- Doğrudan tablo yazmaları kapalıdır. Kimlik auth.uid() ile alınır.
- Ayrılma, çıkarma ve arşivleme finansal kapılar doğrulanana kadar kapalıdır. T06 başlamaz.

## Review Focus
1. Aynı kişinin iki eve eşzamanlı katılması.
2. Aynı davetin iki kez tüketilmesi.
3. Son kapasite yuvası ve yönetici devri yarışı.
4. Geçersiz davet denemelerinin rollback ile kaybolması.
5. Eski idempotency yanıtıyla yetki aşılması.

## Task 1 — Veritabanı
**Files:** `supabase/migrations/20261216130000_t05_household_management.sql` ve `supabase/tests/004_household_management_pgtap.sql`.
**Interfaces:** get_my_household, create_household, create_invitation, join_household, transfer_ownership JSONB sonuç zarfları.
- [x] RED: yetkisiz erişim, idempotency, davet ve sahiplik testlerini yaz ve çalıştır.
- [x] GREEN: dar yetkili RPC'leri, kilit ve atomik kayıtları uygula.
- [x] pgTAP ve mevcut RLS testlerini çalıştır.

## Task 2 — Yarış ve entegrasyon
**Files:** `supabase/scripts/test-t05-security.ps1` ve `test-t05-races.ps1`.
**Interfaces:** İzole PostgreSQL ve bağımsız bağlantılar.
- [x] RED/GREEN: tek aktif üyelik, tek kullanımlık davet, kapasite ve transfer yarışlarını doğrula.
- [x] T03/T04 regresyonlarını çalıştır.

## Task 3 — Android
**Files:** domain ve data household paketleri, ilgili testler, `HouseholdModule.kt`, `SupabaseServices.kt` ve sürüm kataloğu.
**Interfaces:** HouseholdRepository; SDK yalnız data katmanında.
- [x] RED: sözleşme ve hata eşleme testlerini yaz.
- [x] GREEN: repository ve güvenli token üretimini uygula.
- [x] Build, birim test, Lint, Detekt ve Ktlint çalıştır.

## Task 4 — Teslim
**Files:** README, SECURITY, API_CONTRACT, DECISION_LOG, PROJECT_STATUS.
- [x] Test kanıtlarını ve açık kapıları belgele.
- [x] Diff ve sır taraması yap, görev dalını push et, PR aç ve Antigravity review iste.

## Self-Review
Kapsam, kilit sırası, tekrar güvenliği, RLS ve başarısız denemeler yerel testlerle doğrulandı. Finansal kapı gerektiren işlemler kapalıdır. Doğrulama sonuçları [T05 doğrulama raporunda](T05-validation.md) yer alır.
