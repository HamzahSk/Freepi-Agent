# Implementasi in-app Mini Player popup MoviRo

Implementasikan fitur ini sampai selesai di repository MoviRo, bukan hanya membuat rencana atau contoh kode. Baca dan patuhi `AGENTS.md` terlebih dahulu. Audit implementasi playback dan navigasi yang aktual sebelum mengubahnya.

## Hasil yang diminta

Tambahkan **in-app Mini Player berupa popup video mengambang yang benar-benar berada di atas halaman aplikasi**, dengan rasio **16:9**, ukuran menengah sekitar **180dp × 101dp**, dan bisa digeser pengguna di layar. Video tetap berjalan menggunakan **instance ExoPlayer dan sesi Media3 yang sama** saat berpindah antara inline, mini, dan fullscreen.

Ketukan pada **body video membuka halaman detail konten yang sedang diputar**. Ketukan pada **tombol fullscreen membuka tampilan player fullscreen untuk sesi yang sama**.

## Bentuk popup wajib

- Gunakan Compose `Popup` yang ditambatkan pada host tingkat aplikasi, di atas `NavHost`, dengan posisi yang dapat diperbarui ketika drag. Popup harus hidup melintasi perpindahan destination, bukan terikat ke composable halaman detail.
- Popup berupa jendela video kecil mengambang dengan sudut membulat dan elevation/shadow yang jelas. Halaman di belakangnya tetap terlihat dan dapat digunakan; tidak ada scrim atau pemblokiran seluruh layar.
- Jangan mengganti kebutuhan ini dengan bottom mini-player bar, card dalam layout halaman, bottom sheet, dialog modal, atau Android system Picture-in-Picture. Fitur ini berada di dalam MoviRo dan tidak membutuhkan izin overlay di atas aplikasi lain.
- Lebar default 180dp; tinggi dihitung dengan `aspectRatio(16f / 9f)` sehingga sekitar 101.25dp. Definisikan ukuran dan margin sebagai token tema. Sesuaikan hanya jika area jendela yang tersedia lebih sempit, dengan rasio tetap 16:9.
- Posisi awal di kanan bawah area aman, di atas bottom navigation jika terlihat. Drag bebas di kedua sumbu; batasi seluruh popup agar tidak keluar area aman atau tertutup system bars, cutout, maupun bottom navigation.
- Hitung koordinat drag dan batas menggunakan density serta ukuran jendela aktual. Re-clamp posisi ketika rotasi, ukuran jendela, inset, atau visibilitas bottom navigation berubah. Pertahankan posisi selama navigasi dan perubahan konfigurasi secara masuk akal.
- Popup tidak mengambil fokus navigasi/keyboard secara tidak perlu. Interaksi di luar popup tetap diteruskan ke halaman dan tidak menutupnya secara otomatis.

## Alur interaksi

1. Sediakan aksi minimize yang jelas pada player fullscreen. Saat minimize, tampilkan popup dan kembalikan halaman aplikasi ke mode non-fullscreen tanpa menghentikan playback.
2. Saat pengguna meninggalkan halaman detail/player dengan playback aktif melalui Back atau navigasi dalam aplikasi, pindahkan video ke mini player. Back dari fullscreen terlebih dahulu mengikuti alur keluar fullscreen yang ada; popup muncul saat meninggalkan halaman pemilik player. Jangan otomatis memulai video yang belum diputar hanya karena membuka/menutup detail.
3. Popup tetap terlihat saat pengguna membuka Home, pencarian, library, pengaturan, atau detail konten lain selama sesi masih aktif.
4. Body tap membuka detail milik konten aktif, termasuk identitas seri/episode yang benar. Kembalikan tampilan video ke player inline di detail dengan sesi yang sama, lalu sembunyikan popup. Jangan sampai membuka detail yang kebetulan sedang ditampilkan di belakang popup.
5. Tombol fullscreen membuka player fullscreen sesi aktif secara langsung dan menyembunyikan popup. Jangan sekadar membuka detail non-fullscreen.
6. Bedakan tap dari drag menggunakan touch slop. Melepas drag tidak boleh membuka detail. Tombol fullscreen, play/pause, dan close harus menangani ketukannya sendiri tanpa memicu body tap.
7. Sediakan kontrol ringkas play/pause, fullscreen, dan close dengan touch target minimal 48dp dan content description terlokalisasi. Tata kontrol agar tidak saling tumpang tindih pada ukuran popup ini.
8. Close menghentikan sesi aktif, menyimpan progress sesuai mekanisme yang ada, dan menghilangkan popup. Navigasi biasa atau tap di luar popup bukan aksi stop.
9. Saat memilih playback konten/episode baru secara eksplisit, lakukan pergantian lewat pemilik sesi yang sama dan hentikan konten lama dengan benar. Jangan menghasilkan dua audio atau dua player aktif. Membuka detail lain saja tidak boleh mengganti sesi mini yang aktif.

## Kepemilikan sesi dan lifecycle

