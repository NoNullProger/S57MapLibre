import sqlite3
import json
import sys

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT value FROM metadata WHERE name='json'")
    row = cur.fetchone()
    if not row:
        print("No metadata 'json' found")
        return
    meta = json.loads(row[0])
    layers = [vl['id'] for vl in meta.get('vector_layers', [])]
    print("vector_layers:", layers)
    cur.execute("SELECT zoom_level, COUNT(*) FROM tiles GROUP BY zoom_level")
    print("Tiles per zoom:", cur.fetchall())
    # Покажем пример tile_data для первого слоя на минимальном zoom
    cur.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles ORDER BY zoom_level ASC LIMIT 1")
    tile = cur.fetchone()
    if tile:
        print("Sample tile:", tile[:3], "tile_data size:", len(tile[3]))
    else:
        print("No tiles found")

if __name__ == "__main__":
    main()
