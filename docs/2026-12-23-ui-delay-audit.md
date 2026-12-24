# Audit delay UI — tombol & tampilan (2026-12-23)

PR lanjutan setelah #19 (merge `4efbec4`). Permintaan user: "perbaiki tombol
yang delay dan tampilan yang delay lainnya, pake skills biar maksimal".

Panduan: skill `ui-ux-pro-max` — domain `ux` untuk durasi animasi &
responsivitas. Hasil kunci yang dipakai:
- *Duration Timing*: pakai token gerak bersama dan pastikan feedback tetap
  responsif; jangan menganggap satu angka cocok untuk semua transisi.
- *Loading States/Indicators*: jangan biarkan UI terasa beku; hindari
  penantian panjang tanpa penjelasan (relevan untuk splash).
- Prioritas skill #2 (Touch & Interaction, CRITICAL): feedback sentuh harus
  terlihat segera; #7 (Animation): durasi kontekstual, hormati reduced-motion
  (sudah ada via `rememberMotionEnabled()`).

## Sumber delay yang ditemukan (grep `delay(`, konstanta `*_MS`, tween)

| Sumber | Sebelum | Sesudah | Alasan |
| --- | --- | --- | --- |
| Attack spring `pressScale`/`pressBounce` (`Motion.kt`) | Satu spring medium (stiffness 400) untuk tekan dan lepas; menyusut penuh butuh ±150–250ms sehingga tombol terasa lambat merespons jari | Dua fase `Animatable`: tekan memakai `pressAttackSpring` (stiffness High, damping 0,9, ±70ms), lepas tetap spring lama (halus untuk kartu, memantul untuk ikon) | Feedback tekan harus terasa seketika; pantulan lepas yang dipertahankan tidak mengubah karakter animasi |
| Token `Motion.MediumMs` | 240ms | 200ms | Dipakai transisi navigasi non-pemutar dan `animateContentSize` detail; tetap di zona nyaman, terasa lebih sigap |
| Debounce pencarian (`SEARCH_DEBOUNCE_MS`) | 450ms | 250ms | Hasil pencarian terasa datang terlambat setelah berhenti mengetik; 250ms masih menyerap jeda ketik normal. Test yang ada memakai konstanta, bukan angka literal |
| Splash Lottie | Timeline 1,8s @1,0× + hold 200ms + exit 360ms ≈ 2,4s terkunci tanpa jalan keluar | Kecepatan 1,4× (≈1,3s) + hold 80ms + exit 200ms ≈ 1,6s, dan tap di mana saja langsung masuk | Splash adalah penantian yang dibayar pengguna di setiap cold start; tap-to-skip menghilangkan rasa dipaksa menunggu. Tap juga menutup sentuhan agar tidak bocor ke tombol di bawah overlay |
| Ticker posisi `PlayerViewModel` | `delay(500)`; posisi seek bar/status berubah maks 2×/dtk | `delay(200)`; ambang simpan progress 4→10 tick sehingga cadangannya tetap ±2 detik | Seek bar dan indikator buffering mengikuti ketukan jauh lebih cepat tanpa menambah frekuensi penulisan progress ke DB |
| Polling `OfflineDownloads.library()` | `delay(750)` | `delay(400)` | Persentase & kecepatan unduhan di layar terasa lebih hidup; `distinctUntilChanged` tetap menekan emit duplikat |
| Linger indikator gestur pemutar (`GESTURE_INDICATOR_DELAY_MS`) | 800ms setelah swipe selesai | 450ms | Indikator brightness/volume tidak lagi terasa menggantung |
| Fade indikator gestur (`SwipeControls`) | `fadeIn()`/`fadeOut()` default (±300ms) | `Motion.contentTween(Motion.FastMs)` (160ms) | Indikator muncul/hilang mengikuti jari lebih cepat |

## Yang sengaja tidak diubah

- Jeda mandiri yang memang disengaja: auto-hide kontrol pemutar 3,5 detik,
  tunda 3,5 detik sebelum preview kartu dilepas, timeout server notice
  3,5 detik, linger preview kartu 8 detik, jeda 500ms long-press sistem
  sebelum preview kartu (memakai `longPressTimeoutMillis` sistem).
- Crossfade poster sudah 120ms; transisi navigasi pemutar sudah FastMs.
- Tidak ada penambahan dependensi; semua perubahan adalah konstanta/token
  dan restrukturisasi kecil `pressScale`/`pressBounce` menjadi satu helper
  `pressAnimatable`.

## Verifikasi

Sandbox tidak punya JDK/Android SDK (AGENTS.md §6); verifikasi compile +
unit test dilakukan CI pada PR ini (`android-build.yml`,
`debug-compile.yml`). Perhatian: check `compile` pada PR #19 merah hanya
pada test flaky lama `CsPluginMergeTest.cancelledBundleInstall...`
(identik di PR #17, lolos di PR #18) — bila muncul lagi di PR ini dengan
stack yang sama, itu bukan regresi perubahan delay ini.
