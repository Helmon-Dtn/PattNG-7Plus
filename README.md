# PattNG-7Plus

نسخه بازسازی‌شده‌ی [PattNG](https://github.com/patterniha/PattNG) (فورک v2rayNG) برای اجرای پایدار و بدون کرش روی **اندروید ۷ به بالا** — همه معماری‌ها (arm64، armv7، x86، x86_64).

بر پایه سورس رسمی تگ `2.4.5-P80` با تغییرات سازگاری «android7plus»:

- پشتیبانی اندروید ۷/۸ (`minSdk = 24`)
- جراحی هسته‌های نیتیو (Xray/Aether/hev) برای لینکر قدیمی اندروید + شیم `libcompat.so` (`android_get_device_api_level` + `getrandom`)
- رفع کرش هنگام گرفتن کلید WARP روی اندروید ۷
- آپدیت درون‌برنامه‌ای از همین ریپو

## دانلود

از بخش [Releases](https://github.com/Helmon-Dtn/PattNG-7Plus/releases) همین ریپو:

- گوشی: `PattNG_2.4.5-P80_universal.apk`


توجه: امضای این نسخه با نسخه‌های دیگر فرق دارد؛ اگر نسخه قبلی نصب است، اول حذف و بعد نصب کنید.



## بیلد از سورس

راهنمای کامل در [KIT-README.md](KIT-README.md): تغییرات نسبت به سورس رسمی، بیلد (JDK 21 + `libv2ray.aar`)، جراحی هسته‌ها (`android7plus-kit/`) و امضا.

## اعتبار

بر پایه [PattNG](https://github.com/patterniha/PattNG) اثر @patterniha — که خود فورکی از [v2rayNG](https://github.com/2dust/v2rayNG) است.
