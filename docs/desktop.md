# MoviRo Desktop

MoviRo berjalan di Android dan desktop (Windows) dari repo yang sama, agar
fitur yang diedit sekali tersinkron ke kedua platform. Build-nya terpisah:
APK dari workflow Android, aplikasi Windows dari workflow desktop.

## Modul

| modul | isi |
| --- | --- |
| `:app` | Aplikasi Android (seperti sebelumnya, tidak berubah) |
| `:shared` | Kotlin/JVM murni tanpa dependensi eksternal: konstanta identitas dan, bertahap, model/logika bersama |
| `:desktop` | Aplikasi Windows Compose Multiplatform; semua dependensi berat desktop hanya di sini |

## Jaminan ukuran APK

Dependensi desktop (Compose Desktop, nanti runtime ekstensi dan player)
hanya dideklarasikan di `:desktop`. `:app` tidak meng-depend modul desktop,
jadi Gradle tidak memasukkan apa pun darinya ke APK. `:shared` sengaja tanpa
dependensi eksternal; fase 1 ini `:app` bahkan belum meng-depend `:shared`,
sehingga APK fase 1 identik dengan sebelumnya. Setiap fase berikutnya wajib
membandingkan ukuran APK di CI sebelum/sesudah.

Pilihan `:shared` Kotlin/JVM (bukan Kotlin Multiplatform): paling aman untuk
build Android existing (AGP/Kotlin tidak diubah), dan desktop adalah target
JVM. KMP baru dipertimbangkan bila ada target non-JVM.

## Fase

1. **Scaffold + CI** (fase ini): modul `:shared` + `:desktop`, window
   "MoviRo Desktop" tema Midnight Cinema, workflow Windows menghasilkan
   artifact `moviro-desktop-windows`.
2. **Runtime ekstensi**: konversi bytecode `.cs3` (Dalvik) ke JVM
   (dex2jar/ASM), stub API Android, proses sandbox terpisah per laptop
   (bukan server), sampai satu ekstensi benar-benar jalan di desktop.
3. **UI + player**: Beranda/detail bersama dari `:shared`, player libmpv,
   favorit/progres tersinkron secara format data.

## Lisensi

Repo referensi `errorcode26/cloudstream-desktop-unofficial` berlisensi
GPL-3.0. Menyalin kodenya mewajibkan repo ini ikut GPL-3.0; menulis ulang
tekniknya sendiri (terinspirasi arsitekturnya) tidak. Keputusan diambil
sebelum fase 2 dimulai; fase 1 tidak menyalin kode apa pun dari sana.
