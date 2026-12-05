# Режим «Слушаю» (микрофон)

Файлы:
- `engine/Chroma.kt`, `engine/ChordEngine.kt`, `engine/Fingerings.kt` — движок, чистый Kotlin, общий с режимом «Файл».
- `ui/live/LiveListener.kt` — AudioRecord 44.1 кГц mono float, окно 8192, шаг 4410 (100 мс), источник VOICE_RECOGNITION.
- `ui/live/LiveScreen.kt` — `@Composable fun LiveScreen()`, сам запрашивает RECORD_AUDIO, останавливает микрофон при уходе в фон.

Что нужно в приложении:
- `<uses-permission android:name="android.permission.RECORD_AUDIO"/>` в манифесте.
- Зависимости: Compose BOM 2024.09+ (material3 1.3), `androidx.activity:activity-compose`, `androidx.lifecycle:lifecycle-runtime-compose:2.8+` (для `LocalLifecycleOwner` из `androidx.lifecycle.compose`).

Проверка: `engine-check/` — JVM-прогон движка на синтезированной гитаре (`gradle run`):
208 аппликатур проверены на ноты аккорда, точность по кадрам 93,3% (то же, что у веб-прототипа).
Android-часть (LiveListener, LiveScreen) здесь не собиралась: нет Android SDK в окружении.
