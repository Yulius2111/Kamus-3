# Kamus Notif

Kamus Inggris–Indonesia lewat tile Quick Settings. Hasil tampil sebagai toast.

## Cara pakai

1. Buka app sekali. Tekan "Izinkan tampil di atas app lain" lalu aktifkan.
2. Tekan "Tambahkan tile ke Quick Settings", atau buka panel cepat → ikon pensil/Edit → tarik tile "Kamus" ke panel (bisa menggantikan Auto-rotate).
3. Ketuk tile → muncul kolom kosong di atas keyboard.
4. Ketik kata (Inggris atau Indonesia, otomatis terdeteksi), tekan Enter → hanya terjemahannya yang muncul sebagai toast (judul bisa dinyalakan di pengaturan).
5. Buka app lagi kapan saja untuk mengatur lama tampil, ukuran font, jenis font, warna teks, warna latar, opasitas, sudut, posisi, serta efek teks (outline, bayangan, atau keduanya).

Tanpa izin "tampil di atas app lain", Android hanya mengizinkan toast standar, jadi pengaturan gaya tidak berlaku.

## Geser dari pojok bawah (ganti Gemini)

Di app, tekan "Jadikan asisten default" lalu pilih Kamus sebagai Aplikasi asisten digital.
Geser dari pojok kiri/kanan bawah (navigasi gestur) akan membuka kolom ketik.
Di sebagian HP, opsinya ada di Pengaturan → Aplikasi default → Asisten.

## Sorot teks lalu ketuk tile

Sorot teks di app mana saja, lalu ketuk tile Kamus (atau geser dari pojok bawah). Teks yang disorot
langsung diterjemahkan. Ini butuh Kamus dipilih sebagai asisten digital default (pengaturan di app).
Kalau app tidak membagikan teks sorotan, pakai Copy dulu: teks tersalin yang baru dan pendek juga
langsung diterjemahkan. Kalau tidak ada keduanya, kolom ketik yang muncul.

## Kata saya, ML Kit

Tab "Kata saya": daftar kata yang pernah diterjemahkan, tombol × per kata, ekspor Excel (.xlsx).
Tab "ML Kit": unduh/hapus model Inggris dan Indonesia untuk terjemahan offline di perangkat.

## Terjemahan langsung dari teks tersalin

Pilih kata di app mana saja → Copy → ketuk tile Kamus atau geser dari pojok bawah.
Kalau teks tersalin tidak lebih dari batas kata (bawaan 3, bisa diatur), langsung diterjemahkan
tanpa membuka keyboard. Fitur ini bisa dimatikan di pengaturan.

## Tab di app

- **Pengaturan**: tile, asisten, teks tersalin, riwayat, mode, tampilan toast.
- **Kata saya**: daftar kata yang pernah disalin/diterjemahkan, tombol × per entri, hapus semua, ekspor Excel (.xlsx).
- **ML Kit**: unduh/hapus model Inggris dan Indonesia, on/off, hanya Wi-Fi.
- **Tes sumber**: bandingkan Gidic, Google, MyMemory, ML Kit untuk satu kata (hasil dan kecepatan).

## Mode kamus

1. Offline saja (Gidic)
2. Online saja (Google → MyMemory). Kalau gagal dan opsi cadangan aktif: ML Kit, lalu Gidic.
3. Gabungan: Gidic → online → ML Kit
4. ML Kit saja (di perangkat, setelah model diunduh)

## Sorot teks lalu ketuk tile

Sorot teks di app mana saja, lalu ketuk tile Kamus (atau geser dari pojok bawah). Teks yang disorot
langsung diterjemahkan. Ini butuh Kamus dipilih sebagai asisten digital default (pengaturan di app).
Kalau app tidak membagikan teks sorotan, pakai Copy dulu: teks tersalin yang baru dan pendek juga
langsung diterjemahkan. Kalau tidak ada keduanya, kolom ketik yang muncul.

## Data kamus

`app/src/main/assets/`:

- `en-id.tsv` : `kata<TAB>arti` (Inggris → Indonesia), ±107 ribu entri Gidic
- `id-en.tsv` : dibalik otomatis dari data yang sama, jadi kasar

## Build dan update lewat GitHub

1. Taruh `build.yml` di repo pada `.github/workflows/build.yml` (sekali saja).
2. Upload ZIP ke root repo. ZIP pertama = project lengkap.
3. Workflow otomatis mengekstrak ZIP, menimpa hanya file yang ada di ZIP, commit hasilnya
   ke repo (source terlihat di GitHub), menghapus ZIP-nya, lalu build APK.
4. Untuk update berikutnya, cukup upload ZIP berisi file yang berubah saja (struktur folder
   sama seperti project, mis. `app/src/main/java/com/kamus/notif/Dict.kt`).
5. APK ada di tab Releases.
