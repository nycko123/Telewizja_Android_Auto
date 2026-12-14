TELEWIZJA ANDROID AUTO – WERSJA RELEASE 2.16.0
======================================
# Tryb pionowy
[![Tryb pionowy — pełny zrzut](img/thumbs/Screenshot_20261207-143543.png)](img/Screenshot_20261207-143543.png)

# Tryb poziomy i Android Auto
[![Tryb poziomy i Android Auto — pełny zrzut](img/thumbs/Screenshot_20261207-143611.png)](img/Screenshot_20261207-143611.png)

# Tryb pełnego ekranu
[![Tryb pełnego ekranu — pełny zrzut](img/thumbs/Screenshot_20261207-143554.png)](img/Screenshot_20261207-143554.png)

# Pobieranie

**Najnowsza wersja: 2.16.0**

[Zobacz wszystkie wydania](https://gitlab.com/nycko123/Telewizja_Android_Auto/-/releases)

Projekt Android Studio (Kotlin, Jetpack Compose).

## Zmiany w wersji 2.16.0

Poprawka inicjalizacji i obsługi dźwięku:

- Jawnie skonfigurowano atrybuty audio odtwarzacza ExoPlayer (`USAGE_MEDIA`, `AUDIO_CONTENT_TYPE_MOVIE`).
- Włączono automatyczne żądanie dostępu do toru audio (Audio Focus) przed rozpoczęciem odtwarzania.

## Zmiany w wersji 2.15.1

Aktualizacja bibliotek i poprawki stabilności:

- Zaktualizowano biblioteki Jetpack Compose (BOM 2025.02.00), Activity Compose 1.10.1 oraz Core KTX 1.16.0.
- Podniesiono wersję kodu aplikacji (`versionCode = 43`).

## Zmiany w wersji 2.15.0

Zmiany i usprawnienia w interfejsie Android Auto:

- Dodano obsługę wyboru kategorii oraz filtrowanie ulubionych kanałów („★ Ulubione”) na ekranie samochodowym.
- Dodano dedykowany ekran wyszukiwania kanałów (`SearchTemplate`) po nazwie, kategorii oraz adresie URL.
- Dodano stronicowanie list kanałów i kategorii uwzględniające limity interfejsu samochodowego (`ConstraintManager`).
- Dodano szybki powrót do aktywnego odtwarzania („Wróć do obrazu”) na górze listy kanałów w Android Auto.
- Uproszczono nawigację na ekranie odtwarzacza samochodowego (`PlayerScreen`).

## Zmiany w wersji 2.14.2

Poprawki odtwarzania i zamykania aplikacji:

- Poprawiono zamykanie aplikacji oraz zatrzymywanie odtwarzania po naciśnięciu przycisku Wstecz.
- Odtwarzacz systemowy (`TvPlaybackEngine`) oraz usługa mediów (`TvMediaLibraryService`) są jawnie zatrzymywane przy wyjściu z aplikacji, zapobiegając pozostawaniu odtwarzania w tle.

## Zmiany w wersji 2.14.1

Poprawka po aktualizacji z wersji 2.14.0:

- Po wznowieniu aplikacja odświeża stan instalacji i sprząta pobraną aktualizację, jeśli jej wersja jest już zainstalowana.
- Usuwany jest plik APK, wpis systemowego menadżera pobierania, zapisany stan pobrania i powiązane powiadomienie.
- Ekran aktualizacji nie pokazuje już pobranej wersji jako gotowej do instalacji po jej zainstalowaniu.

## Zmiany w wersji 2.14.0

Zmiany od wersji 2.13.0:

- Dodano automatyczne wznawianie odtwarzania po odzyskaniu połączenia z internetem.
- Dodano ponawianie połączenia z rosnącymi odstępami; po nieudanych próbach można wznowić je ręcznie.
- Dodano czytelne statusy odtwarzania: łączenie, buforowanie, oczekiwanie na internet, ponawianie i błąd.
- Ręczne wstrzymanie odtwarzania nie jest automatycznie cofane.

## Zmiany w wersji 2.13.0

- Dodano systemowe powiadomienie o nowej wersji, wyświetlane po automatycznym sprawdzeniu dostępności.
- Powiadomienie pokazuje opis wydania i udostępnia akcje „Pobierz” oraz „Ignoruj”.
- Pobieranie obsługuje systemowy DownloadManager; po zakończeniu pojawia się powiadomienie z akcją instalacji.
- Usprawniono ekran aktualizacji o opis wydania, postęp pobierania i status instalacji.
- Dodano obsługę zgody na powiadomienia na Androidzie 13 i nowszym.

WERSJE NARZĘDZI BUDOWANIA
-------------------------
- JDK 25 – wymagane przez gradle/gradle-daemon-jvm.properties.
- Gradle Wrapper 9.9.3.
- Android Gradle Plugin 9.5.3.
- Wtyczka Jetpack Compose Kotlin 2.5.0.
- Android SDK Platform 37.
- Android SDK Build-Tools 37.0.0 (jeśli wymagane przez instalację SDK).

KONFIGURACJA ANDROIDA
---------------------
- compileSdk = 37
- minSdk = 26
- targetSdk = 35
- versionCode = 45
- versionName = 2.16.0
- Java sourceCompatibility / targetCompatibility = 17
- Kotlin JVM target = 17

ZASTOSOWANE BIBLIOTEKI
----------------------
- Compose BOM 2025.02.00
- Activity Compose 1.10.1
- Core KTX 1.16.0
- Lifecycle Runtime KTX 2.11.1
- Media3 1.11.1
- Android Car App Library 1.7.0

KOMPILACJA W ANDROID STUDIO
---------------------------
1. Zainstaluj JDK 25 oraz Android SDK Platform 37.
2. Rozpakuj całe archiwum.
3. W Android Studio wybierz Open i wskaż katalog główny projektu.
4. Poczekaj na synchronizację Gradle.
5. Wybierz Build > Build Bundle(s) / APK(s) > Build APK(s).

Wynikowy APK:
app/build/outputs/apk/debug/app-debug.apk
