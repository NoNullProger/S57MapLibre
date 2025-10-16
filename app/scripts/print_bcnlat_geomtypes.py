import sqlite3
import sys
import mapbox_vector_tile
from collections import Counter

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    layer_name = "BCNLAT"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles")
    geom_types = Counter()
    for zoom, x, y, tile_data in cur.fetchall():
        try:
            tile = mapbox_vector_tile.decode(tile_data)
            if layer_name in tile:
                for f in tile[layer_name]['features']:
                    geom_types[f['geometry']['type']] += 1
        except Exception as e:
            pass
    print("Geometry types for BCNLAT:")
    for k, v in geom_types.items():
        print(f"{k}: {v}")
    if not geom_types:
        print("No BCNLAT features found in any tile.")

if __name__ == "__main__":
    main()
