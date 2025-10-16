import sqlite3
import sys
import mapbox_vector_tile

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT zoom_level, tile_column, tile_row, tile_data FROM tiles LIMIT 5")
    for zoom, x, y, tile_data in cur.fetchall():
        print(f"Tile z={zoom} x={x} y={y}")
        try:
            tile = mapbox_vector_tile.decode(tile_data)
            for layer_name, layer in tile.items():
                print(f"  Layer: {layer_name}, features: {len(layer['features'])}")
                if layer['features']:
                    print(f"    Example feature: {layer['features'][0]}")
        except Exception as e:
            print(f"  Error decoding tile: {e}")

if __name__ == "__main__":
    main()
