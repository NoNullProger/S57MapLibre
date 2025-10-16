"""
Production-скрипт генерации style.json для MapLibre S-57/S-52
"""

import json
import re

def load_json(path):
    with open(path) as f:
        return json.load(f)

chartsymbols = load_json("app/scripts/chartsymbols_parse_example.json")
object_classes = load_json("app/scripts/s57objectclasses.json")["object_classes"]
attributes = {a["acronym"]: a for a in load_json("app/scripts/s57attributes_parse_example.json")["attributes"]}

def parse_instruction(instr):
    # Возвращает dict с SY, AC, AP, LS, TX, CS и их параметрами
    result = {}
    for key in ["SY", "AC", "AP", "LS", "TX", "TE", "CS"]:
        matches = re.findall(rf"{key}\(([^)]+)\)", instr)
        if matches:
            result[key] = [m.strip() for m in matches]
    return result

def get_color(color_name, table="DAY_BRIGHT"):
    # Возвращает hex цвет по имени из color_tables
    ctab = chartsymbols["color_tables"].get(table) or next(iter(chartsymbols["color_tables"].values()))
    rgb = ctab["colors"].get(color_name)
    if rgb:
        return '#{:02x}{:02x}{:02x}'.format(*rgb)
    return "#888888"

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

def build_paint(instr, table="DAY_BRIGHT"):
    paint = {}
    parsed = parse_instruction(instr)
    # Цвет заливки/линии
    if "AC" in parsed:
        color = parsed["AC"][0].split(",")[0].strip()
        paint["fill-color"] = get_color(color, table)
    if "LS" in parsed:
        # LS(DASH,2,CHMGF) → line-color
        parts = parsed["LS"][0].split(",")
        if len(parts) >= 3:
            paint["line-color"] = get_color(parts[2].strip(), table)
    return paint

def build_layout(instr):
    layout = {}
    parsed = parse_instruction(instr)
    if "SY" in parsed:
        # SY(BOYLAT14) → icon-image
        icon = parsed["SY"][0].split(",")[0].strip()
        layout["icon-image"] = icon
    if "TX" in parsed:
        # TX(OBJNAM,...) → text-field
        field = parsed["TX"][0].split(",")[0].strip()
        layout["text-field"] = f"{{{field}}}"
    return layout

def guess_layer_type(instr, prim):
    parsed = parse_instruction(instr)
    if "SY" in parsed or "icon-image" in instr:
        return "symbol"
    if prim.lower() == "area":
        return "fill"
    if prim.lower() == "line":
        return "line"
    return "symbol"

def generate_layers():
    layers = []
    for obj in object_classes:
        acronym = obj["acronym"]
        for prim in obj["primitives"]:
            for lup in chartsymbols["lookups"]:
                if lup["name"] == acronym and lup["type"].lower() == prim.lower():
                    instr = lup.get("instruction", "")
                    layer = {
                        "id": f"{prim.lower()}-{acronym.lower()}",
                        "type": guess_layer_type(instr, prim),
                        "source": "mb",
                        "source-layer": acronym,
                    }
                    f = build_filter(lup, attributes)
                    if f:
                        layer["filter"] = f
                    paint = build_paint(instr)
                    if paint:
                        layer["paint"] = paint
                    layout = build_layout(instr)
                    if layout:
                        layer["layout"] = layout
                    layers.append(layer)
    return layers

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
