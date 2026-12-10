TELEWIZJA ANDROID AUTO – WERSJA RELEASE 2.9.0
======================================
# Tryb pionowy
![Pion](img/Screenshot_20261207-143543.png)

# Tryb poziomy i Android Auto
![Poziom](img/Screenshot_20261207-143611.png)

# Tryb pełnego ekranu
![Fullscreen](img/Screenshot_20261207-143554.png)

# Pobieranie

**Najnowsza wersja: 2.11.1**

[Zobacz wszystkie wydania]
[https://gitlab.com/nycko123/Telewizja_Android_Auto/-/releases]

Projekt Android Studio (Kotlin, Jetpack Compose).
Wersja 2.11.1 podnosi minimalną wersję Androida do 8.0 (API 26), zachowując tryb Picture-in-Picture (PiP) i sesję multimedialną.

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
- minSdk = 25
- targetSdk = 35
- versionCode = 30
- versionName = 2.11.1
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

ZMIANY W WERSJI 2.11.1
-----------------------------
1. Podniesiono minimalną obsługiwaną wersję Androida z 7.1 (API 25) do
   Androida 8.0 (API 26). Aplikacja nie może być instalowana na starszych
   wersjach systemu.
2. Usunięto zbędne warunki wykonywania kodu przeznaczonego dla Androida
   starszego niż 8.0. Tryb PiP jest dostępny na każdej obsługiwanej wersji
   systemu; automatyczne wejście pozostaje dostępne od Androida 12.
3. Zwiększono versionCode do 30 i versionName do 2.11.1.

ZMIANY W WERSJI 2.11.0
-----------------------------
1. Dodano obsługę obrazu w obrazie (Picture-in-Picture) dla odtwarzania
   uruchomionego na telefonie. Na Androidzie 8–11 tryb PiP uruchamia się przy
   opuszczeniu aplikacji podczas aktywnego odtwarzania; na Androidzie 12 i
   nowszym system może przełączyć aktywne wideo do PiP automatycznie.
2. W oknie PiP pozostaje obraz wideo, a lista kanałów i pozostałe elementy
   interfejsu są ukrywane. Odtwarzanie korzysta z tego samego współdzielonego
   odtwarzacza Media3.
3. Włączono deklarację obsługi PiP i możliwość zmiany rozmiaru aktywności.

ZMIANY W WERSJI 2.10.0
----------------------
1. Główny odtwarzacz telefonu korzysta teraz z tego samego ExoPlayera co
   sesja multimedialna Media3 i Android Auto.
2. Uruchomienie kanału z telefonu aktywuje TvMediaLibraryService, dzięki czemu
   Media3 może publikować systemowe powiadomienie sterowania multimediami.
3. Powiadomienie otrzymuje tytuł kanału i nazwę kategorii; udostępnia
   systemowe polecenia odtwarzania, pauzy oraz przełączania kanałów.
4. Dotknięcie powiadomienia prowadzi do głównego ekranu aplikacji.
5. Zatrzymanie odtwarzania usuwa aktywną pozycję z sesji multimedialnej.

ZMIANY W WERSJI 2.9.1
---------------------
1. Kopia zapasowa obejmuje teraz ustawienia automatycznego sprawdzania
   aktualizacji, automatycznego pobierania APK i automatycznego otwierania
   instalatora systemowego. Podczas importu wartości te są przywracane.
2. Zachowano zgodność ze starszymi kopiami JSON. Jeśli kopia nie zawiera
   obiektu `updateSettings`, bieżące ustawienia aktualizacji pozostają bez zmian.
3. Pole `appVersion` w eksporcie jest pobierane z rzeczywistej wersji
   zainstalowanej aplikacji. Wprowadzono wersję formatu kopii 3; import nadal
   obsługuje formaty 1 i 2.

ZMIANY W WERSJI 2.9.0
---------------------
1. Automatyczny wybór Ulubionych:
   Po wczytaniu playlisty aplikacja sprawdza, czy zapisane ulubione
   zawierają przynajmniej jeden kanał z aktualnej listy. Jeśli tak,
   uruchamia widok w kategorii „★ Ulubione”. Jeśli nie, zachowuje
   dotychczasową kategorię „Wszystkie”. Zapisane ulubione i ich kolejność
   nie są modyfikowane.

2. Wybór kategorii i układ:
   W układzie poziomym pozostają dwie kolumny: lista kanałów po lewej
   i powiększony odtwarzacz po prawej. Nad odtwarzaczem znajduje się
   rozwijany wybór kategorii obok menu ustawień.
   W układzie pionowym wybór kategorii znajduje się w górnym położeniu,
   wcześniej zajmowanym przez przycisk „Wczytaj M3U”. Menu „Ustawienia”
   znajduje się poniżej, w miejscu wcześniejszego wyboru kategorii.
   Polecenie „Wczytaj M3U” przeniesiono do menu „Ustawienia”.
   Filtrowanie listy kanałów nadal zależy od wybranej kategorii.
   Przycisk wyboru kategorii korzysta ze stylu Material 3 Button, tak jak
   wcześniejszy przycisk „Wczytaj M3U”, dzięki czemu respektuje kolory
   bieżącego motywu systemowego (w tym dynamiczne kolory Material You).

3. Kolory Material You:
   Na Androidzie 12 (API 31) i nowszym aplikacja korzysta z dynamicznych
   kolorów systemowych pochodzących z tapety. Motyw jasny lub ciemny
   podąża za ustawieniem systemu. Na Androidzie 7.1–11 używana jest
   zapasowa paleta aplikacji dopasowana do jasnego/ciemnego motywu.
   Kolory interfejsu nie zmieniają obrazu odtwarzanego filmu.

4. Powrót do obrazu po zakończeniu jazdy:
   Aplikacja obserwuje cykl życia sesji samochodowej oraz utratę i ponowne
   udostępnienie powierzchni obrazu. Po powrocie sesji i udostępnieniu
   powierzchni ponownie podpina ją do działającego odtwarzacza. Nie przeładowuje kanału ani
   nie zatrzymuje strumienia audio. Na liście kanałów dodano również
   polecenie „Wróć do obrazu”, jeśli odtwarzanie kanału jest aktywne.

   Ograniczenie platformy: aplikacja nie wymusza uruchomienia aktywności
   z tła ani nie omija ograniczeń Androida/Android Auto. O automatycznym
   udostępnieniu powierzchni decyduje gospodarz samochodowy. Jeśli nie
   przywróci jej automatycznie, użytkownik może wybrać „Wróć do obrazu”.


5. Aktualizacje aplikacji:
   W menu „Ustawienia” dodano sekcję „Aktualizacje aplikacji”. Aplikacja może
   sprawdzać najnowsze wydanie przy uruchomieniu, pobierać jego APK oraz
   automatycznie otwierać instalator systemowy. Dostępne są również ręczne
   polecenia sprawdzenia, pobrania i instalacji. Ustawienia automatyzacji są
   zapisywane lokalnie. Automatyczne działanie odbywa się podczas uruchomienia
   aplikacji; nie jest to cykliczna usługa działająca stale w tle.
   Automatyczne pobieranie wymaga połączenia bez limitu danych (zwykle Wi-Fi);
   pobieranie ręczne może korzystać także z sieci komórkowej.

   Źródłem informacji o wydaniu jest publiczne API GitLab projektu
   `nycko123/Telewizja_Android_Auto` (ID projektu 89985281). 

   Android zawsze wymaga zatwierdzenia instalacji przez użytkownika. Przy
   pierwszej instalacji z tego źródła może być również konieczne zezwolenie
   aplikacji na instalowanie nieznanych aplikacji w ustawieniach systemu.
   Aplikacja nie omija tych zabezpieczeń. Aktualizacja musi być podpisana
   tym samym kluczem co poprzednia wersja i mieć wyższy `versionCode`.
   Pobierany plik jest sprawdzany pod kątem poprawności kontenera APK;
   nie jest obecnie porównywany z sumą SHA-256 publikowaną osobno przez GitLab.

OBSŁUGA MULTIMEDIÓW
-------------------
Wersja 2.10.0 współdzieli jeden obiekt ExoPlayer pomiędzy głównym
interfejsem telefonu, TvCarAppService oraz TvMediaLibraryService. Odtwarzanie
rozpoczęte na telefonie uruchamia usługę sesji Media3. System może dzięki temu
wyświetlać powiadomienie multimedialne na ekranie blokady i w panelu
powiadomień, z nazwą kanału, kategorią oraz standardowymi przyciskami
sterowania (odtwarzanie/pauza, poprzedni i następny kanał). Dotknięcie
powiadomienia otwiera aplikację. Zatrzymanie odtwarzania czyści bieżącą
pozycję sesji. Wyświetlanie powiadomienia zależy również od ustawień
powiadomień i ograniczeń usług działających na pierwszym planie w Androidzie.

OBSŁUGA PICTURE-IN-PICTURE (PIP)
--------------------------------
Tryb PiP jest dostępny od Androida 8.0 (API 26). Wymaga aktywnego
odtwarzania kanału. Na Androidzie 8.0–11.0 wejście do PiP następuje po
opuszczeniu aplikacji przez użytkownika. Na Androidzie 12 i nowszym system
może automatycznie przełączyć odtwarzanie do PiP podczas gestu przejścia
do ekranu głównego. W oknie PiP prezentowany jest sam obraz wideo; po
powrocie do aplikacji przywracany jest pełny interfejs. Na Androidzie 7.1
(API 25) tryb PiP nie jest dostępny.
