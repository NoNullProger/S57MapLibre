package com.mycompany.s57.s57maplibre.mbtiles

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream

object MbtilesAssetHelper {

    private const val TAG = "MbtilesAssetHelper"

    /**
     * Finds the first *.mbtiles file in assets (root or 'maps' folder),
     * copies it to filesDir if needed, and returns the File.
     *
     * If [preferredAssetName] is provided and exists - uses it first.
     */
    fun prepareMbtilesFile(context: Context, preferredAssetName: String? = null): File {
        val am = context.assets

        // Try preferred name first (if provided)
        if (!preferredAssetName.isNullOrBlank()) {
            if (exists(am, "", preferredAssetName)) {
                return copyIfNeeded(context, "", preferredAssetName)
            }
            if (exists(am, "maps", preferredAssetName)) {
                return copyIfNeeded(context, "maps", preferredAssetName)
            }
        }

        // Look for any *.mbtiles in root assets
        val root = am.list("")?.toList().orEmpty()
        root.firstOrNull { it.endsWith(".mbtiles", ignoreCase = true) }?.let { name ->
            return copyIfNeeded(context, "", name)
        }

        // Look for any *.mbtiles in 'maps' folder
        val maps = am.list("maps")?.toList().orEmpty()
        maps.firstOrNull { it.endsWith(".mbtiles", ignoreCase = true) }?.let { name ->
            return copyIfNeeded(context, "maps", name)
        }

        // As a last resort, assume a default name to guide integration.
        val hintName = preferredAssetName ?: "map.mbtiles"
        throw IllegalStateException(
            "Place your MBTiles into app/src/main/assets (or assets/maps) as '$hintName' " +
            "or any *.mbtiles file. None was found."
        )
    }

    private fun exists(am: android.content.res.AssetManager, dir: String, name: String): Boolean {
        val list = am.list(dir) ?: return false
        return list.contains(name)
    }

    private fun copyIfNeeded(context: Context, dir: String, assetName: String): File {
        val outFile = File(context.filesDir, assetName)
        // If already exists and non-empty - reuse
        if (outFile.exists() && outFile.length() > 0) {
            Log.i(TAG, "Using existing mbtiles: ${outFile.absolutePath}")
            return outFile
        }

        val pathInAssets = if (dir.isBlank()) assetName else "$dir/$assetName"
        context.assets.open(pathInAssets).use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        Log.i(TAG, "Copied mbtiles from assets/$pathInAssets to ${outFile.absolutePath}")
        return outFile
    }
}
