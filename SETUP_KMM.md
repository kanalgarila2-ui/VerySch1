# VerySchool KMM — Инструкция по настройке

## Структура проекта

```
VerySchool-KMM/
├── shared/                          ← Общий Kotlin код
│   └── src/
│       ├── commonMain/              ← Models, PrefsRepository, FirebaseDataSource интерфейс, SharedViewModel
│       ├── androidMain/             ← AndroidFirebaseDataSource (Firebase SDK)
│       └── iosMain/                 ← IosFirebaseDataSource (Ktor + Firebase REST API)
│                                       Platform.kt (currentTimeMillis, generateUUID)
├── androidApp/                      ← Android приложение
│   └── src/main/
│       ├── java/com/veryschool/android/
│       │   ├── MainActivity.kt      ← Точка входа Android
│       │   ├── VerySchoolApp.kt     ← Навигация (использует UI из client/)
│       │   └── VerySchoolApplication.kt
│       └── AndroidManifest.xml
├── iosApp/                          ← iOS приложение (Xcode проект)
│   └── iosApp/
│       ├── ContentView.swift        ← Точка входа iOS
│       └── iOSApp.swift
├── gradle/
│   └── libs.versions.toml           ← Все зависимости
├── build.gradle.kts
├── settings.gradle.kts
└── SETUP_KMM.md
```

## Настройка Android

1. Скопируй `google-services.json` из Firebase Console в `androidApp/`
2. Также скопируй UI экраны из `client/app/src/main/java/com/veryschool/client/ui/` 
   в `androidApp/src/main/java/com/veryschool/android/ui/` (или оставь client/ как отдельный модуль)
3. Собери:
   ```bash
   ./gradlew :androidApp:assembleDebug
   ```

## Настройка iOS (нужен Mac + Xcode)

1. Получи Firebase iOS конфигурацию:
   - Firebase Console → Project Settings → iOS → Добавить приложение
   - Bundle ID: `com.veryschool.ios`
   - Скачать `GoogleService-Info.plist`
   - Положить в `iosApp/iosApp/`

2. Собери shared framework:
   ```bash
   ./gradlew :shared:linkDebugFrameworkIosArm64
   ```

3. Открой `iosApp/iosApp.xcodeproj` в Xcode
4. В `ContentView.swift` передай `projectId` и `apiKey` из `GoogleService-Info.plist`

## Через GitHub Actions (без Mac)

Уже настроен CI. При пуше в `main`:
- Android APK собирается на ubuntu runner
- iOS IPA собирается на macos runner (бесплатно 2000 мин/месяц)

Добавь в `.github/workflows/build.yml`:
```yaml
jobs:
  ios:
    runs-on: macos-latest
    steps:
      - uses: actions/checkout@v3
      - uses: actions/setup-java@v3
        with: { java-version: '17', distribution: 'temurin' }
      - run: ./gradlew :shared:linkReleaseFrameworkIosArm64
      - run: xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Release -archivePath build/iosApp.xcarchive archive
```

## Ключевые файлы

| Файл | Назначение |
|------|-----------|
| `shared/commonMain/models/Models.kt` | Единые модели данных |
| `shared/commonMain/prefs/PrefsRepository.kt` | Настройки (multiplatform-settings) |
| `shared/commonMain/repo/FirebaseDataSource.kt` | Интерфейс репозитория |
| `shared/commonMain/viewmodel/SharedViewModel.kt` | Вся бизнес-логика |
| `shared/androidMain/repo/AndroidFirebaseDataSource.kt` | Firebase SDK реализация |
| `shared/iosMain/repo/IosFirebaseDataSource.kt` | Firebase REST API реализация |
| `androidApp/VerySchoolApp.kt` | Android навигация |

## Конфигурация iOS Firebase

В `IosFirebaseDataSource` нужно передать:
```kotlin
IosFirebaseDataSource(
    projectId = "your-project-id",  // из GoogleService-Info.plist
    apiKey    = "your-api-key"      // из GoogleService-Info.plist
)
```
