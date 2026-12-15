# T03 — RLS ve veritabanı güvenliği

## Görev ve sınırlar

Geliştirici Codex, reviewer Antigravity. Taban `main` @ `01a94a65a6ec0d490252591f2dfcd1b1848c6276`. T02 şeması ve PR #5 review sonucu esas alınır. Uygulama yalnız yerel veritabanı güvenliği ve doğrulama içindir. T04 Auth uygulaması, T05–T08 iş RPC'leri, hesap silme uygulaması ve bulut işlemleri kapsam dışıdır. Henüz uygulanmayan uçlar kapalıdır.

Dosyalar `supabase/migrations/*_t03_rls_database_security.sql`, `supabase/tests/002_rls_security_pgtap.sql`, `supabase/scripts/test-t03-auth.ps1` ve ilgili proje belgeleridir. T02 migration'ları değiştirilmez.

## Erişim matrisi

Anon için tüm uygulama tabloları kapalıdır. Authenticated için aşağıdaki okuma izinleri geçerlidir. Tüm doğrudan yazmalar kapalıdır. RLS tüm 18 tabloda açıktır.

| Tablo | Authenticated okuma |
|---|---|
| profiles | Kendi ve aktif ortak evdeki aktif üyelerin yalnız id ve display_name alanları |
| households | Aktif üyesi olduğu ev, kilit sayacı hariç |
| household_members | Kendi üyelikleri ve aktif ortak evdeki aktif üyeler |
| invitations | Kapalı, token hash gizli |
| categories | Oturumlu kullanıcıya sabit katalog |
| category_translations | Oturumlu kullanıcıya çeviriler |
| expenses | Aktif ev, kilit sayacı hariç |
| expense_revisions | Aktif ev veya ayrılan kişinin üyelik aralığında doğrudan katıldığı revizyon |
| expense_splits | Aktif ev veya ayrılan kişinin izinli revizyondaki kendi payı |
| settlements | Aktif ev veya ayrılan kişinin taraf olduğu, üyelik aralığındaki ve sonradan değişmemiş kayıt |
| settlement_corrections | Yetkili ödeme ve üyelik aralığındaki düzeltme |
| correction_approvals | Yetkili düzeltme ve üyelik aralığındaki onay |
| settlement_reversals | Yetkili ödeme ve üyelik aralığındaki ters kayıt |
| report_periods | Aktif ev, kilit sayacı hariç |
| expense_period_postings | Aktif ev |
| audit_logs | Kapalı |
| idempotency_keys | Kapalı |
| notifications | Yalnız alıcı, üyelik aralığındaki kayıtlar |

Ayrılmış üyeye güncel gider işaretçisi, evin toplu raporu veya başka üyelerin payları açılmaz. Geçmiş revizyon için finansal katılım ve oluşturulma zamanı birlikte aranır. Yeni üyeler aktif oldukları evin izinli kayıtlarını görür. Üyelikten ayrılma sonrasında değişen ödeme satırı geçmiş erişiminden çıkar. Bu yaklaşım T03'ün muhafazakâr erişim sınırıdır. Daha geniş geçmiş görünümü ayrı ürün kararı gerektirir.

## Güven sınırları

- Kimlik yalnız `auth.uid()` üzerinden alınır. Kullanıcı tarafından düzenlenebilir metadata yetki kaynağı değildir.
- `unisplit_security` API'ye açılmayan yardımcı şemadır. Altı yardımcı fonksiyon üyelik RLS döngüsünü önlemek için postgres sahipliğinde SECURITY DEFINER kullanır. Boş search_path ve şema nitelikli nesneler kullanılır. PUBLIC ve anon EXECUTE kapalıdır. Authenticated yalnız politika yardımcılarını çalıştırabilir.
- Tablo ve kolon izinleri RLS'den bağımsızdır. Profil dili ve e-posta açılmaz. İstemci finansal, üyelik, davet, audit veya idempotency verisi yazamaz. Açık iş RPC'si ve ayrıcalıklı bakiye görünümü bulunmaz.
- İlerideki yazma RPC'leri kimliği, nesne ve ev ilişkisini, güncel üyeliği ve rolü kilit altında doğrulamalı. Ev kilidi önce alınmalı. İdempotency, sürüm ve rezervasyon doğrulamaları ile audit ve bildirim aynı transaction içinde olmalı.
- Davet için 24 saat, tek kullanım ve 15 dakikada en fazla 5 başarısız deneme onaylıdır. Sayaç kapsamı ve kalıcılığı T05 uygulamasında netleştirilip yarış ve rollback testleriyle doğrulanmalıdır. Başarısız denemeler rollback ile kaybolmamalı.
- Borç/alacak veya bekleyen ödeme varken üye çıkarılmaz. Son yönetici yalnız borçlar ve bekleyen işlemler kapandıktan sonra evi arşivleyebilir. İlgili işlemler henüz açılmaz.
- Hesap silme kişisel bilgileri kaldırmalı, gerekli finansal geçmişi anonimleştirmelidir. Silme ve saklama uygulaması bu görevde yoktur. Mevcut FK'ler ve append-only korumalar nedeniyle ayrı güvenli tasarım gerekir. E-posta diğer üyelere gösterilmez.

## Doğrulama

RED çalışmasında T03 migration'ı öncesinde 28 pgTAP kontrolünden 8'i başarısız oldu. Psql exit 0 tek başına başarı sayılmadı. GREEN için TAP sonuçları ayrıca sayılır.

- `supabase/tests/001_core_schema_pgtap.sql` 57 T02 kontrolünü korur.
- `supabase/tests/002_rls_security_pgtap.sql` S01–S28 kontrollerini içerir. Yetki, çapraz ev, profil, geçmiş üyelik ve gelecekteki uçların kapalı olması sınanır.
- S12–S25 içindeki henüz uygulanmayan iş akışlarında yalnız yüzeyin kapalı olması doğrulanır. Gerçek davet, sürüm, ödeme, idempotency ve dönem davranış testleri ilgili iş görevlerinde gereklidir.
- `supabase/scripts/test-t02-concurrency.ps1` dört mevcut yarış testini çalıştırır.
- `supabase/scripts/test-t03-auth.ps1` geçici PostgreSQL, gerçek Supabase Auth ve PostgREST başlatır. Ağ yoktur, host portu veya mount yoktur. Dört sentetik oturum ve gerçek JWT ile izolasyon, geçmiş erişimi, anonim/bozuk JWT ve doğrudan yazmalar sınanır. Docker Desktop Linux ve belirtilen yerel imajlar gerekir. İmaj indirilmez. Test yalnız kendi etiketli konteynerlerini durdurur.
- Bulut, mevcut yerel veritabanı ve üretim verisi kullanılmaz. Tam Google OAuth, kullanıcı silme ve gelecekteki RPC davranışları bu görevde doğrulanmaz.

## Kabul kapısı

T02 ve T03 testleri, Auth entegrasyonu, diff ve gizlilik taraması başarılı olmalı. Antigravity aynı commit'i bağımsız incelemeli. Açık P0/P1 ile ilerlenmez. Bu PR geliştirici tarafından merge edilmez. T04 için ayrı talimat beklenir.
