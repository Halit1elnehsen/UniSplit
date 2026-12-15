# Güvenlik tasarımı
- Varsayılan erişim reddi. anon finansal tablo/veri okuyamaz; aktif üyeler yalnız kendi evlerinin yetkili verilerini okuyabilir. Ayrılan kişi yeni ev verilerine ulaşamaz. Geçmiş rapor erişimi ve hesap silme/anonimleştirme T03/T14 açık karar.
- RLS tüm açılan tablolarda; tablo ve fonksiyon grants ayrı denetlenir. Finansal doğrudan INSERT/UPDATE/DELETE reddedilir. Bildirim yalnız alıcı tarafından okunur/okundu işaretlenir. Profilde yalnız izinli alanlar, e-posta diğer üyelere ifşa edilmez.
- RPC kimlik kaynağı auth.uid(); request actor/user alanına güvenme. SECURITY DEFINER gerekirse dar ayrıcalık, sabit/boş search_path, şema nitelikli isimler, PUBLIC/anon execute revoke ve açık grant; recursion ve view RLS bypass testleri.
- Davet tokenı kriptografik rastgele, hash saklama, süre, tek kullanımlık önerisi, brute-force/rate limit tasarımı. Tokenlar loglanmaz. Google OAuth redirect ve email doğrulaması güvenli şekilde yapılandırılır. Sadece public/publishable key istemcide; service role hiçbir zaman istemcide değil.
- Ortak ev kilidiyle üyelik/finans yarışları engellenir. Idempotency scope, payload hash ve atomik response. Audit kayıtlarına uygulama kullanıcıları yazamaz; kişisel veri ve sırlar maskelenir.
- Test/prod ayrımı, yerel Docker, synthetic fixture. Production erişimi/deploy açık onaylı. Yedek/restore, saklama ve hesap silme politikası yayın öncesi doğrulanır; ücretsiz kotaya bağlı sınırlamalar raporlanır.

Resmi başvuru: https://supabase.com/docs/guides/database/postgres/row-level-security ; https://supabase.com/docs/guides/database/functions ; https://supabase.com/docs/guides/database/views

## R01 güvenlik sınırları
- Idempotency yanıtı aktif üyelik ve işlem/nesne yetkisi doğrulanmadan dönmez. Ayrılma sonrası eski anahtar finansal veriyi açmaz. Çakışan istekler unique kısıt ve transaction ile korunur.
- Revizyon, pay ve audit kayıtları uygulama rollerince değiştirilemez veya silinemez. DB seviyesinde grants ve tetikleyici koruması test edilir. Yetkili bakım politikası ayrıca incelenir.
- Davet tahmin saldırılarına karşı yüksek entropili token, hash, süre ve sunucu tarafı deneme sınırı gerekir. Eşik ve kullanım sayısı açık karardır. Geçersiz denemelerin sayacı hata rollback'iyle kaybolmamalı. Beklenen ret için işlem sonucu döndürme yaklaşımı T03'te test edilir.
- Profil satırının görünürlüğü ve alan görünürlüğü ayrı korunur. E-posta açılmaz. Aktif ortak evde yalnız gerekli display_name alanı için güvenli görünüm/RPC önerilir. Ayrılmış üye ve geçmiş ev erişimi kullanıcı kararını bekler.
## Public GitHub deposu güvenliği
- Proje sahibi Halit1elnehsen/UniSplit için PUBLIC görünürlüğü onayladı. Kaynaklar, geçmiş, PR'lar ve Actions çıktıları herkese açık olabilecek şekilde incelenir.
- Her yetkili push öncesi değişiklikler ve Git geçmişi sır ve kişisel veri açısından incelenir. Gerçek öğrenci verisi, erişim tokenı, service_role anahtarı, OAuth sırrı, imzalama anahtarı ve üretim verisi yayımlanmaz. .env, local.properties, *.jks, *.keystore ve benzeri yerel dosyalar dışlanır. .gitignore tek başına güvenlik kontrolü değildir.
- Testlerde sentetik veri kullanılır. Log, ekran görüntüsü, test raporu ve CI artefaktlarında sır veya kişisel veri bulunmaz. İstemciye yalnız yayımlanabilir anahtar konur.
- Dış PR kodu güvenilmeyen girdi sayılır. Actions izinleri en dar düzeyde tutulur, dış katkılara sır verilmez. Ayrıcalıklı pull_request_target veya workflow_run bağlamında güvenilmeyen kod checkout edilip çalıştırılmaz. Kullanılan Actions tam commit SHA ile sabitlenir.
- Secret scanning, push protection ve branch protection ayarları ayrıca doğrulanır. Etkinlikleri bu görevde doğrulanmadı. Koruma ayarları ve ücretli özellikler ancak ayrı kullanıcı izniyle değiştirilir. İnceleme ve kullanıcı onayı kapıları devam eder.
- Sır sızıntısı şüphesinde sahibine bildir, etkilenen sırrın iptal ve yenilenmesini önceliklendir. Geçmiş temizliği ve diğer yıkıcı işlemler ayrı onay gerektirir.

Resmi kaynaklar [GitHub Actions güvenli kullanımı](https://docs.github.com/en/actions/reference/security/secure-use), [pull_request_target güvenliği](https://docs.github.com/en/actions/reference/security/securely-using-pull_request_target), [secret scanning](https://docs.github.com/en/code-security/concepts/secret-security/about-alerts) ve [branch koruması](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches).
