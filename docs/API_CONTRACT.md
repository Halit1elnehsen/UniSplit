# RPC sözleşmesi — taslak
Kimlik auth.uid() ile doğrulanır. Ev, üyelik ve nesne yetkisi sunucuda kontrol edilir. Yazmalar idempotency key alır. Finansal miktarlar bigint kuruş, tarihler ISO biçimindedir. Aşağıdaki imzalar öneridir. Kesin sözleşme ilgili görevde bağımsız review bekler.

| RPC | Yetki ve etki |
|---|---|
| create_household | aktif evi yok, kurucu yönetici |
| create_invitation | yönetici, süreli token |
| join_household | geçerli davet ve aktif evi yok |
| leave_household | tüm çiftler sıfır, bekleyen ödeme yok, yönetici devri |
| transfer_ownership | yönetici → aktif üye |
| create_expense | aktif üye, payer/splits doğrula, revision + audit + bildirim |
| update_expense | expense_id, expected_version, değişiklik, reason, idempotency_key. Yetki T06'da kesinleşir. Yeni revizyon üretir. |
| cancel_expense | expense_id, expected_version, reason, idempotency_key. Yetkiyi ve güncel sürümü doğrular, yeni iptal revizyonu üretir. |
| get_household_balances | aktif üye, ikili ve net bakiye |
| request_settlement | borçlu, aynı ev, kullanılabilir borç sınırı, PENDING + bildirim |
| confirm_settlement | yalnız alıcı, PENDING → CONFIRMED, kilit altında yeniden doğrula |
| reject_settlement | yalnız alıcı, PENDING → REJECTED, rezervasyonu kaldır |
| cancel_settlement | settlement_id, reason, idempotency_key. Yalnız talebi oluşturan borçlu, yalnız PENDING → CANCELLED. Rezervasyonu kaldır, borcu değiştirme. |
| request_settlement_correction | settlement_id, reason, idempotency_key. Hatalı onaylı kayda bağlı düzeltme isteği açar. Başlatma yetkisi ve kısmi düzeltme kararı T08 öncesi açık. |
| approve_settlement_correction | correction_id, idempotency_key. İki tarafın ayrı kimlikleriyle onayını kaydeder. İkinci onayda atomik doğrulama ve tek bağlı ters kayıt oluşturur. |
| get_monthly_report | yetkili üye, year/month, Europe/Istanbul. Kapanmış dönem sabittir. Güncel dönem düzeltme farkını ayrı gösterir. |
| mark_notification_read | yalnız alıcı |

## Sözleşme koşulları
- update_expense ve cancel_expense için eski expected_version VERSION_CONFLICT döndürür. Revizyon oluşmaz.
- Gider değişimi veya iptali mevcut bekleyen rezervasyonu geçersiz kılıyorsa PENDING_CONFLICT döndürür. Kayıtlar değişmez.
- CONFIRMED ödeme yerinde değiştirilmez. Düzeltme talebi finansal etki yaratmaz. Her iki tarafın onayı ve kilitli yeniden doğrulama sonrası bağlı ters kayıt tek kez eklenir. Aynı kişinin iki onayı yeterli değildir.
- Tam ters kayıt ve onayların ayrı kaydı önerilen modeldir. Kısmi düzeltme, süre, başlatan ve ayrılan üyelerin yetkileri henüz onaylanmadı. T08 bunları karara bağlar.
- Tekrar aynı anahtar ve aynı içerikle yapılırsa yetki yeniden denetlenir. Farklı içerik IDEMPOTENCY_CONFLICT döndürür. Yetkisiz eski yanıt verilmez.

Hata aileleri AUTH_REQUIRED, FORBIDDEN, INVALID_INPUT, MEMBERSHIP_CONFLICT, VERSION_CONFLICT, PAYMENT_EXCEEDS_DEBT, PENDING_CONFLICT, IDEMPOTENCY_CONFLICT, NOT_FOUND. UI yerelleştirilmiş mesaj gösterir. SQL hataları ve sırlar gösterilmez. Yetkisiz kaydın varlığı ifşa edilmez.

