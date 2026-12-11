<div align="center">
  <img src="docs/assets/logo.png" alt="Cineo Logo" width="140" />
  <h1>Cineo</h1>
  <p><strong>Lekka, szybka aplikacja streamingowa dla Android TV i Google TV</strong></p>

  <p>
    <a href="https://github.com/damiansiema/cineo-tv/releases/latest">
      <img src="https://img.shields.io/github/v/release/damiansiema/cineo-tv?style=for-the-badge&color=E50914&label=Wersja" alt="Latest Release" />
    </a>
    <a href="https://github.com/damiansiema/cineo-tv/releases">
      <img src="https://img.shields.io/github/downloads/damiansiema/cineo-tv/total?style=for-the-badge&color=2EA043&label=Pobrania" alt="Downloads" />
    </a>
    <img src="https://img.shields.io/badge/Android%20TV-3DDC84?style=for-the-badge&logo=android&logoColor=black" alt="Android TV" />
    <img src="https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  </p>

  <p>
    <a href="https://suppi.pl/cineo">
      <img src="https://img.shields.io/badge/%E2%98%95%20Wesprzyj%20projekt-na%20Suppi-FF6A00?style=for-the-badge&labelColor=E03E00" alt="Wesprzyj projekt na Suppi" height="38" />
    </a>
  </p>
</div>

Odtwarzacz wideo na **Android TV** w Kotlinie i Jetpack Compose for TV. Źródła obrazu dostarczają zewnętrzne
**wtyczki w Pythonie** (Chaquopy), które instalujesz z własnych repozytoriów - aplikacja nie zawiera żadnych
wbudowanych. Interfejs po polsku.

---

## ✨ Główne funkcje

* **Interfejs pod pilota (D-pad):** Jetpack Compose z przewidywalnym fokusem, przyrostowym ładowaniem ekranu głównego i równymi oknami przewijania bez uciętych kafelków.
* **Katalog TMDb:** filmy, seriale, wyszukiwarka, filtry (sortowanie, lata, ocena), zwiastuny, obsada, podobne tytuły, oznaczenia **Wkrótce** oraz daty premier (z wyróżnieniem nadchodzących odcinków). **Moja lista** zapisuje tytuły ze szczegółów.
* **Odtwarzacz Media3 (ExoPlayer):** własna nakładka pod pilota, strumienie HLS, napisy (w tym automatyczne polskie dla źródeł ENG), czytelne oznaczenia ścieżek audio (m.in. **Lektor AI**, Lektor, Dubbing, ENG) i odliczanie do następnego odcinka.
* **Kontynuuj oglądanie:** pozycja wznowienia zapisywana lokalnie, po obejrzanym odcinku karta przechodzi na następny, po filmie pojawia się jego kontynuacja. Ten sam rząd trafia do „Play Next” na ekranie głównym TV.
* **Z myślą o słabszym sprzęcie:** leniwy start środowiska wtyczek, dyskowy cache TMDb i odchudzony APK (~39 MB, tylko ARMv7 + ARM64). Zaprojektowane z myślą o urządzeniach z 1 GB RAM (np. Mi TV Stick), choć głównie testowane na emulatorze.
* **Konto Cineo (opcjonalne):** zakładka **Ustawienia** z listą dostawców i suwakami zsynchronizowanymi z kontem na stronie w obie strony; logowanie kodem QR na TV albo przez stronę na telefonie, klucz **TorBox** przekazywany ze strony na telewizor (TorBox działa też lokalnie, bez konta).
* **Źródła w kategoriach:** zakładki **Cineo** i **TorBox** na liście źródeł, autoplay następnego odcinka w obrębie wybranej kategorii.
* **Auto-aktualizacje:** wbudowane sprawdzanie i instalacja nowych wersji z GitHub Releases.

---

## 📸 Zrzuty ekranu

