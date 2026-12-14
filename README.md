# Kamus Notif

Kamus Inggris–Indonesia lewat tile Quick Settings. Ketik kata, hasil tampil sebagai toast.

- Sumber: ML Kit (offline, model diunduh sekali) atau Google (online).
- Tab: ML Kit, Kata saya, Pengaturan.
- Setiap terjemahan yang berhasil masuk ke Kata saya beserta sumbernya.
- APK hanya arm64-v8a. Kunci tanda tangan tetap (`app/kamus.keystore`), jadi build baru menimpa app lama tanpa uninstall.

- Terjemahan langsung saat mengetik atau memilih saran keyboard; Done menutup keyboard dan menampilkan hasil akhir.

Build lewat GitHub: upload ZIP ke root repo, workflow mengekstrak dan membuild; APK ada di Releases.
