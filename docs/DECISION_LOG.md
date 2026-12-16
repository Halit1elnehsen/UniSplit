# Karar günlüğü — 15.12.2026
## Onaylı kapsam
UniSplit çalışma adı, öğrenci hedefi, Android, online, başlangıç ücretsiz, TRY, tek aktif ev, e-posta/Google, TR/AR/EN, gerçek para transferi yok, BR-001–015. Kotlin/Compose/Material 3/Clean + MVVM + UDF/Hilt/Supabase/PostgreSQL/Git/GitHub public/Actions/Docker/CLI/JUnit/MockK/pgTAP/Compose UI Test onaylı. Görsel tasarım kullanıcıya ait. Codex ve Antigravity her görevde karşılıklı review yapar. İnsan onayı ayrıdır.

## T01-01-R01 — Proje sahibi kararları
- minSdk 26, compileSdk 36. Yalnız uyumlu ve kararlı bağımlılıklar.
- Detekt, Ktlint ve Turbine kullanılacak. Önceki aday matrisi docs/plans/T01-01.md içindedir. Hilt adayı T01-02 için 2.57.2 olarak güncellendi. Bağımsız review ve build ile doğrulanır.
- Borçlu kendi bekleyen ödeme talebini iptal edebilir.
- Hatalı onaylı ödeme iki tarafın onayıyla bağlı ters düzeltme kaydı üzerinden düzeltilir.
- Bekleyen ödemeyi geçersiz kılacak gider düzenleme ve iptali engellenir.
- Kapanmış aylık rapor değişmez. Geçmiş dönem gider düzeltme farkı güncel aya yazılır.
- AGENTS.md ve kullanıcı talimatları writing-plans becerisinin otomatik commit ve yürütme önerilerine üstün gelir.

## Teknik tasarım önerileri
Çift bazlı view, revizyonlar, idempotency, household kilidi, nötr tasarım altyapısı, Room olmaması, sabit kuruş sırası ve gider sahibi düzenleme yetkisi review ile kesinleştirilecek. Ayrıntılar API_CONTRACT, DATABASE_SCHEMA ve SECURITY belgelerinde.

## Açık kullanıcı kararları
- T02 öncesi gider tutarı, üye sayısı, taşma ve kategori çevirisi kararları onaylandı (aşağıda T02 bölümü).
- T03/T05 için davet, geçmiş üyelik, arşivleme ve üyelikten çıkarma kararları onaylandı. Aşağıdaki T03 bölümüne bakın.
- T06 öncesi payer seçme ve geçmiş gider düzenleme yetkileri, geriye tarihli ilk gider politikası. T10 öncesi ayın ne zaman ve kim tarafından kapatılacağı.
- T08 öncesi düzeltmeyi kimin başlatacağı, kısmi ters düzeltmenin desteklenip desteklenmeyeceği, onay süresi ve üyelikten ayrılmış tarafların durumu. İki taraf onayı kararı kesindir.
- Veri gizliliği ve silme/anonimleştirme yaklaşımı T03 için onaylandı. T14 öncesi saklama süresi, yedek/restore ve yayın maliyeti açık.
- GitHub planı ve Actions kotası hesapta doğrulanmadı.

## Süreç
T01-01 için Antigravity CHANGES_REQUESTED sonucu ekli review raporundan kaydedildi. Proje sahibi R01 revizyonunun Antigravity tarafından APPROVED olduğunu bildirdi. Yerel writing-plans dosyası Codex tarafından okundu. Beceri planlama yapısını sağlıyor. Commit ve ajan yürütmesi için proje protokolü geçerli. Public depoda da manuel onay kapısı korunur. Branch korumasının etkinliği doğrulanmadı.
## T01-GH — Proje sahibinin PUBLIC kararı
- Proje sahibi önceki Private koşulunu iptal etti ve PUBLIC görünürlüğü kesin olarak onayladı.
- Mevcut Halit1elnehsen/UniSplit deposu PUBLIC ve boş olarak doğrulandı. Önceki özel oluşturma ve ardından kullanıcının istediği görünürlük değişikliği tarihsel işlemlerdir. Bu belge revizyonunda depo ayarları değiştirilmedi.
- T01-GH kabul ölçütleri PUBLIC kararına göre güncellendi. Proje sahibi Antigravity APPROVED sonucunu ve T01-GH kabulünü bildirdi. T01-02 yerel geliştirmesini onayladı.


