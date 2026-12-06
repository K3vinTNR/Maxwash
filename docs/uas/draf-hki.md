# Draf isi dokumen HKI MAXWASH

Gunakan draf ini untuk mengisi template resmi dosen. Tim perlu memeriksa identitas, kontribusi, dan status kepemilikan sebelum penandatanganan.

| Kolom | Isian yang disiapkan |
| --- | --- |
| Judul ciptaan | MAXWASH |
| Jenis karya | Program komputer, aplikasi Android |
| Nama paket Android | `org.umn.maxwash` |
| Pencipta | Isi nama resmi, identitas, dan kontribusi sesuai daftar anggota yang telah diverifikasi. |
| Pemegang hak cipta | Isi sesuai kesepakatan tim dan template dosen. Periksa kebutuhan pernyataan pengalihan jika berlaku. |
| Tanggal dan tempat pertama kali diumumkan | Isi berdasarkan kejadian yang dapat dikonfirmasi tim dan definisi pada template dosen. |

## Deskripsi ciptaan

MAXWASH adalah aplikasi Android untuk pemesanan laundry dengan penjemputan. Pelanggan dapat membuat akun, memilih outlet dan layanan, menentukan alamat serta jadwal jemput, mengubah atau membatalkan pesanan sebelum dijemput, melacak pengerjaan, dan mengunduh nota digital. Pelanggan dapat menggunakan titik lokasi perangkat atau memasukkan alamat secara manual. Checkout memakai **simulasi pembayaran**. Pilihan QRIS dan virtual account dicatat lunas dalam simulasi, sedangkan Bayar di Outlet dicatat belum lunas.

Data utama dibaca dari penyimpanan perangkat. Perubahan pesanan dan profil yang disimpan saat offline masuk antrean untuk disinkronkan setelah koneksi kembali. Status pengerjaan ditetapkan server. Operator berwenang memajukan status melalui panel, dan pelanggan melihat hasilnya di tracking serta notifikasi. Saat pembayaran simulasi tercatat lunas, aplikasi menyimpan rincian transaksi dan menyediakan ekspor PDF melalui pemilih dokumen Android.

## Manual penggunaan

1. Daftar atau masuk dengan email dan kata sandi saat perangkat online. Konfirmasi email apabila diminta. Sesi yang tersimpan dapat dipakai saat offline.
2. Buka **Beranda → Layanan**. Pilih outlet, isi alamat dan jadwal. Gunakan **Gunakan lokasi saya** jika berkenan memberi izin atau isi alamat melalui **Ubah**.
3. Pilih layanan dan isi estimasi berat. Periksa biaya pada **Konfirmasi Pembayaran**, lalu pilih metode **simulasi** dan simpan pesanan.
4. Buka **Pesanan → Detail Pesanan**. Selama belum dijemput, **Edit Pesanan** memperbarui rincian penjemputan dan **Batalkan Pesanan** membatalkan penjemputan. Indikator menunjukkan status penyimpanan dan sinkronisasi.
5. Dari **Detail Pesanan** atau **Beranda → Nota Digital**, buka nota lunas dan tekan **Unduh / Simpan Nota PDF**. Pilih lokasi dan nama berkas.
6. Gunakan halaman **Notifikasi** untuk melihat pembaruan. Untuk menerima notifikasi sistem, aktifkan izin Android dan preferensi di Profil.
7. Akun Operator yang ditetapkan di backend membuka **Antrean Pesanan**. Cari nomor pesanan dan konfirmasi perubahan status. Tindakan ini membutuhkan internet.

## Usulan naskah pernyataan keaslian

> Kami, para penandatangan yang tercantum dalam formulir pencipta, menyatakan bahwa kode dan rancangan aplikasi MAXWASH yang kami ajukan merupakan hasil pekerjaan sesuai kontribusi yang kami nyatakan. Komponen dan aset pihak ketiga yang digunakan telah kami identifikasi dan akan kami cantumkan sesuai ketentuan penggunaan masing-masing. Daftar kontributor dan materi pendukung ini kami periksa bersama sebelum ditandatangani.

Masukkan rumusan dan ruang tanda tangan sesuai template dosen. Periksa dependensi AndroidX, Kotlin, Ktor, TomTom, Supabase, aset UTS, serta penggunaan alat bantu pengembangan sesuai ketentuan mata kuliah.

## Contoh lampiran ciptaan

| Lampiran | Contoh yang diambil dari build final |
| --- | --- |
| 01 — Beranda dan penjemputan | Beranda dengan pesanan aktif dan layar penjemputan dengan alamat contoh. |
| 02 — Checkout dan tracking | Label **Simulasi Pembayaran** serta Detail Pesanan dengan tahap pengerjaan yang terlihat. |
| 03 — Nota Digital dan PDF | Detail nota lunas dan PDF yang dihasilkan melalui pemilih dokumen Android. |
| 04 — Sinkronisasi | Indikator `Offline · Pending` dan `Synced` dengan nomor pesanan yang sama. |
| 05 — Potongan kode | Pilih transaksi `createCheckoutOrder` di [RoomRepository.kt](../../app/src/main/java/org/umn/maxwash/data/RoomRepository.kt) dan `sync` di [SyncEngine.kt](../../app/src/main/java/org/umn/maxwash/data/sync/SyncEngine.kt). Sertakan lima sampai lima belas baris yang menunjukkan langkah utama, judul file dan penjelasan singkat. |

Untuk lampiran kode, kutipan yang sesuai dari `SyncEngine.kt` adalah blok berikut. Blok itu menarik perubahan setelah antrean keluar sudah kosong.

```kotlin
val entry = local.next(uid)
if (entry == null) {
    pull(uid)
    local.completed(uid)
    return PassResult.COMPLETE
}
```

Ambil tangkapan layar baru dari APK yang ikut dikumpulkan. Ganti data pribadi dengan data uji. Periksa judul MAXWASH, nama pencipta, deskripsi simulasi, dan konsistensi lampiran setelah mengisi template resmi.
