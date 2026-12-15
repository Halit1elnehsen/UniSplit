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
