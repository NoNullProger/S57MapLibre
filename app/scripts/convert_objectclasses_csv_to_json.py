import csv
import json

def parse_primitives(primitives_str):
    return [p.strip() for p in primitives_str.split(";") if p.strip()]

def parse_attributes(attr_str):
    return [a.strip() for a in attr_str.split(";") if a.strip()]

def main():
    input_csv = "app/src/main/assets/s57_style/s57objectclasses.csv"
    output_json = "app/scripts/s57objectclasses.json"
    object_classes = []
    with open(input_csv, newline='', encoding="utf-8") as csvfile:
        reader = csv.DictReader(csvfile)
        for row in reader:
            acronym = row.get("Acronym") or row.get("Acronym".lower())
            if not acronym:
                continue
            object_classes.append({
                "code": int(row["Code"]) if row["Code"].isdigit() else row["Code"],
                "name": row["ObjectClass"],
                "acronym": acronym,
                "attributes": parse_attributes(row.get("Attribute_A", "")),
                "class": row.get("Class", ""),
                "primitives": parse_primitives(row.get("Primitives", "")),
            })
    with open(output_json, "w", encoding="utf-8") as f:
        json.dump({"object_classes": object_classes}, f, indent=2, ensure_ascii=False)

if __name__ == "__main__":
    main()
