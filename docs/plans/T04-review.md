# T04 — Authentication Geliştirme ve Doğrulama Raporu

- **Görev ID:** T04 (Authentication)
- **Geliştirici:** Antigravity
- **Bağımsız Reviewer:** Codex
- **Dal / Base:** `task/T04` (base: `main` @ `f4ed6e3`)

## Onaylanan kapsam kararları
1. **BR-001 korundu:** Normal e-posta/şifre ve e-posta doğrulama akışı uygulanır; `.edu` veya üniversite kimliği doğrulaması eklenmez.
2. **Cloud / Google OAuth:** Cloud projesi veya ücretli hizmet oluşturulmadı. Google ile giriş, soyutlanmış ID Token akışı ve fail-closed yapılandırma kontrolüyle (`UNISPLIT_GOOGLE_WEB_CLIENT_ID` boşsa `GoogleSignInNotConfigured` hatasıyla reddeder) geliştirildi ve birim + yerel GoTrue testleriyle doğrulandı.
3. **Görsel tasarım sınırı:** Yalnızca nötr varsayılan Material 3 bileşenleri ve TR/EN/AR yerelleştirme dizeleri kullanıldı; renk/tema/logo kararı alınmadı.

## Mimari ve güvenlik özeti
- **`:domain` (saf Kotlin/JVM):** `AuthModels.kt`, `AuthValidator.kt`, `AuthRepository.kt`, `AuthUseCases.kt`. `:domain:dependencies --configuration runtimeClasspath` çıktısında yalnızca `kotlin-stdlib` ve `kotlinx-coroutines-core` bulunur (Android, Hilt, Supabase, Ktor bağımlılığı yok).
- **`:data`:** `SupabaseAuthConfig.kt` (HTTPS veya yalnızca `127.0.0.1`/`localhost`/`10.0.2.2` yerel HTTP'ye izin verir; uzak düz HTTP'yi reddeder), `SupabaseAuthDataSource.kt`, `SupabaseKtAuthDataSource.kt` (`supabase-kt 3.2.6`, `ktor-client-okhttp 3.3.1`), `SupabaseAuthErrorMapper.kt` (ham SQL/SDK/token sızıntısı olmadan alan hatalarına eşler), `SupabaseAuthRepository.kt` (anonim oturumları tespit edip çıkış yaparak reddeder), `UnconfiguredAuthRepository.kt` (yapılandırma yoksa güvenli kapalı durum).
- **`:app`:** `AuthModule.kt` (`BuildConfig` alanları commit edilmeyen `local.properties` veya Gradle özelliklerinden okunur; varsayılan `""`), `AuthViewModel.kt` (yalnızca `:domain` use case'lerini çağırır; çift tıklama koruması; giriş/kayıt/çıkış sonrası şifre temizliği), `AuthScreen.kt`, `AuthScreenActions.kt`, `AuthErrorMessages.kt`, TR/EN/AR `strings.xml`.
- **Yerel GoTrue güvenlik testi (`supabase/scripts/test-t04-auth.ps1`):** Ağ yalıtımlı (`--network none`), host portu ve bind mount olmayan geçici PostgreSQL + GoTrue (`v2.199.0`) üzerinde 14 güvenlik kontrolü.

## TDD ve doğrulama kanıtları
- **RED aşamaları:** `:domain:test` (exit 1), `:data:test` (exit 1), `:app:testDebugUnitTest` (exit 1) uygulama kodu yazılmadan önce başarısız çalıştırıldı.
- **GREEN & Refactor doğrulaması:**
  - `:app:assembleDebug` — **PASS** (`app-debug.apk`: 13,805,109 bayt)
  - `:domain:test` — **11/11 PASS** (0 hata, 0 atlanan)
  - `:data:test` — **11/11 PASS** (0 hata, 0 atlanan)
  - `:app:testDebugUnitTest` — **7/7 PASS** (0 hata, 0 atlanan)
  - `:app:lintDebug` — **PASS**
  - `:app:detekt`, `:domain:detekt`, `:data:detekt` — **PASS**
  - `:app:ktlintCheck`, `:domain:ktlintCheck`, `:data:ktlintCheck` — **PASS**
  - `supabase/scripts/test-t04-auth.ps1` — **14/14 PASS** (`T04_AUTH_SECURITY_PASS=14`)

## Doğrulanamayan / sonraki aşamaya bırakılan kontroller
- Gerçek Google Cloud Console OAuth Client ID ile uçtan uca cihaz/emülatör Google girişi (Cloud yapılandırması proje sahibi kararıyla T04 kapsamı dışında bırakıldı; ortam değişkeniyle bağlanmaya hazır).
- Compose UI enstrümantasyon testi (yerel AVD bulunmuyor).
- Veritabanı `public.profiles` otomatik oluşturma / profil yazma RPC'leri T03 okuma-only güvenlik sınırını korumak için bu aşamada açılmadı.
