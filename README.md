# PattNG-7Plus

> A [v2rayNG](https://github.com/2dust/v2rayNG)-based VPN client rebuilt for **Android 7+** — tuned with real, measured optimizations for old and low-end phones. Android TV ready.

[![Release](https://img.shields.io/github/v/release/Helmon-Dtn/PattNG-7Plus)](https://github.com/Helmon-Dtn/PattNG-7Plus/releases)
![Platform](https://img.shields.io/badge/platform-Android%207%2B%20%7C%20TV-green)
![Arch](https://img.shields.io/badge/ABI-arm64%20%7C%20armv7%20%7C%20x86%20%7C%20x86__64-blue)

---

## Why this fork?

Modern VPN clients are heavy — on the huge fleet of Android 7–9 phones (Galaxy J-series and similar) they lag, stutter and overheat. **PattNG-7Plus** fixes that with measured, per-frame engineering instead of guesswork:

- **~2× smoother scrolling** than the base fork — median frame **12 ms** (≈60 fps) measured on a Galaxy J7 Core under real usage
- **R8/minification enabled** with hand-written keep rules for gomobile/JNI (`go.*`, `libv2ray.*`), MMKV and Gson — smaller APKs (47 MB vs 59 MB for armv7), less memory
- **Per-frame work reduced**: rewritten list scrollbar (2 events per fling instead of ~1000), leaner list rows (no multi-pass measuring)
- **No overheating**: battery temperature stayed at ~27 °C during a sustained real-usage session (Galaxy J7 Core)

## Features

- Connection info strip: server **country · city · IP** (resolved via [ipleak.net](https://ipleak.net))
- Live ping in the status bar; real-delay test for all servers from a single tap
- **Android TV**: launcher banner + full D-pad navigation
- Everything from upstream: subscriptions, routing rules, per-app proxy, dark/light themes

## Download

Pick the APK that matches your device from [Releases](https://github.com/Helmon-Dtn/PattNG-7Plus/releases):

| File | Best for |
|---|---|
| `universal` | Any device |
| `armeabi-v7a` | Older 32-bit phones (Galaxy J7 and similar) |
| `arm64-v8a` | Modern 64-bit phones |
| `x86` / `x86_64` | Emulators |

> **Upgrading?** The signing key changed at `2.4.5-P80` — uninstall the old version first if it was installed before that release.

## Build (developers)

Full build guide (JDK 21, native core surgery, signing) lives in [KIT-README.md](KIT-README.md). Quick start:

```bash
git clone --recurse-submodules https://github.com/Helmon-Dtn/PattNG-7Plus.git
cd PattNG-7Plus/V2rayNG
./gradlew assemblePlaystoreRelease -PpattngVersion=2.4.5-P81
```

- `app/proguard-rules.pro` contains keep rules **required** by gomobile (`go.*`, `libv2ray.*`), MMKV and Gson — do not remove them if you touch the minifier.
- Sign with your own keystore via `apksigner`.

## Credits

- [v2rayNG](https://github.com/2dust/v2rayNG) by [@2dust](https://github.com/2dust) — the base project
- [PattNG](https://github.com/patterniha/PattNG) by [@patterniha](https://github.com/patterniha) — the immediate fork this project builds on
- [aether-core](https://github.com/Jamesits/aether-core), [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite), [hev-socks5-tunnel](https://github.com/hev/hev-socks5-tunnel) — the cores

## Disclaimer

This project is intended for personal privacy use. Users are responsible for complying with the laws of their region.

---

# نسخه فارسی

کلاینت VPN بر پایه‌ی [v2rayNG](https://github.com/2dust/v2rayNG) — بازسازی‌شده برای **اندروید ۷ به بالا** با بهینه‌سازی‌های واقعی و اندازه‌گیری‌شده برای گوشی‌های قدیمی و ضعیف. پشتیبانی کامل از Android TV.

### چرا این فورک؟

- اسکرول **حدود دو برابر روان‌تر** از نسخه مبنا — فریم میانه ۱۲ms (≈۶۰fps) روی Galaxy J7 Core در استفاده واقعی
- **R8 فعال** با قوانین keep دست‌نویس برای gomobile/JNI و MMKV و Gson — حجم کمتر، حافظه کمتر
- کاهش کار هر فریم: اسکرول‌بار بازنویسی‌شده، ردیف‌های سبک‌تر لیست
- **بدون گرم‌شدن** — دمای باتری در استفاده طولانی ثابت ~۲۷ درجه ماند

### ویژگی‌ها

- نوار اطلاعات اتصال: **کشور · شهر · IP** سرور (از ipleak.net)
- پینگ زنده در نوار وضعیت + تست تأخیر واقعی همه سرورها
- پشتیبانی Android TV (بنر + ناوبری با دکمه‌های جهت‌دار)
- همه امکانات نسخه اصلی: اشتراک، روتینگ، پروکسی هر-برنامه، تم روشن/تاریک

### دانلود

از بخش [Releases](https://github.com/Helmon-Dtn/PattNG-7Plus/releases) — فایل مناسب دستگاه‌تان را بردارید:

| فایل | مناسب برای |
|---|---|
| `universal` | همه دستگاه‌ها |
| `armeabi-v7a` | گوشی‌های قدیمی ۳۲ بیتی (مثل Galaxy J7) |
| `arm64-v8a` | گوشی‌های مدرن ۶۴ بیتی |
| `x86` / `x86_64` | شبیه‌سازها |

> اگر نسخه‌ای قدیمی‌تر از `2.4.5-P80` نصب دارید، اول حذفش کنید (کلید امضا عوض شده است).

### بیلد از سورس

راهنمای کامل در [KIT-README.md](KIT-README.md).

### اعتبار

بر پایه [PattNG](https://github.com/patterniha/PattNG) اثر [@patterniha](https://github.com/patterniha) — که خود فورکی از [v2rayNG](https://github.com/2dust/v2rayNG) است.
