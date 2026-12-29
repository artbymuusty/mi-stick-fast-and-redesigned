# Mi Stick: hızlı ve yeniden tasarlanmış

Xiaomi TV Stick için reklamsız, sade bir ana ekran ve baştan tasarlanmış bir ayarlar ekranı. Google TV'nin ana ekranının yerine geçer. Stick güncelleme almaya devam eder, hiçbir şey silinmez, her adım geri alınabilir.

[English summary below](#english)

![Ayarlar, Ekran ve ses bölümü](gorsel/ayarlar-ekran-ve-ses.png)
![Ayarlar, Ana ekran bölümü](gorsel/ayarlar-ana-ekran.png)
![Ekran koruyucu: çevresinde saniyeleri sayan bir halka olan saat](gorsel/ekran-koruyucu-saat.png)

*Görüntüler stick'in kendisinden alındı.*

## Neler var

- **Ana ekran:** yalnızca senin uygulamaların. Öneri, reklam ve sponsorlu satır yok.
- **Düzenle:** kalem düğmesiyle uygulamaları istediğin sıraya diz.
- **Uygulama kitaplığı:** kurulu bütün uygulamalar tek ekranda. Düzenle'ye basınca yeşil tik koydukların ana ekrana gelir, çarpılılar yalnızca kitaplıkta kalır.
- **Temizle:** arka planda bekleyen uygulamaları kapatır, belleği boşaltır.
- **Ekran yansıtma:** kurulu yansıtma uygulaman için üst çubukta ayrı bir düğme.
- **Ayarlar paneli:** kumandanın ayar tuşuyla açılan küçük panel; ağ, bellek, depolama ve güncelleme tek bakışta.
- **Tüm ayarlar:** dokuz bölümlü yeni ekran. Solda bölümler, sağda o anki durum ve değiştirebileceklerin.
- **Ekran koruyucu:** siyah zeminde tek bir saat, çevresinde saniyeleri sayan 60 çizgi. Ekranda iz kalmasın diye dakikada bir yavaşça yer değiştirir. [Seçmek için bir komut](#ekran-koruyucu) gerekir.
- **Kumanda tuşları:** Netflix, YouTube ve Prime Video tuşları çalışmaya devam eder.
- **Güncelleme koruması:** bir sistem güncellemesi eski ana ekranı geri açarsa bu ana ekrana döner; bir şey bozulduysa ayarlarda kırmızı bir onarım satırı çıkar.

Ana ekranın internet izni yoktur: hiçbir şey göndermez, hiçbir şey indirmez.

## Dürüst olalım

- Geliştirilen cihaz: **Xiaomi TV Stick 4K 2. nesil (MiTV-AFMU1), Google TV 14**. Başka modellerde denenmedi.
- Ana ekran, kitaplık, ayarlar ve ekran koruyucu 30 Aralık 2026'da bu cihazda denendi. Buradaki kod, kişisel uygulama listesi dışında stick'te çalışanla aynıdır.
- Kumandanın Netflix, YouTube ve Prime Video tuşları ağ üzerinden gönderilen tuşlarla denendi; **gerçek kumandanın düğmeleriyle henüz denenmedi**.
- Ayarların bazı alt sayfaları (Wi-Fi şifresi, çözünürlük, güç menüsü gibi) Android'in kendi sayfalarıdır; onların görünümü değişmez.
- **Temizle, uygulamaları hızlandırmaz.** Bellek dolduğunda ağırlaşan cihazı rahatlatır. Kapatılan uygulama bir sonraki açılışta biraz daha geç açılır.
- Metinler Türkçe ve İngilizce tamdır. Öteki dillerde yeni ekranlar İngilizce görünür.

## Kurmadan önce oku

Bu stick'te **sıra önemli**. Google TV ana ekranı (`launcherx`) kapalı, kurulum sihirbazı (`setupwraith`) açıkken yeniden başlatmak, benzer bir Xiaomi cihazını fabrika ayarlarına döndürmüş. Bu yüzden:

1. Önce Wi-Fi kaydına bak. Ağ kurulum sihirbazına aitse, sihirbaz kapanınca Wi-Fi de gider.
2. Sonra kurulum sihirbazını kapat.
3. En son ana ekranı değiştir.

Aşağıdaki adımlar bu sırayla yazıldı. Sorumluluk sende; emin değilsen önce [cleanyourtv](https://github.com/Gathin23/cleanyourtv) belgelerini oku.

## Kurulum

Gerekenler: Mac ya da Linux bilgisayar, Python 3, JDK 17, Android SDK (platform 34, build-tools 34.0.0). Hazır APK yok; uygulamayı kendin derlersin, böylece ne kurduğunu bilirsin.

Stick'te Ayarlar > Sistem > Hakkında sayfasındaki derleme satırına yedi kez bas, sonra Geliştirici seçenekleri'nden **USB hata ayıklaması**nı aç. Bilgisayar ilk bağlandığında televizyonda çıkan izni onayla. `192.168.1.50` yerine stick'in adresini yaz.

```bash
git clone https://github.com/artbymuusty/mi-stick-fast-and-redesigned.git
cd mi-stick-fast-and-redesigned
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
export TV_HOST=192.168.1.50
```

Önce yedek al. Bu klasör `.gitignore` içindedir, bilgisayarında kalır:

```bash
mkdir -p yedek
tools/venv/bin/python -I tools/tv.py 'pm list packages' > yedek/paketler.txt
tools/venv/bin/python -I tools/tv.py 'pm list packages -d' > yedek/kapali-paketler.txt
```

Gereksizleri kapat. Listeyi önce oku, kullandığın bir şey varsa satırının başına `#` koy:

```bash
tools/disable.sh mi-stick/kapatilacaklar.txt
```

Wi-Fi kaydının kime ait olduğuna bak. Kullandığın ağın yanında `com.google.android.tungsten.setupwraith` yazıyorsa önce o ağı unutup yeniden bağlan:

```bash
tools/venv/bin/python -I tools/tv.py "dumpsys wifi" | grep -o 'cname=[^ ]*'
```

Sonra kurulum sihirbazını kapat, ana ekranı derleyip kur. `INPUT_KEY_SERVICE=1` kumandanın uygulama tuşlarını ve güncelleme korumasını açar:

```bash
tools/disable.sh mi-stick/kurulum-sihirbazi.txt
INPUT_KEY_SERVICE=1 launcher/build-and-install.sh
```

<a id="ekran-koruyucu"></a>İstersen saati ekran koruyucu yap. İlk komut şu anki ayarı gösterir; geri dönmek istersen diye bir yere yaz:

```bash
tools/venv/bin/python -I tools/tv.py 'settings get secure screensaver_components'
tools/venv/bin/python -I tools/tv.py 'settings put secure screensaver_components com.gathin.tvhome/.ClockDream'
```

**İş bitince USB hata ayıklamasını kapat** ve yetkilendirmeleri kaldır. Açık kalırsa ağındaki başka cihazlar stick'e bağlanmayı deneyebilir. Stick'i yeniden başlattıktan sonra kontrol et; `closed` demeli:

```bash
tools/venv/bin/python -I tools/adb-closed.py 192.168.1.50
```

## Geri almak

Önce Google TV ana ekranını, sonra listeleri geri aç:

```bash
tools/venv/bin/python -I tools/tv.py 'pm enable --user 0 com.google.android.apps.tv.launcherx'
tools/restore.sh mi-stick/kurulum-sihirbazi.txt
tools/restore.sh mi-stick/kapatilacaklar.txt
```

Ekran koruyucuyu değiştirdiysen onu da geri al. Kurarken gördüğün ayar `null` ise bu komut yeter; başka bir değerse `settings put` ile o değeri geri yaz:

```bash
tools/venv/bin/python -I tools/tv.py 'settings delete secure screensaver_components'
```

Kumanda tuşu yardımcısı açıkken bu ana ekran kendini öne getirir. Tamamen dönmek için stick'te Ayarlar > Erişilebilirlik'ten yardımcıyı da kapat, ya da uygulamayı kaldır.

## Kendine göre ayarla

Her şey tek dosyada: [`launcher/app/src/main/res/values/config.xml`](launcher/app/src/main/res/values/config.xml)

| Anahtar | Ne işe yarar |
|---|---|
| `dock_apps` | Ana ekranda önce gelecek uygulamalar, sırasıyla. Kurulu olmayan atlanır |
| `hidden_apps` | Ana ekranda görünmeyecek uygulamalar |
| `app_keys` | Kumandanın uygulama tuşlarının ne açacağı |
| `mirror_app` | Üst çubuktaki "Ekran yansıtma" düğmesinin açacağı uygulama |
| `speed_test_app` | Ayarlar > Ağ bölümündeki hız testinin açacağı uygulama |
| `columns` | Bir satırdaki uygulama sayısı |
| `library_excluded_apps` | Uygulama kitaplığında görünmeyecek uygulamalar |
| `clock_glow` | `true`: ekran koruyucudaki saatin arkasında yavaş bir renk parıltısı |

Öteki anahtarların tamamı [cleanyourtv belgelerinde](https://github.com/Gathin23/cleanyourtv/blob/main/themes/README.md).

## Yalnızca derlemek ve test etmek

```bash
cd launcher
./gradlew testReleaseUnitTest lintRelease assembleRelease
```

## cleanyourtv'ye göre ne değişti

Bu proje [Gathin23/cleanyourtv](https://github.com/Gathin23/cleanyourtv) üzerine kuruldu ve onsuz olmazdı. Buraya `launcher/` klasörünün tamamı ile kurulum için gereken betikler alındı; televizyon listeleri, temalar, eklentiler ve belgeler asıl depoda. Kod içindeki `docs/…` ve `#123` göndermeleri de oraya aittir.

Eklenen ya da yeniden yazılan başlıca dosyalar:

- `AllSettingsActivity`, `SettingsFocus`, `SettingsSky`: yeni ayarlar ekranı
- `QuickSettingsActivity`: küçük ayarlar paneli
- `ChoiceSheet`, `Notice`: seçim pencereleri ve bildirimler
- `AppLibraryDialog`: uygulama kitaplığı
- `MemoryCleaner`: Temizle
- `ClockScene`, `SecondsRing`: saat ekran koruyucusu ve saniye halkası
- `StockHomeWatch`, `InputKeyService`: güncelleme koruması
- `Theme.TvHome` ve `inter_*`: Inter yazı tipi

Kod, Claude'un yardımıyla yazıldı.

## Lisans

[MIT](LICENSE). Kullan, değiştir, paylaş, sat; yalnızca lisans metnini koru. Yazı tipleri ve simgelerin kaynakları: [THIRD-PARTY.md](THIRD-PARTY.md).

## English

An ad-free home screen and a redesigned settings screen for the Xiaomi TV Stick, built on [cleanyourtv](https://github.com/Gathin23/cleanyourtv). It replaces the Google TV home screen. Packages are disabled, never uninstalled, and system updates keep working. The launcher has no internet permission.

- Developed on the **Xiaomi TV Stick 4K 2nd gen (MiTV-AFMU1), Google TV 14**. Other models are untested.
- The home screen, app library, settings and clock screensaver were tried on that stick on 30 December 2026. The code here is what runs on it, apart from a personal app list.
- The remote's Netflix, YouTube and Prime Video keys were tried with key presses sent over the network, **not yet with the buttons of the real remote**.
- Some pages under Settings (Wi-Fi password, resolution, the power menu) are Android's own and keep their look.
- The screensaver is one clock inside a ring of 60 marks that counts the seconds. It has to be [selected with one command](#ekran-koruyucu).
- "Clean up" closes background apps to free memory. It does not make apps faster.
- **Order matters on this stick.** Check who owns the saved Wi-Fi network, disable the setup wizard (`setupwraith`), and only then replace the home screen. Rebooting with the Google TV home screen (`launcherx`) off and the wizard still on sent a similar Xiaomi device back to factory settings.

To install, run the commands under [Kurulum](#kurulum) in the order given. You need Python 3, JDK 17 and the Android SDK (platform 34, build-tools 34.0.0); there is no prebuilt APK. Turn USB debugging off again when you are done.

Licence: [MIT](LICENSE). Fonts and icons: [THIRD-PARTY.md](THIRD-PARTY.md).
