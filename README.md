# Xenia Scan

Aplikasi Android untuk membaca ECU mesin lewat adapter **ELM327 USB** (kabel OTG) atau **ELM327 Bluetooth Classic**.

## Fitur
- Lampu kunci pas: pengingat servis dari tanggal yang diisi pengguna
- Cek bohlam (manual) dan Panduan sekring, bisa dibuka tanpa adapter
- Layar Indikator: check engine langsung dari ECU, status suhu, aki, bensin, pedal gas, dan modul, plus panduan lampu panel
- Tombol Scan mobil: kode mesin, sensor penting, dan modul lain sekali ketuk
- Data live: RPM, suhu air, fuel trim, sensor O2, tegangan, dan lain-lain (sesuai dukungan ECU)
- Kode error tersimpan, tertunda, dan permanen, dengan penjelasan Bahasa Indonesia
- Baca kode ABS, airbag, immobilizer, dan modul lain di mobil CAN 11-bit 500k (eksperimental, hanya baca)
- Hapus kode error mesin, dengan konfirmasi
- Info VIN, tegangan, protokol, dan laporan yang bisa dibagikan
- Mode demo tanpa mobil

## Membuat APK
- **Android Studio:** buka folder ini, lalu Build > Build APK. Butuh Gradle 8.7 dan JDK 17.
- **GitHub:** unggah proyek ke repositori. Workflow `.github/workflows/build.yml` membuat APK di tab Actions.

## Batasan
- Bluetooth: hanya profil serial (SPP). Adapter khusus BLE dan Wi-Fi tidak didukung.
- Alamat modul memakai pola umum Toyota/Daihatsu dan belum diverifikasi pada Xenia.
- Xenia dengan K-Line: hanya ECU mesin. Hapus kode airbag/ABS, coding, dan daftar kunci tidak didukung.
- Kabel K-Line/KKL tanpa chip ELM327 tidak didukung.
- Xenia lama mungkin tidak menyediakan OBD2 standar.

Driver USB: usb-serial-for-android (mik3y).
