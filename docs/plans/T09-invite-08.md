# T09-INVITE-08 — 8 Karakterli Güvenli Davet Kodu

## Hedef
64 karakterli hex davet anahtarı yerine kullanıcı dostu, tam **8 karakterli**, `SecureRandom` ile üretilen büyük harf ve rakamlardan (`[A-Z0-9]{8}`) oluşan davet koduna geçiş yapmak; süresi dolmamış eski 64 karakterli hex davet kodlarının geriye dönük çalışmasını (kesmeden / dönüştürmeden) korumak.

## Değişiklik Özeti
- **Domain (`Household.kt`):** `InvitationToken` yeni 8 karakterli `[A-Z0-9]{8}` (`isLegacy = false`) ve eski 64 karakterli hex `[0-9a-f]{64}` (`isLegacy = true`) biçimlerini `Locale.US` ile kanonikleştirerek kabul eder; `parseShort` yalnızca yeni 8 karakterli kodları kabul eder; `toString()` `[REDACTED]` döndürür.
- **Data (`SecureInvitationTokens.kt`, `RemoteHouseholdRepository.kt`):**
  - `SecureInvitationTokens.generate()` `SecureRandom.nextInt(36)` ile tarafsız 8 karakterli `[A-Z0-9]{8}` üretir.
  - Yeni davet oluşturmada (`createInvitation`) legacy 64-hex reddedilir ve düz metin kod yerine alan ayrımlı SHA-256 hash (`SHA-256(UTF8("unisplit:invite:v2:" + code))`) gönderilir.
  - Eve katılmada (`joinHousehold`) hem yeni 8 karakterli kanonik kod hem süresi dolmamış eski 64-hex kod desteklenir.
- **UI & Yerelleştirme (`DashboardViewModel.kt`, `HouseholdFidelityScreens.kt`, TR/EN/AR `strings.xml` & `uifidelity_strings.xml`):**
  - Kopyalama, paylaşma ve katılma akışları 8 karakterli koda uyarlandı; klavyede büyük harf kolaylığı sağlandı; eski 64 karakterli kod yapıştırması için uzunluk kesmesi uygulanmadı.
  - Açık/koyu tema ve TR/EN/AR metinleri korundu.
- **Migration (`supabase/migrations/20261220183000_t09_invite_code_8char.sql`):**
  - `public.join_household(p_token text, p_idempotency_key text)` yeni 8 karakterli `[A-Za-z0-9]{8}` (alan ayrımlı `unisplit:invite:v2:` SHA-256) ve eski 64 karakterli `[0-9A-Fa-f]{64}` (raw hex bytes SHA-256) kodları ayrı ayrı doğrular; eski kodları kesmez veya yeni koda dönüştürmez.
  - Tüm güvenlik kontrolleri (yönetici yetkisi, 24 saat geçerlilik, tek kullanımlık tüketim, hash-only saklama, idempotency, 15 dakikada 5 başarısız deneme sonrası `RATE_LIMITED`, maksimum 20 aktif üye) korunur.

## Kısa Kod Güvenlik Riski Değerlendirmesi
- **Entropi Karşılaştırması:** 8 karakterli `[A-Z0-9]` alfabe $36^8 = 2.821.109.907.456$ ($\approx 41{,}36$ bit) kombinasyon sunar; bu, eski 256-bit (64-hex) koda kıyasla çevrimiçi kaba kuvvet (brute-force) tahminine karşı daha düşük entropilidir.
- **Uygulanan Telafi Kontrolleri:**
  1. **Sıkı oran sınırlama:** Kullanıcı başına 15 dakikada en fazla 5 başarısız deneme (`RATE_LIMITED`); tek bir hesabın 24 saat içinde yapabileceği deneme üst sınırı ~480'dir ($480 / 2{,}82 \times 10^{12} \approx 1{,}7 \times 10^{-10}$ tahmin olasılığı).
  2. **24 saat TTL + tek kullanımlık tüketim:** Süresi dolan veya kabul edilen kodlar derhâl geçersizleşir.
  3. **Alan ayrımlı SHA-256 hash saklama (`unisplit:invite:v2:`):** Düz metin kod hiçbir tabloda veya logda tutulmaz. Alan ayrımı yeni 8 karakterli ve eski 64-hex girdi uzaylarını ayırır; SHA-256 çarpışma direnci sayesinde çapraz biçim hash çakışması hesaplamalı olarak ihmal edilebilir düzeydedir (matematiksel olarak mutlak sıfır iddia edilmez).
  4. **Yönetici-özel üretim (`owner`) ve çakışma yenilemesi:** Yalnızca aktif ev yöneticisi yeni davet oluşturabilir. 8 karakterli kod uzayında ($36^8$) oluşabilecek nadir `token_hash` çakışmaları veritabanındaki `UNIQUE` kısıtıyla `INVALID_INPUT` olarak reddedilir; istemci bu durumda otomatik olarak yeni güvenli 8 karakterli kod ve yeni idempotency anahtarı üreterek sınırlı sayıda (en fazla 3 deneme) tekrar dener. Ağ hatalarında ise mevcut kod ve aynı idempotency anahtarıyla güvenli tekrar davranışı korunur.
- **Kalan Artık Risk:** Çoklu/dağıtık hesaplarla koordineli kaba kuvvet saldırıları için ileride IP/cihaz bazlı veya ev-bazlı hız sınırı (T10/prod sertleştirme aşamasında) değerlendirilebilir.

## Cloud Dağıtım Notu
`supabase/migrations/20261220183000_t09_invite_code_8char.sql` bu görev kapsamında Supabase Cloud'a **uygulanmamıştır**; ayrı onaylı dağıtım adımında uygulanması gerekir.
