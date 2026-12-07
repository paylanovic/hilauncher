# HiLauncher

Android TV ve Google TV için kumandayla kullanılan alternatif ana ekran. Minimum Android sürümü: 8.0 (API 26).

## TV'den kurulum

1. TV'de Play Store'dan **Downloader by AFTVnews**'i yükle.
2. Downloader'a şu adresi yaz: `https://github.com/paylanovic/hilauncher/releases/download/v1.0.0/HiLauncher.apk`.
3. Kurulum izni istenirse yalnızca Downloader için izin ver, sonra **Yükle → Aç**. İşin bitince bu izni kapatabilirsin.
4. İlk denemede HiLauncher'ı normal uygulama olarak aç. Yüklemek için ADB, cihaz yöneticisi veya erişilebilirlik izni gerekmez. İsteğe bağlı gelişmiş özelliklerin izinleri ayrıdır.

Bu ilk paket test anahtarıyla imzalanmıştır. Başka imzayla hazırlanmış bir paket, bu sürümün üstüne doğrudan kurulamaz.

## Derleme

Android SDK 35 ve proje eklentisiyle uyumlu bir Gradle kurulumu gerekir. Projeyi Android Studio'da açabilir veya SDK ortamı kuruluysa proje kökünde `gradle :app:assembleRelease` çalıştırabilirsin. Gradle yapılandırması bu test sürümü için yerel debug anahtarı kullanıyor; kendi anahtarını repoya ekleme.
