import sqlite3
import sys
import mapbox_vector_tile
from collections import defaultdict

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles")
    layer_counts = defaultdict(int)
    for zoom, x, y, tile_data in cur.fetchall():
        try:
            tile = mapbox_vector_tile.decode(tile_data)
            for layer_name, layer in tile.items():
                layer_counts[layer_name] += len(layer['features'])
        except Exception as e:
            pass
    print("Количество объектов по слоям:")
    for layer, count in sorted(layer_counts.items()):
        print(f"{layer}: {count}")

if __name__ == "__main__":
    main()
