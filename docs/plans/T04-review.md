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
- **Yerel GoTrue + PostgREST güvenlik ve profil testi (`supabase/scripts/test-t04-auth.ps1`):** Ağ yalıtımlı (`--network none`), host portu ve bind mount olmayan geçici PostgreSQL + GoTrue (`v2.199.0`) + PostgREST (`v16.7`) üzerinde 8 pgTAP + 20 entegrasyon/güvenlik kontrolü.
- **T04-R01 otomatik profil oluşturma (`supabase/migrations/20261216125000_t04_auth_profile_provisioning.sql`):** `unisplit_security.provision_profile_for_auth_user()` (`SECURITY DEFINER`, `SET search_path = ''`, sahibi `postgres`, `PUBLIC`/`anon`/`authenticated` için `EXECUTE` kapalı) ve `auth.users` üzerinde `CREATE OR REPLACE TRIGGER trg_auth_users_provision_profile` + idempotent backfill. Anonim kullanıcıları atlar; `display_name` için açık metadata yoksa e-posta adresini sızdırmayan `Member <id8>` teknik yer tutucusu üretir. Görünen ad kaynağı/düzenleme ürün kararı açık bırakılmıştır.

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
  - `supabase/scripts/test-t04-auth.ps1` — **8/8 pgTAP + 20/20 PASS** (`T04_AUTH_SECURITY_PASS=20`)
  - `supabase/scripts/test-t03-auth.ps1` — **57/57 + 28/28 pgTAP + 34/34 Auth/PostgREST PASS** (`T03_AUTH_INTEGRATION_PASS=34`)

## Doğrulanamayan / sonraki aşamaya bırakılan kontroller
- Gerçek Google Cloud Console OAuth Client ID ile uçtan uca cihaz/emülatör Google girişi (Cloud yapılandırması proje sahibi kararıyla T04 kapsamı dışında bırakıldı; ortam değişkeniyle bağlanmaya hazır).
- Compose UI enstrümantasyon testi (yerel AVD bulunmuyor).
- Profil görünen ad (onboarding/güncelleme) ürün kararı ve istemci profil güncelleme RPC'si sonraki aşamalara bırakılmıştır; doğrudan istemci yazma yetkisi kapalı kalmaya devam eder.
