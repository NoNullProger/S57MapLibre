# Архитектура автоматической сборки MapLibre style.json для S-57

## 1. Входные данные

- chartsymbols_parse_example.json (color_tables, lookups, patterns, symbols)
- s57objectclasses_parse_example.json (object_classes: acronym, атрибуты, примитивы)
- s57attributes_parse_example.json (acronym, тип, значения)
- mbtiles vector layers (названия слоёв = акронимы S-57)
- sprite.json/sprite.png (генерируются из rastersymbols-*.png по координатам из symbols)

---

## 2. Алгоритм генерации style.json

### A. Генерация слоёв

1. Для каждого object_class (например, "ACHARE", "LNDARE", "BRIDGE"):
   - Для каждого типа примитива (Point/Line/Area):
     - Создать MapLibre-слой с:
       - "source-layer": acronym (например, "ACHARE")
       - "type": fill/line/symbol (по примитиву и инструкции)
       - "filter": по атрибутам (например, ["==", ["get", "CATBRG"], 2])
       - "minzoom"/"maxzoom": по lookups (если есть)
       - "paint"/"layout": по инструкции из lookups (цвет, паттерн, символ, подпись)

2. Для каждого правила в lookups:
   - Найти соответствующий object_class и тип примитива.
   - Если есть attrib-code, добавить фильтр по значению (использовать s57attributes_parse_example.json для расшифровки).
   - Инструкцию (instruction) разобрать:
     - SY(...) → icon-image (sprite)
     - AC(...) → fill-color/line-color (по color_tables)
     - AP(...) → fill-pattern (по patterns)
     - LS(...) → line-style (по patterns)
     - TX/TE → подпись (text-field, text-color)
     - CS(...) → composite symbol/pattern

### B. Цвета и палитры

- Для каждого режима (день/ночь/сумерки) использовать свою color_table и rastersymbols-*.png.
- Цвета для fill/line/text брать по color_ref из color_tables.

### C. Символы и спрайты

- Для всех SY(...) собрать список используемых символов.
- Сгенерировать sprite.json/sprite.png из rastersymbols-*.png по координатам из symbols.
- В style.json для icon-image использовать имя символа.

### D. Patterns

- Для всех AP(...)/LS(...) собрать используемые паттерны.
- Сгенерировать паттерны для fill-pattern/line-pattern из patterns секции.

### E. Подписи и tooltips

- Для всех TX/TE в instruction:
  - Использовать text-field с подстановкой значения атрибута (и расшифровкой через s57attributes_parse_example.json).
  - Для всплывающих окон — формировать человекочитаемые подписи по значениям.

---

## 3. Итоговая структура style.json

```json
{
  "version": 8,
  "name": "s57-s52-auto",
  "sprite": "sprite_url",
  "glyphs": "glyphs_url",
  "sources": {
    "mb": {
      "type": "vector",
      "tiles": ["http://127.0.0.1:PORT/tiles/{z}/{x}/{y}.pbf"],
      "minzoom": 6,
      "maxzoom": 18
    }
  },
  "layers": [
    {
      "id": "fill-land",
      "type": "fill",
      "source": "mb",
      "source-layer": "LNDARE",
      "paint": {
        "fill-color": "#d7bb72"
      }
    },
    {
      "id": "line-bridge",
      "type": "line",
      "source": "mb",
      "source-layer": "BRIDGE",
      "filter": ["==", ["get", "CATBRG"], 2],
      "paint": {
        "line-color": "#7d898c"
      }
    },
    {
      "id": "symbol-buoy",
      "type": "symbol",
      "source": "mb",
      "source-layer": "BOYLAT",
      "filter": ["==", ["get", "BOYSHP"], 1],
      "layout": {
        "icon-image": "BOYLAT14"
      }
    }
    // ...
  ]
}
```

---

## 4. Автоматизация

- Все слои, фильтры, стили, подписи, цвета, паттерны, символы — генерируются автоматически на основе связки object_classes, lookups, attributes, chartsymbols.
- При смене режима — подменяется color_table и sprite.
- Для новых данных/слоёв — не требуется ручной перебор, всё строится по правилам.

---

## 5. Следующий шаг

- Реализовать скрипт/модуль, который по этим json-описаниям собирает итоговый style.json и sprite.json/sprite.png.
- Проверить визуальное соответствие S-57 (сравнить с эталонным ECDIS/ENC).
