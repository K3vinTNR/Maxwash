# Checklist QA dan submission MAXWASH

Soal UAS meminta satu arsip `[GroupName]_MAXWASH.zip` per mahasiswa. Seluruh anggota mengunggah salinan byte-identik milik kelompok melalui e-learning.

## QA pada APK yang akan dikumpulkan

Gunakan perangkat nyata, akun uji, dan [project Supabase pengembangan](../../supabase/README.md). Catat versi Android, tanggal, hasil, dan nama rekaman untuk setiap cek. Gunakan instalasi dengan data uji dari versi sebelumnya untuk uji migrasi.

| Selesai | Uji | Hasil yang harus terlihat |
| --- | --- | --- |
| [ ] | Instal APK, daftar, konfirmasi email jika diminta, login, tutup dan buka aplikasi. | Sesi dipulihkan. Setelah logout dan masuk akun kedua, pesanan akun pertama tidak dapat terlihat. |
| [ ] | Buka daftar pesanan pada akun baru dan jalankan alur dengan layar kecil atau rotasi. | Keadaan kosong menyarankan langkah berikutnya. Form dan draft checkout masih bisa dipakai setelah rotasi. |
| [ ] | Tolak GPS, tolak permanen, aktifkan di Pengaturan, coba presisi dan perkiraan. | Alamat manual tetap berfungsi. Izin yang diberi mengisi titik ketika perangkat mendapat posisi. Rationale dan akses Pengaturan tersedia sesuai kondisi izin Android. |
| [ ] | Tolak izin notifikasi Android, uji riwayat, lalu beri izin dan lakukan checkout lain. | Riwayat tetap tersedia. Ketukan pada notifikasi baru membuka Detail Pesanan yang sesuai. |
| [ ] | Matikan internet, buat pesanan A dan B, edit A, batalkan B, edit profil, dan ekspor PDF A. | `Offline · Pending N` muncul. A dan profil menunjukkan perubahan, B tercatat dibatalkan, dan PDF dapat dibuka saat offline. |
| [ ] | Nyalakan internet tanpa mengetuk aksi sinkronisasi. Buka lagi aplikasi setelah **Synced**. | Dashboard memuat satu UUID untuk A dan satu untuk B. Perubahan jemput A dan profil terlihat. B memiliki `is_deleted = true`. Nota tetap satu per pesanan lunas. |
| [ ] | Catat penjemputan A dari dashboard, lalu buka kembali aplikasi. Coba akun Operator untuk tahap berikutnya bila panel ikut didemokan. | Tracking, riwayat, dan notifikasi sesuai tahap server. Log mencatat pelaksana. Pelanggan tidak dapat memajukan status atau melihat antrean Operator. |
| [ ] | Uji konflik pada pesanan tambahan. Putuskan koneksi pelanggan, catat jemput di server, batalkan di perangkat, lalu sambungkan kembali. | Indikator **Failed** menjelaskan penolakan. Pesanan dan tracking pulih ke data server, tanpa duplikasi. |
| [ ] | Uji gangguan jaringan, refresh sesi, dan migrasi Room pada data uji. | Sesi pulih ketika token refresh valid atau meminta login kembali bila sesi berakhir. Gangguan tidak menghilangkan antrean. Pesanan dan nota lama tetap tersedia setelah upgrade yang menggunakan tanda tangan sama. |

## Struktur arsip akhir

```text
[GroupName]_MAXWASH.zip
├── MAXWASH/                 Project Android Studio, Gradle Wrapper, skema Room, SQL Supabase
├── MAXWASH.apk              APK bertanda tangan dari build yang direkam
├── MAXWASH-Demo.mp4         Demo teknis, maksimal 5 menit
├── MAXWASH-Showcase.mp4     Showcase terpisah
└── HKI/                     Dokumen final mengikuti checklist dan template dosen
```

1. Ekstrak paket sumber yang sudah disiapkan sehingga folder `MAXWASH/` langsung tersedia di folder staging. Pertahankan `app/schemas/`, `gradle/wrapper/`, dan `supabase/`. Paket sumber saja masih perlu dilengkapi sebelum pengumpulan.
2. Letakkan APK yang sudah lolos uji instalasi di folder staging dengan nama `MAXWASH.apk`. Jika mengganti URL atau key pengembangan, build ulang lalu ulangi QA dari APK yang akan dikumpulkan.
3. Tambahkan hasil rekaman dari [skrip demo](skrip-demo.md) dan [storyboard showcase](storyboard-showcase.md). Lengkapi folder HKI dari [draf HKI](draf-hki.md) setelah memperoleh template resmi. Gunakan PDF justifikasi arsitektur sebagai materi visual demo.
4. Periksa folder sumber dan isi ZIP. Keluarkan `build/` di semua tingkat, `.gradle/`, `.git/`, `local.properties`, `.env`, keystore, dump data, serta file kredensial. Gunakan proyek dan key klien yang dapat dicabut untuk demo. Key admin tetap di backend.
5. Pilih kelima item pada staging dan buat satu ZIP dengan nama kelompok resmi. Buka kembali ZIP dan periksa semua item berada di tingkat paling atas. Jalankan uji instalasi APK yang diekstrak dan cek kedua video bisa diputar.
6. Bagikan satu ZIP final kepada semua anggota. Jalankan `Get-FileHash -Algorithm SHA256 -LiteralPath '.\NamaKelompok_MAXWASH.zip'` dan cocokkan hasilnya sebelum upload. Gunakan satu arsip yang sama untuk semua unggahan.
