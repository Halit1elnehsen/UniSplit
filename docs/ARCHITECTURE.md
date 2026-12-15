# Sistem mimarisi — teknik baseline
Android Kotlin / Compose / Material 3; Clean Architecture + MVVM + UDF; Hilt; Coroutines/StateFlow. Supabase Auth (email + Google), PostgreSQL, RPC, RLS, Realtime. Android online; Room ilk sürümde yok (öneri).

UI → ViewModel → UseCase → Repository interface; data repository implements interface → Supabase DTO/mappers. Domain saf Kotlin, Android/SDK bağımlılığı yok. Hilt bağlantıları composition root'ta. PostgreSQL kesin finansal doğruluk kaynağı; Kotlin yalnız önizleme/formatlama, backend sonucu esastır.

Önerilen mantıksal dizinler: app/navigation/di; core/common, designsystem, network, testing; domain/model, repository, usecase; data/remote, dto, mapper, repository; feature/auth, household, dashboard, expenses, balances, settlements, reports, profile; supabase/migrations, tests; docs; .github/workflows. minSdk 26 ve compileSdk 36 onaylıdır. Fiziksel modül ayrımı ve sürüm matrisi T01-02 planında öneridir. Domain ayrı saf Kotlin/JVM modülü olarak planlanır. Android, Supabase ve Hilt bağımlılığı almaz.

UI immutable UiState; loading/error/empty/success, tekrar deneme ve çift tıklama koruması. İstek timeout'unda sonucu belirsiz olarak ele al; aynı idempotency key ile yeniden sorgula/dene. Realtime olayları yeniden veri çekme sinyali, finansal gerçeklik kaynağı değil. Oturum/üyelik değiştiğinde veri ve abonelikleri temizle. Yerelleştirme altyapısı baştan; arayüz görünümü kullanıcı onayıyla.

## R01 sınırları
Data katmanı RPC DTO'larını domain modellerine dönüştürür. Finansal doğruluk PostgreSQL'dedir. Kapanmış raporlar değişmez. Geçmiş gider düzeltmesinin farkı güncel dönemde ayrı gösterilir. Zaman dilimi Europe/Istanbul. Düzeltme ve tekrar deneme durumlarında arayüz kesinleşmemiş sonucu başarılı göstermez.
