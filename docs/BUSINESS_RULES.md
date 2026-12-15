# İş kuralları
Onaylı BR-001–015
1. Normal e-posta yeterli; Google giriş de desteklenir.
2. Ev kurucusu yönetici.
3. Her aktif üye gider ekleyebilir.
4. Ödeme alıcı onayından sonra borçtan düşer.
5. Tüm ikili borç ve alacaklar sıfır olmadan ayrılma yok. Net toplam sıfır yeterli değil.
6. Eşit, özel tutar ve seçili katılımcılarla bölüştürme.
7. Gider değişikliği geçmişi korunur.
8. Yalnız TRY, kuruş.
9. Borç sonraki aya devreder.
10. Aynı iki kişi arasındaki karşılıklı borçlar mahsuplaşır. Üçüncü kişiye borç aktarılmaz.
11. Yönetici ayrılmadan yetkiyi devreder.
12. Bekleyen ödeme varken ilgili üye ayrılamaz.
13. Borcu aşan ödeme engellenir.
14. Aylık rapor Europe/Istanbul saat dilimi.
15. Yeni gider ve ödeme taleplerinde uygulama içi bildirim.

## T01-01-R01 kapsamında onaylanan ek kurallar
- Borçlu kendi PENDING ödeme talebini iptal edebilir. İptal borçtan düşüm yaratmaz, rezervasyonu kaldırır.
- Hatalı CONFIRMED ödeme ancak iki tarafın onayıyla bağlı bir ters düzeltme kaydı oluşturularak düzeltilir. İlk kayıt korunur. Tek taraflı onay finansal etki yaratmaz.
- Bekleyen ödemeyi geçersiz kılacak gider düzenleme veya iptali engellenir. Bekleyen talep borcu azaltmaz, aynı çift için kullanılabilir kapasiteyi rezerve eder.
- Kapanmış ayın raporu değişmez. Geçmiş dönem gider düzeltmesinin farkı düzeltmenin kaydedildiği güncel aya yansır. Dönem sınırı Europe/Istanbul ile belirlenir.

## Teknik tasarım önerileri
- Tek ödeyen, bir veya daha fazla seçili aktif katılımcı; ödeyen katılımcı olmak zorunda değil. Eşit bölmede kuruş artığı sabit üye-ID sırasıyla dağıtılır. Özel pay toplamı gider tutarına eşittir. Tutar > 0, pay >= 0. Üst sınırlar açık karardır.
- D(A,B), A'nın B'ye borcudur. A'nın payını B ödediyse artar, ters giderde azalır. A→B onaylı ödemesi D'yi azaltır, ters ödeme artırır. D(B,A)=-D(A,B). Pozitif değer A borçlu, negatif değer B borçlu demektir. Kendine borç yok. Üye net alacağı diğer üyelerin kendisine net borçları toplamıdır. Tüm üyelerin net toplamı 0.
- Onay anında kullanılabilir borç tekrar doğrulanır. Finansal işlemler ve üyelik değişiklikleri aynı ev kilidi altında değerlendirilir.
- Revizyonlar değişmez, iptal yeni revizyondur. Yalnız kaydı oluşturanın düzenlemesi ve ayrılmış üyeyi yeniden borçlandıran revizyonun reddi öneridir. Yetki sınırı kararı T06 öncesi alınır.
- İlk gider için expense_date, ödeme için confirmed_at esas alınması önerilir. Kapanış zamanı ve geriye tarihli ilk gider politikası açık karardır. Dönem açılışı, gider payı, ödeme, düzeltme farkı ve kapanış ayrı izlenir.
