# T01-02 — Android Foundation teslim ve review raporu

15.12.2026 | Geliştirici Codex | Reviewer Antigravity | Durum bağımsız review bekliyor

## Kapsam ve Git
Proje sahibi T01-GH kabulünü ve T01-02 yerel geliştirmesini onayladı. Yerel Git deposu bulunmadığı için task/T01-02 dalıyla başlatıldı. Başlangıç commit'i, base SHA ve karşılaştırılabilir Git diff yoktur. Tüm dosyalar untracked durumundadır. Aşağıdaki SHA-256 listesi uygulama dosyalarının review anı için sabit kanıtıdır. Uzak depo ayarları değiştirilmedi. Commit, push, merge ve T01-03 yapılmadı.

## Dosyalar ve yapı
Aşağıdaki ağaç kaynak ve yapılandırma dosyalarını gösterir. build ve .gradle çıktıları Git dışında tutulur.

~~~text
.gitignore
app/build.gradle.kts
app/src/main/AndroidManifest.xml
app/src/main/kotlin/com/unisplit/MainActivity.kt
app/src/main/kotlin/com/unisplit/UniSplitApplication.kt
app/src/main/kotlin/com/unisplit/di/RepositoryModule.kt
app/src/main/kotlin/com/unisplit/presentation/FoundationViewModel.kt
app/src/main/res/values-ar/strings.xml
app/src/main/res/values-en/strings.xml
app/src/main/res/values-tr/strings.xml
app/src/main/res/values/strings.xml
app/src/main/res/xml/backup_rules.xml
app/src/main/res/xml/data_extraction_rules.xml
app/src/test/kotlin/com/unisplit/presentation/FoundationViewModelTest.kt
build.gradle.kts
data/build.gradle.kts
data/src/main/kotlin/com/unisplit/data/StaticAppInfoRepository.kt
data/src/test/kotlin/com/unisplit/data/StaticAppInfoRepositoryTest.kt
domain/build.gradle.kts
domain/src/main/kotlin/com/unisplit/domain/app/AppInfo.kt
domain/src/main/kotlin/com/unisplit/domain/model/MinorAmount.kt
domain/src/test/kotlin/com/unisplit/domain/model/MinorAmountTest.kt
gradle.properties
gradle/libs.versions.toml
gradle/wrapper/gradle-wrapper.jar
gradle/wrapper/gradle-wrapper.properties
gradlew
gradlew.bat
settings.gradle.kts
~~~

Mevcut README.md, docs/MASTER_PLAN.md, docs/DECISION_LOG.md, docs/PROJECT_STATUS.md, docs/plans/T01-01.md ve docs/plans/T01-GH.md güncellendi. Yeni docs/plans/T01-02.md uygulama planını, bu rapor ise doğrulama kanıtlarını içerir.

## Sürümler
| Bileşen | Sürüm |
|---|---|
| JDK | 21.0.9 |
| JVM hedefi | 17 |
| minSdk / compileSdk / targetSdk | 26 / 36 / 36 |
| SDK Build Tools | 36.0.0 |
| AGP / Gradle | 8.11.1 / 8.13 |
| Kotlin / Compose compiler | 2.2.21 / 2.2.21 |
| KSP / Hilt | 2.2.21-2.0.4 / 2.57.2 |
| Compose BOM / UI / Material 3 | 2025.12.01 / 1.10.0 / 1.4.0 |
| Activity / Lifecycle / Core | 1.11.0 / 2.9.4 / 1.17.0 |
| Coroutines / JUnit | 1.10.2 / 4.13.2 |

