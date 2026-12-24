# API key di opencode.json Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** API key dimuat dari `opencode.json` dan ditulis kembali ke file itu saat pengaturan disimpan.

**Architecture:** Helper JSON murni di `ConfigImporter.kt` membaca dan memperbarui kunci per provider pada kedua bentuk konfigurasi yang didukung OpenCode. `ConfigStore.kt` membaca dan menulis file secara aman. Dialog Atur memuat kunci saat dibuka, saat model dipilih, dan saat impor, lalu menulis kunci sebelum preferensi disimpan.

**Tech Stack:** Kotlin, Android Jetpack Compose, org.json, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-24-api-key-opencode-json-design.md`

## Global Constraints

- Semua build dan tes berjalan di GitHub Actions, bukan di PC lokal.
- Tidak ada em dash di UI, dokumentasi, atau komentar.
- API key tetap diteruskan ke environment server sebagai cadangan.

## Review Focus

- File memakai `provider` lama, `providers` baru, atau keduanya: kunci harus terbaca dari bentuk yang menang dan penulisan tidak merusak provider lain.
- Kunci dikosongkan: `apiKey` untuk provider aktif dihapus, bukan ditulis sebagai string kosong.
- Impor berisi beberapa provider: hanya kunci untuk provider model yang dipilih yang masuk ke kolom API key.
- Kunci diisi tanpa model: simpan ditolak dengan pesan kesalahan.
- File JSON rusak saat dibaca: aplikasi tidak crash; galat tampil saat menyimpan.

---

### Task 1: Helper baca/tulis API key dan tes JUnit

**Files:**
- Modify: `android/app/src/main/java/dev/ponecode/app/ConfigImporter.kt`
- Test: `android/app/src/test/java/dev/ponecode/app/ConfigImporterTest.kt`

**Interfaces:**
- Consumes: `ModelRef.parse`, `JSONObject`.
- Produces: `ImportedConfig.apiKey: String?`, `ImportedConfig.apiKeyProvider: String?`, `ConfigImporter.parseObject(text)`, `ConfigImporter.extractProviderKey(info, providerID)`, `ConfigImporter.withProviderKey(info, providerID, apiKey): JSONObject`.

- [ ] Tambah tes gagal untuk membaca `provider.openai.options.apiKey`, membaca `providers.openai.settings.apiKey`, memilih kunci sesuai model saat impor, impor tanpa model dengan satu kunci, menulis format lama, memperbarui format baru, menghapus kunci saat kosong, dan mempertahankan provider lain.
- [ ] Implementasikan helper dan ekstraksi kunci di `ConfigImporter.kt` sampai tes lulus.
- [ ] Perbarui tes yang ada agar mengikuti constructor `ImportedConfig` baru.

### Task 2: Baca/tulis file dan integrasi dialog Atur

**Files:**
- Modify: `android/app/src/main/java/dev/ponecode/app/ConfigStore.kt`
- Modify: `android/app/src/main/java/dev/ponecode/app/PonecodeApp.kt`
- Modify: `README.md`, `docs/DESIGN.md`

**Interfaces:**
- Consumes: `ConfigImporter.parseObject`, `extractProviderKey`, `withProviderKey`.
- Produces: `ConfigStore.readProviderKey(context, providerID: String?): String?`, `ConfigStore.saveProviderKey(context, providerID: String, apiKey: String)`.

- [ ] `ConfigStore` membaca `opencode.json` bila ada dan menyimpan hasil `withProviderKey` lewat penulisan sementara lalu rename.
- [ ] Aplikasi memuat kunci dari file saat mulai jika tersedia.
- [ ] Dialog Atur memuat kunci saat model dipilih lewat `Pilih model`; `Simpan` memvalidasi provider, menulis kunci di IO, menampilkan galat bila gagal, lalu memanggil `onSave`.
- [ ] Impor mengisi `apiKey` dari `ImportedConfig` bila ada.
- [ ] Perbarui teks bantuan dan README agar menyebut API key dibaca dan ditulis ke `opencode.json`.

### Task 3: Push dan verifikasi CI

- [ ] Periksa tidak ada em dash dan `git diff` bersih dari kesalahan.
- [ ] Commit dan push ke `main`.
- [ ] Tunggu GitHub Actions run commit tersebut; semua job harus sukses.

## Kriteria selesai

- Unit test API key lulus di job `android debug apk`.
- `server smoke` dan `android emulator smoke` tetap sukses.
- API key yang disimpan lewat dialog Atur tertulis di `opencode.json` dan terbaca kembali saat dialog dibuka.
