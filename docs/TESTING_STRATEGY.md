# Test stratejisi
Unit: JUnit, MockK; coroutine/flow test yardımcıları sürüm ve onay kontrolünden sonra. DB: pgTAP ve yerel Supabase; concurrency için ayrı bağımsız bağlantılı entegrasyon testi. UI: Compose UI Test, Android emülatör; TR/AR/EN, RTL, erişilebilirlik, loading/error. CI: Gradle build/test/lint ve DB testleri, güvenli ephemeral ortam. Komutlar altyapı kurulduğunda gerçek ortamda doğrulanır.

| ID | Senaryo | Beklenen |
|---|---|---|
| FIN-01 | 100 TL / 3 | 3334+3333+3333 kuruş, deterministik |
| FIN-02 | A→B 100, B→A 60 | A→B 40, üçüncü kişiye aktarım yok |
| FIN-03 | A→B 100, B→C 100 | B net 0 ama ayrılamaz, iki ilişki korunur |
| FIN-04 | 40 TL borca 15 TL pending | borç 40, kullanılabilir 25 (onaylı rezervasyon kuralı) |
| FIN-05 | FIN-04 onay / ret | onay 25 kalan; ret 40 |
| FIN-06 | eş zamanlı iki 30 TL talep, borç 40 | toplam rezervasyon 40'ı aşamaz |
| FIN-07 | iki kez confirm, timeout/retry | tek finansal etki |
| FIN-08 | aynı key farklı payload | reddedilir |
| FIN-09 | eski expected_version | conflict, geçmiş değişmez |
| FIN-10 | split hatası / ara işlem hatası | rollback, kısmi kayıt yok |
| FIN-11 | ay geçişi | borç korunur; Istanbul ay sınırı test edilir |
| FIN-12 | ayrılan üyeye borç doğuran revizyon | reddedilir (yetki kararı sonrası doğrulanır) |
| SEC-01 | farklı ev/anon okuma + yazma | izin yok; view/RPC dahil |
| SEC-02 | alıcı olmayan confirm / rol yükseltme | reddedilir |
| SEC-03 | eş zamanlı iki eve katılma | en fazla bir aktif üyelik |
| SEC-04 | leave ve expense aynı anda | ortak kilit, borçlu ayrılmaz |
| SEC-05 | evler arası FK, doğrudan yazma | reddedilir |
| SEC-06 | notification başka alıcı | görünmez/değişmez |
| UI-01 | ağ kesintisi, duplicate tap | sahte başarı yok, güvenli retry |
| UI-02 | AR RTL, TR/EN format | yerelleştirme ve işlev korunur |

Finansal property tests: antisimetri, toplam sıfır, pay toplamı, permutation/determinism, taşma sınırları, sadece güncel revision. Test sonuçları komut, exit code ve sayılarla raporlanır; uygulanmayan testler açıkça işaretlenir.

## R01 ek senaryolar
| ID | Senaryo | Beklenen |
|---|---|---|
| FIN-13 | PENDING talebi borçlu iptal eder | CANCELLED, rezervasyon kalkar, borç aynı |
| FIN-14 | Talebin borçlusu dışındaki üye iptal ister | Yetki reddi, finansal etki yok |
| FIN-15 | Bekleyen ödemeyi geçersiz kılan gider iptali | PENDING_CONFLICT, revizyon yok |
| FIN-16 | İki taraflı ters düzeltmede yalnız bir onay | Finansal etki yok |
| FIN-17 | İki onay eşzamanlı tekrarlanır | Tek ters kayıt ve tek finansal etki |
| FIN-18 | Kapalı ay gideri düzeltilir | Kapalı rapor aynı, fark güncel ayda tek kez, açılış/kapanış mutabık |
| FIN-19 | cancel_expense eski expected_version | VERSION_CONFLICT, geçmiş değişmez |
| SEC-07 | Ayrılmış üye eski idempotency anahtarını tekrarlar | Eski yanıt ve finansal veri dönmez |
| SEC-08 | Aynı anahtarla eşzamanlı iki çağrı | Tek etki, farklı payload reddi |
| SEC-09 | Revizyon/pay/audit doğrudan değiştirilir | Uygulama rolü ve DB koruması reddeder |
| SEC-10 | Geçersiz davet denemeleri | Retler sayılır, eşik sonrası engel sürer |
| SEC-11 | Profil e-posta ve geçmiş üyelik sorgusu | E-posta gizli, geçmiş erişim kararı uygulanır |

Bunlar planlanan testlerdir. pgTAP tek bağlantılı kısıt testlerini, bağımsız bağlantılı entegrasyon testi yarışları doğrular. Henüz çalıştırılmadılar.
