# Hello world clipboard

Модуль записывает строку `hello world` в системный буфер обмена при каждом
`onActivityResumed` любой Activity приложения-хоста. Это включает первый запуск
экрана, переход между Activity, возврат назад и возврат из фона.

Модуль работает в основном процессе TikTok (`com.zhiliaoapp.musically`) или
демо-хоста (`dev.moduled.demo.host`), куда загружен runtime TikTok Moduled.
Для получения событий используются `Application.ActivityLifecycleCallbacks`.
ART-хуки и дополнительные разрешения не требуются. Настроек нет.

## Сборка

Из корня проекта с JDK 17 и Android SDK Platform 35:

```bash
./gradlew :clipboard-module:packageModule
```

Готовый пакет:

```text
clipboard-module/build/outputs/module-package/clipboard-module.zip
```

## Установка и проверка

1. Импортируйте ZIP в TModules и включите модуль.
2. Нажмите **Apply** и перезапустите приложение-хост.
3. Откройте любую Activity хоста и вставьте содержимое буфера в текстовое поле:
   должна появиться строка `hello world`.
4. Скопируйте другой текст, затем откройте другую Activity хоста или вернитесь
   в уже открытую. В буфере снова должна оказаться строка `hello world`.

Выключение модуля применяется после **Apply** и перезапуска хоста.
