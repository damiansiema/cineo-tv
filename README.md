# Cineo

Minimalistyczny odtwarzacz wideo na **Android TV**, napisany w Kotlinie i Jetpack Compose for TV. Źródła obrazu
dostarczają zewnętrzne **wtyczki w Pythonie** (Chaquopy), które instalujesz z własnych repozytoriów - aplikacja
nie zawiera żadnych wbudowanych.

> Wersja Beta 1.0. Interfejs po polsku.

## Funkcje

- **Katalog TMDb** - strona główna z banerem, filmy i seriale według kategorii (doładowywane przy przewijaniu),
  filtry (sortowanie, lata, ocena), wyszukiwarka, szczegóły z sezonami i odcinkami, obsadą, podobnymi tytułami
  i zwiastunem (YouTube). **Moja lista** - tytuły zapisane ze szczegółów, osobny rząd na stronie głównej.
- **Media3 / ExoPlayer** - własna nakładka pod pilota: przewijanie, znaczniki jakości i języka, karta błędu,
  odliczanie do następnego odcinka w serialach.
- **Kontynuuj oglądanie** - pozycja wznowienia zapisywana lokalnie; po obejrzanym odcinku karta przechodzi na
  następny wyemitowany, po filmie pojawia się jego kontynuacja. Długie OK (lub Menu) na karcie: oznacz jako obejrzane
  / usuń. Ostatnio działające źródło uruchamia się samo. Ten sam rząd trafia do „Play Next” na ekranie głównym TV.
- **Repozytoria wtyczek** - dodajesz `repo.json` po adresie (albo samą domenę wpisaną pilotem), wtyczki pobierają się
  do prywatnej pamięci aplikacji, a przycisk **Aktualizuj** pobiera najnowsze wersje.
- Obsługa pilota (D-pad): pływający pasek nawigacji, przewidywalny fokus, bez ciężkich efektów GPU.

## Instalacja na Android TV

Najprościej przez aplikację **Downloader** (AFTVnews) ze Sklepu Play.

1. Zainstaluj **Downloader** ze Sklepu Play na telewizorze.
2. Zezwól Downloaderowi na instalację z nieznanych źródeł: **Ustawienia → Aplikacje → Bezpieczeństwo i ograniczenia →
   Nieznane źródła** (na części telewizorów: **Ustawienia → Prywatność → Instaluj nieznane aplikacje**) i włącz
   przełącznik przy *Downloader*.
3. Uruchom Downloader i w polu adresu wpisz kod: `3024684`, potem **Go**.
   Zamiast kodu możesz wpisać bezpośredni adres pliku APK z zakładki **Releases** tego repozytorium.
4. Po pobraniu wybierz **Zainstaluj**, a potem **Otwórz**. Plik APK możesz usunąć, gdy Downloader o to zapyta.

Aplikacja jest podpisana kluczem debug (wersja testowa), więc aktualizacje instaluj tą samą drogą, nad istniejącą.

## Repozytoria wtyczek

W zakładce **Dostawcy** wpisz adres repozytorium albo samą domenę: `example.com` zamieni się na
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
  zawierający **tylko jej własne** dane (pusty, gdy nic nie zapisano). Wtedy w zakładce Dostawcy pojawia się dla niej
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
   ./gradlew assembleRelease        # wydanie podpisane kluczem debug - tylko do testów
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

</details>
