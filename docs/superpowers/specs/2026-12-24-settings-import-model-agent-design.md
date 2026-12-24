# Impor JSON, pilih model, pilih agen

## Tujuan

Pengguna bisa membawa konfigurasi OpenCode dari luar ke Ponecode, lalu memilih model dan agen langsung dari daftar yang disediakan server lokal. Semua tetap berjalan di perangkat tanpa pairing.

## Cakupan

- Tombol Impor JSON di dialog Atur membuka pemilih file Android, membaca file `.json` atau `.jsonc` sampai 1 MB, dan menolak isi yang bukan objek JSON.
- File yang valid disimpan sebagai konfigurasi global OpenCode di `filesDir/home/.config/opencode/opencode.json`. Konfigurasi `opencode.jsonc` lama dihapus agar tidak menimpa hasil impor.
- Jika konfigurasi berisi `model` (string `provider/model` atau objek `{providerID, model}` / `{providerID, id}` dengan `variant` opsional) atau `default_agent`, nilainya dipakai sebagai pilihan model dan agen aplikasi.
- Setelah impor berhasil, server dimulai ulang dan percakapan di layar dikosongkan. Jika gagal, dialog menampilkan pesan kesalahan dan konfigurasi lama tidak diubah.
- Dialog Atur menampilkan pilihan model dari `GET /api/model` dan agen dari `GET /api/agent` setelah server siap. Daftar model punya kolom cari yang menyaring nama, provider, dan id. Daftar agen hanya memuat agen yang tidak tersembunyi dengan mode `primary` atau `all`.
- Pilihan model dan agen disimpan di preferensi aplikasi. Keduanya dikirim saat membuat sesi baru (`model` dan `agent`). Ada pilihan "Default server" untuk mengosongkan agen.
- Kolom referensi model manual tetap tersedia sebagai cadangan. API key tetap diisi lewat kolom API key karena `opencode.json` tidak menyimpan kunci.

## Pendekatan yang dipertimbangkan

1. Impor lewat `PATCH /api/experimental/config`. Ditolak karena hanya mendukung `shell`, `agents.*.model`, dan `experimental.mcp_apps`; model default, agen default, dan provider tidak bisa diatur.
2. Impor dengan menulis file konfigurasi global lalu memulai ulang server. Dipilih karena memakai jalur yang sama dengan yang dibaca OpenCode dan mendukung seluruh isi `opencode.json`.
3. Menambah parser konfigurasi sendiri di aplikasi. Ditolak karena menduplikasi skema server dan mudah menyimpang.

## Keputusan teknis

- Parsing JSON/JSONC dan ekstraksi model/agen dilakukan di fungsi Kotlin murni agar bisa diuji dengan JUnit di CI.
- Penulisan konfigurasi memakai file sementara lalu diganti, supaya konfigurasi lama tidak rusak jika penulisan gagal.
- Daftar model dan agen diambil dari respons `{ location, data: [...] }` milik server.
- Referensi model diurai menjadi `providerID`, `id`, dan `variant` (format `provider/model#variant`).

## Di luar cakupan

- Impor `auth.json` atau kredensial OAuth.
- Ekspor pengaturan.
- Memilih varian model atau model per agen dari aplikasi.
- Memuat ulang konfigurasi tanpa memulai ulang server.
