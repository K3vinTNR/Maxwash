<div align="center">

<h1>🧺 MAXWASH</h1>
<p><strong>Laundry Pintar &amp; Praktis</strong></p>
<p>Pesan layanan laundry, atur penjemputan, dan pantau cucian dari genggaman.</p>
<p>📱 Android &nbsp; · &nbsp; 🎨 Jetpack Compose &nbsp; · &nbsp; 💾 Room</p>

</div>

<p align="center">
  <a href="#fitur">Fitur</a> &nbsp; · &nbsp;
  <a href="#tampilan">Tampilan</a> &nbsp; · &nbsp;
  <a href="#alur">Alur Pemesanan</a> &nbsp; · &nbsp;
  <a href="#teknologi">Teknologi</a> &nbsp; · &nbsp;
  <a href="#menjalankan">Cara Menjalankan</a>
</p>

---

## 👋 Tentang MAXWASH

MAXWASH adalah aplikasi Android untuk pelanggan laundry yang membantu pengguna memilih layanan, membuat pesanan, dan memantau proses pencucian dalam satu aplikasi. Pengguna dapat mengatur penjemputan ke lokasi, melihat rincian biaya, serta melacak pesanan dari Beranda.

Aplikasi ini dikembangkan untuk mata kuliah IF570L. Akun pelanggan menggunakan Supabase Auth, sementara profil dan pesanan dibaca dari Room. Pembayaran disimulasikan untuk memperlihatkan alur pemesanan.

### 🎯 Tujuan aplikasi

MAXWASH memudahkan pelanggan mengelola kebutuhan laundry tanpa harus mencatat pesanan secara terpisah. Informasi layanan, estimasi biaya, outlet, dan status cucian dapat dilihat melalui aplikasi dengan tampilan yang konsisten.

---

<a id="fitur"></a>

## ✨ Fitur utama

| Fitur | Yang dapat dilakukan pelanggan |
| --- | --- |
| 🔐 **Registrasi & Login** | Membuat akun dan masuk dengan email serta kata sandi. |
| 🏠 **Beranda** | Melihat pesanan aktif, estimasi selesai, statistik cucian, promo, dan aktivitas terakhir. |
| 🚚 **Pemesanan Laundry** | Mengatur penjemputan ke lokasi, outlet, jadwal, layanan, parfum, tambahan, catatan, dan estimasi berat. |
| 💳 **Konfirmasi Pembayaran** | Memeriksa tagihan, menggunakan kode promo, dan memilih QRIS, virtual account, atau bayar di outlet. |
| 🧾 **Nota Digital** | Melihat nota transaksi lunas, menggulir nota sebelumnya, dan menyimpan nota sebagai PDF melalui pemilih folder Android. |
| 📍 **Order Tracking** | Melihat nomor pesanan, layanan, berat, biaya, outlet, estimasi pengambilan, dan tahapan pengerjaan. |
| 📋 **Pesanan & Riwayat** | Mencari pesanan dan menyaring pesanan aktif atau selesai. |
| 🧑‍💼 **Panel Operator** | Akun Operator membaca antrean operasional dan memajukan status satu tahap setelah mengonfirmasi tindakan. |
| ✏️ **Edit dan Batal** | Mengubah alamat, jadwal, dan catatan penjemputan atau membatalkan pesanan sebelum dijemput, termasuk saat offline. |
| 🔔 **Notifikasi** | Membaca pembaruan di riwayat aplikasi dan membuka Detail Pesanan dari notifikasi Android. |
| 👤 **Profil Pelanggan** | Mengatur data diri, alamat, parfum favorit, catatan khusus, preferensi notifikasi, dan outlet langganan. |
| 🏪 **Lokasi Outlet** | Melihat alamat dan jam operasional serta membuka petunjuk arah. |
| 🗺️ **Peta Penjemputan** | Melihat peta TomTom, mengisi titik dengan lokasi perangkat sekali ambil, atau mengetik alamat manual. |

