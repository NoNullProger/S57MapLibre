"""
Пример архитектуры production-скрипта для генерации style.json и sprite.json/sprite.png для MapLibre S-57
"""

import json

# 1. Загрузка всех промежуточных json-описаний
with open("chartsymbols_parse_example.json") as f:
    chartsymbols = json.load(f)
with open("s57objectclasses_parse_example.json") as f:
    object_classes = json.load(f)["object_classes"]
with open("s57attributes_parse_example.json") as f:
    attributes = {a["acronym"]: a for a in json.load(f)["attributes"]}

# 2. Генерация слоёв
def generate_layers():
    layers = []
    for obj in object_classes:
        acronym = obj["acronym"]
        for prim in obj["primitives"]:
            # Найти все lookups для этого acronym и типа примитива
            for lup in chartsymbols["lookups"]:
                if lup["name"] == acronym and lup["type"].lower() == prim.lower():
                    layer = {
                        "id": f"{prim.lower()}-{acronym.lower()}",
                        "type": guess_layer_type(lup["instruction"], prim),
                        "source": "mb",
                        "source-layer": acronym,
                        "filter": build_filter(lup, attributes),
                        "paint": build_paint(lup, chartsymbols),
                        "layout": build_layout(lup, chartsymbols)
                    }
                    layers.append(layer)
    return layers

def guess_layer_type(instruction, prim):
    if "SY(" in instruction or "icon-image" in instruction:
        return "symbol"
    if prim.lower() == "area":
        return "fill"
    if prim.lower() == "line":
        return "line"
    return "symbol"

def build_filter(lup, attributes):
    # Пример: attrib-code index="0">CATBRG2</attrib-code>
    if "attrib_codes" in lup:
        filters = []
        for code in lup["attrib_codes"]:
            for attr in attributes.values():
                if code.startswith(attr["acronym"]):
                    val = code[len(attr["acronym"]):]
                    filters.append(["==", ["get", attr["acronym"]], int(val) if val.isdigit() else val])
        if filters:
            return ["all"] + filters
    return None

def build_paint(lup, chartsymbols):
    # Пример: AC(LANDA) → fill-color по color_tables
    # Здесь можно реализовать разбор инструкции и сопоставление с color_tables
    return {}

def build_layout(lup, chartsymbols):
    # Пример: SY(BOYLAT14) → icon-image: "BOYLAT14"
    return {}

# 3. Генерация итогового style.json
def generate_style():
    style = {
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
        "layers": generate_layers()
    }
    with open("style.generated.json", "w") as f:
        json.dump(style, f, indent=2, ensure_ascii=False)

if __name__ == "__main__":
    generate_style()

"""
Рекомендации:
- Реализуй разбор инструкций (SY, AC, AP, LS, TX, CS) для автоматического построения paint/layout.
- Для генерации sprite.json/sprite.png используй координаты из chartsymbols["symbols"] и rastersymbols-*.png.
- Для подписи и фильтров используй значения из attributes.
- Для production-решения добавь обработку всех edge-cases, minzoom/maxzoom, display_cat, display_prio и т.д.
"""
