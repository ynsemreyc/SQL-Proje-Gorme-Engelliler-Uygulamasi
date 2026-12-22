# SQL Proje — Görme Engelliler İçin Uygulama (RojinYol)

Görme engelli öğrenciler için **Muş Alparslan Üniversitesi Külliyesi'nin gerçek harita koordinatlarıyla** çalışan, haritanın/GPS'in çekmediği kapalı koridorlarda ise pusula ve adım sayar ile yönlendirme sunan **modüler** Android erişilebilirlik uygulaması (`com.rojinyol.erisim`).

## İndir (Hazır APK Release)

Telefona doğrudan kurulabilir imzalı APK sürümünü **[Releases](https://github.com/ynsemreyc/SQL-Proje-Gorme-Engelliler-Uygulamasi/releases)** bölümünden indirebilirsiniz.

## Temel Özellikler

- **Gerçek Kampüs Haritası & Uzaklık Bazlı Sesli Rehber (`🗺️ Harita` & `🧭 Rehber`)**: `harita.alparslan.edu.tr` resmi koordinatlarından alınan 29 kampüs noktası (fakülteler, kütüphane, yemekhane, yurt, çarşı merkezi, ring durağı) ve Eğitim Fakültesi iç mekanları. Yürüyüş sırasında gerçek mesafeye göre (`120 m`, `50 m`, `20 m`, `varış`) otomatik sesli bilgilendirme yapar.
- **Modüler Mimari (`🧩 Modül & Ayar`)**: Tek bir kuruma bağlı değildir; başka üniversiteler, hastaneler veya şehir içi bölgeler bağımsız `.json` modül paketi olarak üretilip paylaşılabilir.
- **Topluluk Geri Bildirim & Otomatik Sesli Engel Uyarısı (`📢 Bildirim`)**: Yolda bırakılmış eşya, yol yapımı/kazı veya arızalı asansör bildirildiğinde rota motoru kapalı yolları otomatik olarak pas geçer ve o bölgeye yaklaşan her görme engelli kullanıcıya yarıçap bazlı sesli uyarı verir.
- **Sınav & Ders Notları Paylaşımı + PDF/Word/TXT Sesli Okuyucu (`📚 Notlar`)**: Sınıf arkadaşlarının yüklediği `.pdf`, `.docx` veya `.txt` ders notlarından metni çıkarır ve bölüm bölüm kesintisiz sesli okur.
- **Günlük Yaşam Yardımcıları (`📡 Yardım`)**: 360° saat yönü çevre radarı, ortam ışık sensörü (*"Oda ışığı açık mı?"*), acil konum paylaşımı (SOS) ve favori konum kısayolları.

## Android Studio veya Komut Satırından Derleme

1. Bu depoyu klonlayın ve **Android Studio** ile açın (`File -> Open`).
2. Komut satırından APK üretmek için:
   ```bash
   ./gradlew assembleDebug
   ```
   *(Windows için `gradlew.bat assembleDebug`)*
