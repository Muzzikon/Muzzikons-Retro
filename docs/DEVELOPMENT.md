# Разработка Muzzikon's Retro

[Пользовательское руководство](USER.md) · [Как отправить изменение](../CONTRIBUTING.md)

## База и совместимость

Модификация основана на [RetroMusicPlayer/RetroMusicPlayer, 41af88d](https://github.com/RetroMusicPlayer/RetroMusicPlayer/tree/41af88df479c9571592327d0ccc53901f6a67b6e). Это самостоятельное дерево исходников. При переносе изменений из upstream проверяйте конфликтующие изменения в библиотеке, поиске, навигации и работе с MediaStore. Сохранены лицензия GPL, исходные уведомления об авторстве и атрибуция зависимостей.

| Параметр | Значение |
| --- | --- |
| JDK | 21 |
| Android SDK | Platform 36, Android SDK Build Tools и Platform Tools |
| Gradle | 8.14.2 через включённый wrapper |
| Минимальная / целевая API | 24 / 36 |
| Вариант публикации | fdroidRelease |
| applicationId | io.github.muzzikon.retropersonal |
| namespace | code.name.monkey.retromusic |

## Сборка из чистой копии

Установите JDK и Android SDK. Укажите JAVA_HOME и ANDROID_HOME либо задайте sdk.dir в локальном файле local.properties. Первая сборка получает зависимости из Google, Maven Central и JitPack. Проект открывается в Android Studio из корня.

Windows PowerShell

```powershell
git clone https://github.com/Muzzikon/Muzzikons-Retro.git
Set-Location Muzzikons-Retro
.\gradlew.bat "-Pksp.incremental=false" :app:assembleFdroidDebug
.\gradlew.bat "-Pksp.incremental=false" :app:assembleFdroidRelease
```

Linux и macOS

```sh
git clone https://github.com/Muzzikon/Muzzikons-Retro.git
cd Muzzikons-Retro
./gradlew -Pksp.incremental=false :app:assembleFdroidDebug :app:assembleFdroidRelease
```

Файлы появятся в `app/build/outputs/apk/fdroid/`. Отключение инкрементального KSP помогает при размещении проекта и кэша Gradle на разных дисках Windows. Для локальной разработки используйте debug с суффиксом .debug. Интеграция редактирования в TagCleaner проверяет идентификатор вызывающего приложения и рассчитана на release. Вариант normal содержит интеграции Google Play и Cast. Для опубликованного APK используется fdroid. Название варианта не означает, что сборка размещена в магазине F-Droid.

## Сеть и ключи

Сборка работает без Last.fm. Для собственного клиента можно задать `retroLastFmKey` в пользовательском `~/.gradle/gradle.properties`. Значение попадёт в BuildConfig и может быть извлечено из APK. Используйте только разрешённый для распространения клиентский ключ. Не помещайте приватные секреты в приложение, репозиторий и логи. Публичные файлы подписи и исходный код не содержат закрытого ключа релиза.

## Где искать код

Базовый каталог Kotlin — [app/src/main/java/code/name/monkey/retromusic](../app/src/main/java/code/name/monkey/retromusic).

| Область | Файлы |
| --- | --- |
| Разделение имён, роли, варианты написания | personal/Credits.kt, personal/EditorCredits.kt |
| Поисковый индекс и порядок выдачи | personal/SearchIndex.kt, repository/SearchRepository.kt |
| Правила папок и сканирование | personal/FolderRules.kt, personal/Folders.kt, personal/LibraryDialog.kt |
| Сверка и хранение списка | personal/LibraryDiff.kt, fragments/search/CompareDialog.kt |
| Фильтры поиска | fragments/search/SearchFragment.kt, res/layout/fragment_search.xml |
| Локальные данные, состояние | repository/Repository.kt, fragments/LibraryViewModel.kt, db/ |
| Встроенный список ВК | fragments/search/VkPlaylist.kt, CompareDialog.kt и personal/LibraryDiff.kt |
| Поиск файлов и проверка копии | fragments/search/MusicCatalog.kt и personal/ImportTrack.kt |
| Импорт с компьютера | Transfer/extension, Transfer/Send.pyw, VK-list.html |

Интерфейс построен на XML, Fragments и ViewBinding. Обращения к MediaStore, БД, сети и файлам выполняйте вне главного потока. Для сравнения используют нормализованное название с версией и отсортированный набор участников. Алгоритм не вычисляет аудиоотпечатки. Списки известных групп и псевдонимов ограничены. При расширении правил добавляйте положительные и отрицательные примеры.

## Проверки

```sh
./gradlew :app:lintFdroidDebug :app:testFdroidDebugUnitTest
```

Автономные проверки требуют Kotlin CLI и JDK. Из корня проекта в POSIX-оболочке выполните

```sh
base=app/src/main/java/code/name/monkey/retromusic/personal
mkdir -p build
kotlinc "$base/Credits.kt" "$base/FolderRules.kt" "$base/SearchIndex.kt" "$base/LibraryDiff.kt" "$base/EmbeddedId3.kt" checks/PersonalChecks.kt -include-runtime -d build/checks.jar
java -jar build/checks.jar
```

В Windows для этих же проверок

```powershell
$base = "app/src/main/java/code/name/monkey/retromusic/personal"
New-Item -ItemType Directory -Force build
kotlinc "$base/Credits.kt" "$base/FolderRules.kt" "$base/SearchIndex.kt" "$base/LibraryDiff.kt" "$base/EmbeddedId3.kt" checks/PersonalChecks.kt -include-runtime -d build/checks.jar
java -jar build/checks.jar
```

Локальный HTML-пример checks/rows.html проверяет разбор видимых строк, дублей и сброса расширения. При успехе заголовок вкладки — PASS. Это синтетическая проверка. При изменениях разметки ВК вручную сравните несколько строк и итоговое количество на собственной странице.

Перед выпуском проверьте новую установку, обновление поверх предыдущего APK, отказ в разрешении, сканирование с исключениями, разделение RIOT и Virtual Riot, ремиксы с несколькими авторами, импорт повторного списка и запуск без TagCleaner. Для изменений тегов используйте временные копии.

## Формат страниц авторов

Файл UTF-8 с заголовком `RETRO-PAGES-1` хранится отдельно от плейлиста. Каждая следующая строка содержит исполнителя, название, адрес публичной страницы и короткое примечание. Разделитель — табуляция. Предел — 500 разных треков и 300 символов в каждом поле. Разрешены адреса HTTPS на ncs.io, laylo.com, hypeddit.com и www.toneden.io без параметров, фрагментов, нестандартных портов и данных входа. Только пути из букв ASCII, цифр, дефиса, подчёркивания и разделителя /. Персональный файл не входит в APK.

## Выпуск

Увеличьте versionCode, обновите versionName, журнал изменений и ссылки на APK. Без локального retro.properties release собирается без подписи. Перед распространением подпишите APK своим ключом Android и проверьте `apksigner verify --print-certs`. Своя подпись не обновляет чужую установку. Ключи и пароли не входят в проект. Создайте тег для точного дерева исходников сборки и приложите исходный код, APK и SHA-256. В архив вспомогательных программ включайте только содержимое Transfer и VK-list.html. Не включайте списки музыки, журналы устройства и рабочие данные.
