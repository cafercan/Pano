# Pano

**Eski bir Android telefonu masaüstü gösterge paneline çeviren uygulama: saat, hava durumu, İstanbul Anadolu Yakası trafik yoğunluğu (±2 saat) ve sarsıntı alarmı.**

*Turns an old Android phone into an always-on desk dashboard: clock, weather, live traffic density for Istanbul's Asian side with a two-hour forecast, and a felt-shaking alarm based on the accelerometer. Traffic data: Istanbul Metropolitan Municipality (İBB) open traffic index. Weather: Open-Meteo.*

![Kotlin](https://img.shields.io/badge/Kotlin-Android-7F52FF?logo=kotlin&logoColor=white)
![minSdk](https://img.shields.io/badge/minSdk-28%20(Android%209)-blue)
![Dependencies](https://img.shields.io/badge/runtime%20dependencies-none-success)
![License](https://img.shields.io/badge/license-MIT-lightgrey)

<p align="center">
  <img src="docs/screenshot.png" width="90%" alt="Pano: saat, hava durumu, Anadolu Yakası trafik yoğunluğu ve grafik">
</p>

## Özellikler

- **Saat ve tarih:** ekranın sol yarısında, uzaktan okunacak büyüklükte. Altında İstanbul için gün doğumu ve gün batımı saatleri (cihazda hesaplanır, internet gerektirmez).
- **Döviz kurları:** TCMB'nin USD ve EUR döviz satış kurları, alt satırda küçük yazıyla. Saatte bir yoklanır; TCMB kurları iş günlerinde günde bir kez yayımlar.
- **Hava durumu:** anlık sıcaklık ve durum, günün en düşük ve en yüksek değeri, önümüzdeki 12 saatte yağış bekleniyorsa saati ve olasılığı. 15 dakikada bir güncellenir.
- **Anadolu Yakası trafiği:** anlık yoğunluk yüzdesi seviye renginde (Akıcı, Orta, Yoğun, Çok yoğun), son 15 dakikanın eğilimi, 1 ve 2 saat sonrasının tahmini. Dakikada bir güncellenir.
- **±2 saatlik grafik:** son 2 saatin ölçümü (düz çizgi) ve önümüzdeki 2 saatin tahmini (kesik çizgi). Arka planda seviye bantları bulunur.
- **Sarsıntı alarmı:** telefon 30 saniye hareketsiz kalınca ivme sensörünü dinlemeye başlar. En az 2 saniye süren bir sallantıda ekran kırmızıya döner ve alarm çalar. Olay saati ve tepe ivmesi kaydedilir.
- **Trafik ayrıntıları (yukarı kaydırınca):** 30 dakika, 1 saat ve 2 saat sonrası için Anadolu ve İstanbul geneli tahmin tablosu, seviyenin değişeceği ilk saat ("16:45 sonrası Çok yoğun"), "bu saatte" karşılaştırması (bugün, normal gün, dün, geçen hafta) ve günün zirvesiyle birlikte 00:00–24:00 grafiği. Aşağı kaydırınca bir önceki ekrana, 60 saniye dokunulmazsa ana ekrana dönülür.
- **Saatlik hava durumu (ikinci kez yukarı kaydırınca):** önümüzdeki 24 saat için simge, sıcaklık eğrisi, yağış olasılığı ve rüzgâr hızı, gece yarısında ayraç, köşede yarının özeti.
- **Şarj göstergesi:** sağ üst köşede pil yüzdesi ve şarj durumu. %30 altında turuncu, %15 altında kırmızı görünür.
- **Güneşe göre parlaklık:** doğuya bakan bir oda için ayarlandı. Gün doğumundan öğleye (doğuşla batışın ortası) kadar %40, öğleden gün batımına kadar %25, gece %10. Her geçiş bir saate yayılır.
- **Pano olarak çalışma:** tam ekran ve yatay. Ekran kapanmaz. Ana ekran uygulaması olarak ayarlanabilir, böylece telefon açılınca pano kendiliğinden gelir.
- **Hafif:** tek ekran, Canvas ile çizim, Android çerçevesi dışında çalışma zamanı kütüphanesi yok.

<p align="center">
  <img src="docs/detay.png" width="49%" alt="Trafik ayrıntıları: tahmin tablosu, bu saatte karşılaştırması ve günlük grafik">
  <img src="docs/hava.png" width="49%" alt="Saatlik hava durumu: sıcaklık eğrisi, yağış olasılığı ve rüzgâr">
</p>

## Nasıl çalışır

### Trafik verisi

İBB Ulaşım Yönetim Merkezi'nin trafik yoğunluk endeksi (0–100) kullanılır. API anahtarı gerekmez.

| Uç nokta | İçerik | Sıklık |
|---|---|---|
| `TrafficIndex_Sc1_Cont` | `{"TI":53,"TI_An":54,"TI_Av":51}`: genel, Anadolu, Avrupa | dakikada bir |
| `TrafficIndexHistory/1/5M` | son 24 saat, 5 dakikalık adım, yalnızca genel | 5 dakikada bir |
| `TrafficIndexHistory/56/15M` | son 8 hafta, 15 dakikalık adım, yalnızca genel | 6 saatte bir, cihazda saklanır |

> İsteklerde `Accept: application/json` başlığı bulunmalı, yoksa sunucu XML döndürür.

İBB yaka bazında geçmiş yayınlamaz. Uygulama Anadolu ve genel değeri dakikada bir kendisi kaydeder ve son 8 günü tutar (en fazla ~200 KB). Kayıt olmayan aralıklar (ilk kurulum, telefonun kapalı kaldığı süre), genel endeksin o anki Anadolu payıyla çarpılmasıyla doldurulur. Bu aralıklar grafikte soluk çizilir.

### Tahmin

1. **Normal profil:** son 8 haftada aynı gün ve aynı 15 dakikalık dilimin ortancası. Ortanca kullanıldığı için tatil ya da tek seferlik bir kaza profili bozmaz.
2. **Bugünkü sapma:** şu anki değer ile normal arasındaki fark.
3. **Tahmin** = gelecek dilimin normali + sapma × e<sup>−dakika/90</sup>. Sapma yaklaşık 1,5 saatte söner.
4. **Anadolu:** genel tahmin, Anadolu'nun o anki payıyla çarpılır (0,5–1,5 kat arasında sınırlanır).

Ayrıntı ekranındaki "normal gün" ve kendi kaydı bulunmayan karşılaştırmalar (≈ işaretli), genel endeksin Anadolu'nun tipik payıyla çarpılmasıyla hesaplanır. Tipik pay, kayıtlardaki Anadolu/genel oranlarının ortancasıdır. Dün ve geçen hafta karşılaştırmaları, kurulumdan sırasıyla 1 ve 7 gün sonra kendi kayıtlarından gelmeye başlar.

Seviyeler: 30 altı Akıcı, 30–49 Orta, 50–69 Yoğun, 70 ve üstü Çok yoğun.

### Hava durumu

[Open-Meteo](https://open-meteo.com/) tahmin API'si kullanılır, anahtar gerekmez. Tek istekte anlık değerler, saatlik tahmin (sıcaklık, hava kodu, yağış olasılığı, rüzgâr, gündüz/gece) ve iki günlük özet alınır. Konum `Weather.kt` içindeki `WEATHER_URL` adresinde enlem ve boylam olarak yazılıdır (varsayılan: Ataşehir, İstanbul). Başka bir konum için bu iki değeri değiştirmek yeterlidir.

### Sarsıntı algılama

`Quake.kt`, Android'e bağımlı olmayan ve birim testleriyle sınanan bir durum makinesidir.

- **Kurulma:** yer çekimi yönü 3° içinde sabit kalır ve titreşim düşükse (1 saniyelik ortalama < 0,3 m/s²), 30 saniye sonra dinleme başlar.
- **Kaldırılma:** yer çekimi yönü 8°'den fazla değişirse dinleme durur. Sarsıntı telefonu sallar ama yatırmaz. Elle kaldırmak ise yönünü değiştirir.
- **Tetikleme:** yer çekimi çıkarılmış ivmenin 1 saniyelik ortalaması (STA), uzun dönem ortalamasının (LTA, 30 sn) 4 katını ve 0,1 m/s²'yi aşmalı. Bu durum en az 2 saniye sürmeli (0,3 saniyeye kadar kısa düşüşler hoş görülür). Masaya tek bir vuruş 1 saniyelik pencereyi en fazla 1 saniye yükselttiği için alarm vermez.
- **Dokunma:** ekrana dokunulunca 3 saniye boyunca algılama yapılmaz.
- **Alarm:** ekran kırmızı yanıp söner. Alarm sesi açıksa ses en yüksek düzeyde çalar. Dokununca ya da 60 saniye sonra susar. Telefon yeniden 30 saniye hareketsiz kalınca dinleme tekrar başlar. Olaylar uygulama klasöründeki `quakes.csv` dosyasına yazılır.

## Kurulum

### Hazır APK

[Releases](https://github.com/cafercan/Pano/releases/latest) sayfasından `Pano-v<sürüm>.apk` dosyasını indirip telefona kurun (Ayarlar'da "bilinmeyen kaynaklardan yükleme" izni gerekir) ya da bilgisayardan:

```bash
adb install Pano-v0.1.0.apk
```

`SHA256SUMS.txt` ile dosyanın bütünlüğünü doğrulayabilirsiniz: `sha256sum -c SHA256SUMS.txt`. Ardından aşağıdaki "Telefonu pano olarak hazırlamak" adımlarını uygulayın.

### Gereksinimler

- Android 9 (API 28) veya üstü bir telefon, sürekli şarjda.
- Derlemek için: JDK 17, Android SDK (compileSdk 36, build-tools 36.1.0), Gradle 9.7.1, `adb`.

Denenen cihaz: Huawei Y5 2019 (AMN-LX9, Android 9, EMUI 9.1, 2 GB RAM, 1520×720).

### Derleme

```bash
git clone https://github.com/cafercan/Pano.git
cd Pano
bash build.sh          # birim testleri + debug APK + USB ile bağlı telefona kurulum
bash build.sh test     # yalnızca birim testleri
```

Release derlemesi `~/.config/pano/keystore.properties` dosyası varsa (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) o anahtarla imzalanır, yoksa hata ayıklama anahtarı kullanılır. Anahtar depoya konmaz.

`build.sh`, SDK yolunu `ANDROID_HOME` (varsayılan `~/Android/Sdk`), Gradle komutunu `GRADLE` (varsayılan PATH üzerindeki `gradle`) ortam değişkeninden okur. Bu değerler, depoya eklenmeyen bir `env.local` dosyasına da yazılabilir.

### Telefonu pano olarak hazırlamak

Telefonda **Geliştirici seçenekleri > USB hata ayıklama** açık olmalı. Bu seçenekler Ayarlar > Telefon hakkında > Yapım numarasına 7 kez dokunarak açılır.

```bash
bash scripts/telefon-ayarla.sh
```

Betik dört ayar yapar:

- Pano'yu varsayılan ana ekran yapar.
- Şarjdayken ekranın kapanmasını engeller.
- Kaydırmalı kilit ekranını kapatır.
- Pano'yu pil iyileştirmesinin dışında tutar.

Eski ana ekrana dönmek için telefonda **Ayarlar > Uygulamalar > Varsayılan uygulamalar > Ana ekran** yolunu izleyin.

**İsteğe bağlı: önceden yüklü uygulamaları kaldırmak.** Kaldırma root gerektirmez ve yalnızca geçerli kullanıcı için yapılır. Uygulamalar sistemde kalır, istendiğinde geri getirilebilir.

```bash
bash scripts/kaldir.sh                 # scripts/huawei-y5-2019.txt listesindekileri kaldırır
bash scripts/geri-yukle.sh             # hepsini geri getirir
bash scripts/geri-yukle.sh com.android.chrome   # yalnızca birini geri getirir
```

Liste Huawei Y5 2019 için hazırlandı. Başka bir telefonda kullanmadan önce gözden geçirin. Launcher, Ayarlar, klavye, WebView ve Google Play Hizmetleri listede yoktur ve kaldırılmamalıdır.

### Ayarlar

Sağ alttaki ⚙ simgesi ayarları açar:

- **Sarsıntı algılama:** açık veya kapalı.
- **Alarm sesi:** kapalıyken alarm yalnızca ekranda görünür.

Seçimler kalıcı olarak saklanır.

## Geliştirme

```
app/src/main/kotlin/com/cafercan/pano/
├── Traffic.kt       İBB uç noktaları, ayrıştırma, seviyeler, eğilim
├── Model.kt         normal profil, Anadolu tahmini, geçmişin birleştirilmesi
├── Weather.kt       Open-Meteo isteği ve ayrıştırma, WMO kodları
├── Quake.kt         sarsıntı algılayıcı (durum makinesi)
├── Sun.kt           gün doğumu/batımı (NOAA denklemleri) ve parlaklık eğrisi
├── Rates.kt         TCMB kurlarının ayrıştırılması
├── Repo.kt          ağ ve dosya işleri, tek iş parçacığı
├── PanoView.kt      ana ekranın çizimi
├── DetailView.kt    trafik ayrıntıları ekranının çizimi
├── WeatherView.kt   saatlik hava durumu ekranının çizimi
└── MainActivity.kt  tam ekran, kaydırma, sensör, alarm, ayarlar, pil durumu, gece parlaklığı
```

`Traffic.kt`, `Model.kt`, `Weather.kt`, `Quake.kt`, `Sun.kt` ve `Rates.kt` Android API'si kullanmaz ve JVM birim testleriyle sınanır (`app/src/test`). Sarsıntı testleri, sentetik ivme sinyalleriyle şu durumları dener: sürekli sallantı, masaya vuruş, telefonu kaldırma, ekrana dokunma ve alarmdan sonra yeniden kurulma.

Sensör durumu ve gürültü seviyesi logcat'te izlenebilir:

```bash
adb logcat -s Pano
```

## Sınırlamalar

- **Sarsıntı alarmı bir deprem erken uyarı sistemi değildir.** Telefon sensörü ancak hissedilir şiddetteki sarsıntıyı ayırt edebilir. Masaya çarpmak, ağır bir cismi masaya bırakmak ya da masanın sallanması yanlış alarm verebilir. Hafif depremler kaçırılabilir. Can güvenliği için resmî uyarı sistemlerine ve AFAD'ın yönlendirmelerine güvenin. Android'in Google Play Hizmetleri üzerinden çalışan deprem uyarıları bu uygulamadan bağımsız olarak açık tutulabilir.
- Yaka bazında geçmiş ve tahmin, uygulamanın kendi kayıtlarına ve genel endeksteki paya dayanır. İBB'nin resmî yaka geçmişi değildir.
- Endeks şehir geneli bir göstergedir. Tek bir yol ya da köprü hakkında bilgi vermez.
- Tahmin modeli kaza, yol çalışması ya da hava olaylarını önceden bilemez. Bunların etkisini ancak ölçüme yansıdıktan sonra hesaba katar.

## Veri kaynakları

- **Trafik:** İstanbul Büyükşehir Belediyesi Ulaşım Yönetim Merkezi trafik yoğunluk endeksi, herkese açık servisten olduğu gibi alınır.
- **Döviz kurları:** Türkiye Cumhuriyet Merkez Bankası gösterge niteliğindeki kurlar (`today.xml`). Bilgi amaçlıdır, alım satımda kullanılmamalıdır.
- **Hava durumu:** [Open-Meteo.com](https://open-meteo.com/) tarafından sağlanan veriler, [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) lisansıyla. Open-Meteo'nun ücretsiz API'si ticari olmayan kullanım içindir. Ticari kullanım için [Open-Meteo koşullarına](https://open-meteo.com/en/terms) bakın.

Uygulama veri kaynaklarını ekranın alt satırında belirtir (kurların yanında "TCMB").

## Feragatname

Bu proje bağımsız ve kişisel bir çalışmadır. İstanbul Büyükşehir Belediyesi, Türkiye Cumhuriyet Merkez Bankası, Open-Meteo, AFAD ya da Huawei ile bağlantılı değildir ve bu kurumlar tarafından onaylanmamıştır. Ürün ve kurum adları yalnızca tanımlama amacıyla kullanılmıştır. Verilerin doğruluğu ve sürekliliği garanti edilmez. Uygulama yalnızca bilgilendirme amaçlıdır ve lisansta belirtildiği gibi hiçbir garanti verilmeden sunulur.

## Lisans

[MIT](LICENSE)
