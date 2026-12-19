# Investigasi `moviro.log` 10 Desember 2026

## P0 — Key daftar Compose

Bingkai `LayoutNodeSubcompositionsState.subcompose:1366` pada baris 829–837
menunjuk ke pemeriksaan key duplikat di bytecode Compose UI 1.9.1. `CatalogShelfTest`
mereproduksi pesan `Key "[redacted]" was already used` dan delapan bingkai yang
sama pada APK sebelum perbaikan. Layar dan dataset sesi asli tidak tercatat.

| Jalur yang diaudit | Hasil |
| --- | --- |
| `MovieRowSection`, Home, pager, rekomendasi Detail | Hasil mentah dapat mengulangi rute yang sama. Katalog kini memberikan satu kartu per rute dalam tiap koleksi, tanpa menyatukan judul yang berbeda rute atau mengubah `cs1:`. |
| Pemilih episode Detail | Nomor dalam season dan varian yang sama dapat menghasilkan slug yang sama. Daftar memakai satu baris per identitas, tetapi detail tetap menerima semua payload playback untuk identitas itu. |
| `MovieGrid`, Browse, Search | Halaman dan hasil penggabungan paginasi sudah unik berdasarkan slug. Opsi filter Browse/Home memakai rute kategori yang unik; saran Search dan blok tanpa key khusus memakai slot bawaan Compose. |
| `SourceSelector`, Extensions, Library, Home riwayat | ID berasal dari registry gabungan atau primary key Room. Filter, tab, dan pengelompokan riwayat tidak menggandakan ID. |
| Downloads, `SubtitleSearchDialog` | ID unduhan dari indeks kini punya namespace terpisah dari header antrean. Hasil subtitle sudah menolak ID kosong dan membuang ID yang berulang sebelum tampil. |

Log fatal kini menyertakan layar terakhir dan kategori layout. `DUPLICATE_KEY`
hanya dipakai untuk pola pesan pemeriksaan yang dikenal, tanpa menyimpan key.
Bingkai tambahan dan rantai penyebab tetap disanitasi.

## P1 — ABI extension

`CloudStreamApp` dan `utils.DataStore` tidak disediakan oleh AAR `library-android:4.8.0`
atau APK debug sebelum perbaikan. Loader sudah memakai class loader aplikasi
sebagai parent. Release tidak mengaktifkan minifikasi, jadi tidak perlu keep rule.

Bundle publik saat investigasi dari registry `csksy/csky-plug` cocok dengan ID
di log. HTTPS, ukuran, SHA-256, manifest, dan batas ZIP diperiksa sebelum analisis
DEX statis; log tidak merekam versi bundle di perangkat.

| Bundle | Versi | Ukuran | SHA-256 |
| --- | --- | --- | --- |
| `Multimovies` | 10 | 149528 | `0722c6c275f12cbce96d817aa35327934b5afd7e7bf4b3179f8ab42116236f3c` |
| `Nepu` | 3 | 77838 | `4be56bc09932528ceff4f6cd2ca23d7fa6fe97dfe1f19f532e867b2c14c82c37` |

Keduanya membaca field `CloudStreamApp.Companion` dan memanggil
`getContext(): android.content.Context`, `setKey(String, Object): void`, serta
`DataStore.INSTANCE.getSharedPrefs(Context): android.content.SharedPreferences`.
Bridge memakai context aplikasi yang disiapkan sebelum `Plugin.load` dan format
JSON serta nama preferensi privat yang sama dengan upstream. Ini bukan pengganti
seluruh `Application` CloudStream. Pengujian loader memakai DEX sintetis dengan
descriptor tersebut, bukan menjalankan extension publik.

## P1 — DNS sistem

Baris 136–828 berisi 33 kegagalan DNS sistem dalam sekitar 14 detik. `Policy`
melakukan satu lookup resolver untuk tiap pemanggilan OkHttp. Klien yang dipasang
ke bridge mematuhi pilihan pengguna; panggilan katalog terpisah, beberapa bagian
katalog, transport, dan retry di dalam extension tidak dapat dibedakan dari log
itu. Paginasi Browse/Search menggunakan tindakan pengguna, bukan retry otomatis.
Kedua host juga tidak terurai di resolver runner saat investigasi; itu bukan
bukti bahwa domain mati atau bahwa perangkat mengalami penyebab jaringan yang
sama. Kebijakan DNS tidak diubah. Tes lokal memeriksa satu lookup per request
gagal untuk kasus di log, tanpa fallback, dan sukses setelah retry eksplisit.

## Regenerasi Fixture DEX

Gunakan JDK 17 dan Android SDK 36. Jalankan dari root repo:

```sh
bash ./gradlew :app:compileDebugKotlin
work=$(mktemp -d)
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
aar=$(find "$cache/com.github.recloudstream.cloudstream/library-android/4.8.0" -name '*.aar' -print -quit)
stdlib=$(find "$cache/org.jetbrains.kotlin/kotlin-stdlib/2.3.21" -name '*.jar' -print -quit)
unzip -p "$aar" classes.jar > "$work/upstream.jar"
host=app/build/tmp/kotlin-classes/debug
platform="$ANDROID_HOME/platforms/android-36/android.jar"
mkdir -p "$work/classes" "$work/dex"
javac --release 8 -cp "$platform:$host:$work/upstream.jar:$stdlib" -d "$work/classes" \
  app/src/androidTest/fixtures/CloudStreamAbiPlugin.java
jar cf "$work/fixture.jar" -C "$work/classes" .
jar cf "$work/host.jar" -C "$host" com/lagradost/cloudstream3
"$ANDROID_HOME/build-tools/36.0.0/d8" --release --min-api 24 --lib "$platform" \
  --classpath "$work/host.jar" --classpath "$work/upstream.jar" --classpath "$stdlib" \
  --output "$work/dex" "$work/fixture.jar"
base64 -w 76 "$work/dex/classes.dex" > app/src/androidTest/assets/cloudstream-abi-fixture.dex.b64
```
