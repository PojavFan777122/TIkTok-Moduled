# Репозиторий модуля

Магазин на GitHub Pages не выполняет код и не копирует архивы к себе. Он периодически читает список источников из [`site/data/repositories.json`](../site/data/repositories.json), забирает из каждого публичного GitHub-репозитория файл `moduled.json` и публикует только проверенные метаданные.

## Структура репозитория автора

В корне репозитория разместите:

```text
moduled.json
module.json       # манифест внутри ZIP
releases/...      # ZIP, обычно лучше GitHub Release asset
```

Архив должен соответствовать текущему формату: в корне ZIP находятся `module.json`, `classes.dex` и авторский стоковый конфиг `default-config.txt` (UTF-8, не более 1 MiB). Старые пакеты без стокового конфига также принимаются; для них используются пустые defaults. Другие дополнительные файлы запрещены. SHA-256 в descriptor — это хеш точных байтов скачиваемого ZIP, включая стоковый конфиг.

Минимальный `moduled.json`:

```json
{
  "schemaVersion": 1,
  "id": "org.author.example",
  "name": "Example module",
  "summary": "Short description",
  "description": "What the module does and what it does not guarantee.",
  "version": "1.0.0",
  "versionCode": 1,
  "apiVersion": 1,
  "entrypoint": "org.author.example.MainModule",
  "targetPackages": ["com.example.host"],
  "type": "Интерфейс",
  "tags": ["example"],
  "repository": "https://github.com/author/example-module",
  "downloadUrl": "https://github.com/author/example-module/releases/download/v1.0.0/example-module.zip",
  "archiveSha256": "PUT_THE_SHA256_OF_THE_ZIP_HERE",
  "author": {
    "name": "Author",
    "url": "https://github.com/author"
  },
  "compatibility": {
    "android": ["Android 9+"]
  }
}
```

Все URL источников, descriptor, иконок и архивов должны быть `https://`. `archiveSha256` не доказывает авторство: он проверяет только целостность скачанного файла. Код DEX является доверенным кодом процесса хоста и не запускается сайтом.

## Подключение к магазину

Добавьте запись в `site/data/repositories.json` и откройте pull request:

```json
{
  "url": "https://github.com/author/example-module",
  "descriptor": "moduled.json",
  "label": "Example module"
}
```

После слияния workflow GitHub Actions проверит каждый источник, соберёт `site/data/catalog.json` и опубликует Pages. Если один источник недоступен или нарушает схему, новый деплой останавливается, поэтому уже опубликованный каталог не заменяется неполным.

Обновление descriptor достаточно выпустить в репозитории автора: scheduled workflow перечитает его не позднее следующего запуска. Удаление источника из списка — отдельный pull request.
