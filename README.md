# Sonata LPI
Android-сервісна книжка і діагностика для Hyundai Sonata YF 2013 2.0 LPI.

Перша функціональна версія: Bluetooth Classic ELM327 і Wi-Fi TCP, стандартні OBD-II PID, читання DTC двигуна, локальна історія ТО, заправок і поїздок, нагадування та віджет 4×1. Номінальний балон 85 л, розрахункова місткість 68 л (редагується; не інструкція щодо заправки).
Рівень і витрата з ECU вважаються розрахунковими та використовуються лише після підтвердження користувачем. За відсутності параметрів — ручний залишок, калібрування за заправками, оцінка з пробігу. Невідомі дані не замінюються демонстраційними.
BLE, розширені Hyundai LPI PID, автоматичний запуск після запалювання без дії користувача, автооновлення APK та розширена діагностика інших блоків — наступні етапи. Першу версію необхідно перевірити на автомобілі.

## Збірка
JDK 17, Gradle 8.9, Android SDK 35. `gradle :app:assembleDebug`. GitHub Actions публікує APK як artifact. Підпис debug не призначений для стабільних оновлень між незалежними CI-збірками.

Launcher logo: Hyundai mark from [Simple Icons](https://github.com/simple-icons/simple-icons/blob/develop/icons/hyundai.svg), used to identify the vehicle brand. Unofficial app, not affiliated with Hyundai.
