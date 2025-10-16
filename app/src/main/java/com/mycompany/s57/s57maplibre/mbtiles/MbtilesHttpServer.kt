package com.mycompany.s57.s57maplibre.mbtiles

import android.util.Log
import android.content.res.AssetManager
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Tiny HTTP server that exposes:
 *  - /tiles/{z}/{x}/{y}.pbf  -> vector tile bytes from MBTiles (XYZ scheme)
 *  - /info                   -> metadata JSON
 *  - /health                 -> 200 OK
 */
class MbtilesHttpServer(
    port: Int,
    private val mbtilesFile: File,
    private val assets: AssetManager
) : NanoHTTPD(port) {

    private val reader = MbtilesReader(mbtilesFile)

    fun getInfo(): MbtilesReader.Info = reader.getInfo()

    override fun start(timeout: Int, daemon: Boolean) {
        super.start(timeout, daemon)
        Log.i(TAG, "MbtilesHttpServer started at http://127.0.0.1:$listeningPort using ${mbtilesFile.absolutePath}")
    }

    override fun stop() {
        super.stop()
        reader.close()
        Log.i(TAG, "MbtilesHttpServer stopped")
    }

    override fun serve(session: IHTTPSession): Response {
        return try {
            val method = session.method
            val uri = decode(session.uri)
            Log.d(TAG, "serve: $method $uri")

            // CORS preflight
            if (Method.OPTIONS == method) {
                newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, "").apply {
                    addCORSHeaders(this)
                }
            } else if (uri == "/health") {
                okText("OK")
            } else if (uri == "/info") {
                val info = reader.getInfo()
                val json = JSONObject().apply {
                    put("minzoom", info.minZoom)
                    put("maxzoom", info.maxZoom)
                    put("bounds", info.bounds?.toList())
                    put("center", info.center?.toList())
                    put("format", info.format ?: JSONObject.NULL)
                    put("vector_layers", info.vectorLayers)
                }.toString()
                okJson(json)
            } else if (uri.startsWith("/tiles/")) {
                // /tiles/{z}/{x}/{y}.pbf
                val parts = uri.removePrefix("/tiles/").split("/")
                if (parts.size != 3) return notFound()
                var z = parts[0].toIntOrNull() ?: return badRequest("Bad z")
                var x = parts[1].toIntOrNull() ?: return badRequest("Bad x")
                val yStr = parts[2]
                var y = yStr.substringBefore('.').toIntOrNull() ?: return badRequest("Bad y")

                // Overzoom: если запрошен зум выше maxzoom, используем родительский тайл maxzoom
                kotlin.runCatching { reader.getInfo() }.getOrNull()?.let { info ->
                    val maxZ = info.maxZoom
                    if (z > maxZ) {
                        val dz = z - maxZ
                        val scale = 1 shl dz
                        z = maxZ
                        x /= scale
                        y /= scale
                    }
                    // Нормализуем индексы в допустимый диапазон [0, 2^z - 1]
                    val dim = 1 shl z
                    if (dim > 0) {
                        x = ((x % dim) + dim) % dim
                        y = ((y % dim) + dim) % dim
                    }
                }

                val tile = reader.getTileBytes(z, x, y)
                if (tile == null) {
                    Log.w(TAG, "Tile not found z=$z x=$x y=$y")
                    return notFound()
                }

                val contentType = "application/x-protobuf"
                val resp = newFixedLengthResponse(
                    Response.Status.OK,
                    contentType,
                    ByteArrayInputStream(tile),
                    tile.size.toLong()
                )
                addCORSHeaders(resp)
                if (MbtilesReader.isGzip(tile)) {
                    resp.addHeader("Content-Encoding", "gzip")
                }
                resp.addHeader("Cache-Control", "public, max-age=86400")
                resp
            } else if (uri.startsWith("/fonts/")) {
                // /fonts/{fontstack}/{range}.pbf -> assets/fonts/{fontstack}/{range}.pbf
                val assetPath = "fonts/" + uri.removePrefix("/fonts/")
                val ct = "application/x-protobuf"
                serveAssetPath(assetPath, ct)
            } else if (uri.startsWith("/sprites/")) {
                // /sprites/s57(.json|.png|@2x.json|@2x.png) -> assets/sprites/...
                val file = uri.removePrefix("/sprites/")
                val ct = when {
                    file.endsWith(".json", ignoreCase = true) -> "application/json"
                    file.endsWith(".png", ignoreCase = true) -> "image/png"
                    else -> "application/octet-stream"
                }
                serveAssetPath("sprites/$file", ct)
            } else {
                notFound()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "serve error: ${t.message}", t)
            newFixedLengthResponse(Response.Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Internal error")
        }
    }

    private fun okText(text: String): Response {
        return newFixedLengthResponse(Response.Status.OK, MIME_PLAINTEXT, text).apply {
            addCORSHeaders(this)
        }
    }

    private fun okJson(json: String): Response {
        return newFixedLengthResponse(Response.Status.OK, "application/json", json).apply {
            addCORSHeaders(this)
        }
    }

    private fun badRequest(msg: String): Response {
        return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, msg).apply {
            addCORSHeaders(this)
        }
    }

    private fun notFound(): Response {
        return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found").apply {
            addCORSHeaders(this)
        }
    }

    private fun serveAssetPath(pathInAssets: String, contentType: String): Response {
        val clean = pathInAssets.trimStart('/')
        if (clean.contains("..")) return badRequest("Bad path")

        return try {
            val input = assets.open(clean)
            newChunkedResponse(Response.Status.OK, contentType, input).apply {
                addCORSHeaders(this)
                addHeader("Cache-Control", "public, max-age=2592000")
            }
        } catch (t: Throwable) {
            notFound()
        }
    }

    private fun addCORSHeaders(resp: Response) {
        resp.addHeader("Access-Control-Allow-Origin", "*")
        resp.addHeader("Access-Control-Allow-Methods", "GET, OPTIONS")
        resp.addHeader("Access-Control-Allow-Headers", "*")
    }

    private fun decode(s: String): String {
        return URLDecoder.decode(s, StandardCharsets.UTF_8.name())
    }

    companion object {
        private const val TAG = "MbtilesHttpServer"
    }
}
