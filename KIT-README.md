# PattNG 2.4.7-P83 «android7plus»

این سورس = سورس رسمی PattNG تگ `2.4.7-P84` + تغییرات سازگاری «android7plus» برای اجرای بدون کرش روی اندروید ۷ به بالا. (برچسب ریلیزِ کاربر: `v2.4.7-P83` — قدم بعد از P82 خود کاربر، با هسته‌های کامل رسمی P84.)

مسیر آپدیت: مبنا تگ کاربر `v2.4.5-P81` + merge سه‌راهی تگ رسمی `2.4.7-P84` (پایهٔ محتوایی: تگ رسمی `2.4.5-P80` = official-P80) + انتقال کارهای بعد از P81 (فیکس Decoy222، دیالوگ دونیت، لیست انتخاب SNI).

## تغییرات نسبت به سورس رسمی
1. `V2rayNG/app/build.gradle.kts` -> `minSdk = 24` (به‌جای 29) و `buildToolsVersion = "37.0.0"`
2. `V2rayNG/settings.gradle.kts` -> میرورهای aliyun (در جایی که dl.google.com و jitpack در دسترس نیست)
3. `V2rayNG/app/src/main/AndroidManifest.xml` -> `<uses-sdk tools:overrideLibrary="go.libv2ray.gojni"/>`
4. `CoreVpnService.kt` -> گارد API-29 روی `setMetered` (بخش configurePlatformFeatures)
5. `NotificationHelper.kt` -> گارد زیر API 26 در `configureNewChannel`
6. `AetherCoreManager.kt` -> `LD_LIBRARY_PATH = nativeLibraryDir` (برای exec شدن هسته اتر)
7. `AetherIdentityManager.kt` -> `moveOver` بدون NIO (`File.toPath`/`Files.move` فقط API 26+ است؛ جایگزین: renameTo + کپی احتیاطی) — کرش هنگام گرفتن کلید WARP روی اندروید ۷
8. `AppConfig.kt` -> مسیر آپدیت درون‌برنامه‌ای به همین ریپو `Helmon-Dtn/PattNG-7Plus` 
9. آیکون‌ها -> طراحی جدید (پوشه res) + `ic_launcher_background = #000000`

## بیلد
- JDK 21 + Android SDK (build-tools 37.0.0)
- `libv2ray.aar` (نسخه v26.12.20 — همتای P84) را در `V2rayNG/app/libs/` بگذارید — داخل سورس نیست (مثل سورس رسمی؛ CI آن را از ریلیز patterniha/AndroidLibXrayLite دانلود می‌کند). فایل‌های geoip.dat و geosite.dat هم داخل خود AAR هستند و خودکار به APK می‌آیند.
- `psiphon_servers.dat` با `fetch-psiphon-servers.sh` ساخته می‌شود؛ در این بیلد از assets رسمی APK تگ `2.4.7-P84` استخراج شد (مهر زمانی کنارش: `psiphon_servers.stamp`).
- جراحی هسته‌ها: `python android7plus-kit/fix_pack_p84.py` — ورودی‌ها: APK رسمی `D:\Kit-Update\source\PattNG_2.4.7-P84_universal_official.apk` + AAR v26.12.20؛ خروجی: `app/libs/<abi>/*.so` جراحی‌شده (gojni از AAR، aether/hev از APK، psiphon/lyrebird کپی مستقیم، hev/hevsockstun کپی اثبات‌شدهٔ P76).
- دستور:
  `gradlew.bat :app:assemblePlaystoreRelease -PpattngVersion="2.4.7-P83" --no-daemon`
- امضا: zipalign + apksigner با keystore کاربر (اطلاعات کلید: `keystore\SIGNING-KEY.txt` — محرمانه).

## هسته‌ها (جراحی اندروید ۷)
کتابخانه‌های `.so` داخل سورس نیستند. هسته‌های رسمی (libgojni از AAR، libaether و hev از APK رسمی) با `android7plus-kit/fix_pack_p84.py` جراحی می‌شوند: تبدیل RELR کدگذاری‌شده به REL/RELA کلاسیک + شیم `libcompat.so` (`android_get_device_api_level` + `getrandom`) + انتقال dynstr/جداول به PT_LOAD جدید (گذشته از BSS). خروجی: کتابخانه‌های سازگار اندروید ۷/۹ در `app/libs/<abi>/`.

## آپدیت درون‌برنامه‌ای
اپ از همین ریپو آپدیت می‌شود: release با تگ مثل `v2.4.7-P83` و asset با نام `PattNG_2.4.7-P83_universal.apk` .
