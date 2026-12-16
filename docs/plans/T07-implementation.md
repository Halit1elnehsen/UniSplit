# T07 — Borç hesaplama motoru uygulama planı

Taban `bcd43b916dc228b2152ed96218a8f3563e9e0da2`. Geliştirici Codex,
reviewer Antigravity. Önceki T07 tasarımı ve T06'nın fiziksel şeması esas alındı.
Yeni bağımlılık eklenmedi.

## Global Constraints

- PostgreSQL finansal gerçeklik kaynağıdır. TRY kuruş bigint / Kotlin Long.
- Yalnız aynı çift mahsuplaşır. Üçüncü kişiye borç aktarılmaz.
- T08 ödeme, düzeltme ve rezervasyon yazmaları kapalıdır. T05 ayrılma,
  çıkarma ve arşivleme, T06 güncelleme ve iptal uçları açılmaz.
- T10 rapor kapatma ve görsel tasarım kapsam dışıdır.

## Hesap ve güvenlik

Güncel aktif revizyonun her payı, katılımcıdan ödeyene borç oluşturur.
UUID sırası çift yönünü sabitler. Karşılıklı tutarlar birbirinden düşer.
Onaylı ödeme borcu azaltır, bağlı ters kayıt artırır. Bekleyen ödeme
bakiyeyi değiştirmez, kullanılabilir kapasiteyi azaltır. Üye neti alacaklar
eksi borçlardır. Net sıfır tek başına ayrılma uygunluğu sağlamaz.

Dönem hesabı değişmez posting kayıtlarını kullanır. Önceki aylar açılışa,
seçilen ay hareketlere girer. Düzeltme, yeni ve önceki revizyonun çift
etkileri arasındaki farkı posting dönemine taşır. Ödeme ayı resolved_at,
ters kayıt ayı created_at üzerinden Europe/Istanbul ile belirlenir.
Bigint dönüşümü taşmada 22003 üretir. Kapanış politikası T10 kapsamındadır.

Yalnız aktif üye okuma RPC'lerini çağırabilir. Özel hesap yardımcılarına ve
doğrudan finansal yazmaya istemci izni verilmez. T08 ve sonraki üyelik
işlemleri ortak ev kilidi altında güncel yetkiyi ve bakiyeyi tekrar
doğrulamalıdır. 40001 durumunda işlem bütünü tekrar edilir.

## Görevler ve doğrulama

- [x] SQL testlerini yaz ve eksik yardımcıyla RED sonucunu doğrula.
- [x] Çift, net, kapasite, ayrılma ve dönem yardımcılarını uygula.
- [x] RLS, geçmiş dönem, ters kayıt, sıfır toplam ve taşma testlerini çalıştır.
- [x] Bağımsız bağlantılarla snapshot, kilit ve repeatable-read yarışlarını test et.
- [x] Saf Kotlin modelleri, repository sözleşmesi ve Supabase eşlemesini test et.
- [x] Gerçek yerel Auth/PostgREST ve önceki görev regresyonlarını çalıştır.
- [ ] Bağımsız Antigravity review ve proje sahibi kabulü.

Yerel doğrulama komutları `supabase/scripts/test-t07-security.ps1`,
`supabase/scripts/test-t03-auth.ps1` ve mevcut T02–T06 test betikleridir.
Gradle doğrulaması domain/data/app test, assembleDebug, lintDebug, detekt
ve ktlintCheck görevlerini içerir. Testler yalnız yalıtılmış yerel
konteynerlerde çalışır. Gerçek cihaz ve bulut kapsam dışıdır.

## Review Focus

1. Karşılıklı borç, sıfır netli üçlü döngü ve ödeyenin katılımcı olmaması.
2. Aynı tutarlı revizyonda değişen payların dönem farkına yansıması.
3. Onaylı ve bekleyen ödeme ayrımı, ters kayıt işareti ve taşma.
4. Ayrılmış ve yabancı üyelerin canlı ve dönem bakiyelerine erişememesi.
5. Ortak ev kilidi ve 40001 tekrar gereksinimi.
