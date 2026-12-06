# Skrip demo teknis MAXWASH

**Target akhir 4 menit 50 detik.** Gunakan video layar perangkat dan dashboard Supabase pengembangan. Tampilkan tindakan, hasil, dan bukti yang benar-benar terlihat dalam rekaman.

## Persiapan sebelum rekam

- Terapkan migrasi backend sesuai [panduan Supabase](../../supabase/README.md). Gunakan akun dan data contoh. Siapkan dua pesanan baru untuk direkam sebagai **A** dan **B**.
- Mulai dengan akun pelanggan yang sudah lolos konfirmasi email. Rekam cuplikan pendaftaran, login, dan buka ulang aplikasi sebelum pengambilan adegan offline. Siapkan izin notifikasi untuk adegan perubahan status.
- Buka tab dashboard untuk `orders`, `receipts`, `order_status_history`, dan `notifications`. Siapkan [SQL perubahan status](../../supabase/README.md#menjalankan-perubahan-status-untuk-demo) untuk A. Sembunyikan email, alamat pribadi, token, dan key dari frame.

| Waktu | Gambar dan tindakan | Narasi atau teks layar |
| --- | --- | --- |
| 00:00–00:25 | Identitas MAXWASH, cuplikan daftar dan masuk, Beranda, Profil, dan daftar kosong dari akun uji. | “MAXWASH membantu pelanggan memesan penjemputan laundry, melihat progres, dan menyimpan nota. Supabase menangani akun. Setelah login pertama, sesi tersimpan bisa digunakan tanpa internet.” |
| 00:25–00:55 | Buka **Penjemputan → Gunakan lokasi saya**. Tolak izin, tekan **Ubah** dan isi alamat manual. Izinkan lokasi di dialog berikutnya atau Pengaturan, lalu minta titik lagi. Tampilkan spinner dan hasil atau pesan gagal dengan opsi ulang yang benar-benar terjadi. | “GPS hanya diambil saat diminta. Alamat manual tetap tersedia ketika izin ditolak atau koneksi peta putus.” |
| 00:55–01:50 | Matikan mode data dan Wi-Fi atau nyalakan mode pesawat. Buat A melalui alamat, jadwal, layanan, dan pembayaran QRIS simulasi. Masuk ke Detail Pesanan dan edit catatan atau jadwal. Buat B dengan potongan rekaman checkout yang memperlihatkan nomor pesanan berbeda. Batalkan B dan buka riwayat. | “Tulis checkout dan antrean tersimpan bersama di Room. Saya buat A, ubah penjemputannya, lalu buat dan batalkan B. Indikator menunjukkan Offline dan jumlah Pending.” |
| 01:50–02:15 | Masih offline, buka nota A dari Detail atau Beranda, tekan **Unduh / Simpan Nota PDF**, pilih lokasi, lalu buka PDF dari pengelola file. | “QRIS di sini adalah simulasi. Nota berasal dari salinan transaksi saat checkout. Penyimpanan memakai pemilih dokumen Android.” |
| 02:15–03:00 | Kembali ke MAXWASH lalu nyalakan internet. Rekam transisi **Syncing → Synced** tanpa menekan tombol sinkronisasi. Cocokkan A dan B di dashboard. Perlihatkan alamat atau jadwal terbaru A, `is_deleted = true` pada B, serta nota terkait. Buka ulang aplikasi untuk memicu pull dan periksa bahwa kedua UUID tetap sama. | “Room mengirim antrean otomatis. Dashboard membuktikan create, read, update, dan pembatalan sebagai soft delete. Sinkronisasi ulang mempertahankan UUID pesanan dan nota.” |
| 03:00–03:35 | Jalankan SQL untuk mencatat penjemputan A dan ubah status ke `PROCESSING`. Buka kembali aplikasi agar pull berjalan. Tunjukkan tracking baru, buka panel notifikasi Android dan ketuk notifikasi status A untuk menuju Detail Pesanan. | “Server memvalidasi urutan status dan membuat riwayat serta notifikasi. Aplikasi menarik pembaruan, lalu notifikasi Android langsung membuka detail A.” |
| 03:35–04:05 | Tampilkan diagram **Compose → ViewModel → Repository → Room / Ktor → Supabase** dari dokumen justifikasi. Tunjukkan singkat DTO dan RLS pada source atau schema. | “UI membaca data pesanan dari Room. Ktor memisahkan DTO dari entitas. RLS membatasi data pelanggan. Edit terbaru menang selama pesanan belum dijemput. Jika status server menutup edit, aplikasi memulihkan data server dan menampilkan alasan.” |
| 04:05–04:50 | Tutup dengan keadaan kosong, memuat, dan gagal pada cuplikan layar uji. Pilih contoh Lapisan sinkronisasi dan tracking untuk UI. Jika bukti konflik sudah berhasil direkam, tampilkan **Failed** dan pesanan yang pulih. | “Penyimpanan lokal menyediakan data saat offline. WorkManager membatasi kerja latar belakang, jadi pembaruan mengikuti jadwal Android. Pengambilan lokasi sekali jalan mengurangi penggunaan baterai, dan riwayat di aplikasi tetap bisa dibuka saat izin notifikasi dimatikan.” |

## Pemeriksaan sebelum ekspor

- Pastikan video **maksimal 5:00**. Activity loading yang berlangsung terlalu lama dapat dipotong dengan label waktu. Sisakan bukti indikator sebelum dan sesudah jaringan menyala.
- Selaraskan nomor pesanan antara aplikasi, PDF, dan dashboard. Jika hasil gagal atau indikator berbeda, ulangi adegan dan jangan gunakan cuplikan yang menyiratkan pengujian lulus.
- Gunakan nama `MAXWASH-Demo.mp4`. Tabel ini mengikuti PRD §8 dan kriteria teknis soal UAS.
