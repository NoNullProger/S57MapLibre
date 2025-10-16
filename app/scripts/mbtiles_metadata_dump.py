import sqlite3
import sys

def main():
    mbtiles_path = sys.argv[1] if len(sys.argv) > 1 else "app/src/main/assets/26_s57.mbtiles"
    db = sqlite3.connect(mbtiles_path)
    cur = db.cursor()
    cur.execute("SELECT name, value FROM metadata")
    print("MBTiles metadata:")
    for name, value in cur.fetchall():
        print(f"{name}: {value}")

if __name__ == "__main__":
    main()
