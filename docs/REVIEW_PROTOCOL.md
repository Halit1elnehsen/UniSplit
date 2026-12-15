# Bağımsız review protokolü
Her alt görev için geliştirici ve reviewer farklı ajan. Geliştirici raporu review kanıtı değildir. Reviewer görev kapsamını, git diff (base SHA ve head veya kaydedilmiş diff hash), mimari ve testleri bağımsız inceler; uygun testleri kendi çalıştırır. İnceleme sırasında kaynak kodunu değiştirme; bulgu ile geliştiriciye dön. Fix sonrası yeni diff yeniden incelenir.

P0: yanlış finans, güvenlik, veri kaybı; P1: önemli davranış hatası; P2: orta risk; P3: küçük. Bulgular dosya:satır, senaryo, etki, öneri, doğrulama adımı ile yazılır. Sonuç APPROVE / CHANGES_REQUESTED / BLOCKED. P0/P1 açıkken geçiş yok; P2 ertelemesi kullanıcı kararı. İnsan onayı ve merge ayrı adımlardır; onaylanan diff değişirse review geçersiz.

Public depoda branch protection kullanılabilirliği etkin yapılandırma kanıtı değildir. Ayarlar doğrulanmadan otomatik koruma garantisi verilmez (https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches). Doğrudan main push ve force push yasaktır. Merge için proje sahibinin açık onayı gerekir. Git kurulumu veya commit için izin sınırına uy. Eş zamanlı görevler ayrı branch ve worktree kullanır. Aynı çalışma ağacına eş zamanlı yazılmaz.
Public depoda dış PR ve fork kodu güvenilmeyen girdi olarak incelenir. Sırlar ve ayrıcalıklı iş akışları dış katkılara açılmaz. Public güvenlik kontrolleri docs/SECURITY.md içindedir.


## GitHub iş birliği
- Geliştirici görev dalında çalışır, ilgili testleri çalıştırır, yetkili dosyaları commit ve push eder, main hedefli PR açar.
- Codex PR'ını Antigravity, Antigravity PR'ını Codex inceler. Bulgular PR üzerinde dosya/satır, önem, etki ve doğrulama adımıyla kaydedilir.
- Geliştirici bulguları düzeltir. Her yeni değişiklikten sonra ilgili testler ve review tekrarlanır.
- Aynı GitHub hesabı kullanılıyorsa bağımsız inceleme PR yorumu ve ayrı raporla belgelenir. Kendi PR'ını onaylama. Yorum resmî bağımsız GitHub onayı sayılmaz.
- ChatGPT teknik değerlendirme yapar. Proje sahibi nihai onayı verir. Onay olmadan merge yapılmaz.

## main koruması — T01-02-PR
GitHub API ile main koruması etkinleştirildi ve tekrar sorgulandı. PR zorunludur. Force push ve dal silme kapalıdır. Yönetici bypass'ı kapalıdır. Zorunlu GitHub onay sayısı 0'dır. Ayrı reviewer kimliği doğrulanmadığı için bağımsız review ve proje sahibi onayı manuel olarak zorunludur. Bu ayarlar tek başına insan onayını teknik olarak uygulamaz.

CI durum kontrolleri henüz zorunlu değildir. CI hazır ve doğrulanmış olduğunda ayrı yetkiyle değerlendirilir. Koruma ayarları değişirse yeniden doğrulanır. Doğrulanamayan korumayla kaynak push edilmez.