- Telusuri `ui/AppRoot.kt`, `ui/screens/DetailScreen.kt`, `ui/screens/PlayerScreen.kt`, `ui/viewmodel/PlayerViewModel.kt`, `ui/player/BackgroundPlaybackService.kt`, `ui/player/PlayerPip.kt`, dan wiring container/ViewModelFactory. Periksa juga alur offline serta tes continuity yang sudah ada.
- Saat ini detail membuat `PlayerViewModel` ber-key `inline-player:$slug` di destination detail. Perbaiki cakupan kepemilikannya bila perlu agar pop destination tidak me-release sesi yang masih digunakan popup. Hindari singleton statis yang menyimpan Activity/View.
- Satu sesi aktif harus memiliki satu sumber kebenaran untuk player, konten/episode, mode tampilan, dan state playback. Pisahkan lifecycle presentasi video dari lifecycle sesi playback.
- Perpindahan inline ↔ mini ↔ fullscreen hanya memindahkan presentasi/surface. Jangan membuat ExoPlayer baru, mereset MediaItem, resolve ulang stream, memanggil prepare ulang, atau seek ulang hanya untuk mengganti mode tampilan.
- Pertahankan posisi, play/pause, buffering, playback speed, pilihan kualitas/server, audio, dan subtitle. Sesi yang paused tetap paused setelah perpindahan.
- Hanya satu tampilan video menjadi pemilik surface aktif pada satu waktu. Detach/rebind `PlayerView` secara tertib; popup di window terpisah tetap harus menampilkan video bergerak, bukan permukaan hitam atau thumbnail.
- Hindari autoplay inline dari detail lain merebut sesi aktif. Jangan menumpuk destination player/detail setiap tombol popup diketuk berulang kali.
- Release player dan listener tepat satu kali saat sesi benar-benar berakhir atau owner akhirnya dibersihkan. Jangan release ketika composable presentasi saja di-dispose.
- Integrasikan lifecycle aplikasi, background playback, notification controls, audio focus, dan system PiP yang sudah ada. Saat aplikasi masuk background/system PiP, jangan tampilkan popup ganda; saat kembali, pulihkan mode yang sesuai tanpa restart stream. Hormati pengaturan background playback yang ada.
- Pertahankan kemampuan playback offline; jika mini player berlaku untuk offline, navigasi kembali harus memakai metadata/identitas lokal yang benar tanpa resolve jaringan. Jelaskan perilaku yang dipilih, jangan merusak alur offline yang sudah berjalan.
- Jangan menambahkan retry diam-diam atau mengubah validasi kandidat playback dan integritas extension.

## Batas perubahan

- Fokus pada fitur mini player, navigasi, dan lifecycle yang diperlukan. Tidak perlu dependency berat atau sistem navigasi baru.
- Semua kode aplikasi tetap di `com.moviro.app`; jangan mengubah bridge upstream atau menambahkan logika provider.
- UI/ViewModel tetap mengakses data lewat `MovieRepository` sesuai kontrak repo.
- Gunakan token spacing, ukuran, shape, warna, dan typography tema; tambahkan token bila dibutuhkan. Semua teks dan accessibility label baru harus tersedia di `res/values/strings.xml` dan `res/values-in/strings.xml` dengan key yang sama.
- Tambahkan catatan fitur di `[Unreleased]` pada `CHANGELOG.md` saat implementasi selesai. Jangan mengubah marker kontrol di `prompt.md` atau workflow CI untuk fitur ini.

## Verifikasi dan kriteria penerimaan

- Tambahkan unit test untuk clamp posisi popup dan transisi state yang berisiko. Perluas tes Compose/instrumentation yang relevan, terutama `PlayerContinuityTest.kt`, untuk membuktikan kontinuitas sesi, bukan hanya keberadaan ikon.
- Uji inline → fullscreen → mini → detail → fullscreen: instance player tetap identik, resolve/prepare tidak bertambah karena pergantian tampilan, posisi tidak reset, dan paused tetap paused. Gunakan fixture lokal yang deterministik.
- Uji popup tetap terlihat melintasi destination; body tap menuju detail konten aktif; tombol fullscreen menuju fullscreen; drag tidak menavigasi; kontrol tidak memicu body tap; close menghentikan playback.
- Uji batas drag pada semua sisi, rotasi/resize, bottom navigation, kedua bahasa, dan text scaling. Periksa background/system PiP agar tidak ada audio atau surface ganda.
- Pada device/emulator, pastikan video sungguhan bergerak di popup yang terpisah, dapat digeser, dan halaman di belakangnya tetap bisa di-scroll/ditekan. Screenshot saja tidak membuktikan kontinuitas playback; sertakan rekaman pendek bila lingkungan memungkinkan.
- Jalankan build/test relevan yang tersedia. JDK 17 dan Android SDK 36 diperlukan; workspace Termux ini tidak menyediakan SDK. Jika tidak bisa menjalankan build atau device test, laporkan blocker secara spesifik dan jangan mengklaim lulus atau mengarang bukti visual.
- Akhiri dengan ringkasan perubahan, file utama, hasil verifikasi yang benar-benar dijalankan, dan keterbatasan yang masih ada. Fitur dianggap terpenuhi hanya jika mini player merupakan popup mengambang dengan video aktif dan sesi yang berlanjut sesuai kontrak di atas.

<codex>
