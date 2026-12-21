# T11-REALTIME-REFRESH — Supabase Realtime ve Aşağı Kaydırarak Yenileme

## Hedef
- Bir ev üyesi gider, üyelik veya ödeme işlemi yaptığında aynı evdeki diğer üyelerin giderleri, borçları, alacakları, bakiyeleri, üyelikleri ve ödemeleri anlık güncellensin.
- Ana ekran, Giderler, Borçlar ve Ödemeler ekranlarına aşağı kaydırarak yenileme (Pull-to-Refresh) ve tema uyumlu yükleme göstergesi eklensin.
- Yenileme sırasında mevcut veriler, açık ekran ve kaydedilmemiş form verileri korunmaya devam etsin.

## Mimari ve Güvenlik Tasarımı
- **Domain (`HouseholdRealtimeRepository.kt`):** Saf Kotlin `Flow<HouseholdRealtimeEvent>` sözleşmesi (`DATA_CHANGED`, `RECONNECTED`). Android veya Supabase bağımlılığı içermez.
- **Data (`SupabaseKtHouseholdRealtimeRepository.kt`, `SupabaseServices.kt`):**
  - Onaylı `supabase-bom:3.2.6` içinden `realtime-kt` modülü kuruldu.
  - Yalnız aktif ev için tek bir `household:<householdId>` kanalı açılır ve 5 tablo (`household_members`, `expenses`, `expense_revisions`, `settlements`, `settlement_reversals`) üzerinde `household_id = eq.<householdId>` filtresi uygulanır.
  - Kanal ve soket durumu (`channel.status`, `client.realtime.status`) izlenerek bağlantı kopması sonrası yeniden bağlanmada `RECONNECTED` olayı üretilir.
  - Akış kapandığında (`awaitClose`) kanal abonelikten çıkarılır ve istemciden silinir.
- **Backend Migration (`supabase/migrations/20261221030000_t11_realtime_publication.sql`):**
  - Yalnızca yukarıdaki 5 RLS korumalı tablo `supabase_realtime` yayınına idempotent olarak eklenir.
  - Hassas tablolar (`invitations`, `audit_logs`, `idempotency_keys`, `profiles`) yayına **eklenmez**.
  - Supabase Realtime, `postgres_changes` teslimatından önce mevcut T03 RLS (`is_active_member`, `can_read_*`, `permanent_session`) kurallarını zorunlu kılar; evler arası veri sızıntısı sunucu düzeyinde engellenir.
- **ViewModel (`DashboardViewModel.kt`):**
  - Finansal veriler istemcide yeniden hesaplanmaz; Realtime olayları 250 ms birleştirme (debounce) ve tek-uçuş (single-flight + `pendingResync`) kilidiyle mevcut güvenli RPC'ler üzerinden yeniden senkronizasyon tetikler.
  - Yinelenen abonelikler `subscribedHouseholdId` kontrolüyle önlenir; oturum kapatma / evden ayrılma / `onCleared()` anında abonelik iptal edilir.
  - `isRefreshing` (aşağı kaydırma) ile `isLoading` (ilk açılış iskeleti) ayrıldı; yenileme sırasında mevcut veriler, açık ekran ve kaydedilmemiş form verileri korunur.
- **UI (`WarmPullToRefreshBox` + 4 ekran):**
  - `DashboardFidelityScreen`, `ExpensesListFidelityScreen`, `DebtsListFidelityScreen` ve `PaymentsListFidelityScreen` ekranlarına Material 3 `PullToRefreshBox` (tema uyumlu `surface` kapsayıcı + `primary` gösterge rengi) eklendi.
  - Boş liste durumlarında da aşağı kaydırmanın çalışması için dikey kaydırma desteği korundu.

## Cloud Dağıtım Notu
`supabase/migrations/20261221030000_t11_realtime_publication.sql` bu görev kapsamında Supabase Cloud'a **uygulanmamıştır**; ayrı onaylı dağıtım adımında uygulanmalıdır.
