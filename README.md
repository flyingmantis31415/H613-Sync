# H613 Sync v0.1.3 — wersja testowa

Natywna aplikacja Android (Android 12+), bez uprawnienia INTERNET i bez bibliotek zewnętrznych. Bez konta i chmury. Projekt Java, interfejs Android Views.

## Pierwsze uruchomienie

1. Zainstaluj podpisane APK; Android może poprosić o zgodę na instalację z tego źródła.
2. Włącz Bluetooth. Zamknij OnelapFit i rozłącz nRF Connect.
3. W aplikacji: Urządzenie → Skanuj Bluetooth → H613 → Połącz. Zezwól na dostęp do urządzeń w pobliżu. Możesz także wpisać adres Bluetooth paska.
4. Aplikacja sama uzgodni MTU i zapisze subskrypcje CC05 oraz CC06; następnie odczyta listę.
5. Pobierz trening. Najpierw testuj pojedynczy plik, później „Pobierz wszystkie”. Oryginały pozostają lokalnie.
6. W zakładce Profil uzupełnij dane. Na karcie treningu wybierz Eksport FIT i rodzaj aktywności, następnie zapisz do Pobranych; importuj do Garmin Connect przez przeglądarkę. Judo zapisuje się jako generic (nazwa pliku Judo); dyscyplinę można zmienić w Garmin Connect.
7. Opcja „Otwórz plik FIT z telefonu” pozwala sprawdzić konwersję bez połączenia z paskiem.

## Protokół i bezpieczeństwo danych
- Nadawane są wyłącznie żądania listy i odczytu pliku (oraz standardowe operacje BLE dla notyfikacji i MTU).
- Nie wysyłamy komend usuwania plików ani potwierdzenia zakończenia, którego skutek kasowania jest nieznany.
- Plik zapisywany dopiero po odebraniu wszystkich pakietów, zgodności rozmiaru i poprawnym CRC FIT. Niekompletne dane są odrzucane.
- Lista wielu plików i następujące po sobie transfery wymagają testu na fizycznym H613. Możliwe, że urządzenie oczekuje zakończenia poprzedniego transferu; w takim przypadku rozłącz i połącz ponownie.
- Funkcję nagrywania offline w pasku należy mieć wcześniej włączoną; aplikacja nie zmienia ustawień urządzenia.

## Kalorie
Szacunek całkowitej energii, nie pomiar. Dla dorosłych z zapisanym profilem: wzory Keytela z opcjonalnym VO2max i płynne przejście do spoczynkowego wydatku (Mifflin–St Jeor) przy niskim HR. Pomijane są długie przerwy w próbkach, brakujące dane nie są wymyślane. Tętno maksymalne przechowywane jako dane profilu (nie jest potrzebne we wzorze Keytela). Nie ma gwarancji zgodności z Garmin/OnelapFit ani walidacji modelu dla judo. Brak profilu oznacza pominięcie pola kalorii, nie zero.

## Kompilacja
Otwórz katalog w Android Studio (SDK 35, Gradle/AGP 8.7.3; JDK 17+), wybierz Build APK. Alternatywnie użyj build-local.sh: wymaga android.jar API 35, build-tools 35, kompilatora Eclipse ECJ oraz własnego klucza podpisu. Zmienne środowiskowe opisane w skrypcie. Klucza dołączonego APK nie ma w projekcie. APK podpisane lokalnym kluczem deweloperskim; samodzielny build podpisany innym kluczem wymaga odinstalowania wcześniejszej wersji (najpierw wyeksportuj treningi).

## Test
Kompilacja APK wykonana i podpis zweryfikowany; brak fizycznego urządzenia Android w środowisku roboczym. Test JVM tests/ProtocolTest.java sprawdza realny log pakietów, identyczność bajtów, CRC, brak pakietu, stan próbki po eksporcie oraz model kalorii. Do testu potrzebny własny log i oryginał FIT; nie dołączono prywatnych danych.

## Zmiany 0.1.1
Nowa dolna nawigacja w stylu Material 3 bez przycisków systemowych; widoczny stan BLE, pusta lista odróżniona od listy nieodczytanej, diagnostyka kopiowana do schowka. Kolejność na podstawie udanego testu nRF: usługi → notyfikacje CC05/CC06 → MTU → lista, z jednym ponowieniem odczytu. Nie zmieniono formatu transferu ani konwersji FIT.

## Zmiany 0.1.2
Usunięto ręczną edycję HRrest i HRmax w profilu. Min./śr./maks. treningu nadal są liczone z próbek oryginalnego FIT. Nie wykorzystujemy min./maks. jednego treningu jako fizjologicznych HRrest/HRmax. Model niskiej intensywności używa domyślnego progu referencyjnego, bez wymagania podania HRrest. Jeżeli plik wejściowy zawiera prawidłowe session.total_calories, wartość ta jest zachowywana i ma pierwszeństwo przed estymacją. Odczyt progów stref urządzenia nadal niezweryfikowany; nie dodano komend konfiguracyjnych ani zapisu do paska.

## Zmiany 0.1.3
- Automatycznie łączy ostatni znany H613 przy otwarciu aplikacji, jeśli Bluetooth i uprawnienia są dostępne. Nie próbuje ponownie natychmiast po ręcznym rozłączeniu. Osobne wyłączniki automatycznego łączenia i pobierania w zakładce Urządzenie.
- Po potwierdzeniu listy automatycznie kolejkuje nowe pliki. Identyfikuje je po adresie paska i nazwie zweryfikowanego pliku. W migracji wcześniejsze lokalne pliki pasujące do nazwy wynikającej z daty sesji przypisuje ostatniemu znanemu urządzeniu. Zakłada, że ten sam pasek nie używa ponownie nazwy tego samego pliku. Po pobraniu porównuje SHA-256 daty i pełnego przebiegu tętna, niezależnie od nazwy i podsumowań FIT; nie zapisuje powtórki. Różne treningi o identycznej nazwie zachowuje pod inną nazwą.
- Po transferze odczytuje standardowy BLE Battery Level, jeśli pasek go udostępnia. Brak wartości oznaczony jako „—”.
- Domyślna dyscyplina w Profilu, wykres tętna z pełnych próbek, oznaczenie eksportu FIT dopiero po zapisaniu go przez systemowy selektor plików. Nie oznacza importu do Garmin Connect.
- Kiedy aktywność aplikacji przestaje być widoczna, rozłącza bezczynny pasek (aktywny transfer może się dokończyć, o ile system utrzyma proces). Przed rozpoczęciem nagrywania offline najlepiej nacisnąć Rozłącz i zamknąć aplikację.
- Nadal nie zmieniamy konfiguracji paska i nie usuwamy jego danych. Testy wielu plików z rzeczywistego paska, baterii i pełnego UI pozostają do wykonania na telefonie.

## Licencja / License

H613 Sync is distributed under the GNU General Public License, version 3 only
(SPDX: GPL-3.0-only). See [LICENSE](LICENSE) for the full text.

H613 Sync is an independent, unofficial project. It is not affiliated with,
endorsed by, or sponsored by Magene, OnelapFit, or Garmin. Product names are
used to describe compatibility. The application exports local FIT files;
it does not upload activities directly to Garmin Connect.
