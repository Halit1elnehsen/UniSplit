# Proje durumu

T00: kapsam ve temel iş kuralları onaylı. Proje sahibi T01-01-R01 için Antigravity APPROVED sonucunu bildirdi. T00 DONE olarak işaretlenmedi.

T01-GH: Proje sahibi Antigravity APPROVED sonucunu ve kullanıcı kabulünü bildirdi. Halit1elnehsen/UniSplit PUBLIC olarak doğrulandı.

T01-GIT-01: Boş başlangıç commit'i main üzerinde doğrulandı. SHA `12c03cf193dcf50d109e452116f2d29abec17564`.

T01-02: [PR #1](https://github.com/Halit1elnehsen/UniSplit/pull/1) bağımsız review sonrası `main` dalına merge edildi.

T01-03: Yerel Docker/Supabase altyapısı, fail-closed güvenlik kapısı, negatif testler ve PostgreSQL varsayılan ACL sertleştirmesi [PR #2](https://github.com/Halit1elnehsen/UniSplit/pull/2) ve [PR #3](https://github.com/Halit1elnehsen/UniSplit/pull/3) ile `main` dalına merge edildi.

T01-04: Android CI, Detekt, Ktlint ve Turbine entegrasyonu [PR #4](https://github.com/Halit1elnehsen/UniSplit/pull/4) ile `main` dalına merge edildi.

T02: 18 tabloluk şema, 57 pgTAP ve 4 eşzamanlılık testi bağımsız review sonrası [PR #5](https://github.com/Halit1elnehsen/UniSplit/pull/5) ile merge edildi. Merge SHA 01a94a65a6ec0d490252591f2dfcd1b1848c6276.


T03: RLS ve açık izin migration'ı, 28 pgTAP kontrolü ve yerel gerçek Auth/PostgREST testi [PR #6](https://github.com/Halit1elnehsen/UniSplit/pull/6) ile bağımsız review sonrası `main` dalına merge edildi.

T04: Supabase Auth (`supabase-kt 3.2.6`), saf Kotlin `:domain` kimlik doğrulama katmanı, `:data` Supabase Auth veri katmanı, Hilt DI + `AuthViewModel` + nötr Compose `AuthScreen` (TR/EN/AR), otomatik güvenli profil oluşturma ve e-posta metadata sızıntı engeli (`T04-R01`/`T04-R02`), 29 Android birim testi, 96 pgTAP kontrolü (57+28+11), 34 T03 Auth/PostgREST testi ve 22 T04 GoTrue/PostgREST profil/çapraz üye gizlilik testi `task/T04` (PR #7) üzerinde tamamlandı. T04 bağımsız review ve merge süreci tamamlandı.

T05: Ev oluşturma, davet, katılma, aktif üyeleri okuma ve yönetici devri uygulaması [PR #8](https://github.com/Halit1elnehsen/UniSplit/pull/8) ile bağımsız review sonrası `main` dalına merge edildi (`401aed2e`). Ayrılma, çıkarma ve arşivleme T07/T08 sonrasına kapalıdır.

T06: Gider ekleme (`equal`/`custom` deterministik kuruş bölüştürme), kategori listeleme, aktif gider & revizyon geçmişi okuma, atomik dönem/audit/bildirim kayıtları, saf Kotlin `:domain` bölüştürme motoru, `:data` Supabase repository ve Hilt `ExpenseModule` `task/T06` üzerinde tamamlandı. `update_expense` ve `cancel_expense` T07/T08 doğrulamasına kadar kapalıdır. Codex bağımsız review sonrası PR #9 ile merge edildi (bcd43b9).
T07: Çift bazlı borç, net bakiye ve dönem devri okuma RPC'leri, Kotlin sözleşmesi ve güvenlik testleri [PR #10](https://github.com/Halit1elnehsen/UniSplit/pull/10) ile bağımsız review sonrası `main` dalına merge edildi (`5f763f94`).

T08: Tam/kısmi ödeme talebi, alıcı onayı, reddetme, iptal, bekleyen ödeme rezervasyonu, çift taraflı tam ters düzeltme ve T05/T06 finansal kapıları bağımsız review sonrası PR #11 ile `main` dalına alındı. Son düzeltme SHA'sı `33e4151cb0bde2116bc4e34eec09f2868717e1d6` için reddedilen işlemlerin kalıcı yan etki bırakmadığı doğrulanarak merge edildi.

T09: Proje sahibinin `unisplit_s_cak_tema_prototip (2).html` referansına göre Compose arayüzü, mevcut authenticated repository/RPC entegrasyonu ve T05 `get_my_household()` yanıtına çağıranın `current_member_id` alanını ekleyen dar kapsamlı migration PR #12'de geliştirildi. `codex/T09-ui` dalında Android build, birim testleri, lint, Detekt, Ktlint, 2 emülatör UI testi ve yerel PostgreSQL/Auth/PostgREST güvenlik regresyonları geçti; CI run 50353462327, SHA `6a8b62dbf14b05c1b3cd5f683078273450da3b50` başarılı. Antigravity bağımsız review bekleniyor. Raporlar, bildirimler, profil değişiklikleri, hesap silme, fiş, Google girişi, düzeltme onayı, üyelikten çıkarma ve ev arşivleme bu görevde uygulanmıyor. T09 DONE değil.

T09-R01: Proje sahibi giriş/kayıt ekranı için kullanıcı kabul testinin başarısız olduğunu bildirdi. Auth formu onaylı HTML referansına göre yeniden düzenlendi; başlık fotoğrafı, üst bölüm, segmentli sekmeler, giriş/kayıt alanları, parola göster/gizle ve tema geçişi eklendi. Kayıt adı Auth metadata `display_name` alanına gönderilir, e-posta olarak ad reddedilir ve parola eşleşmesi repository çağrısından önce doğrulanır. Dashboard, gider listesi, borç özeti ve ödeme kaydı referansları da görsel tutarlılık açısından yeniden kontrol edildi; bu alt görevde görsel tasarım değişikliği yalnız Auth ekranında yapıldı. Yerel domain/data/app unit testleri, Android test derlemesi, assembleDebug, lintDebug, Detekt ve Ktlint başarılı. PR #12 güncelledikten sonraki CI run 50366303265, commit `ee8050e59e275afc21ff9ae0ea47fa2323ba7079` için başarılı; emulator üzerinde 4/4 Compose UI testi geçti. Yerel bağlı cihaz/emülatör bulunmadığından telefon üzerinde manuel inceleme yapılmadı. Bağımsız review istenmiş, PR merge edilmemiştir.

T09-R01 review düzeltmeleri: idempotency anahtarları yalnız ilgili payload alanı değiştiğinde sıfırlanıyor ve aynı payload retry'sinde korunuyor; başarı toast'ı kendi 2,2 saniyelik süresini tamamlıyor; ödeme geçmişi bekleyen talep sayısından bağımsız erişilebilir. `DashboardViewModelTest` dört finansal/ev işleminde anahtar davranışını kapsıyor. CI iş akışına Auth ve Dashboard'ın açık/koyu PNG ekran görüntülerini üretip artefakt olarak yükleme adımı eklendi; bu davranış push sonrası CI koşusunda doğrulanacak. Yerel gerçek GoTrue/PostgREST doğrulaması 11/11 pgTAP + 22/22 Auth/profil/oturum testinde başarılı. Yerel Gradle build, birim test, lint, Detekt, Ktlint ve Android test kaynak derlemesi başarılı; yerel bağlı cihaz/AVD bulunmadığından Compose instrumentation testleri CI emülatöründe bekleniyor. PR #12 açık kalacak; merge yapılmadı ve kullanıcı onayı olmadan yapılmayacak.


T09-R02 (Codex, PR #12): Fixes Compose screenshot artifact collection by invoking `adb` under `$ANDROID_HOME/platform-tools` and rejecting empty/stale output. Adds actual Supabase email OTP verification, validated six-digit input, a 60-second resend countdown, resend feedback, pulsing/shake/pop/success animations, and TR/EN/AR strings. The new local isolated GoTrue/Mailpit suite passed 7/7, with the existing T04 local Auth/PostgREST regressions passing 11 pgTAP + 22 service tests. Domain/data tests, app unit tests, Android test-source compilation, assembleDebug and lintDebug passed. The CI screenshot correction is not yet confirmed by a new Actions run; this machine has no connected Android device/emulator. Supabase Cloud and its templates were not accessed; the confirmation template must render `{{ .Token }}` for the OTP UI and remains a release prerequisite to verify in Cloud. PR #12 is not merged; independent Antigravity review is pending.