Doğrudan bağımlılıklar gradle/libs.versions.toml içinde sabittir. Material 3, UI, Hilt ve Coroutines sürümleri dependencyInsight ile doğrulandı. [AGP 8.11](https://developer.android.com/build/releases/agp-8-11-0-release-notes), [Dagger 2.57.2](https://github.com/google/dagger/releases/tag/dagger-2.57.2), [KSP](https://github.com/google/ksp/releases/tag/2.2.21-2.0.4), [Compose BOM](https://developer.android.com/develop/ui/compose/bom/bom-mapping), [Gradle checksum](https://gradle.org/release-checksums/) resmi başvurulardır.

## RED ve GREEN
- :domain:test, MinorAmount henüz yokken çıkış 1 verdi. Çıktı `Unresolved reference 'MinorAmount'`. Tür eklendikten sonra çıkış 0, iki test başarılı.
- :data:test, StaticAppInfoRepository henüz yokken çıkış 1 verdi. Çıktı `Unresolved reference 'StaticAppInfoRepository'`. Uygulama eklendikten sonra çıkış 0, bir test başarılı.
- ViewModel testi uygulamayla birlikte yazıldı ve geçti. Bu test için ayrı RED çalıştırılmadı.

## Komut kanıtları
Komutlar Windows PowerShell içinde JDK 21 ve mevcut Android SDK yolu oturum ortamına verilerek çalıştırıldı.

| Komut | Çıkış | Gerçek çıktı özeti |
|---|---|---|
| .\gradlew.bat --version | 0 | Gradle 8.13, Launcher JVM 21.0.9 |
| .\gradlew.bat :app:assembleDebug | 0 | BUILD SUCCESSFUL |
| .\gradlew.bat :app:testDebugUnitTest | 0 | BUILD SUCCESSFUL |
| .\gradlew.bat :app:lintDebug | 0 | BUILD SUCCESSFUL |
| .\gradlew.bat :domain:test :data:test | 0 | BUILD SUCCESSFUL |
| .\gradlew.bat :domain:dependencies :data:dependencies --configuration runtimeClasspath | 0 | Domain yalnız Kotlin stdlib ve annotations, data ayrıca domain |
| adb devices -l | 0 | List of devices attached, cihaz yok |
| emulator -list-avds | 0 | Kayıtlı AVD yok |
| git status --short --branch --untracked-files=all | 0 | No commits yet on task/T01-02 |

Son birleşik doğrulama çıktısı `BUILD SUCCESSFUL in 7s` ve `final_exit=0` idi. Önceki ayrı komutların başarıları son birleşik çalıştırmada tekrar doğrulandı.

JUnit XML sonuçları domain 2, data 1, app 1 test. Toplam 4 başarılı, 0 hata, 0 atlanan. Lint 0 hata, 15 uyarı verdi. Bunların 14'ü daha yeni sürüm bildirimi, biri kullanıcıya ait görsel tasarım nedeniyle eklenmeyen uygulama ikonudur. Sürümler onaylı matriste tutuldu.

## APK
`app/build/outputs/apk/debug/app-debug.apk`

SHA-256 `3AAAA6981B6E97C5F26B3ECBB2CF97E8673B11004EE977A2A4D0340A3386A087`

Gradle wrapper JAR SHA-256 resmi 8.13 değeriyle eşleşti. Dağıtım SHA-256 wrapper özelliklerinde sabittir.

## Sorunlar ve sınırlar
İlk wrapper denemesi Gradle settings dosyası olmadığı için çıkış 1 verdi. Geçici bir bootstrap projesiyle wrapper oluşturuldu ve Gradle 8.13 ile yeniden üretildi. İlk Android build sırasında AGP, mevcut SDK dizinine varsayılan Build Tools 35.0.0 paketini otomatik indirdi. Sistem genelinde program kurulmadı. Son yapılandırma önceden bulunan 36.0.0 sürümünü açıkça kullanır. Komut satırı SDK araçları SDK XML sürüm uyarısı verdi. Derleme başarılı oldu.

Cihaz veya AVD olmadığı için instrumentation ve cihazda açılış testi yapılmadı. Release, auth, Supabase, finansal iş akışları, Docker ve CI kapsam dışıdır. Detekt, Ktlint ve Turbine entegrasyonu T01-04 kapsamındadır. Git dalı boş olduğundan uzak takip veya merge kanıtı yoktur.

## Antigravity bağımsız review
1. AGENTS.md, docs/plans/T01-02.md ve bu raporu salt okunur incele.
2. Aşağıdaki hash'leri karşılaştır. Domain'in Android ve Hilt bağımlılığı almadığını, data yönünü ve Hilt bağlamasını kontrol et.
3. JDK 21 ve SDK 36 ile --version, :app:assembleDebug, :app:testDebugUnitTest, :domain:test, :data:test ve :app:lintDebug komutlarını bağımsız çalıştır.
4. MinorAmount negatif, sıfır ve Long.MAX_VALUE sınırlarını incele. Public depo sır ve imzalama dosyası dışlama kurallarını kontrol et.
5. Bulguları dosya ve satır, önem ve doğrulama adımıyla bildir. APPROVE / CHANGES_REQUESTED / BLOCKED sonucu ver. Dosyaları veya GitHub ayarlarını değiştirme. Kullanıcı kabulü ve sonraki görev için ayrı izin bekle.

## Uygulama dosyaları SHA-256
| Dosya | SHA-256 |
|---|---|
| .gitignore | 28DA92CD5810C721C3AEDC9B073F112BF970848C8A717C261669084FD10E908E |
| app/build.gradle.kts | 58B8A80AD2C62F827426BCEE8481A9E0E3F0F78DA662EA5ECEED62876F61385F |
| app/src/main/AndroidManifest.xml | 1D797494DA7B831E5CEFB27BD7F8AC0CAFA9A2E3EE47CFCB2523CCD0A28FDC7B |
| app/src/main/kotlin/com/unisplit/MainActivity.kt | D8BD5E8A1618D04A6E4D78D2A14647391CE7BDBBEFBE7530BFAE53B60B37BBAF |
| app/src/main/kotlin/com/unisplit/UniSplitApplication.kt | DF56DB5B410110B7A5A6F6D1F1E008CC1DCF77943DCAF38BF645913E2991BAC4 |
| app/src/main/kotlin/com/unisplit/di/RepositoryModule.kt | E3037728445FE3DA7E349B1956C1AC7AC9EE0FD0EEA0A4BC1072831899CC340E |
| app/src/main/kotlin/com/unisplit/presentation/FoundationViewModel.kt | F5358104A6975517E86DBA4EAFA070A81BE35825D3A2571E006259AA9F807DBF |
| app/src/main/res/values-ar/strings.xml | FF5A184D404EC04C697234F74855BA3EE71EA1385FE478C7841330445FC7CC77 |
| app/src/main/res/values-en/strings.xml | FF5A184D404EC04C697234F74855BA3EE71EA1385FE478C7841330445FC7CC77 |
| app/src/main/res/values-tr/strings.xml | FF5A184D404EC04C697234F74855BA3EE71EA1385FE478C7841330445FC7CC77 |
| app/src/main/res/values/strings.xml | FF5A184D404EC04C697234F74855BA3EE71EA1385FE478C7841330445FC7CC77 |
| app/src/main/res/xml/backup_rules.xml | 865CAE97840E81B9950D70457A05C5C1125A68364B0A83F44CD3DAA030BC7E96 |
| app/src/main/res/xml/data_extraction_rules.xml | CB029B35DB0E976C087100424E16E14A6256B46962398887520E51508C3B5842 |
| app/src/test/kotlin/com/unisplit/presentation/FoundationViewModelTest.kt | 14694AD63098E99E2F32A233C433163D46C351BB06C15CAFEAA85C5E4455FE1C |
| build.gradle.kts | 9B1697C878835BC5F17D0E17C3653C5CF68CC7BB29B170566AA5CFE05F72A106 |
| data/build.gradle.kts | D001883F46171483A1DFBDDE55F976635E702058A324C0124519C26616CF27AC |
| data/src/main/kotlin/com/unisplit/data/StaticAppInfoRepository.kt | 07827703D92E586EB3CF83796453937D56DEC7D514027F83DD39F00ADADC4266 |
| data/src/test/kotlin/com/unisplit/data/StaticAppInfoRepositoryTest.kt | C2C1452753FA91C2D83D3A5EBA290B16BC261589757A71068FA9749D527340D7 |
| domain/build.gradle.kts | 89BDF165D34FA3A677694C340DE125A37DF313A832EE591BC5D0514642936641 |
| domain/src/main/kotlin/com/unisplit/domain/app/AppInfo.kt | 21329729E457D01AB3B29F6ED42368461E98B9A7F4AD23774E21F1861BE5C92E |
| domain/src/main/kotlin/com/unisplit/domain/model/MinorAmount.kt | 5A58278E052480C7CD9A014D87EDC0E4A51900F48793DA8E05291A06F8633DEA |
| domain/src/test/kotlin/com/unisplit/domain/model/MinorAmountTest.kt | E1B47BE59DBEC1350B41E1A805C16D88C66E29ED407D03E52D0B4305A04F0858 |
| gradle.properties | FA078C27C9E4BDE28A029D673875B028884505EFA436B68CF60E1AC0BE5B679B |
| gradle/libs.versions.toml | CFAFB99051EBAB9E2EDC6645E05EC7A7F42F18F4F39F0A7920BB13F1F736562C |
| gradle/wrapper/gradle-wrapper.jar | 81A82AAEA5ABCC8FF68B3DFCB58B3C3C429378EFD98E7433460610FECD7AE45F |
| gradle/wrapper/gradle-wrapper.properties | C040B6EF2FB893FF5BEEA5A281614F2848F1C3996A7886F650B713F8240656A2 |
| gradlew | 734B3879D3501DCE471CF0522D3BCBAFE76873D9FC5129345B67FB43BD15E933 |
| gradlew.bat | 57931B17DD228E5C24DAC90E815D0BF82477E831A4618DFAB4136F5446B42A9F |
| settings.gradle.kts | 0F0E7842ED80B1B0630321C182E6D3A73737F951CF88785158E49D5FB8E76748 |

## GitHub yayını doğrulaması
Proje sahibi yerel T01-02 uygulamasının APPROVED sonucunu bildirdi. Bu PR, GitHub iş birliği protokolünü ve yerel kullanıcı yolu temizliğini de içerir. Güncel değişiklikler Antigravity review bekler.

`.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :domain:test :data:test :app:lintDebug --rerun-tasks --console=plain` çıkış 0 verdi. Gerçek çıktı `BUILD SUCCESSFUL in 38s` ve `67 actionable tasks: 67 executed`. Dört birim testi geçti, hata veya atlama yok. Lint 0 hata ve önceki 15 uyarıyı verdi. Cihaz testi yapılmadı.

Yayımlama öncesi 47 dosya sır ve kişisel veri örüntülerine karşı tarandı. Yerel kullanıcı yolu genelleştirildi. Tarama bulgusu 0. `git diff --cached --check` başarılı. Gradle Unix başlatıcısı Git indeksinde çalıştırılabilir olarak işaretlendi.

Yukarıdaki SHA-256 değerleri ilk yerel çalışma ağacına aittir. Git satır sonu normalizasyonu nedeniyle `gradlew.bat` Git blob içeriğinin SHA-256 değeri `2209F919A22528AF59A2AF2AD97E8D056CCA18E39F7D87AA3FD549A73B180150` olur. Diğer uygulama dosyalarının indeks içeriği önceki listeyle eşleşti.
