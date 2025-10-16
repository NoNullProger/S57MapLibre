import sqlite3
import sys
import mapbox_vector_tile

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    layer_name = "BCNLAT"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles")
    found = 0
    for zoom, x, y, tile_data in cur.fetchall():
        try:
            tile = mapbox_vector_tile.decode(tile_data)
            if layer_name in tile:
                features = tile[layer_name]['features']
                for f in features:
                    found += 1
                    print(f"z={zoom} x={x} y={y} geometry={f['geometry']} properties={f['properties']}")
        except Exception as e:
            pass
    if found == 0:
        print("BCNLAT features not found in any tile.")

if __name__ == "__main__":
    main()
