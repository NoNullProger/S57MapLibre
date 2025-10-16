# TODO: Production автоматизация S-57 стиля для MapLibre

- [ ] Реализовать разбор инструкций SY, AC, AP, LS, TX, CS в генераторе (build_paint, build_layout)
- [ ] Генерировать фильтры MapLibre по атрибутам и значениям (используя s57attributes_parse_example.json)
- [ ] Генерировать подписи и tooltips с расшифровкой значений (используя attdecode.csv)
- [ ] Генерировать sprite.json/sprite.png из rastersymbols-*.png по координатам из chartsymbols_parse_example.json
- [ ] Генерировать fill-pattern/line-pattern из patterns секции chartsymbols
- [ ] Генерировать итоговый style.json (MapLibre) с поддержкой всех режимов (день/ночь/сумерки)
- [ ] Проверить визуальное соответствие S-57 (сравнить с эталонным ECDIS/ENC)
- [ ] Документировать pipeline и рекомендации по интеграции в Android-приложение
