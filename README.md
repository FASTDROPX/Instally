<p align="center">
  <img src="docs/instally-banner.svg" alt="Instally — локальный установщик пакетов для Android" width="900">
</p>

<p align="center">
  <a href="https://github.com/FASTDROPX/Instally/releases/latest"><img alt="Последний релиз" src="https://img.shields.io/github/v/release/FASTDROPX/Instally?style=flat-square&label=APK&color=3e78a6"></a>
  <img alt="Android 9 и новее" src="https://img.shields.io/badge/Android-9%2B-3b7554?style=flat-square">
  <img alt="Kotlin и Jetpack Compose" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-67559b?style=flat-square">
</p>

**Instally** открывает APK и архивы с компонентами одного приложения, подбирает подходящие split APK и передаёт их системному установщику Android. Файлы можно открыть напрямую или найти в подключённых папках.

**[Скачать APK из последнего релиза](https://github.com/FASTDROPX/Instally/releases/latest)**

## Возможности

| | |
| --- | --- |
| **Форматы** | APK, наборы split APK, APKS, XAPK, незашифрованные APKM, APKV, APK+ и ZIP с APK одного приложения. |
| **Подбор компонентов** | Bundletool выбирает совместимые APK по `toc.pb`. Для обычных split APK можно выбрать язык и плотность экрана. |
| **Работа с файлами** | Системный выбор файлов, подключение папок, поиск, очередь установок и отдельное сохранение OBB из XAPK. |
| **История установок** | Повторное открытие исходников, сравнение версий и подписи, экспорт установленных APK и настройка карточек. |
| **Интерфейс** | Material 3 Expressive, светлая и тёмная темы, AMOLED и цветовые акценты. |

Защищённый APKV открывается с паролем архива. Установку подтверждает пользователь в системном окне Android. Для своего AAB сначала соберите подписанный APKS с помощью [Bundletool](https://developer.android.com/tools/bundletool).

## Сборка из исходников

Нужны JDK 21, Android SDK 37.1 и Android Build Tools 37.0.0. Gradle Wrapper включён в репозиторий.

```bash
./gradlew :app:assembleRelease :app:testDebugUnitTest
```

На Windows замените `./gradlew` на `.gradlew.bat`. Неподписанный APK появится в `app/build/outputs/apk/release/`. Для установки собственной сборки подпишите её своим ключом.

## Код

| Файл | Назначение |
| --- | --- |
| `PackageReader.kt` | Чтение архивов и подготовка APK. |
| `PackageInstall.kt` | Запись компонентов в сессию Android и получение результата установки. |
| `InstallerViewModel.kt` | Очередь, история установок и состояние приложения. |
| `InstallerScreen.kt` | Главный экран и каталог файлов. |

Поддержку формата APKV реализовали по [спецификации VInstall](https://github.com/vinstall/VInstall/tree/main/app/src/main/java/com/vinstall/alwiz/apkv).
