# Güvenlik tasarımı
- Varsayılan erişim reddi. anon finansal tablo/veri okuyamaz; aktif üyeler yalnız kendi evlerinin yetkili verilerini okuyabilir. Ayrılan kişi yeni ev verilerine ulaşamaz. Ayrılmış üyenin yalnız yetkili geçmiş kayıtları görmesi ve hesap silmede kişisel bilgilerin kaldırılıp gerekli finansal geçmişin anonimleştirilmesi onaylandı. T03 erişim sınırları aşağıda belgelenir.
- RLS tüm açılan tablolarda; tablo ve fonksiyon grants ayrı denetlenir. Finansal doğrudan INSERT/UPDATE/DELETE reddedilir. Bildirim yalnız alıcı tarafından okunur/okundu işaretlenir. Profilde yalnız izinli alanlar, e-posta diğer üyelere ifşa edilmez.
- RPC kimlik kaynağı auth.uid(); request actor/user alanına güvenme. SECURITY DEFINER gerekirse dar ayrıcalık, sabit/boş search_path, şema nitelikli isimler, PUBLIC/anon execute revoke ve açık grant; recursion ve view RLS bypass testleri.
- Davet tokenı kriptografik rastgele, hash saklama, süre, tek kullanımlık önerisi, brute-force/rate limit tasarımı. Tokenlar loglanmaz. Google OAuth redirect ve email doğrulaması güvenli şekilde yapılandırılır. Sadece public/publishable key istemcide; service role hiçbir zaman istemcide değil.
- Ortak ev kilidiyle üyelik/finans yarışları engellenir. Idempotency scope, payload hash ve atomik response. Audit kayıtlarına uygulama kullanıcıları yazamaz; kişisel veri ve sırlar maskelenir.
- Test/prod ayrımı, yerel Docker, synthetic fixture. Production erişimi/deploy açık onaylı. Yedek/restore, saklama ve hesap silme politikası yayın öncesi doğrulanır; ücretsiz kotaya bağlı sınırlamalar raporlanır.

Resmi başvuru: https://supabase.com/docs/guides/database/postgres/row-level-security ; https://supabase.com/docs/guides/database/functions ; https://supabase.com/docs/guides/database/views

## R01 güvenlik sınırları
- Idempotency yanıtı aktif üyelik ve işlem/nesne yetkisi doğrulanmadan dönmez. Ayrılma sonrası eski anahtar finansal veriyi açmaz. Çakışan istekler unique kısıt ve transaction ile korunur.
- Revizyon, pay ve audit kayıtları uygulama rollerince değiştirilemez veya silinemez. DB seviyesinde grants ve tetikleyici koruması test edilir. Yetkili bakım politikası ayrıca incelenir.
- Davet tahmin saldırılarına karşı yüksek entropili token, hash, süre ve sunucu tarafı deneme sınırı gerekir. 24 saat, tek kullanım ve 15 dakikada 5 başarısız deneme onaylıdır. Sayaç hata rollback'iyle kaybolmamalı. İşlem ve yarış testleri T05 kapsamında yapılır.
- Profil satırının görünürlüğü ve alan görünürlüğü ayrı korunur. E-posta açılmaz. T03 aktif ortak evde yalnız id ve display_name alanlarını açar. Ayrılmış üye yalnız doğrudan katıldığı ve üyelik zaman aralığına giren geçmiş kayıtlara erişir.
## Public GitHub deposu güvenliği
- Proje sahibi Halit1elnehsen/UniSplit için PUBLIC görünürlüğü onayladı. Kaynaklar, geçmiş, PR'lar ve Actions çıktıları herkese açık olabilecek şekilde incelenir.
- Her yetkili push öncesi değişiklikler ve Git geçmişi sır ve kişisel veri açısından incelenir. Gerçek öğrenci verisi, erişim tokenı, service_role anahtarı, OAuth sırrı, imzalama anahtarı ve üretim verisi yayımlanmaz. .env, local.properties, *.jks, *.keystore ve benzeri yerel dosyalar dışlanır. .gitignore tek başına güvenlik kontrolü değildir.
- Testlerde sentetik veri kullanılır. Log, ekran görüntüsü, test raporu ve CI artefaktlarında sır veya kişisel veri bulunmaz. İstemciye yalnız yayımlanabilir anahtar konur.
- Dış PR kodu güvenilmeyen girdi sayılır. Actions izinleri en dar düzeyde tutulur, dış katkılara sır verilmez. Ayrıcalıklı pull_request_target veya workflow_run bağlamında güvenilmeyen kod checkout edilip çalıştırılmaz. Kullanılan Actions tam commit SHA ile sabitlenir.
- Secret scanning, push protection ve branch protection ayarları ayrıca doğrulanır. Etkinlikleri bu görevde doğrulanmadı. Koruma ayarları ve ücretli özellikler ancak ayrı kullanıcı izniyle değiştirilir. İnceleme ve kullanıcı onayı kapıları devam eder.
- Sır sızıntısı şüphesinde sahibine bildir, etkilenen sırrın iptal ve yenilenmesini önceliklendir. Geçmiş temizliği ve diğer yıkıcı işlemler ayrı onay gerektirir.