<div align="center">
  <table>
    <tr>
      <td align="center"><strong>Ekran główny</strong></td>
      <td align="center"><strong>Szczegóły serialu i odcinki</strong></td>
    </tr>
    <tr>
      <td><img src="docs/screenshots/home.png" alt="Ekran główny" width="420" /></td>
      <td><img src="docs/screenshots/details.png" alt="Szczegóły serialu" width="420" /></td>
    </tr>
  </table>
</div>

---

## 📥 Instalacja na Android TV / Google TV

Najprościej przez aplikację **Downloader** (AFTVnews) ze Sklepu Play.

1. Zainstaluj **Downloader** na telewizorze.
2. Zezwól Downloaderowi na instalację z nieznanych źródeł: **Ustawienia → Aplikacje → Bezpieczeństwo i ograniczenia →
   Nieznane źródła** (na części telewizorów: **Ustawienia → Prywatność → Instaluj nieznane aplikacje**).
3. Uruchom Downloader i w polu adresu wpisz kod: `3024684`, potem **Go**.
   Zamiast kodu możesz wpisać bezpośredni adres pliku APK z zakładki [**Releases**](https://github.com/damiansiema/cineo-tv/releases/latest).
4. Po pobraniu wybierz **Zainstaluj**, a potem **Otwórz**.

Kolejne wersje aplikacja zaoferuje sama (sprawdza GitHub Releases przy starcie). Wersja 1.0-beta była podpisana
innym kluczem - jeśli masz ją zainstalowaną, odinstaluj ją przed instalacją nowszej.

---

## 🛠️ Technologie

| Warstwa | Rozwiązanie |
| :--- | :--- |
| **UI** | Kotlin, Jetpack Compose for TV |
| **Odtwarzacz** | AndroidX Media3 (ExoPlayer) |
| **Sieć i obrazy** | OkHttp (dyskowy cache TMDb), Coil 3 |
| **Wtyczki** | Chaquopy (Python 3.11 uruchamiany leniwie) |

---

## Repozytoria wtyczek

W zakładce **Ustawienia** (lista dostawców) albo na stronie konta Cineo wpisz adres repozytorium albo samą domenę: `example.com` zamieni się na
`https://example.com/repo.json`. Działa też bezpośredni link do pojedynczego pliku `.py`.

> Wtyczka to dowolny kod Pythona uruchamiany na Twoim urządzeniu. Instaluj wyłącznie ze źródeł, którym ufasz.

### Format `repo.json`

```json
{
  "name": "Moje wtyczki",
  "version": 1,
  "providers": [
    {
      "id": "my_provider",
      "name": "Moja wtyczka",
      "version": 1,
      "url": "https://example.com/providers/my_provider.py",
      "sha256": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
    }
  ]
}
```

`url` może być bezwzględny albo względny wobec `repo.json`, ale zawsze musi prowadzić do `https://` (zwykłe `http://`
jest odrzucane, bo w sieci można by podmienić kod wtyczki). Opcjonalne pola wpisu:

- `version` (liczba) - **Aktualizuj** pobiera plik ponownie tylko wtedy, gdy wersja się zmieniła,
- `sha256` (hex) - suma kontrolna pliku; jeśli pobrany plik się nie zgadza, nie zostanie zainstalowany.
  Policzysz ją poleceniem `sha256sum my_provider.py`.

Plik o tej samej nazwie zainstalowany już z innego repozytorium nie zostanie nadpisany. Nazwa pliku musi pasować do
`[A-Za-z0-9][A-Za-z0-9_.-]*.py`, maksymalny rozmiar to 512 KB. Każdy plik jest przed zapisem sprawdzany składniowo
(tylko `compile()`, kod nie jest wykonywany). **Aktualizuj** pobiera ponownie wszystkie zapisane repozytoria
i nadpisuje pliki.

### Kontrakt wtyczki (`providers/base_provider.py`)

Wtyczka to moduł Pythona z klasą `Provider(BaseProvider)` albo funkcją `search(...)`:

```python
from providers.base_provider import BaseProvider, make_source

class Provider(BaseProvider):
    def search(self, tmdb_id, imdb_id, title, original_title, year, media_type,
               season=None, episode=None):          # season/episode opcjonalne (media_type == "tv")
        return [make_source(
            title="Przykład", url="https://example.com/video.m3u8",
            quality="1080p", language="PL", host="example.com", provider="my_provider",
            headers={},                              # nagłówki HTTP dla odtwarzacza
        )]

    def resolve(self, source):                       # opcjonalny 2. krok, gdy needs_resolve=True
        return source
```

- Każde źródło ma pola `title, url, quality, language, host, provider, headers` oraz opcjonalne
  `needs_resolve` / `resolve_data` (wtyczki dwuetapowe).
- Wtyczki działają równolegle ze wspólnym limitem 10 s; awaria jednej nie psuje pozostałych. Każde wywołanie
  `requests` bez podanego `timeout` dostaje domyślnie 8 s, żeby zawieszona wtyczka nie blokowała wątku w nieskończoność.
- `season` i `episode` trafiają do `search()` tylko wtedy, gdy wtyczka je deklaruje.
- Wtyczka wymagająca logowania odczytuje atrybut modułu `CREDENTIALS` - słownik `{"login": ..., "password": ...}`
  zawierający **tylko jej własne** dane (pusty, gdy nic nie zapisano). Wtedy w zakładce Ustawienia pojawia się dla niej
  przycisk ustawień. Starszy atrybut `CREDENTIALS_FILE` (ścieżka do wspólnego pliku) nadal działa. Dane logowania leżą
  lokalnie, jawnym tekstem, i nie trafiają do kopii zapasowej Androida.

## Struktura projektu

```
app/src/main/java/com/tvplayer/poc/   interfejs Compose, klient TMDb, odtwarzacz, menedżer wtyczek
app/src/main/python/                  runner.py (jedyny punkt wejścia), providers/base_provider.py (kontrakt)
tests/                                testy runner.py (bez Androida): python3.11 -m pytest tests
app/src/test/                         testy JVM parsowania TMDb (bez urządzenia): ./gradlew :app:testDebugUnitTest
```

Pakiet i `applicationId` to `com.tvplayer.poc` (bez zmian, dla zgodności aktualizacji).

## Zastrzeżenie

Cineo jest odtwarzaczem i hostem wtyczek. Nie dostarcza, nie hostuje ani nie poleca żadnych treści; za zainstalowane
wtyczki i zgodność z obowiązującym prawem odpowiadasz samodzielnie.

<details>
<summary><strong>Dla programistów: budowanie ze źródeł</strong></summary>

Wymagania: Android SDK (compileSdk 37), JDK 17+ oraz lokalny **Python 3.11** (potrzebny krokowi budowania Chaquopy).

1. Utwórz `local.properties` obok `settings.gradle.kts`:
   ```properties
   sdk.dir=/ścieżka/do/Android/Sdk
   TMDB_TOKEN=<twój "API Read Access Token" z TMDb>
   ```
   Darmowy token wygenerujesz na <https://www.themoviedb.org/settings/api>. Trafia do `BuildConfig.TMDB_TOKEN`;
   `local.properties` jest w `.gitignore` - nigdy go nie commituj.
2. Wskaż Gradle interpreter Pythona 3.11 (jednorazowo, w `~/.gradle/gradle.properties`):
   ```properties
   buildPython=/ścieżka/do/python3.11
   ```
3. Zbuduj i zainstaluj:
   ```bash
   ./gradlew assembleDebug          # obejmuje x86 (emulator); release: tylko armeabi-v7a + arm64-v8a
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

</details>

## ☕ Wesprzyj projekt

Jeśli Cineo Ci się przydaje, możesz wesprzeć jego rozwój na [**suppi.pl/cineo**](https://suppi.pl/cineo).