## T01-02 — Yerel geliştirme
- Hilt 2.57.2 seçildi. Diğer sürüm adayları ve build kanıtı docs/plans/T01-02.md içindedir.
- PR #1 (T01-02), PR #2/#3 (T01-03) ve PR #4 (T01-04) main dalına merge edildi.

## T02 — Onaylanan PostgreSQL şema kararları
- **Karar kaynağı:** 15 Aralık 2026 tarihli ChatGPT proje görüşmesinde proje sahibi tarafından onaylanmıştır (bağımsız GitHub kullanıcı onayı kaydı değildir; görev tanımıyla belgelenmiştir).
- Bir evde maksimum 20 aktif üye (DB tetikleyicisi ve `households.lock_version` güncellemesiyle `READ COMMITTED` ve `REPEATABLE READ` altında zorunlu).
- Minimum gider: `0,01 TL` (`1` kuruş); maksimum tek gider: `100.000 TL` (`10.000.000` kuruş) (`CHECK` ile zorunlu).
- Tüm finansal değerler `bigint` kuruş olarak saklanır; sayısal taşmada işlem SQLSTATE `22003` ile reddedilir.
- Kategoriler sabit kodlarla (`categories.code`) ve TR/AR/EN çevirileriyle (`category_translations`) tutulur; görsel ikon kararı kullanıcıya aittir.
- T02 aşamasında tüm 18 tabloda RLS etkin (varsayılan red) ve `PUBLIC`/`anon`/`authenticated` doğrudan tablo/fonksiyon yetkileri kaldırılmıştır; RLS politikaları ve RPC'ler T03+ kapsamındadır. Kısmi ters kayıt ve diğer açık ürün kararları bu görevde kesinleştirilmemiştir.

## T03 — Proje sahibinin 15.12.2026 kararları

Kararlar görev tanımında bildirildi.

- Davet bağlantısı 24 saat geçerli ve tek kullanımlıdır. 15 dakikada en fazla 5 başarısız deneme yapılabilir. Sayaç kapsamı ve yarış güvenliği T05 öncesi netleştirilir.
- Ayrılan üye yalnız yetkili olduğu geçmiş kayıtları görebilir. T03, doğrudan finansal katılımı ve üyelik zamanını esas alan muhafazakâr okuma sınırını uygular.
- Borcu, alacağı veya bekleyen ödemesi olan üye çıkarılamaz. Son yönetici tüm borçlar ve bekleyen işlemler kapandıktan sonra evi arşivleyebilir.
- Hesap silinince kişisel bilgiler silinir. Gerekli finansal geçmiş anonimleştirilerek korunur. Uygulama ve saklama ayrıntıları ilgili görevde doğrulanır.
- E-posta diğer üyelere gösterilmez.
- T03 yalnız okuma izinlerini açar. Davet, üyelik, silme ve finansal yazma RPC'leri sonraki görevlerin doğrulamasını bekler.

