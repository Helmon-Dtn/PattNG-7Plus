# PattNG 2.4.5-P80 «android7plus»

این سورس = سورس رسمی PattNG تگ `2.4.5-P80` + تغییرات سازگاری «android7plus» برای اجرای بدون کرش روی اندروید ۷ به بالا.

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
- `libv2ray.aar` (نسخه 26.12.6) را در `V2rayNG/app/libs/` بگذارید — داخل سورس نیست (مثل سورس رسمی؛ CI آن را از ریلیز patterniha/AndroidLibXrayLite دانلود می‌کند). فایل‌های geoip.dat و geosite.dat هم داخل خود AAR هستند و خودکار به APK می‌آیند.
- `psiphon_servers.dat` را با `bash fetch-psiphon-servers.sh` بسازید (همان کار CI رسمی)
- دستور:
  `gradlew.bat :app:assemblePlaystoreRelease -PpattngVersion="2.4.5-P80" --no-daemon`

## هسته‌ها (جراحی اندروید ۷)
کتابخانه‌های `.so` داخل سورس نیستند. هسته‌های رسمی (libgojni از AAR، libaether و hev از APK رسمی) با `android7plus-kit/fix_pack_p80.py` جراحی می‌شوند: تبدیل RELR کدگذاری‌شده به REL/RELA کلاسیک + شیم `libcompat.so` (`android_get_device_api_level` + `getrandom`) + انتقال dynstr/جداول به PT_LOAD جدید (گذشته از BSS). خروجی: کتابخانه‌های سازگار اندروید ۷/۹ در `app/libs/<abi>/`.

## امضا
کلید امضای محلی (مسیر و رمز را محلی نگه دارید؛ در ریپو قرار ندهید):
`keystore/pattng7plus.jks` — alias: `pattng7plus` — SHA256: `9c5890ae90ad70744979e0b17470248f60b2c0d472cf4702cb20f51131d51c84`
امضای این بیلد با PattNG رسمی فرق دارد؛ روی نسخه‌های قبلی باید اول حذف و بعد نصب شود.

## آپدیت درون‌برنامه‌ای
اپ از همین ریپو آپدیت می‌شود: release با تگ مثل `2.4.5-P80` و asset با نام `PattNG_2.4.5-P80_universal.apk` .


