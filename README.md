# MedBill

Ek dam simple medicines billing Android app — jaldi bill banayein, medicine rates aur stock manage karein, aur WhatsApp/SMS par clean receipt share karein.

## Direct APK Download

GitHub par push karne ke baad GitHub Actions automatically APK build karke **Latest Release** me upload kar deta hai.

> **Direct Download Link:**
>
> **[Download MedBill-debug.apk](https://github.com/rajeevr550/Medibill/releases/latest/download/MedBill-debug.apk)**

Ya phir repository ke **Releases → Latest** section se `MedBill-debug.apk` download kar sakte hain.

> **Tip:** AI Studio ke **Settings** menu se bhi aap seedha APK / AAB export kar sakte hain.

## Features

- **Bill:** Saved medicines par tap karke ya **Quick** button se koi bhi ad-hoc item add karke turant bill banayein, qty badhayein/ghatayein, discount (`5%–20%`) lagayein, Cash/UPI/Card select karein aur save karein.
- **Medicines:** Medicine name, pack/unit (Strip of 10, Bottle, Syrup, etc.), price (₹) aur optional stock quantity add/edit/delete karein. Low stock badge automatically dikhta hai.
- **History:** Aaj ki total sales aur saare saved bills dekhein, bill # ya customer name se search karein, payment mode filter/update karein aur clean text receipt share karein.
- **Shop Details:** Apna medical store name, phone aur address set karein — wahi har shared receipt par dikhta hai.
- **Cloud Sync:** Google Sign-In ke saath aapka saara data private cloud (Firebase Firestore) me safely saved rehta hai.

## GitHub Actions Setup (2 Secrets)

GitHub repo ke **Settings → Secrets and variables → Actions → New repository secret** me ye add karein:

1. **`GOOGLE_SERVICES_JSON`** *(Zaroori)* — AI Studio ke file explorer se `app/google-services.json` file ka pura JSON content copy karke paste karein. Iske bina build `default_web_client_id` error se fail hoga.
2. **`DEBUG_KEYSTORE_BASE64`** *(Update ke liye)* — Apne `debug.keystore` ka base64 text add karein taaki GitHub Actions se bani APK bina uninstall kiye purane installed app ke upar update ho sake.

## Purane Installed App ko Update kaise karein (No Uninstall)

Android me wahi app update hone ke liye 3 cheezein match karni zaroori hain:

1. **Same Package Name:** `com.aistudio.medbill.qxrvkm` (isko mat badlein).
2. **Same Signing Key:** GitHub repo ke **Settings → Secrets and variables → Actions** me `DEBUG_KEYSTORE_BASE64` secret add karein (apne `debug.keystore` ka base64 text), taaki GitHub Actions se bani APK usi signature se sign ho jo phone me pehle se installed hai. Isse bina uninstall kiye update ho jayega aur Google Sign-In bhi kaam karta rahega.
3. **Version Code:** Har naye update ke liye `app/build.gradle.kts` me `versionCode` badhate rahein (jaise `1` → `2` → `3`).

> **Note:** Agar aap seedha AI Studio ke **Settings** menu se APK export karke install karte hain, to woh automatically same keystore use karta hai.

## Setup Note (Google Sign-In)

Agar aap GitHub Actions se alag/nayi keystore se APK build karte hain, to Google Sign-In chalane ke liye us keystore ka SHA-1 / SHA-256 fingerprint apne Firebase project ke Android app (`com.aistudio.medbill.qxrvkm`) me add karein.