## T05 — Ev ve üyelik RPC'leri

Kimlik yalnız kalıcı Auth oturumundaki auth.uid() ile alınır. Tüm mutasyonlar
p_idempotency_key (1–128 karakter) alır ve JSONB ok/data veya ok/code döndürür.

| RPC | Parametreler | Sonuç |
|---|---|---|
| get_my_household | yok | household_id, current_member_id (yalnız çağıranın aktif üyeliği), name, aktif members (member_id, display_name, role) |
| create_household | p_name, p_idempotency_key | household_id, member_id, role |
| create_invitation | p_household_id, p_token_hash, p_idempotency_key | invitation_id, expires_at |
| join_household | p_token, p_idempotency_key | household_id, member_id, role |
| transfer_ownership | p_household_id, p_target_member_id, p_idempotency_key | household_id, new_owner_member_id |

Yeni davet kodu istemcide `SecureRandom` ile tam 8 karakterli büyük harf ve rakamdan (`[A-Z0-9]{8}`) üretilir.
`create_invitation` yalnız alan ayrımlı SHA-256 hash (`SHA-256(UTF8("unisplit:invite:v2:" || code))`) alır; ham kod sunucuda saklanmaz.
Ağ veya geçici hatalarda yeniden deneme aynı kod ve aynı idempotency anahtarını kullanır; davet kodu hash çakışmasında (`INVALID_INPUT`) istemci yeni güvenli 8 karakterli kod ve yeni idempotency anahtarı üreterek sınırlı sayıda otomatik tekrar dener. Ham kod yalnız `join_household` isteğinde iletilir.
Geriye dönük uyumluluk için süresi dolmamış eski 64 karakterli hex davet kodları kesilmeden/dönüştürülmeden (`SHA-256(decode(lower(hex), 'hex'))`) kabul edilmeye devam eder.
Geçersiz davetler `INVALID_INVITATION`, beş başarısız deneme sonrası `RATE_LIMITED`
döndürür. Pencere kullanıcı bazında 15 dakikadır. Aynı anahtarın aynı istekle
tekrarı denemeyi yeniden saymaz. Başarılı tekrarlar güncel yetkiyi doğrular.

AUTH_REQUIRED, FORBIDDEN, INVALID_INPUT, NOT_FOUND, MEMBERSHIP_CONFLICT ve
IDEMPOTENCY_CONFLICT diğer beklenen hata kodlarıdır. Serialization hatasında
istemci aynı anahtarla tüm isteği yeniden deneyebilir. Ayrılma, çıkarma ve
arşivleme uçları T07/T08 finansal kapıları doğrulanana kadar kapalıdır.

## T06 — Gider yönetimi RPC'leri

Tüm T06 RPC'leri yalnız kalıcı Auth oturumundaki `auth.uid()` ile çalışır, `SECURITY DEFINER` + `SET search_path = ''` + `postgres` sahipliğindedir ve JSONB `{ok, data}` / `{ok, code}` döndürür.

| RPC | Parametreler | Sonuç |
|---|---|---|
| list_categories | p_locale (`tr`/`ar`/`en`) | Sabit kategoriler (`category_id`, `code`, `label`) |
| create_expense | p_household_id, p_payer_member_id, p_category_id, p_amount_minor (1..10000000), p_expense_date, p_split_mode (`equal`/`custom`), p_splits, p_description, p_idempotency_key | `expense_id`, `revision_id`, `version` (1), `period_id`, `amount_minor`, deterministik `splits`; atomik `audit_logs`, `expense_period_postings` (`initial`) ve diğer aktif üyelere `notifications` |
| list_household_expenses | p_household_id, p_limit (1..100), p_offset | Aktif evin giderleri (`current_revision`, `splits`, `revision_count`) |
| get_expense_revisions | p_household_id, p_expense_id | T03 görünürlük sınırına uygun revizyon geçmişi ve paylar |

