package com.mycompany.s57.s57maplibre.mbtiles

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MbtilesReader(private val file: File) {

    data class Info(
        val minZoom: Int,
        val maxZoom: Int,
        val bounds: DoubleArray?, // [w, s, e, n]
        val center: DoubleArray?, // [lon, lat, zoom?]
        val vectorLayers: List<String>,
        val format: String? // "pbf", "mvt", "png", etc.
    )

    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(
        file.absolutePath,
        null,
        SQLiteDatabase.OPEN_READONLY
    )

    fun getInfo(): Info {
        val format = getMetadata("format")
        val minZoom = getMetadata("minzoom")?.toIntOrNull() ?: 0
        val maxZoom = getMetadata("maxzoom")?.toIntOrNull() ?: 22
        val bounds = parseDoublesCSV(getMetadata("bounds"))
        val center = parseDoublesCSV(getMetadata("center"))
        val vectorLayers = readVectorLayerIds()

        return Info(
            minZoom = minZoom,
            maxZoom = maxZoom,
            bounds = bounds,
            center = center,
            vectorLayers = vectorLayers,
            format = format
        )
    }

    fun getTileBytes(z: Int, x: Int, y: Int): ByteArray? {
        val sql = "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? LIMIT 1"
        // Try TMS first (MBTiles commonly stores rows as TMS)
        val tmsY = (1 shl z) - 1 - y
        db.rawQuery(sql, arrayOf(z.toString(), x.toString(), tmsY.toString())).use { c: Cursor? ->
            if (c != null && c.moveToFirst()) {
                return c.getBlob(0)
            }
        }
        // Fallback: some producers store rows as XYZ directly
        db.rawQuery(sql, arrayOf(z.toString(), x.toString(), y.toString())).use { c: Cursor? ->
            if (c != null && c.moveToFirst()) {
                Log.i("MbtilesReader", "XYZ fallback tile hit for z=$z x=$x y=$y")
                return c.getBlob(0)
            }
        }
        Log.w("MbtilesReader", "Tile not found z=$z x=$x y=$y (tried TMS y=$tmsY and XYZ)")
        return null
    }

    fun close() {
        try {
            db.close()
        } catch (t: Throwable) {
            Log.w("MbtilesReader", "Error closing db: ${t.message}")
        }
    }

    private fun getMetadata(name: String): String? {
        val sql = "SELECT value FROM metadata WHERE name=? LIMIT 1"
        db.rawQuery(sql, arrayOf(name)).use { c: Cursor? ->
            if (c != null && c.moveToFirst()) {
                return c.getString(0)
            }
        }
        return null
    }

    private fun readVectorLayerIds(): List<String> {
        val list = mutableListOf<String>()
        val json = getMetadata("json") ?: return list
        return try {
            val root = JSONObject(json)
            val arr: JSONArray? = root.optJSONArray("vector_layers")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i)
                    val id = obj?.optString("id")
                    if (!id.isNullOrEmpty()) {
                        list.add(id)
                    }
                }
            }
            list
        } catch (t: Throwable) {
            Log.w("MbtilesReader", "Failed parse vector_layers: ${t.message}")
            list
        }
    }

    private fun parseDoublesCSV(csv: String?): DoubleArray? {
        if (csv.isNullOrBlank()) return null
        val parts = csv.split(",")
        if (parts.size < 2) return null
        return try {
            DoubleArray(parts.size) { idx -> parts[idx].trim().toDouble() }
        } catch (t: Throwable) {
            null
        }
    }

    companion object {
        fun isGzip(bytes: ByteArray): Boolean {
            return bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
        }
    }
}
