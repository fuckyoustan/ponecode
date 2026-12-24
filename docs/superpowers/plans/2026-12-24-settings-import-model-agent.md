# Rencana: Impor JSON, pilih model, pilih agen

Rancangan: `docs/superpowers/specs/2026-12-24-settings-import-model-agent-design.md`.

## Tugas 1: Logika murni dan tes JUnit

File: `android/app/src/main/java/dev/ponecode/app/ConfigImporter.kt`, `ModelRef.kt`, tes di `android/app/src/test/java/dev/ponecode/app/`.

- Tulis tes gagal untuk `ModelRef.parse`: `provider/model`, `provider/model#variant`, dan input tidak valid.
- Tulis tes gagal untuk `ConfigImporter.parse`: JSON biasa dengan `model` string dan `default_agent`, JSONC dengan komentar dan koma akhir, `model` berbentuk objek `{providerID, model}` dan `{providerID, id, variant}`, array di akar ditolak, JSON rusak ditolak.
- Implementasikan sampai tes lulus.
- Tambah `testImplementation` JUnit 4 dan `org.json` di `android/app/build.gradle.kts`, jalankan `testDebugUnitTest` di CI.

## Tugas 2: Klien server

File: `OpenCodeClient.kt`.

- Tambah `fetchModels()` dan `fetchAgents()` dengan parsing `{ location, data }`.
- `createSession(modelRef, agentId)` mengirim `agent` dan `model` (termasuk `variant` jika ada).
- Perbarui pemanggil di `PonecodeApp.kt`.

## Tugas 3: Impor dan pemilih di dialog Atur

File: `PonecodeApp.kt`, `ServerController.kt`.

- `ServerController` menyediakan path konfigurasi global dan penulisan aman.
- Dialog Atur: tombol Impor JSON dengan pemilih file Android, status error, tombol pilih model dan agen, dialog daftar dengan kolom cari, status memuat/kosong/gagal, dan tombol muat ulang.
- Simpan menulis preferensi `model`, `agent`, `api_key`, mengosongkan percakapan, dan memulai ulang server.
- Impor yang berhasil menulis konfigurasi, memperbarui preferensi dari `model`/`default_agent`, mengosongkan percakapan, dan memulai ulang server.

## Tugas 4: Verifikasi CI dan emulator

- `server-smoke`: periksa `GET /api/model` dan `GET /api/agent` mengembalikan 200 dengan `data` berupa array.
- `android-build`: jalankan `testDebugUnitTest` sebelum `assembleDebug`.
- `scripts/emulator_smoke.sh`: periksa endpoint model/agen lewat adb forward, buka dialog Atur, pastikan kontrol baru tampil.
- Perbarui README.

## Kriteria selesai

- Semua job CI hijau di GitHub Actions.
- APK debug terunggah sebagai artefak.
- Tes unit logika impor dan referensi model lulus.