Resmi kaynaklar [GitHub Actions güvenli kullanımı](https://docs.github.com/en/actions/reference/security/secure-use), [pull_request_target güvenliği](https://docs.github.com/en/actions/reference/security/securely-using-pull_request_target), [secret scanning](https://docs.github.com/en/code-security/concepts/secret-security/about-alerts) ve [branch koruması](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches).

## T03 uygulanan güvenlik sınırları

[18 tablo erişim matrisi ve testler](plans/T03-security-design.md) T03 migration'ının esasını oluşturur. Tüm doğrudan yazmalar kapalıdır. Authenticated okuma yalnız gerekli tablo ve kolonlara verilir. Anon rolü ve anonim Auth oturumları uygulama verisine erişemez. RLS, üyelik ve alıcı kontrolü için sabit search_path kullanan özel yardımcılar içerir. Bu şema Data API'ye açılmaz.

Davet süresi, tek kullanım, başarısız deneme sınırı, üyelikten çıkarma ve arşivleme kararları [karar günlüğünde](DECISION_LOG.md) kayıtlıdır. İlgili RPC'ler henüz açık değildir. Hesap silme ve anonimleştirme bu görevde uygulanmaz. Geçmiş erişimin kapsamı genişletilecekse ürün kararı gerekir.
## T05 — Üyelik güvenliği

T05 RPC'leri kalıcı oturumu ve güncel üyeliği doğrular. İstemcinin doğrudan
tablo yazma yetkisi kapalıdır. İşlemler önce çağıranın özel guard satırını,
ardından ortak ev kilidini alır. Ev kilidi altında rol, kapasite ve davet durumu
yeniden kontrol edilir. Tek aktif üyelik ve tek aktif owner kısıtları korunur.
Ertelenmiş kontrol aktif evde commit anında owner bulunmasını zorunlu kılar.

Davetler 24 saat ve tek kullanımlıktır. Yeni davetler `SecureRandom` ile üretilen 8 karakterli `[A-Z0-9]{8}` (~41,36 bit) kodlardır ve alan ayrımlı SHA-256 (`unisplit:invite:v2:`) hash olarak saklanır; süresi dolmamış eski 64 karakterli hex kodlar kesilmeden/dönüştürülmeden desteklenir. Nadir kod çakışmasında (`INVALID_INPUT`) istemci yeni 8 karakterli kod ve yeni idempotency anahtarı üretir; ağ hatalarında mevcut kod ve anahtarla güvenli tekrar korunur. Kısa kodun 256-bit koda göre daha düşük entropisi; kullanıcı bazlı kayan 15 dakikalık pencerede 5 başarısız deneme sınırı (`RATE_LIMITED`), 24 saat TTL, tek kullanımlık tüketim ve yönetici-özel üretimle telafi edilir (çoklu hesaplı dağıtık tahmin riski için üretim öncesi IP/ev bazlı ek oran sınırı önerilir). Beklenen ret hata zarfıyla döner ve sayaç
commit edilir. Token ve e-posta audit kayıtlarına yazılmaz. Üyelikten ayrılma,
çıkarma ve arşivleme finansal kontroller doğrulanana kadar açılmaz.

## T07 — Bakiye erişimi

Bakiye RPC'leri kalıcı Auth oturumu ve aktif ev üyeliği gerektirir.
Eski üyeye toplu bakiye açılmaz. Özel yardımcılar istemciye kapalıdır.
Finansal yazma yetkileri kapalı kalır. Gelecekteki ödeme ve üyelik
işlemleri ortak ev kilidi altında bakiye ve bekleyen rezervasyonu yeniden
doğrulamalıdır.
