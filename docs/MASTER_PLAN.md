# UniSplit Master Plan v1.0
15.12.2026 | T01-02 yerel geliştirmesi tamamlandı, bağımsız review bekliyor.

| ID | İş paketi | Geliştirici | Reviewer | Bağımlılık | Kabul kapısı |
|---|---|---|---|---|---|
| T00 | Analiz ve tasarım | Kullanıcı + ChatGPT | İki ajan incelemesi | — | kararlar, belgeler, açık konular kayıtlı |
| T01 | Altyapı | Codex | Antigravity | T00 inceleme | yerel toolchain, build/test/CI, yerelleştirme iskeleti |
| T02 | Şema | Antigravity | Codex | T01 | migration sıfırdan, FK/constraints, pgTAP |
| T03 | RLS ve güvenlik | Codex | Antigravity | T02 | çapraz ev, anon, doğrudan yazma, RPC güvenliği |
| T04 | Auth | Antigravity | Codex | T03 | email/Google, session/logout, hata durumları |
| T05 | Ev/üye | Codex | Antigravity | T04 | davet, tek aktif ev, roller, güvenli ayrılma |
| T06 | Gider | Antigravity | Codex | T05 | split, revision, atomicity; borç kontrolü gereken işlemler T07 ile birlikte açılır |
| T07 | Borç motoru | Codex | Antigravity | T06 | pairwise, deterministik kuruş, zero-sum, ayrılma kontrolleri |
| T08 | Ödeme | Antigravity | Codex | T07 | pending/confirm/reject, kısmi, race/idempotency |
| T09 | Dashboard | Codex | Antigravity | T08 + kullanıcı tasarımı | gerçek veriler, UI state; tasarım onayı |
| T10 | Rapor | Antigravity | Codex | T08 | dönem ve devir mutabakatı |
| T11 | Realtime/bildirim | Codex | Antigravity | T08,T09 | izole abonelik, atomik bildirim, reconnect |
| T12 | Localization/RTL | Antigravity | Codex | T09–T11 | TR/AR/EN, RTL ve format testleri |
| T13 | Güvenlik/perf | Codex | Antigravity | T12 | regresyon, concurrency, RLS, ölçümler |
| T14 | Beta/yayın | Antigravity | Codex | T13 | release, gizlilik, restore ve kullanıcı onayı |

T01-01 salt okunur keşif (docs/plans/T01-01.md); T01-GH ayrı izinli public GitHub deposu doğrulama ve review; T01-02 Android iskeleti; T01-03 yerel Supabase/Docker; T01-04 CI/test altyapısı. Her alt görev için ayrı görev tanımı ve bağımsız review; paket sahipleri yukarıdaki tabloda, alt görevde reviewer implementer'dan farklı olmalı. T01-02 planı docs/plans/T01-02.md içinde. Sonraki görevlerin komutları keşif ve izin sonrası kesinleşir.

T02–T14 alt planları ilgili bağımlılıklar doğrulandıktan sonra exact paths, test ve kabul ölçütleri ile yazılır. T05 ayrılma ve T06 borcu etkileyen düzenleme/iptal uçları kapalı kalır. T07 çift bazlı hesap ve ayrılma kontrolünü doğrular. T08 rezervasyon, iptal ve çift onaylı düzeltmeyi doğrular. T08 sonrasında T05/T06 uçları ortak finansal ve üyelik yarış testleriyle yeniden incelenir ve ancak onayla açılır. Bu geçici kapılar test edilmeden ilgili kabul tamamlanmış sayılmaz. T06/T08 bildirim kayıtları atomik oluşturulur; T11 istemci realtime/okuma tamamlanır. T01-01 için önceki Antigravity sonucu CHANGES_REQUESTED idi. Proje sahibi R01 sonucunun APPROVED olduğunu bildirdi. T01-02 doğrulama sonuçları docs/plans/T01-02-review.md içindedir.

## R01 bağımlılık ve onay kapıları
- T01-GH ayrı görevdir. Proje sahibi PUBLIC kararını onayladı. Mevcut Halit1elnehsen/UniSplit deposu korunur, yeniden oluşturulmaz veya görünürlüğü değiştirilmez. Sahiplik, PUBLIC görünürlük ve boşluk doğrulandı. Antigravity APPROVED sonucu ve kullanıcı kabulü bildirildi. T01-02 yerel geliştirmesi yetkilendirildi.
- T01-GH kapsamında uygulama, ücretli servis, commit/push/merge ve deployment yetkisi verilmiş sayılmaz. Yerel Git task/T01-02 dalı T01-02 izniyle başlatıldı. Commit ve uzak işlemler için izin yok.
- T02 öncesi limit ve veri modeli kararları alınır. T03 öncesi profil geçmişi ve davet sınırları netleşir. T06 öncesi gider yetkileri, T08 öncesi düzeltme ayrıntıları, T10 öncesi kapanış politikası karara bağlanır.
- T01-03 Docker ve Supabase CLI yetkisine bağlıdır. Şu an Docker daemon erişimi yok ve CLI bulunamadı. T01-04 araç entegrasyonu, CI kota ve test kanıtı bekler.
