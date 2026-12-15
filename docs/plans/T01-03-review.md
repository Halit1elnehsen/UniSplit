# T01-03 — Yerel Supabase & Docker Altyapı Raporu (R01)

**Tarih:** 2026-12-15
**Geliştirici:** Antigravity
**Reviewer:** Codex
**Çalışma Düzeni:** İzole Git worktree (`task/T01-03-R01`, taban: `main` @ `47fc8f3a7b49502df521d927b46f76e4828b5905`)

---

## 1. Yapılan İşlemler ve Port İzolasyonu

- Codex'in çalışma dizinine dokunulmadan güncel `main` üzerinden ayrı Git worktree ve `task/T01-03-R01` görev dalı oluşturuldu.
- Docker Desktop (`29.4.2`, `desktop-linux` context) daemon bağlantısı doğrulandı.
- Resmi `supabase/cli` son kararlı sürümü (`v3.6.0`, 2026-12-10) doğrulandı.
  - **Resmi desteklenen Windows kurulum yöntemleri** ([Supabase CLI Getting Started](https://supabase.com/docs/guides/local-development/cli/getting-started)):
    1. Scoop: `scoop bucket add supabase https://github.com/supabase/scoop-bucket.git` ve `scoop install supabase`
    2. Proje içi Node bağımlılığı: `npm install --save-dev supabase@3.6.0` (çalıştırma: `npx supabase ...`)
  - *Not:* Global `npm install -g supabase` Supabase belgelerinde resmi desteklenen yöntem değildir; ilk T01-03 kurulumunda bu yöntem kullanılmış olup desteklenen kanala (Scoop veya proje içi `devDependency`) geçiş önerilir.
- `supabase/config.jsonc` içinde `project_id: "unisplit"`, proje sahibi onayıyla `"analytics": { "enabled": false }` ve mevcut başka bir yerel Supabase örneğinin varsayılan `54321–54327` portlarıyla çakışmayan `5532x` yerel portları yapılandırıldı:
  - API / Kong: `55321`
  - PostgreSQL (`db`): `55322` (shadow: `55320`, pooler: `55329`)
  - Studio: `55323`
  - Local SMTP / Mailpit: `55324`
  - Analytics: `55327` (`enabled: false` nedeniyle yayımlanmaz)

---

## 2. T01-03-R01 Beş Bulgunun Çözüm ve Doğrulama Özeti

### Bulgu 1 (P1 — Supabase Ağ Güvenliği): **AZALTILDI VE DOĞRULANDI (Firewall Kuralı — Gerçek Loopback Binding Değildir)**
- **Teknik kısıt:** Windows Docker Desktop (`com.docker.backend`), özel köprü ağında `com.docker.network.bridge.host_binding_ipv4=127.0.0.1` seçeneği tanımlansa bile `0.0.0.0` ve `[::]` bağlamasını sürdürmektedir; Supabase CLI v3.6.0'da yerel `--bind 127.0.0.1` bayrağı yoktur. Ayrıca mevcut `Docker Desktop Backend` için `Public` profilinde `Allow` kuralları tespit edilmiştir.
- **Uygulanan çözüm (Proje sahibi onayı — Seçenek 1):** Docker `daemon.json` değiştirilmeden ve WSL2 geçişi yapılmadan, yalnızca UniSplit portlarını kapsayan açık gelen bağlantı engelleme kuralı oluşturuldu (Windows Defender Firewall'da `Block`, `Allow` kuralına üstün gelir):
  ```powershell
  New-NetFirewallRule `
    -DisplayName "UniSplit Local Supabase - Block External Inbound" `
    -Direction Inbound `
    -Action Block `
    -Protocol TCP `
    -LocalPort 55320,55321,55322,55323,55324,55327,55329 `
    -Profile Domain,Private,Public `
    -Enabled True
  ```
- **Geri alma (Rollback):**
  ```powershell
  Remove-NetFirewallRule -DisplayName "UniSplit Local Supabase - Block External Inbound"
  ```
- **Doğrulama kanıtları:**
  - `Get-NetFirewallRule` + `Get-NetFirewallPortFilter` + `Get-NetFirewallAddressFilter`: `Enabled: True`, `Direction: Inbound`, `Action: Block`, `Profile: Domain, Private, Public`, `Protocol: TCP`, `LocalAddress: Any`, `RemoteAddress: Any`, `LocalPort: 55320,55321,55322,55323,55324,55327,55329`.
  - Yayımlanan tüm `unisplit` portları (`55321`, `55322`, `55323`, `55324`) kural kapsamındadır.
  - **Localhost (IPv4 & IPv6) testleri:** `127.0.0.1` ve `[::1]` üzerinden Studio (`:55323`), Auth (`:55321/auth/v1/health`) ve Mailpit (`:55324`) → `HTTP 200`.
  - **Başka cihazdan IPv4 LAN testi (Proje sahibi tarafından doğrulandı):** Aynı Wi-Fi ağına bağlı telefondan `http://<host-lan-ip>:55323` (Studio) ve `http://<host-lan-ip>:55321/auth/v1/health` (Auth) adreslerine erişim denendi; her iki sayfaya da **erişim sağlanamadı** (engellendi).
  - **Doğrulanamayan kapsam (IPv6 harici test):** Wi-Fi arayüzünde yönlendirilebilir harici IPv6 adresi bulunmadığı için başka bir cihazdan IPv6 üzerinden harici erişim testi doğrudan yapılamadı. Firewall kuralı `LocalAddress: Any` ve `RemoteAddress: Any` ile IPv4 ve IPv6 protokollerini kapsayacak şekilde tanımlanmıştır; ancak harici IPv6 erişim testi doğrulanmamış kontrol olarak açıkça kaydedilmiştir.
  - **Açık uyarı:** Bu yöntem gerçek loopback (`127.0.0.1`) binding değildir; Windows Defender Firewall tabanlı gelen trafik engelidir ve yalnızca ilgili Windows makinesinde geçerlidir.
  - **Çalıştırılabilir fail-closed başlatma mekanizması (`supabase/scripts/`):**
    - Windows için `supabase/scripts/start-local.ps1`: `supabase start` öncesinde **`ActiveStore`** üzerinde `Domain`/`Private`/`Public` firewall profillerinin etkinliğini, GPO `AllowLocalFirewallRules` engeli olmamasını, kuralın `Enabled=True`, `Inbound`, `Block`, `TCP`, üç profili, tüm 7 UniSplit portunu, `LocalAddress/RemoteAddress=Any` (IPv4+IPv6), `Program=Any` (App Package kısıtsız) ve `Service=Any` kapsamını doğrular; ayrıca `supabase/config.jsonc` içindeki `project_id == "unisplit"` ile `api.port`, `db.port`, `db.shadow_port`, `db.pooler.port`, `studio.port`, `local_smtp.port`, isteğe bağlı `local_smtp.smtp_port` / `local_smtp.pop3_port` (ve `inbucket.*`), `analytics.port` alanlarının tamamının firewall kapsamı içinde olduğunu denetler, `--workdir`/`--network-id`/`--profile`/`--exclude`/`--experimental` gibi doğrulanmamış argümanları reddeder ve `supabase start --workdir <repo-root>` ile yalnızca doğrulanmış UniSplit kökünü başlatır.
    - Otomatik negatif test paketi (`supabase/scripts/test-start-local.ps1`): **18/18 test geçti** (`START_LOCAL_EXIT: 0`) — geçerli ActiveStore kuralı + sabitlenmiş `--workdir` (`startCalls=1`) ve 17 olumsuz senaryonun tamamında (UDP, eksik port, eksik profil, devre dışı profil, daraltılmış Remote/LocalAddress, eksik kural, GPO `AllowLocalFirewallRules=False`, ilgisiz `Program`, ilgisiz `Service`, devre dışı kural, `--workdir`/`--network-id`/`--profile` override'ları, non-UniSplit `project_id`/kapsanmayan port, kapsanmayan `local_smtp.smtp_port` ve `local_smtp.pop3_port`) `exit=1` ve `startCalls=0` kanıtlandı. Gerçek host doğrulaması: `.\supabase\scripts\start-local.ps1 -CheckOnly` → `exit 0`.
    - Linux/macOS için `supabase/scripts/start-local.sh` (Git modu `100755`, LF satır sonu, temiz Linux konteynerinde `-rwxrwxr-x` ve `bash -n` doğrulandı): Doğrulanmamış override argümanlarını (`--workdir`, `--network-id`, `--profile` vb.) reddeder, `--workdir` değerini repo köküne sabitler; native Linux Docker Engine dışında fail-closed (`exit 1`) uygular.

### Bulgu 6 (P2 — PostgreSQL Varsayılan İzinleri & P0/P1 Hedef Güvenliği): **DÜZELTİLDİ VE İZOLE KONTEYNERDE DOĞRULANDI**
- `supabase/config.jsonc` içinde `"auto_expose_new_tables": false` korundu (`supabase config validate` exit `0`, `valid: true`, `0` hata/uyarı).
- Altyapı odaklı `supabase/migrations/20261215000001_harden_public_default_privileges.sql` migration'ı (T02 uygulama tablosu içermez; `public_tables = 0`) ile `postgres` rolünün oluşturacağı gelecek nesneler için:
  - Global fonksiyon varsayılanından `PUBLIC EXECUTE` ve `anon`/`authenticated` `EXECUTE` kaldırıldı (`postgres | <GLOBAL> | f | {postgres=X/postgres}`).
  - `public` şemasındaki `TABLES`, `SEQUENCES` ve `FUNCTIONS` varsayılan yetkileri `PUBLIC`, `anon` ve `authenticated` rollerinden kaldırıldı (`postgres | public | r/S/f` içinde `anon`/`authenticated` yok).
- `supabase_admin` (superuser) ve Supabase sistem şemaları (`auth`, `storage`, `realtime`, `extensions`, `graphql`, `supabase_functions`) bozulmadı; `supabase db reset` (exit `0`) sonrası tüm 10 konteyner `running` (`restarts=0`) ve Studio, Auth, Storage, Mailpit `HTTP 200`.
- **P0 Veri Kaybı & P1 Hedef İzolasyonu (`supabase/scripts/test-default-privileges.ps1`, `test-default-privileges-safety.ps1`):**
  - SQL çalıştırılmadan önce `DOCKER_HOST` ve etkin Docker context uç noktasının yerel olduğu (`npipe:////./pipe/...`, `unix:///...` veya loopback `tcp://127.0.0.1:...`), hedef konteynerin yalnızca `supabase_db_unisplit` (`com.supabase.cli.project=unisplit`) veya `unisplit_isolated_pg_*` (`unisplit.isolated_test=true`) etiketli çalışan yerel PostgreSQL konteyneri olduğu doğrulanır.
  - **6/6 hedef güvenliği negatif testi (`test-default-privileges-safety.ps1`) geçti** (`SAFETY_EXIT: 0`) — uzak `DOCKER_HOST`, uzak Docker context (`ssh://`), ilgisiz konteyner adı, eksik UniSplit proje etiketi, eksik izole test etiketi ve PostgreSQL olmayan imaj senaryolarının tamamında SQL çağrısı yapılmadan (`sqlCalls=0`) duruldu.
  - **16/16 izole konteyner canlı testi (`ISOLATED_LIVE_EXIT: 0`)** (`--network none`, `--label unisplit.isolated_test=true`, geçici Postgres 17.12) ve önceki **2x eş zamanlı sentinel koruma testi** (`sentinel_t = 42` korundu) geçti.
- **Kalan Açık Riskler (T02/T03 Kapsamı):** `postgres` rolünün global fonksiyon ACL kısıtı gelecekte diğer şemalarda `postgres` ile oluşturulan fonksiyonları da etkiler; `supabase_admin` rolünün `public` şemasındaki süper kullanıcı varsayılanları ve mevcut nesneler değiştirilmemiştir. T02/T03'te nesne bazlı açık `REVOKE/GRANT` + RLS + pgTAP negatif testleri zorunludur. Harici IPv6 cihaz testi ve canlı Linux/macOS ağ testi doğrulanmamıştır.

### Bulgu 2 (P1 — Kişisel Bilgiler): **DÜZELTİLDİ (Güncel Dosyalar) / GEÇMİŞ RİSKİ RAPORLANDI**
- `docs/plans/T01-03.md` ve `docs/plans/T01-03-review.md` içindeki tüm kişisel mutlak Windows dosya yolları kaldırıldı; depo göreli/genel ifadeler kullanıldı.
- **Git geçmişi riski:** PR #2'nin erken merge edilmesi nedeniyle `6550bb5` commit'inde kişisel Windows kullanıcı yolu public Git geçmişinde yer almaktadır. Proje kuralları gereği izinsiz Git geçmişi değişikliği yapılmamıştır; geçmiş temizliği proje sahibinin ayrı onayına tabidir.

### Bulgu 3 (P2 — Ortam Dosyaları `.gitignore`): **DÜZELTİLDİ**
- `supabase/.gitignore` içine `.env`, `.env.*`, `**/.env`, `**/.env.*` dışlamaları ve `!.env.example`, `!**/.env.example` istisnaları eklendi.
- `git check-ignore -v` (exit `0`) ile `supabase/.env`, `supabase/functions/.env`, `supabase/functions/.env.production` dışlandığı ve `supabase/.env.example`'ın izinli olduğu doğrulandı.

### Bulgu 4 (P2 — Vector Servis Hatası): **DÜZELTİLDİ (Proje Sahibi Onayı ile Devre Dışı)**
- **Kök neden:** `supabase_vector_unisplit` konteyneri `DOCKER_HOST=http://host.docker.internal:2375` ile şifresiz Docker TCP portuna bağlanamayınca (`Connection refused`) yeniden başlama döngüsüne giriyordu. Şifresiz TCP `2375` kesinlikle açılmadı.
- **Çözüm ve doğrulama:** Proje sahibi onayıyla `supabase/config.jsonc` içinde `"analytics": { "enabled": false }` yapıldı. `supabase config validate` exit `0` (`valid: true`, `0` hata, `0` uyarı). `supabase start` sonrası `supabase_vector_unisplit` ve `supabase_analytics_unisplit` başlatılmadı; çalışan 10 konteynerin tamamı `status=running`, `restarts=0`.

### Bulgu 5 (P2 — CLI ve Dokümantasyon): **DÜZELTİLDİ**
- Resmi CLI kurulum yöntemleri belgelendi, `config.toml` referansları `config.jsonc` ile eşitlendi, adım kutuları gerçek kanıtlarla güncellendi ve `git diff --check` exit `0` ile doğrulandı.

---

## 3. Servis ve Yaşam Döngüsü Doğrulama Tablosu

| Kontrol | Sonuç | Exit Code / Çıktı |
|---|---|---|
| `supabase config validate` | Başarılı | Exit `0`, `valid: true`, `0` hata, `0` uyarı |
| `supabase start` (`analytics.enabled = false`) | Başarılı | Exit `0`, 10 konteyner `running`, `restarts=0`, 0 Vector/Analytics konteyneri |
| PostgreSQL (`SELECT version(), current_database(), current_user;`) | Başarılı | Exit `0`, `PostgreSQL 17.12`, `postgres`, `pgtap 1.3.3` mevcut |
| Studio (IPv4 `127.0.0.1:55323` & IPv6 `[::1]:55323`) | Başarılı | `HTTP 200` / `HTTP 200` |
| Auth GoTrue (IPv4 & IPv6 `:55321/auth/v1/health`) | Başarılı | `HTTP 200` / `HTTP 200` |
| PostgREST (`127.0.0.1:55321/rest/v1/`) | Başarılı | `HTTP 200` |
| Storage (`127.0.0.1:55321/storage/v1/status`) | Başarılı | `HTTP 200` |
| Mailpit (IPv4 & IPv6 `:55324`) | Başarılı | `HTTP 200` / `HTTP 200` |
| `supabase stop` → `supabase start` → `SELECT 1 AS alive;` | Başarılı | `AFTER_STOP: 0`, `RESTART_EXIT: 0`, `alive = 1`, tüm 10 konteyner `restarts=0` |
| Harici Cihaz IPv4 Testi (Studio & Auth) | Başarılı | Aynı Wi-Fi'daki telefondan erişim engellendi (proje sahibi doğrulaması) |
| Harici Cihaz IPv6 Testi | Doğrulanmadı | Wi-Fi arayüzünde yönlendirilebilir IPv6 adresi yok (kural IPv4+IPv6 kapsamlı) |

---

## 4. Kapsam ve Güvenlik Kontrolü

- Android, Kotlin, Gradle, Hilt, CI/CD ve T02 şema/migration dosyalarına dokunulmamıştır.
- Hiçbir sır, token, yerel anahtar veya kişisel dosya yolu depoya eklenmemiştir.