## T04 — Proje sahibinin kimlik doğrulama kapsam kararları
- **Karar kaynağı:** T04 başlangıcında proje sahibi tarafından doğrudan onaylanmıştır (bağımsız GitHub onayı kaydı değildir).
- **BR-001 korundu:** Normal e-posta ve şifre + e-posta doğrulama akışı uygulanır; `.edu` alan adı veya öğrenci kimliği kısıtı eklenmez.
- **Cloud / Google OAuth sınırı:** T04 kapsamında Cloud veya ücretli servis oluşturulmaz. E-posta kayıt/giriş/oturum yenileme/çıkış gerçek yerel GoTrue üzerinde test edilir; Google ile giriş soyutlanmış ID Token akışı, fail-closed yapılandırma kontrolü ve birim/güvenlik testleriyle hazırlanır. Gerçek Google OAuth istemci kimliği (`UNISPLIT_GOOGLE_WEB_CLIENT_ID`) sonradan commit edilmeyen yerel yapılandırma üzerinden bağlanır.
- **T04-R01 otomatik profil oluşturma:** Kalıcı `auth.users` kayıtları için `unisplit_security.provision_profile_for_auth_user()` (`SECURITY DEFINER`, `SET search_path = ''`, istemci `EXECUTE` yetkisi yok) ve `trg_auth_users_provision_profile` tetikleyicisi eklendi. Anonim kullanıcılar atlanır; e-posta adresi gizlilik kuralı gereği `display_name` içine kopyalanmaz (açık ad metadata'sı yoksa nötr `Member <id8>` teknik yer tutucusu kullanılır). Son kullanıcı görünen ad (onboarding/profil düzenleme) ürün kararı sonraki aşamalar için açık bırakıldı.
## T05 — Proje sahibi kararları

Proje sahibi başarısız davet denemelerinin kullanıcı bazında kayan 15 dakikalık
pencerede sayılmasını onayladı. En fazla beş başarısız deneme sınırı korunur.
Üye çıkarma ve arşivleme finansal kapılar T07/T08 sonrasında doğrulanana kadar
kapalı kalır. Ayrılma da aynı finansal doğrulamayı bekler.

## T06 — Proje sahibinin gider yönetimi kararları
- **Karar kaynağı:** T06 başlangıcında proje sahibi tarafından doğrudan onaylanmıştır (bağımsız GitHub onayı kaydı değildir).
- **Ödeyen (`payer`) seçimi:** Her aktif üye, evdeki herhangi bir aktif üyeyi ödeyen olarak seçebilir; ödeyen katılımcı olmak zorunda değildir.
- **Geriye tarihli ilk gider politikası (`expense_date`):** Geriye tarihli gider yalnızca kapanmamış (açık) dönemlere eklenebilir; kapanmış aya ilk gider (`PERIOD_CLOSED`) ve gelecek tarih (`Europe/Istanbul` yarın+) reddedilir.
- **Eşit bölme artığı ve düzenleme yetkisi:** Eşit bölmede kuruş artığı deterministik artan `member_id` (UUID) sırasıyla dağıtılır. Borcu etkileyen `update_expense` ve `cancel_expense` uçları T07/T08 doğrulamasına kadar kapalı tutulur; açıldığında düzenleme/iptal yetkisi yalnız gideri oluşturan aktif üyeye aittir.

## T08 — Proje sahibinin ödeme ve finansal kapı kararları
- **Karar kaynağı:** T08 başlangıcında proje sahibi tarafından doğrudan onaylanmıştır (bağımsız GitHub onayı kaydı değildir).
- **Düzeltme başlatma:** Onaylı (`CONFIRMED`) ödeme için her iki aktif taraf (ödeyen veya alıcı) `request_settlement_correction` ile düzeltme talebi başlatabilir; başlatanın ilk onayı atomik kaydedilir (finansal etki yaratmaz) ve diğer ayrı aktif taraf `approve_settlement_correction` ile onayladığında tek tam ters kayıt oluşur.
- **Ters düzeltme kapsamı ve süresi:** Yalnız tam ters düzeltme (full reversal) desteklenir; onay süresi sınırı yoktur (taraflar aktif kaldıkça geçerlidir).
- **Ayrılmış taraflar ve T05/T06 kapıları:** Taraflardan biri evden ayrılmışsa yeni düzeltme talebi ve onayı engellenir (`MEMBERSHIP_CONFLICT`). `leave_household`, `update_expense` ve `cancel_expense` finansal kapıları T08 kapsamında ortak bütünlük ve eşzamanlılık testleriyle doğrulanarak açılmıştır. Gerçek para transferi yoktur.