# T01-GH — PUBLIC karar güncellemesi ve review raporu

15.12.2026 | Geliştirici Codex | Reviewer Antigravity | Proje sahibi Halit1elnehsen

## Kapsam ve karar
Proje sahibi önceki Private koşulunu iptal ederek PUBLIC görünürlüğü onayladı. Mevcut [Halit1elnehsen/UniSplit](https://github.com/Halit1elnehsen/UniSplit) deposu korundu. Bu görevde GitHub ayarları değiştirilmedi. T01-02 başlatılmadı.

## Yeniden değerlendirilen kabul ölçütleri
| Ölçüt | Sonuç | Kanıt |
|---|---|---|
| Sahip Halit1elnehsen | Doğrulandı | GitHub kullanıcı ve depo sorguları |
| Depo UniSplit | Doğrulandı | nameWithOwner ve URL |
| PUBLIC görünürlük | Doğrulandı | visibility PUBLIC |
| Boş depo | Doğrulandı | isEmpty true |
| Bağımsız review ve kullanıcı kabulü | Bekleniyor | Antigravity ve proje sahibi |

Önceki Private kabul koşulu geçersizdir. Depo önce Private oluşturulmuş, önceki kullanıcı talebiyle PUBLIC yapılmıştı. Bu görevde yeniden oluşturma, görünürlük değişikliği veya içerik yükleme yapılmadı.

## Doğrulama kanıtları
Aşağıdaki salt okunur komutlar çalıştırıldı.

~~~powershell
gh api user --jq .login
~~~
Çıkış 0, çıktı `Halit1elnehsen`.

~~~powershell
gh repo view Halit1elnehsen/UniSplit --json nameWithOwner,visibility,isEmpty,url,description
~~~
Çıkış 0, çıktı

~~~json
{"description":"UniSplit — Android expense and debt management application for university students.","isEmpty":true,"nameWithOwner":"Halit1elnehsen/UniSplit","url":"https://github.com/Halit1elnehsen/UniSplit","visibility":"PUBLIC"}
~~~

~~~powershell
git rev-parse --show-toplevel
~~~
Çıkış 128, çıktı `fatal: not a git repository (or any of the parent directories): .git`. Yerel dal, base SHA, commit ve git diff yoktur. İnceleme dosya içerikleri ve SHA-256 karşılaştırması ile yapılabilir.

## Belge değişiklikleri
- AGENTS.md, docs/REQUIREMENTS.md ve docs/SECURITY.md PUBLIC kararını, sır ve kişisel veri sınırlarını, dış katkı ve CI güvenlik kontrollerini kaydeder.
- docs/MASTER_PLAN.md, docs/DECISION_LOG.md ve docs/PROJECT_STATUS.md karar, bağımlılık ve review durumunu günceller.
- docs/REVIEW_PROTOCOL.md dış katkı incelemesini ve doğrulanmamış koruma ayarlarının sınırını belirtir.
- README.md ve docs/plans/T01-01.md güncel duruma ve bu rapora yönlendirir.
- Bu rapor T01-GH kabul ölçütleri ve bağımsız inceleme adımlarını içerir.

## Açık riskler ve sınırlar
PUBLIC depoda geçmiş, PR ve CI çıktıları ifşa riski taşır. docs/SECURITY.md içindeki kontroller yayın öncesi uygulanır. Branch protection, secret scanning, push protection ve Actions ayarları bu görevde doğrulanmadı. Otomatik koruma veya ücretli servis etkinliği iddia edilmez. Kullanıcının manuel onay kapısı sürer. Build ve test çalıştırılmadı, uygulama kaynak kodu veya migration üretilmedi.

## Antigravity bağımsız review
1. AGENTS.md, docs/MASTER_PLAN.md, docs/DECISION_LOG.md, docs/SECURITY.md ve bu raporu salt okunur incele.
2. Yukarıdaki iki GitHub sorgusunu yeniden çalıştır. Hesabı, sahipliği, PUBLIC görünürlüğü, URL'yi ve boşluğu doğrula. Gizli anahtarları paylaşma.
3. Private koşulunun güncel belgelerde kaldırıldığını, tarihsel kayıtların açıkça ayrıldığını ve dış katkı güvenlik kurallarını kontrol et.
4. Yerel Git kanıtı bulunmadığını ve ayarların etkinliğinin doğrulanmadığını dikkate al. Bulguları önem derecesi ve dosya/satır ile kaydet. APPROVE / CHANGES_REQUESTED / BLOCKED sonucu ver.
5. Dosya veya depo ayarı değiştirme. Kullanıcı kabulünü bekle. T01-02 için ayrı izin gerekir.

## Dosya bütünlüğü kanıtı
Salt okunur SHA-256 karşılaştırmasında dokuz mevcut belge değişti, dosya silinmedi. Bu rapor yeni dosyadır ve kendi hash'ini içermez. Diğer mevcut dosyaların hash'leri değişmedi. Git diff mevcut değildir.

| Dosya | Önceki SHA-256 | Güncel SHA-256 |
|---|---|---|
| AGENTS.md | 9A5B344427F5D8D9B05489A24620F52309716C786BB4F3AFACCBECEBDC6B6F02 | BBEF2C20290819D7610CBC28628472A595B992D4071111F5176EE2893E57ED9A |
| README.md | 2586F21CA77540488D819AE0D4C51CC505B56F3F8B77C6992F86C634CD2CD0AD | 27536F86EE191FFAEC8FDDB36AD24ACFBB81A4F7E093B71CAB83F82D34994073 |
| docs/DECISION_LOG.md | C3AD1A31132884B90CF614EF14C6B2286F0DFAAA2BC0886F5E9A493FCB25A952 | B7B7B1FB83336092AAF5A7C8A08235DF2ECFEDC837655B95964737AF9BBED227 |
| docs/MASTER_PLAN.md | 5AD4C94A206FCF65F104BB8B1DA6470F6AF682FD84DB996FC75B86768020D676 | D25BF7777A228D759C2D7B32A8F5B7404C0968DC966D81D918B9BDF4232917E1 |
| docs/PROJECT_STATUS.md | 131FC46356003C3FA961FCB14045138859DD5E7EB2EA2CCECEF4825454ED4579 | 4EC738F33C9CF5E1D690E68264FF656C49E33EF1EAFD51259D53AB583AC4EBD0 |
| docs/REQUIREMENTS.md | 0879A8E409A9459C55CF384B22487DC3FBFBCD04C359945E57D0BE060CC07B79 | CB189108A7969D0F31EE1355A7A514135BFAA1F6A8AF95AF2494DA70C686ECC8 |
| docs/REVIEW_PROTOCOL.md | DA392721267D5F9FD5918E924689DF5ED8A841B642C133C5806CAB9A1A6D7EB0 | 70058A5B1A6B6A1C2F834F90A9E595CA2AAC9879800503C89AF7881C4558B3E8 |
| docs/SECURITY.md | 2F05D98610EEF4C2F986DA101B6FB2A2311507A56734B3DEE1959B4598772250 | 8AE7B0E4579501BAA2647F997D405D6E57FE64F1EA99EFF637CC0EAC6156FA00 |
| docs/plans/T01-01.md | 111D02FDAE32FAEC668B269B30D22DAE9C917250B398F2624A25165FD59B0BE1 | 8AC99E63975B5AC627F58688C15539C9003DCDFF3D196EFF7A19938DC9A05145 |

## Doğrulama sınırı
Belge incelemesi ve SHA-256 karşılaştırması yapıldı. Uygulama testleri ve build sayısı 0, çalıştırılmadı. GitHub koruma ayarları sorgulanmadı.

T01-02 için proje sahibi APPROVED review sonucunu ve kabulü bildirdi. Yukarıdaki SHA-256 değerleri T01-GH inceleme anının tarihsel görüntüsüdür. Sonraki belge değişiklikleri için T01-02 raporunu kullanın.
