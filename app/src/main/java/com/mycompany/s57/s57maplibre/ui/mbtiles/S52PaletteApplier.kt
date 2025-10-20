package com.mycompany.s57.s57maplibre.ui.mbtiles

import android.content.Context
import com.mapbox.mapboxsdk.maps.Style
import com.mapbox.mapboxsdk.style.layers.PropertyFactory
import org.json.JSONObject

/**
 * Loads S-52 palettes from assets and applies ONLY the confirmed tokens to style layers.
 * Confirmed tokens to apply:
 * - UIBCK -> background ("bg")
 * - LANDA -> fill-LNDARE
 * - CSTLN -> line-COALNE
 * - DEPCN -> line-DEPCNT
 */
class S52PaletteApplier(private val context: Context) {

    // Lazy load all tables from assets/palettes/s52_palettes.json
    private val tables: Map<String, Map<String, String>> by lazy { loadTablesFromAssets() }

    fun hasMode(name: String): Boolean = tables.containsKey(name)

    // Available modes, in stable order if present in file
    val modes: List<String> get() = tables.keys.toList()

    /**
     * Apply palette table to the map style.
     * Silently skips missing layers or missing tokens.
     */
    fun apply(style: Style, tableName: String) {
        val palette = tables[tableName] ?: return
        // background
        setBackground(style, palette["UIBCK"])
        // base, unambiguous mappings
        setFill(style, "fill-LNDARE", palette["LANDA"])
        setFillOpacity(style, "fill-LNDARE", 1.0f)
        setLine(style, "line-COALNE", palette["CSTLN"])
        setLine(style, "line-LNDARE", palette["OUTLL"])
        // LNDRGN (land region) per S-52 palette
        setLine(style, "line-LNDRGN", palette["OUTLL"])
        // LNDELV (land elevation) per S-52 palette
        setLine(style, "line-LNDELV", palette["LANDF"])
        // Изобаты по палитре S-52
        setLine(style, "line-DEPCNT", palette["DEPCN"])
        setLine(style, "line-DEPCNT-safety", palette["DEPCN"])
        // DEPARE fill/outline по палитре
        setFill(style, "fill-DEPARE-shallow", palette["DEPMS"])
        setFill(style, "fill-DEPARE-medium", palette["DEPMD"])
        setFill(style, "fill-DEPARE-safe", palette["DEPDW"])
        setLine(style, "outline-DEPARE", palette["OUTLW"])
        // DEPARE intertidal (зелёный)
        setFill(style, "fill-DEPARE-intertidal", palette["DEPIT"])
        // Водоёмы (озёра/морские площади)
        setFill(style, "fill-LAKARE", palette["DEPMD"])
        setLine(style, "outline-LAKARE", palette["OUTLW"])
        setFill(style, "fill-SEAARE", palette["DEPMD"])
        setLine(style, "outline-SEAARE", palette["OUTLW"])
    }

    // Internal

    private fun loadTablesFromAssets(): Map<String, Map<String, String>> {
        return try {
            val jsonText = context.assets.open("palettes/s52_palettes.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonText)
            val tablesJson = root.getJSONObject("tables")
            val result = mutableMapOf<String, Map<String, String>>()
            val tableNames = tablesJson.keys()
            while (tableNames.hasNext()) {
                val name = tableNames.next()
                val table = tablesJson.getJSONObject(name)
                val colors = table.getJSONObject("colors")
                val colorMap = mutableMapOf<String, String>()
                val keys = colors.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = colors.getJSONArray(key)
                    val r = arr.optInt(0)
                    val g = arr.optInt(1)
                    val b = arr.optInt(2)
                    colorMap[key] = String.format("#%02X%02X%02X", r, g, b)
                }
                result[name] = colorMap
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun setBackground(style: Style, hex: String?) {
        if (hex.isNullOrBlank()) return
        style.getLayer("bg")?.setProperties(PropertyFactory.backgroundColor(hex))
    }

    private fun setLine(style: Style, id: String, hex: String?) {
        if (hex.isNullOrBlank()) return
        style.getLayer(id)?.setProperties(PropertyFactory.lineColor(hex))
    }

    private fun setLineWidth(style: Style, id: String, value: Float) {
        style.getLayer(id)?.setProperties(PropertyFactory.lineWidth(value))
    }

    private fun setCircle(style: Style, id: String, hex: String?) {
        if (hex.isNullOrBlank()) return
        style.getLayer(id)?.setProperties(PropertyFactory.circleColor(hex))
    }

    private fun setFill(style: Style, id: String, hex: String?) {
        if (hex.isNullOrBlank()) return
        style.getLayer(id)?.setProperties(PropertyFactory.fillColor(hex))
    }

    private fun setFillOpacity(style: Style, id: String, value: Float) {
        style.getLayer(id)?.setProperties(PropertyFactory.fillOpacity(value))
    }
}