Kilit sırası T05 ile uyumludur: `lock_household_actor` → `lock_household` → `report_periods FOR UPDATE`. Kapalı dönemlere ilk gider `PERIOD_CLOSED`, gelecek tarih ve geçersiz pay toplamı `INVALID_INPUT` döndürür. `update_expense` ve `cancel_expense` uçları T07/T08 doğrulaması tamamlanana kadar kapalıdır.

## T07 — Bakiye okuma

- `get_household_balances(p_household_id)` aktif üyeye `household_id`,
  `pairs` (debtor_member_id, creditor_member_id, pozitif amount_minor) ve
  `members` (member_id, işaretli net_receivable_minor) döndürür.
- `get_household_period_balances(p_household_id, p_year, p_month)` aynı
  yetkiyle year, month, pairs ve members döndürür. Çiftlerde low_member_id ve
  high_member_id sıralıdır. opening_minor, movement_minor ve closing_minor
  pozitifse düşük ID'nin yüksek ID'ye borcunu gösterir. Üye netleri
  opening_net_minor, movement_net_minor, closing_net_minor alanlarındadır.
- Tüm tutarlar bigint kuruştur. Önceki dönemlerin kapanışı açılışa devreder.
  Gider düzeltmesi posting dönemine, onaylı ödeme resolved_at ayına, ters
  kayıt created_at ayına yazılır. Ay sınırı Europe/Istanbul'dur.
- AUTH_REQUIRED, FORBIDDEN, INVALID_INPUT beklenen hatalardır. Toplam taşması
  SQLSTATE 22003 ile reddedilir. Finansal yazma ve aylık rapor kapatma uçları kapalıdır.

## T08 — Ödeme yönetimi ve doğrulanan T05/T06 finansal kapıları

Tüm T08 RPC'leri yalnız kalıcı Auth oturumundaki `auth.uid()` ile çalışır, `SECURITY DEFINER` + `SET search_path = ''` + `postgres` sahipliğindedir ve kilit sırasını (`lock_household_actor` → `lock_household`) korur. Gerçek para transferi yoktur.

| RPC | Yetki ve davranış |
|---|---|
| request_settlement | Borçlu aktif üye; `payment_capacity` kontrolü (`PAYMENT_EXCEEDS_DEBT`); `pending` rezervasyon + audit + alıcı bildirimi |
| confirm_settlement | Yalnız alıcı; `pending` → `confirmed`, kilit altında borç yeniden doğrulanır; borçtan düşer |
| reject_settlement | Yalnız alıcı; `pending` → `rejected`, rezervasyonu kaldırır, borç değişmez |
| cancel_settlement | Yalnız borçlu; `pending` → `cancelled`, rezervasyonu kaldırır, borç değişmez |
| request_settlement_correction | Her iki aktif taraf; `confirmed` ödeme için düzeltme kaydı + 1. onay (finansal etki yok); ayrılmış taraf varsa `MEMBERSHIP_CONFLICT` |
| approve_settlement_correction | Diğer ayrı aktif taraf; 2. onayda atomik tam ters kayıt (`settlement_reversals`); aynı tarafın ikinci onayı `FORBIDDEN` |
| list_household_settlements | Aktif üye okuma |
| leave_household | T05 kapısı: `member_departure_check` (non-owner, tüm çiftlerde 0 borç, 0 bekleyen ödeme) doğrulanmadan `MEMBERSHIP_CONFLICT` |
| update_expense | T06 kapısı: yalnız oluşturan, `expected_version` (`VERSION_CONFLICT`), `verify_household_reservations` (`PENDING_CONFLICT` ile rollback), güncel açık aya `adjustment` |
| cancel_expense | T06 kapısı: yalnız oluşturan, `expected_version` (`VERSION_CONFLICT`), `verify_household_reservations` (`PENDING_CONFLICT` ile rollback), yeni `cancelled` revizyonu |

`get_monthly_report`, `remove_household_member` ve `archive_household` uçları kapalı kalmaya devam eder.
