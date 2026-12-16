# T05 doğrulama raporu

Taban `abb4f29ddcb8127027f74c1fee618ce70f688b28`, dal `codex/T05`.
Yerel Windows PowerShell 5.1, Docker Desktop Linux ve JDK 21 kullanıldı.
Test verileri sentetiktir. Bulut ortamına bağlanılmadı.

## Sonuçlar

| Komut | Sonuç |
|---|---|
| `powershell.exe -ExecutionPolicy Bypass -File supabase/scripts/test-t05-security.ps1` | Exit 0, 49/49 pgTAP ve 7/7 yarış kontrolü |
| `powershell.exe -ExecutionPolicy Bypass -File supabase/scripts/test-t03-auth.ps1` | Exit 0, 57/57 çekirdek, 28/28 RLS, 34/34 Auth ve 9/9 T05 HTTP |
| `powershell.exe -ExecutionPolicy Bypass -File supabase/scripts/test-t04-auth.ps1` | Exit 0, 11/11 pgTAP ve 22/22 Auth |
| `gradlew.bat :domain:test :data:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:detekt :domain:detekt :data:detekt :app:ktlintCheck :domain:ktlintCheck :data:ktlintCheck --continue --no-daemon` | Exit 0, 33/33 JVM testi, build, Lint, Detekt ve Ktlint başarılı |

JVM sonuçları domain 12, data 14, app 7 testtir. RED aşamasında yeni
sözleşmeler eksikken derleme ve yeni pgTAP kontrolleri başarısız oldu.
GREEN aşamasında yukarıdaki kontroller tekrar çalıştırıldı.

## Kapsam ve sınırlamalar

Yarış testleri aynı kullanıcının iki ev açmasını, tek kullanımlık daveti,
son kapasite yuvasını, sahiplik devrini ve idempotent tekrarları kapsar.
Repeatable read çakışması işlem tekrarını gerektirir.
Auth/PostgREST testleri geçici ve ağ açısından izole konteynerlerde çalıştı.
Gerçek Android cihazında UI testi ve bulut testi çalıştırılmadı.
Üyelikten çıkarma, ayrılma ve arşivleme finansal kapılar doğrulanana kadar
kapalıdır. Google girişi bu görevin kapsamı dışındadır.
Bağımsız Antigravity review beklenmektedir.
