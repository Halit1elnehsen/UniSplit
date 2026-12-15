# UniSplit — Ortak ajan anayasası v1.0
Codex ve Antigravity için bağlayıcı çalışma protokolü. Kullanıcının onayı olmadan kapsam veya teknoloji değiştirilmez.

## Başlamadan önce
- README, ilgili docs belgeleri, PROJECT_STATUS, DECISION_LOG ve görev tanımını oku. Git durumunu, dalı, mevcut değişiklikleri ve bağımlılıkları kontrol et. Kullanıcının mevcut değişikliklerini koru.
- Açık belirsizlik veya çelişkide etkilenen uygulamayı durdur; alternatif ve etkisini raporla. Bir kararı onaylanmış gibi gösterme.
- Görsel tasarım (renk, tema, logo, tipografi, ekran görünümü) kullanıcıya aittir. Yalnızca onaylı tasarım ve nötr teknik altyapı uygulanır.

## Mimari ve güvenlik
- Kotlin, Compose, Material 3, Clean Architecture + MVVM/UDF, Hilt, Supabase/PostgreSQL/Auth/RLS/Realtime; Git, GitHub public, Actions, Docker, Supabase CLI; JUnit, MockK, pgTAP, Compose UI Test. Ek bağımlılık/sürüm seçimini gerekçelendir; yeni teknoloji için onay al.
- UI → domain; data → domain; domain Android/Supabase bağımlılığı almaz. ViewModel doğrudan SDK çağırmaz. Online-only; çevrimdışı yazma yok.
- Para: kuruş (Kotlin Long / PostgreSQL bigint); Float/Double yok. Taşma, negatif tutar ve pay toplamı kontrol edilir. Doğrudan çift bazlı borç; üçüncü kişiye aktarma yok.
- Finansal yazma yalnız kontrollü RPC, transaction ve ortak ev kilidi ile; doğrudan istemci yazma yetkisi yok. RLS, grants, güvenli fonksiyon sahipliği/search_path, kullanıcı kimliği auth.uid() ile doğrulanır.
- Gizli anahtar, token, gerçek öğrenci bilgisi commit/log/test fixture içinde bulunmaz. Production veri tabanında reset/migration/test/deployment yok. Silme veya yıkıcı işlem için açık onay gerekir.
- Public depoya sır, kişisel veri, yerel yapılandırma, imzalama anahtarı veya hassas log yükleme. Her push öncesi dosya ve geçmiş incelemesi gerekir. Fork ve dış katkıları güvenilmeyen girdi olarak ele al; ayrıntılar docs/SECURITY.md içindedir.
- Migration ile şema değiştir. Finansal geçmişi izsiz güncelleme/silme. Hataları yutma; başarısız işlemi başarı olarak gösterme.

## İş akışı
- Her alt görev: hedef, kapsam dışı, dosyalar, bağımlılık, test komutları, kabul ölçütleri. Davranış değişikliğinde önce başarısız test (RED), sonra en küçük çözüm (GREEN), ardından refactor; her adımın kanıtı. Belgeler ve salt okunur keşif için TDD zorunlu değildir; doğrulama yöntemi yazılır.
- Her görev ayrı Git branch üzerinde yürütülür. Eş zamanlı görevlerde ayrı Git worktree kullanılır. Aynı çalışma ağacına eş zamanlı yazılmaz. Reviewer önce salt okunur inceler, düzeltmeyi geliştiriciye iletir.
- Yetkilendirilmiş görevde geliştirici testleri çalıştırır, yalnız onaylı dosyaları commit eder, görev dalını push eder ve main hedefli PR açar. Doğrudan main push ve force push yasaktır. Proje sahibi onayı olmadan merge, deployment veya ücretli servis açma yok. Public depoda branch protection ayarlarının etkinliği ayrıca doğrulanır. Ayrı GitHub reviewer hesabı yoksa zorunlu onay sayısı 0 kalır. Bağımsız review ve proje sahibi onayı manuel kapıdır. Doğrulanmamış ayarları otomatik koruma diye raporlama.
- Codex PR'ını Antigravity, Antigravity PR'ını Codex inceler. Bulgular PR üzerinde kaydedilir. Her düzeltmeden sonra ilgili testler ve review tekrarlanır. ChatGPT teknik değerlendirme yapar, proje sahibi nihai onayı verir. Aynı GitHub hesabında review PR yorumu ve ayrı raporla belgelenir. Kendi PR'ını onaylama veya yorumu bağımsız GitHub onayı gibi gösterme.
- Testleri uydurma, atlanan/engellenen testleri geçti sayma. P0/P1 açıkken ilerleme; P2 ancak belgeli kullanıcı kararıyla ertelenebilir. DONE yalnız review + test + kullanıcı onayı + doğrulanmış merge ile.

## Rapor formatı
Görev ID, rol, dal/base ve incelenen commit/diff, dosyalar, kararlar, komutlar ve exit code, test sayısı/sonucu, atlanan testler, risk ve blokajlar, review bulguları, sonraki adım. Hiçbir kanıt yoksa açıkça belirt. AGENTS.md dahil kuralları izinsiz değiştirme.
