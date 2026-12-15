# Proje durumu

T00: kapsam ve temel iş kuralları onaylı. Proje sahibi T01-01-R01 için Antigravity APPROVED sonucunu bildirdi. T00 DONE olarak işaretlenmedi.

T01-GH: Proje sahibi Antigravity APPROVED sonucunu ve kullanıcı kabulünü bildirdi. Halit1elnehsen/UniSplit PUBLIC olarak doğrulandı.

T01-GIT-01: Boş başlangıç commit'i main üzerinde doğrulandı. SHA `12c03cf193dcf50d109e452116f2d29abec17564`.

T01-02: [PR #1](https://github.com/Halit1elnehsen/UniSplit/pull/1) bağımsız review sonrası `main` dalına merge edildi.

T01-03: Yerel Docker/Supabase altyapısı, fail-closed güvenlik kapısı, negatif testler ve PostgreSQL varsayılan ACL sertleştirmesi [PR #2](https://github.com/Halit1elnehsen/UniSplit/pull/2) ve [PR #3](https://github.com/Halit1elnehsen/UniSplit/pull/3) ile `main` dalına merge edildi.

T01-04: Android CI, Detekt, Ktlint ve Turbine entegrasyonu [PR #4](https://github.com/Halit1elnehsen/UniSplit/pull/4) ile `main` dalına merge edildi.

T02: Antigravity tarafından 18 tablolu PostgreSQL çekirdek şeması (`20261215000002_create_core_schema.sql`), 57 maddelik pgTAP test paketi (`supabase/tests/001_core_schema_pgtap.sql`) ve 4 izole `REPEATABLE READ` eş zamanlılık testi (`supabase/scripts/test-t02-concurrency.ps1`) `task/T02` dalında hazırlandı. `supabase db reset`, `supabase test db` (57/57) ve eş zamanlılık testleri (4/4) başarılı. RLS politikaları T03'e bırakıldı; tüm tablolarda RLS etkin ve doğrudan yetkiler kapalı. Codex bağımsız review bekleniyor. T03/T04 başlatılmadı.
