# Backend Supabase MAXWASH

## Setup project pengembangan

1. Buat project non-produksi di Supabase Dashboard. Aktifkan Email sebagai metode login di **Authentication**. Biarkan Data API aktif dan gunakan skema `public` untuk API MAXWASH. Skema `maxwash_private` harus tetap di luar daftar skema yang diekspos.
2. Buka **SQL Editor** sebagai `postgres`. Pada project baru, jalankan [migrasi skema dan seed](migrations/20261206000100_maxwash_schema.sql), [migrasi arsip pribadi](migrations/20261206000200_maxwash_legacy_archive.sql), [migrasi panel Operator](migrations/20261206000300_maxwash_operator.sql), [migrasi ringkasan Operator](migrations/20261206000400_maxwash_operator_summary.sql), [migrasi rincian pesanan Operator](migrations/20261206000500_maxwash_operator_order_details.sql), lalu [migrasi data layanan dan pembayaran di rincian](migrations/20261206000600_maxwash_operator_order_detail_fields.sql). Pada project yang sudah memiliki skema MAXWASH, mulai dari migrasi pertama yang belum pernah dijalankan.
3. Jalankan [tes transaksi](tests/phase3_transaction.sql), [tes isolasi arsip](tests/phase5_archive.sql), dan [tes Operator](tests/phase8_operator.sql) sebagai `postgres`. Setiap skrip mengakhiri transaksi dengan rollback.
4. Ambil **Project URL** dan **Publishable key** dari Dashboard. Tambahkan `SUPABASE_URL` dan `SUPABASE_PUBLISHABLE_KEY` ke `local.properties` di root Android, lalu build ulang APK. Pertahankan `TOMTOM_API_KEY` yang sudah dipakai peta. BuildConfig menerima publishable key atau legacy anon key. Simpan key admin hanya di dashboard atau backend tepercaya. [Dokumentasi API Keys](https://supabase.com/docs/guides/getting-started/api-keys)
5. Daftarkan akun pelanggan melalui aplikasi. Untuk akun Operator opsional, buat pengguna tersendiri di **Authentication → Users**, lalu ubah perannya melalui SQL Editor menggunakan UID akun tersebut. Lakukan verifikasi email sesuai pengaturan project.

```sql
update public.profiles
set role = 'OPERATOR'
where id::text = 'GANTI_DENGAN_UID_AKUN_OPERATOR'
returning id, full_name, role;
```

Contoh konfigurasi lokal. Gunakan nilai project Anda.

```properties
SUPABASE_URL=https://PROJECT_REF.supabase.co
SUPABASE_PUBLISHABLE_KEY=GANTI_DENGAN_PUBLISHABLE_KEY
```

## Verifikasi Auth dari perangkat

1. Daftar lewat MAXWASH dengan email yang dapat diakses. Jika project mewajibkan konfirmasi, buka tautan dari email lalu kembali ke layar Masuk dan masuk dengan email serta kata sandi.
2. Buat pesanan uji lokal, matikan internet, dan buka ulang aplikasi. Beranda, pesanan, dan nota masih bisa dibuka dengan sesi yang tersimpan. Login pertama pada perangkat memerlukan internet.
3. Keluar saat offline, buka ulang aplikasi, lalu masuk dengan akun lain setelah koneksi kembali. Pesanan akun pertama tetap berada di Room untuk akun asal.
4. Untuk mempertahankan riwayat pada instalasi Room lama, daftar atau masuk dengan email terverifikasi yang sama. Pilih **Profil → Pulihkan riwayat lokal** dan masukkan kata sandi akun MAXWASH lama. Setelah verifikasi, riwayat dan nota terlihat di aplikasi dan masuk antrean sinkronisasi sebagai arsip pribadi.

## Menjalankan perubahan status untuk demo

Jalankan sebagai `postgres` di SQL Editor. Ganti kode dengan pesanan aktif milik akun demo. Setelah cucian dijemput, isi `picked_up_at` dan majukan status ke `PROCESSING`. Untuk tahap berikutnya, cukup perbarui `status` satu tahap. Dashboard akan mengembalikan baris yang diubah.

```sql
update public.orders
set picked_up_at = coalesce(picked_up_at, (extract(epoch from clock_timestamp()) * 1000)::bigint),
    status = 'PROCESSING'
where order_code = 'GANTI_DENGAN_KODE_PESANAN'
  and status = 'RECEIVED'
  and not is_deleted
  and not is_legacy
returning id, order_code, status, picked_up_at, sync_version;
```

Urutan status ialah `RECEIVED → PROCESSING → FINISHED → PACKED → READY → COLLECTED`. Trigger menambahkan satu baris riwayat dan satu notifikasi per tahap. Mengisi waktu penjemputan saja juga menutup edit dan batal sebelum status maju ke `PROCESSING`.

## Panel Operator

1. Masuk ke MAXWASH dengan akun Operator. Di bawah **Baru**, **Diproses**, **Siap diambil**, dan **Riwayat**, periksa jumlah pesanan operasional yang tidak dibatalkan per cabang dan jumlah akun dengan peran **Pelanggan**. Ketuk salah satu tahap untuk membuka daftar pesanannya atau pilih **Riwayat** untuk melihat pesanan yang sudah diambil dan dibatalkan. Ketuk **Lihat rincian** untuk memeriksa nama pelanggan, layanan, berat cucian, status pesanan, dan harga dengan status pembayaran. Tutup daftar untuk melihat ringkasan kembali.
2. Pada pesanan yang telah dijemput, pilih **Catat jemput dan mulai proses** dan konfirmasi. Periksa `picked_up_at`, status `PROCESSING`, dan `updated_by` pada riwayat status di dashboard. Langkah berikutnya memakai **Majukan status**. Pesanan batal dan pesanan yang sudah diambil hanya bisa dilihat.
3. Masuk dengan akun pelanggan pemilik pesanan di perangkat lain. Tunggu pull lalu periksa tracking dan notifikasi. Saat internet Operator diputus, perangkat masih menampilkan antrean yang tersimpan dan kontrol perubahan status dinonaktifkan.
4. Antrean hanya menyimpan kode, layanan, outlet, jadwal jemput, dan status operasional. Saat keluar akun atau aplikasi menerima pencabutan peran dari server, cache antrean akun tersebut dihapus.

## Kontrak untuk Ktor dan sinkronisasi

Gunakan `apikey` publishable dan token akses pengguna dalam `Authorization: Bearer …`. Baca katalog, order, riwayat, nota, notifikasi, dan profil lewat `/rest/v1/<tabel>` setelah login. Operasi tulis memakai `POST /rest/v1/rpc/maxwash_mutate` dengan objek `p_operation` dan `p_payload`. Kolom REST memakai `snake_case`. Tanggal transaksi dari Room dikirim sebagai epoch milidetik. [Dokumentasi Data REST API](https://supabase.com/docs/guides/api)

| Operasi | Isi `p_payload` |
| --- | --- |
| `CHECKOUT` | `order` dan `receipt` sebagai objek snapshot, plus `initial_history_id` dan `initial_notification_id` dari outbox lokal. Kedua snapshot membawa UUID entitas dan `user_id` dari Auth. Isi `receipt.order_id` dengan `order.id`. Sertakan alamat, awal dan akhir jadwal, jumlah, pembayaran simulasi, serta waktu transaksi. |
| `EDIT_PICKUP` | `id`, `updated_at`, `pickup_address`, `pickup_starts_at`, `pickup_ends_at`, `pickup_lat`, `pickup_lng`, `pickup_notes`, dan `clothing_notes`. Kirim keduanya `null` untuk koordinat yang dikosongkan. |
| `CANCEL_ORDER` | `id` dan `updated_at`. Server menyimpan `is_deleted = true`. |
| `UPDATE_PROFILE` | `updated_at`, `full_name`, `phone`, `address`, `fragrance`, `notes`, `notification_enabled`, dan `outlet_id` yang bisa `null`. Email dan role bersumber dari Auth dan operasi admin. |
| `MARK_NOTIFICATION_READ` | UUID notifikasi di `id`. Status baca hanya bergerak ke `true`. |

- Panel memuat ringkasan lewat `maxwash_operator_summary()` dan menarik antrean lewat `maxwash_operator_orders(p_after_version)` dengan cursor `sync_version`. `maxwash_advance_order(p_order_id, p_expected_status)` menerima satu transisi yang dikonfirmasi dari status awal tersebut. Server memeriksa peran Operator pada setiap panggilan dan memakai trigger yang sama dengan perubahan dari dashboard.
- Saat Operator membuka rincian di Riwayat, `maxwash_operator_order_details(p_order_id)` mengembalikan nama pelanggan, layanan, berat, harga, dan status pembayaran untuk pesanan yang sudah diambil atau dibatalkan. Nama pelanggan dan layanan diambil dari nota jika tersedia, lalu dari profil dan katalog. Android menampilkan status pesanan dari antrean dan tidak menyimpan nama pelanggan dalam cache antrean.

- Checkout mengirim pesanan, riwayat awal, nota, dan notifikasi sebagai satu operasi. Retry dengan UUID pesanan yang sama mengembalikan baris server yang sudah ada. Saat server mengembalikan `23505` untuk `orders_order_code_key`, buat kode tampilan baru untuk checkout yang belum diterima, lalu ulangi dengan UUID yang sama.
- Edit menerima timestamp yang lebih baru. Jika timestamp sama atau lebih lama, respons berisi nilai server. Cancel menang atas edit yang bersaing sampai penjemputan tercatat. Tangani `ORDER_ALREADY_PICKED_UP` atau `ORDER_CANCELLED` sebagai konflik permanen. Tarik kembali pesanan dan tampilkan alasan penolakan di aplikasi.
- Simpan cursor `sync_version` per tabel dan per UID. Tarik dengan `sync_version=gt.<cursor>&order=sync_version.asc`, aplikasikan halaman ke Room, lalu majukan cursor. `updated_at` dipakai untuk konflik perubahan dari perangkat. `server_updated_at` mencatat waktu perubahan server. Nomor revisi dialokasikan di bawah lock transaksi sehingga perubahan yang commit belakangan tidak tertinggal di belakang cursor.
- Pull katalog menyertakan `is_active = false` agar Room menerima penonaktifan. Pull pesanan menyertakan `is_deleted = true` agar pembatalan menjangkau perangkat lain dan nota tetap dapat dibaca.
- Arsip lama dikirim melalui `POST /rest/v1/rpc/maxwash_import_legacy` setelah verifikasi lokal. Server mengikat arsip ke UID token, mempertahankan status dan transaksi historis, serta menetapkannya sebagai baca-saja. Arsip bersifat pribadi dan dikecualikan dari antrean Operator. Server menerima arsip sebagai catatan pelanggan sehingga riwayat impor tidak memicu notifikasi operasional.

## Verifikasi sinkronisasi

1. Masuk ke akun pengembangan, buka aplikasi dengan internet, dan tunggu **Synced**. Matikan internet. Buat dua pesanan dari Beranda atau melalui **Catat Pesanan** dan pilih pembayaran simulasi. Edit alamat, jadwal, atau catatan salah satunya dari **Detail Pesanan**, lalu batalkan pesanan yang lain. Status menampilkan **Offline · Pending N**. Nota yang sudah lunas tetap tersedia.
2. Aktifkan internet. Amati **Syncing** lalu **Synced** tanpa menekan tombol. Periksa perubahan data jemput dan `is_deleted = true` pada pesanan yang dibatalkan. Periksa juga UUID pesanan, nota, riwayat, dan notifikasi awal melalui Table Editor. Buka aplikasi lagi untuk memastikan retry tidak membuat duplikat.
3. Aktifkan notifikasi Android dari halaman **Notifikasi** dan pastikan preferensi pemberitahuan Profil aktif. Majukan satu pesanan aktif dari dashboard. Buka kembali aplikasi untuk memicu pull. Periksa riwayat dan notifikasi sistem, lalu ketuk notifikasi sistem untuk membuka Detail Pesanan yang sama.
4. Perubahan profil dan tanda baca notifikasi juga masuk antrean saat offline. Perangkat meminta pull ketika aplikasi dibuka atau jaringan tervalidasi kembali. WorkManager menjadwalkan pekerjaan periodik dengan interval 15 menit yang dapat ditunda Android. [Panduan WorkManager](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
5. Untuk menguji konflik, buat pesanan dan tunggu **Synced**. Putuskan koneksi perangkat pelanggan. Catat penjemputan dari dashboard lalu batalkan pesanan dari perangkat pelanggan sebelum menyambungkannya kembali. Setelah sinkronisasi, indikator menampilkan **Failed**, pesanan tampil kembali dengan status server, dan Detail Pesanan menjelaskan bahwa pesanan sudah dijemput.
