TELEWIZJA ANDROID AUTO – WERSJA RELEASE 2.9.1
======================================
# Tryb pionowy
![Pion](img/Screenshot_20261207-143543.png)

# Tryb poziomy i Android Auto
![Poziom](img/Screenshot_20261207-143611.png)

# Tryb pełnego ekranu
![Fullscreen](img/Screenshot_20261207-143554.png)

# Pobieranie

**Najnowsza wersja: 2.9.1**

[Zobacz wszystkie wydania]
[https://gitlab.com/nycko123/Telewizja_Android_Auto/-/releases]

Projekt Android Studio (Kotlin, Jetpack Compose).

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
- versionCode = 33
- versionName = 2.11.4
- Java sourceCompatibility / targetCompatibility = 17
- Kotlin JVM target = 17

ZASTOSOWANE BIBLIOTEKI
----------------------
- Compose BOM 2024.12.01
- Activity Compose 1.10.0
- Core KTX 1.15.0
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

OBSŁUGA PICTURE-IN-PICTURE (PIP)
--------------------------------
Tryb PiP jest dostępny od Androida 8.0 (API 26). Wymaga aktywnego
odtwarzania kanału. Na Androidzie 8.0–11.0 wejście do PiP następuje po
opuszczeniu aplikacji przez użytkownika. Na Androidzie 12 i nowszym system
może automatycznie przełączyć odtwarzanie do PiP podczas gestu przejścia
do ekranu głównego. W oknie PiP prezentowany jest sam obraz wideo; po
powrocie do aplikacji przywracany jest pełny interfejs. 