<a id="tampilan"></a>

## 📱 Tampilan aplikasi

| 🏠 Beranda | 📍 Order Tracking |
| :---: | :---: |
| <img src="docs/images/maxwash-home.png" alt="Beranda MAXWASH dengan pesanan aktif dan tombol Lacak Pesanan" width="260"> | <img src="docs/images/maxwash-order-tracking.png" alt="Order Tracking MAXWASH dengan rincian pesanan, biaya, dan timeline pengerjaan" width="260"> |
| Ringkasan pesanan aktif dan akses cepat ke layanan. | Rincian pesanan, estimasi selesai, dan progres cucian. |

---

<a id="alur"></a>

## 🔄 Alur penggunaan

> 🏠 **Beranda** → 🚚 **Penjemputan** → 🧺 **Pilih Layanan** → 💳 **Bayar** → 🏠 **Beranda** → 📍 **Lacak Pesanan**

1. Daftar akun melalui halaman Registrasi, lalu masuk ke aplikasi.
2. Lengkapi alamat dan preferensi melalui halaman Profil.
3. Pilih menu **Layanan** di Beranda.
4. Tentukan metode penjemputan, alamat atau outlet, dan jadwal yang diinginkan.
5. Pilih layanan, parfum, tambahan, serta masukkan estimasi berat cucian.
6. Periksa rincian tagihan, gunakan kode promo jika tersedia, dan pilih metode pembayaran.
7. Tekan **Bayar Sekarang**. Pesanan disimpan dan aplikasi kembali ke Beranda. QRIS serta virtual account dianggap lunas dalam simulasi; Bayar di Outlet menunggu pembayaran di outlet.
8. Tekan **Lacak Pesanan** untuk membuka Order Tracking dari pesanan tersebut.

### Nota Digital dan PDF

Buka **Beranda → Nota Digital** untuk melihat seluruh nota lunas, dari yang terbaru. Gulir ke bawah untuk nota sebelumnya. Tombol **Nota Digital** di Pesanan, Riwayat, dan rincian pesanan membuka nota pesanan yang dipilih. Tekan **Unduh / Simpan Nota PDF** untuk memilih nama serta lokasi penyimpanan; membatalkan pemilih berkas tidak membuat unduhan.

Nota menyimpan identitas outlet dan pelanggan, nomor nota/pesanan, waktu transaksi WIB, layanan, berat estimasi, tarif, parfum, tambahan deterjen, promo, metode pembayaran, serta total saat checkout. Data transaksi tetap sama setelah profil atau katalog berubah. Status pengambilan mengikuti status dan riwayat pesanan saat nota dilihat atau diunduh. PDF mendukung beberapa halaman untuk rincian yang panjang.

QRIS dan virtual account dianggap lunas dalam simulasi prototipe. **Bayar di Outlet** tetap belum lunas sampai pembayaran tercatat. Pesanan lama atau catatan manual yang tidak memiliki rincian pembayaran tidak diterbitkan nota lunas. Nota dan PDF mencantumkan transaksi simulasi karena belum ada payment gateway. Database versi 2 menambahkan rekaman transaksi melalui migrasi yang mempertahankan data versi 1.

## 🧺 Layanan laundry

| Layanan | Pilihan perawatan |
| --- | --- |
| 👕 **Cuci Kering Lipat** | Pencucian, pengeringan, dan pelipatan pakaian. |
| 🧼 **Cuci & Setrika** | Pencucian dan penyetrikaan pakaian. |
| ⚡ **Laundry Express** | Layanan laundry dengan estimasi pengerjaan lebih cepat. |
| ♨️ **Setrika Saja** | Perapian pakaian melalui penyetrikaan. |

Tarif dan estimasi pengerjaan mengikuti katalog layanan di aplikasi. Biaya dihitung berdasarkan estimasi berat, tambahan deterjen, dan potongan promo yang dipilih.

