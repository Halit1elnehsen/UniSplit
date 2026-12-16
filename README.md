# UniSplit — Planlama paketi v1.0
15 Aralık 2026 | Android öğrenci evi gider paylaşımı.

Bu depo Android altyapısını, GitHub Actions Android CI'yı, yerel Supabase/Docker altyapısını, T02 PostgreSQL çekirdek şemasını ve proje belgelerini içerir. Kullanıcı onaylı kapsam ve iş kuralları ile önerilen teknik tasarım ayrılmıştır. T01-02 (PR #1), T01-03 (PR #2 & PR #3) ve T01-04 (PR #4) main dalına merge edilmiştir. T02 PostgreSQL şeması [PR #5](https://github.com/Halit1elnehsen/UniSplit/pull/5) ile merge edildi. T03 RLS çalışması bağımsız review bekliyor.

Başlangıç: AGENTS.md → docs/MASTER_PLAN.md → docs/PROJECT_STATUS.md → docs/plans/T03-security-design.md. Codex ve Antigravity aynı dosyaları esas alır. PUBLIC depo güvenliği için docs/SECURITY.md, yerel Supabase güvenli başlatma için supabase/README.md kullanılır.

## T03 yerel güvenlik testleri

Docker Desktop Linux bağlamında, yerel Supabase PostgreSQL, GoTrue ve PostgREST imajları mevcutken `.\supabase\scripts\test-t03-auth.ps1` komutunu çalıştırın. Test ağsız, portsuz ve mountsuz geçici konteynerler kullanır. 57 T02 ve 28 T03 pgTAP kontrolü ile gerçek yerel Auth oturumlarını doğrular. Ayrıntılar [T03 güvenlik tasarımında](docs/plans/T03-security-design.md) bulunur. Bulut bağlantısı kurulmaz.

## T05 yerel doğrulama

Docker Desktop Linux ve yerel Supabase imajlarıyla
`.supabasescripts	est-t05-security.ps1` pgTAP ve bağımsız bağlantı yarışlarını
çalıştırır. `.supabasescripts	est-t03-auth.ps1` mevcut RLS testlerini ve gerçek
yerel Auth/PostgREST üzerinden T05 RPC testlerini çalıştırır. Testler geçici,
ağdan yalıtılmış konteynerler kullanır. Teknik sözleşme
[API_CONTRACT](docs/API_CONTRACT.md) ve [T05 planı](docs/plans/T05-household.md)
içindedir. Finansal kapılar doğrulanana kadar ayrılma ve arşivleme kapalıdır.

## T07 — Bakiye hesaplama

Yerel Docker Desktop Linux ortamında `./supabase/scripts/test-t07-security.ps1`
çift bakiyelerini, dönem devrini ve eşzamanlılık kontrollerini çalıştırır.
`./supabase/scripts/test-t03-auth.ps1` gerçek yerel Auth/PostgREST üzerinden
bakiye erişimini de doğrular. Ayrıntılar [T07 planında](docs/plans/T07-implementation.md).
