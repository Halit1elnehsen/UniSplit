# T01-03 — Yerel Supabase & Docker Altyapı Raporu

**Tarih:** 2026-12-15  
**Geliştirici:** Antigravity  
**Reviewer:** Codex  
**İzole Çalışma Dizini:** `C:\Users\khaled\Downloads\UniSplit-T01-03`  
**Görev Dalı:** `task/T01-03` (Taban: `main` @ `12c03cf193dcf50d109e452116f2d29abec17564`)

---

## 1. Yapılan İşlemler ve Port İzolasyonu

- Codex'in çalışma dizinine (`C:\Users\khaled\Downloads\UniSplit`) dokunulmadan `Halit1elnehsen/UniSplit` ayrı bir klona alındı ve `task/T01-03` dalı oluşturuldu.
- Docker Desktop (`29.4.2`, `desktop-linux` context) daemon bağlantısı doğrulandı.
- Resmi `supabase/cli` son kararlı sürümü (`v3.6.0`, 2026-12-10) doğrulandı ve `npm install -g supabase@3.6.0` ile kuruldu.
- `supabase init --force` ile `supabase/config.jsonc`, `supabase/.gitignore` ve `supabase/README.md` oluşturuldu.
- Makinede başka bir yerel Supabase örneği (`Marketplace-profit-tool`) varsayılan `54321–54327` portlarını kullandığı için ona dokunulmadan `supabase/config.jsonc` içinde `project_id: "unisplit"` ve çakışmayan `5532x` yerel portları ayarlandı:
  - API / Kong: `55321`
  - PostgreSQL (`db`): `55322` (shadow: `55320`, pooler: `55329`)
  - Studio: `55323`
  - Local SMTP / Mailpit: `55324`
  - Analytics: `55327`

---

## 2. Komut Kanıtları

| Kontrol | Komut | Exit Code | Çıktı Özeti |
|---|---|---|---|
| Docker Daemon | `docker info --format '{{.ServerVersion}}'` | `0` | `29.4.2` (`desktop-linux`) |
| Supabase CLI | `supabase --version` | `0` | `3.6.0` |
| İlk Başlatma | `supabase start` | `0` | Tüm servisler başladı (33s) |
| Durum | `supabase status -o json` | `0` | Yerel URL'ler ve servisler aktif (anahtarlar rapora yazılmadı) |
| PostgreSQL | `docker exec supabase_db_unisplit psql -U postgres -d postgres -c "SELECT version(), current_database(), current_user;"` | `0` | `PostgreSQL 17.12`, `postgres`, `postgres` |
| pgTAP Eklentisi | `SELECT name, default_version FROM pg_available_extensions WHERE name = 'pgtap';` | `0` | `pgtap` `1.3.3` mevcut |
| Studio HTTP | `Invoke-WebRequest http://127.0.0.1:55323` | `0` | `HTTP 200` |
| Auth (GoTrue) Health | `Invoke-WebRequest http://127.0.0.1:55321/auth/v1/health` | `0` | `HTTP 200`, GoTrue `v2.199.0` |
| Mailpit HTTP | `Invoke-WebRequest http://127.0.0.1:55324` | `0` | `HTTP 200` |
| Durdurma | `supabase stop` | `0` | `Stopped supabase local development setup.` (0 çalışan `unisplit` konteyneri) |
| Yeniden Başlatma | `supabase start` + `SELECT 1 AS alive;` | `0` | 17s içinde yeniden başladı, `alive = 1` |

---

## 3. Bilinen Gözlemler ve Güvenlik Kontrolleri

- `supabase_vector_unisplit` konteyneri Windows/Docker üzerinde diğer yerel yığında olduğu gibi `Restarting` durumundadır; PostgreSQL, Auth, PostgREST, Realtime, Storage ve Studio servisleri sağlıklıdır.
- `supabase/.gitignore` içinde `.temp`, `.branches`, `.env.keys`, `.env.local`, `.env.*.local` dışlanmıştır.
- T02 şema/migration dosyası yazılmamıştır; Android/Kotlin/Gradle/Hilt dosyalarına dokunulmamıştır.
- Hiçbir sır, token veya yerel anahtar dokümantasyona yazılmamıştır.
