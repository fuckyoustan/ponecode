# API key di opencode.json

## Tujuan

API key bisa dimuat dari `opencode.json` dan disimpan kembali ke file itu, sehingga pengguna tidak perlu memasukkan kunci dua kali saat berpindah antara file konfigurasi dan dialog Atur.

## Perilaku

- API key dibaca dari dua bentuk yang dikenali OpenCode: `provider.<id>.options.apiKey` (format lama yang dimigrasikan) dan `providers.<id>.settings.apiKey` (format baru). Jika keduanya ada dan berisi, format baru dipakai.
- Saat pengguna menekan `Simpan` dan model sudah dipilih, API key ditulis ke `home/.config/opencode/opencode.json` di bawah provider dari model tersebut. Jika provider sudah punya entri di format lama, entri itu diperbarui. Jika belum ada, entri baru mengikuti bentuk yang sudah dipakai file: `providers.<id>.settings.apiKey` bila file memakai `providers`, selain itu `provider.<id>.options.apiKey`. Provider lain dan field lain tidak diubah.
- Jika API key dikosongkan, `apiKey` untuk provider terpilih dihapus dari kedua bentuk. Jika tidak ada model/provider, kunci tidak bisa disimpan dan dialog menampilkan pesan kesalahan.
- Saat impor, API key untuk provider model yang diimpor diisi ke kolom API key. Jika file tidak punya model dan hanya punya satu API key, kunci itu yang dipakai.
- Saat aplikasi dimulai dan saat model dipilih lewat pemilih model, API key provider terkait dibaca dari `opencode.json`. Jika tidak ada di file, preferensi aplikasi tetap menjadi cadangan.
- API key tetap disimpan di preferensi aplikasi dan tetap diteruskan sebagai environment variable ke server.

## Pendekatan

1. Memakai `PATCH /api/experimental/config`. Ditolak karena endpoint itu tidak mengubah provider atau kredensial.
2. Menulis langsung file konfigurasi global dengan helper JSON murni. Dipilih karena dapat diuji dengan JUnit dan memakai jalur yang sama dengan impor konfigurasi.
3. Menyimpan kunci hanya di preferensi. Tidak memenuhi permintaan karena file tidak pernah memuat kunci.

## Di luar cakupan

- Mengenkripsi `opencode.json`.
- Mengelola banyak API key untuk provider berbeda sekaligus di UI. Kunci provider lain di file tetap dipertahankan, tetapi UI hanya menampilkan kunci untuk provider model aktif.
- Menyimpan kredensial OAuth atau `auth.json`.
