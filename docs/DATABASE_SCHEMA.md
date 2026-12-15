# PostgreSQL şema taslağı (migration değil)
UUID kimlikler; amount_minor bigint kuruş; timestamptz olay zamanı; date gider tarihi. T02 bağımsız inceleme ve migration testleri öncesi aşağıdaki model kesin fiziksel şema sayılmaz.

| Tablo | Ana alanlar / kısıtlar |
|---|---|
| profiles | id FK auth.users, display_name, language, created_at |
| households | id, name, created_by, created_at, archived_at |
| household_members | id, household_id, user_id, role, joined_at, left_at; user_id için WHERE left_at IS NULL unique index |
| invitations | id, household_id, token_hash, expires_at, status, created_by |
| categories | id, code unique, yerelleştirilebilir kategori kodu. Çeviri saklama biçimi T02 öncesi açık karar. |
| expenses | id, household_id, created_by_member_id, current_revision_id |
| expense_revisions | id, household_id, expense_id, version, payer_member_id, amount_minor, category_id, expense_date, description, reason, changed_by_member_id, status, created_at; unique(expense_id,version) |
| expense_splits | id, household_id, revision_id, member_id, amount_minor; unique(revision_id,member_id) |
| settlements | id, household_id, payer_member_id, receiver_member_id, amount_minor, status, created_at, resolved_at, resolved_by_member_id |
| settlement_corrections | id, household_id, original_settlement_id, reason, created_by_member_id, created_at. Onaylar ve ters kayıt ayrı, değişmez kayıtlara bağlanır. Fiziksel model öneri. |
| audit_logs | id, household_id, actor_member_id, action, entity_id, details, created_at |
| correction_approvals | correction_id, member_id, approved_at. Çift onayı engelleyen unique kısıtı. Öneri. |
| settlement_reversals | id, household_id, correction_id, original_settlement_id, amount_minor, created_at. Tam ters kayıt modeli için unique ilişki önerilir. Kısmi düzeltme kararı bu kısıtı etkiler. |
| report_periods / expense_period_postings | Kapanış kaydı ve değişmez dönem görüntüsü veya as-of verisi. Gider revizyon farkı, kaynak revizyonlar ve güncel kayıt dönemiyle izlenir. Öneri. |
| idempotency_keys | user_id, operation, key, request_hash, response, created_at; unique(user_id,operation,key) |
| notifications | id, household_id, recipient_member_id, event_type, entity_id, created_at, read_at, event_key unique per recipient |

T02 gereksinimleri: composite FK ile aynı evdeki üye ve gider/revizyon ilişkilerini zorla; current_revision_id yalnız kendi giderinin revizyonuna bağlanmalı (transaction içinde kontrollü ilk ekleme/deferrable tasarımı). Ödeyen ≠ alıcı; pozitif gider/ödeme; negatif olmayan paylar. Pay toplamı satırlar arası kuraldır; tek satır CHECK ile çözülemez; RPC ve uygun deferred validation ile garanti et. Aktif evde tek yönetici: partial unique ile en fazla bir, RPC ile en az bir; transfer atomik. Tarihsel üyelik korunur. Kaskad silme finansal geçmişi yok etmemeli; hesap silme/anonimleştirme politikası ayrıca tasarlanmalı.

v_pairwise_balances ve v_member_balances hesaplanır, elle yazılmaz. Güncel aktif revizyonların etkisi + CONFIRMED ödemeler ve bağlı ters kayıtlar; bir çiftin yönü ve sırası deterministik. Bir ev içinde finansal yazma ve üyelik değişikliği ortak household satır kilidinden sonra doğrulanır; kilit sırası belgelenir. Idempotency işlemi atomik; aynı anahtar/farklı payload reddedilir. Yetkisiz kullanıcıya eski kayıt yanıtı dönme.

View erişimi security_invoker (uyumlu PostgreSQL) ve RLS ile veya dışarıya kapalı view + yetkili RPC ile; ayrıcalıklı view doğrudan açılmaz. İndeksler sorgu planına göre seçilir; household_id, üyelik, expense_date, revision, settlement pair ve notification recipient sorguları test edilir.

## R01 işlem ve dönem bütünlüğü
- Tek transaction içinde önce auth.uid() varlığını doğrula. İlgili household satırını FOR UPDATE ile kilitle. Kilitten sonra aktif üyeliği ve işlem yetkisini tekrar doğrula.
- Sonra idempotency anahtarını unique kullanıcı/işlem/anahtar ile atomik edin. Hash içine ev, hedef, sürüm ve payload girer. Çakışan çağrı sonucu bekler veya kontrollü hata alır. Hash farklıysa reddedilir. Replay öncesi güncel nesne yetkisi doğrulanır.
- İlgili gider/ödeme/düzeltme satırlarını sabit ID sırasıyla kilitle. Bakiye ve rezervasyonları bundan sonra oku. Üyelik değişiklikleri de aynı ev kilidini ilk sırada alır. Birden fazla evi etkileyen işlem kapsam dışı ve reddedilir.
- Sürüm, durum, pay toplamı, taşma ve rezervasyon denetiminden sonra revizyon, pay, audit, bildirim ve idempotency yanıtını aynı transaction içinde yaz. Hata tüm finansal işlemi geri alır.
- expense_revisions, expense_splits, audit_logs ve onay/ters kayıtlar append-only olmalı. Uygulama rollerinden UPDATE/DELETE kaldırılır. DB trigger değişiklik/silmeyi reddeder. expenses.current_revision_id yalnız kontrollü RPC ile ilerler. Yetkili bakım ve veri silme politikası ayrıca karara bağlanır.
- Kapanan ayın görüntüsü veya eşdeğer değişmez dönem kayıtları korunur. Geçmiş giderin yeni revizyonu önceki ve yeni çift bazlı etkilerin farkını güncel Europe/Istanbul dönemine bir kez kaydeder. Aynı farkı güncel revizyon ve düzeltme kaydından iki kez sayma. Kapanış ile gider yazımı aynı ev kilidi altında sıralanır. Dönem kapanış ve ilk geriye tarihli gider politikası T10/T06 öncesi karara bağlanır.
- Onaylı ödeme ters kaydı iki farklı tarafın onayına bağlıdır. Asıl ödeme korunur, ters kayıt bir kez etkili olur. Aynı çiftteki bekleyen rezervasyonlar ve taşma sınırları kilit altında tekrar doğrulanır. Kısmi düzeltme açık karardır.

## T03 erişim katmanı

Fiziksel T02 tabloları korunur. T03 migration'ı tablo/kolon izinleri, SELECT politikaları ve özel üyelik yardımcılarını ekler. Tüm yazmalar ve gelecekteki RPC'ler kapalıdır. Güncel erişim matrisi [T03 güvenlik tasarımındadır](plans/T03-security-design.md).