## 📦 Tahapan pesanan

Order Tracking menampilkan enam tahapan laundry:

| Tahap | Status |
| :---: | --- |
| 1 | 📥 Pesanan Diterima |
| 2 | ⚙️ Sedang Diproses |
| 3 | ✅ Sudah Selesai |
| 4 | 📦 Sudah Dipacking |
| 5 | 🏪 Siap Diambil |
| 6 | 🤝 Sudah Diambil |

Pesanan baru dimulai pada tahap **Pesanan Diterima**. Pelanggan dapat melihat status dan riwayat tahapannya melalui halaman pelacakan.

---

<a id="teknologi"></a>

## 🛠️ Teknologi

| Teknologi | Penggunaan |
| --- | --- |
| Kotlin | Bahasa pemrograman aplikasi |
| Jetpack Compose dan Material 3 | Tampilan dan komponen antarmuka |
| Navigation Compose | Navigasi antarhalaman |
| ViewModel, Flow, dan coroutine | Pengelolaan data dan state aplikasi |
| Room / SQLite | Cache profil dan sumber data pesanan, nota, serta notifikasi |
| Supabase Auth, Ktor, dan DataStore | Registrasi, login, dan penyimpanan sesi terenkripsi di perangkat |
| WorkManager dan Supabase REST | Sinkronisasi antrean lokal, katalog, serta pembaruan pesanan |
| TomTom dan Leaflet | Peta interaktif dan pencarian lokasi alamat |

## 💾 Penyimpanan data dan cakupan prototipe

Sesi dan data Room tersedia saat aplikasi dibuka kembali, termasuk ketika perangkat offline. Logout mengakhiri sesi dan menutup akses ke data lokal sampai pelanggan masuk lagi. Setiap akun Supabase memiliki daftar pesanannya sendiri.

Pembayaran tetap berupa simulasi. Pesanan, perubahan profil, dan status baca notifikasi masuk antrean Room dan tersinkron otomatis ke Supabase. Perubahan status dari dashboard masuk lewat pull dan muncul pada tracking serta riwayat notifikasi. Indikator di bagian atas layar menunjukkan status koneksi dan antrean.

Buka **Detail Pesanan → Edit Pesanan** untuk mengubah alamat, jadwal, atau catatan. Pilih **Batalkan Pesanan** dan konfirmasi untuk membatalkan penjemputan. Riwayat menyimpan pesanan dengan label **Dibatalkan** dan nota yang telah terbit tetap bisa disimpan sebagai PDF. Jika penjemputan sudah tercatat di server saat perangkat offline, aplikasi memulihkan pesanan dari server dan menampilkan alasan penolakan.

### Panel Operator

Akun **Operator** melihat pilihan **Baru**, **Diproses**, **Siap diambil**, dan **Riwayat** saat masuk. Di bawahnya tersedia kartu total transaksi per cabang dan total pelanggan. Pilih tahap untuk menampilkan pesanan pada tahap tersebut, atau pilih **Riwayat** untuk melihat pesanan yang sudah diambil dan dibatalkan. Tombol **Lihat rincian** menampilkan nama pelanggan, layanan, berat cucian, status pesanan, dan harga dengan status pembayaran saat tersambung. Tutup daftar untuk kembali ke ringkasan. Langkah pertama mencatat penjemputan sekaligus memulai proses. Server mencatat pelaksana di riwayat status dan membuat notifikasi pelanggan. Saat offline, ringkasan dan antrean yang sudah dimuat tetap bisa dilihat. Perubahan status tersedia saat tersambung. [Setup akun dan verifikasi Operator](supabase/README.md#panel-operator)

### Uji lokasi dan notifikasi Android

1. Di **Penjemputan**, pilih **Gunakan lokasi saya**. Tolak izin dan pastikan **Ubah** tetap membuka input alamat manual. Jika Android berhenti menawarkan dialog izin setelah penolakan berulang, pilih **Buka pengaturan izin lokasi**. Setelah mengizinkan, kembali dan tekan **Gunakan lokasi saya** lagi.
2. Uji lokasi presisi, lokasi perkiraan, serta layanan lokasi yang dimatikan. Saat offline, titik perangkat yang berhasil ditemukan bisa dipasangkan dengan alamat teks yang diketik pelanggan. Alamat tetap wajib sebelum checkout.
3. Di **Notifikasi**, pilih **Aktifkan notifikasi**. Uji penolakan di Android 13+, lalu aktifkan lewat dialog atau Pengaturan. Preferensi pemberitahuan di Profil juga perlu aktif untuk notifikasi Android. Riwayat tetap menampilkan pembaruan ketika izin atau preferensi dimatikan.
4. Selesaikan checkout dan ketuk notifikasi di panel Android. Detail Pesanan yang sesuai terbuka. Buka aplikasi lagi dan pastikan sinkronisasi pembaruan status dari dashboard memunculkan notifikasi baru tanpa menduplikasi notifikasi checkout. [Panduan verifikasi Supabase](supabase/README.md#verifikasi-sinkronisasi)

### Dampak fitur native

- Lokasi presisi dapat menyalakan GNSS dan menghabiskan lebih banyak daya, terutama di dalam ruangan. MAXWASH mengambil titik hanya saat diminta, membatasi pencarian hingga 12 detik, dan menghentikannya ketika layar ditinggalkan. Lokasi perkiraan memakai prioritas daya seimbang. Pencarian alamat TomTom memerlukan internet, sehingga pelanggan tetap bisa memasangkan titik dengan alamat manual.
- Notifikasi status mengikuti pull WorkManager. Jadwal Android, koneksi, dan mode hemat daya dapat menunda pembaruan. Kanal pesanan dan preferensi pelanggan membatasi gangguan. Notifikasi yang diizinkan berlaku untuk pembaruan berikutnya, sementara riwayat tetap menyimpan pembaruan sebelumnya.
- Ekspor PDF memakai CPU dan I/O saat diminta. Pembuatan dokumen berjalan di luar thread UI dan pemilih dokumen Android memberi pelanggan kendali atas tujuan penyimpanan.

Fitur utama yang memakai data lokal dapat digunakan tanpa internet. Peta penjemputan dan pencarian alamat membutuhkan koneksi internet serta API key TomTom. Menghapus data aplikasi atau melakukan uninstall akan menghapus data lokal.

<a id="menjalankan"></a>

## 🚀 Menjalankan aplikasi

1. Buka proyek MAXWASH di Android Studio.
2. Gunakan Android SDK 37 dan JDK bawaan Android Studio sesuai konfigurasi proyek.
3. Tunggu sinkronisasi Gradle selesai.
4. Untuk menggunakan peta, tambahkan `TOMTOM_API_KEY=API_KEY_ANDA` ke `local.properties`. Key memerlukan akses TomTom Orbis Map Display dan Geocoding.
5. Jalankan aplikasi pada emulator atau perangkat Android dengan API level 27 atau lebih baru.
6. Siapkan Supabase dan tambahkan konfigurasi di `local.properties` mengikuti [panduan backend](supabase/README.md). Daftar menggunakan email aktif dan konfirmasi lewat email jika pengaturan project memerlukannya.

## Bahan UAS

- [Checklist QA dan submission](docs/uas/checklist-submission.md)
- [Skrip demo teknis](docs/uas/skrip-demo.md)
- [Storyboard showcase](docs/uas/storyboard-showcase.md)
- [Draf isi dokumen HKI](docs/uas/draf-hki.md)

---

## 👥 Anggota kelompok

| Nama | NIM |
| --- | --- |
| Michael | 00000106013 |
| Kevin Tanar | 00000105724 |
| Chrissander A.G | 00000106640 |
| Inocentius Noel P | 00000106169 |
