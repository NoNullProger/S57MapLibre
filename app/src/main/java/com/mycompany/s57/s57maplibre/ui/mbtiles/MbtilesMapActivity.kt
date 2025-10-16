package com.mycompany.s57.s57maplibre.ui.mbtiles

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.mycompany.s57.s57maplibre.R
import com.mycompany.s57.s57maplibre.mbtiles.MbtilesHttpServer
import com.mycompany.s57.s57maplibre.mbtiles.MbtilesReader
import com.mapbox.mapboxsdk.Mapbox
import com.mapbox.mapboxsdk.camera.CameraPosition
import com.mapbox.mapboxsdk.camera.CameraUpdateFactory
import com.mapbox.mapboxsdk.geometry.LatLng
import com.mapbox.mapboxsdk.geometry.LatLngBounds
import com.mapbox.mapboxsdk.maps.MapView
import com.mapbox.mapboxsdk.maps.MapboxMap
import com.mapbox.mapboxsdk.maps.Style
import java.io.File

/**
 * MbtilesMapActivity
 *
 * Отображает векторные тайлы MBTiles через локальный HTTP-сервер для MapLibre/Mapbox SDK.
 * Основные требования, реализованные в этом экране:
 * - Чтение метаданных MBTiles (bounds/center, minzoom/maxzoom, список vector_layers)
 * - Автопозиционирование камеры по bbox (fitBounds) или center из metadata
 * - 2D вид сверху, север вверх (tilt=0, bearing=0), запрет наклона/поворота
 * - Поддержка overzoom: источник содержит minzoom/maxzoom, сервер отдаёт родительский тайл
 * - Нейтральный «дефолтный» стиль: линии/точки и контуры полигонов без цветной заливки
 *
 * Весь «боевой» код разбит на небольшие читаемые методы ниже.
 */
class MbtilesMapActivity : AppCompatActivity() {

    private lateinit var mapView: MapView
    private lateinit var mapboxMap: MapboxMap

    // Держим ссылку на сервер, чтобы он не был собран GC и чтобы корректно остановить в onDestroy
    private var tilesServer: MbtilesHttpServer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapbox.getInstance(applicationContext)
        setContentView(R.layout.activity_mbtiles_map)

        mapView = findViewById(R.id.mapView)
        mapView.onCreate(savedInstanceState)

        // 1) Готовим MBTiles (копия из assets при необходимости)
        val mbtilesFile = ensureMbtilesAvailable("26_s57.mbtiles")

        // 2) Запускаем локальный HTTP tileserver
        val port = 17778
        val server = startTilesServer(mbtilesFile, port)
        val tilesUrl = "http://127.0.0.1:$port/tiles/{z}/{x}/{y}.pbf"

        // 3) Читаем metadata (min/maxzoom, bounds, vector_layers)
        val info = readMbtilesInfo(mbtilesFile)
        val vectorLayers = resolveVectorLayers(info)

        // 4) Сборка минимального нейтрального стиля (без цветной раскраски)
        val styleJson = buildNeutralStyleJson(tilesUrl, info, vectorLayers)

        // 5) Инициализация карты
        mapView.getMapAsync { map ->
            mapboxMap = map
            map.setStyle(Style.Builder().fromJson(styleJson)) {
                configureUiFor2D(mapboxMap)
                adjustCameraToMbtiles(mapView, mapboxMap, mbtilesFile)
                wireZoomControls(mapboxMap)
                wireModeToggle(mapboxMap, styleJson) // опциональная смена фона
            }
        }
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        mapView.onStop()
        super.onStop()
    }

    override fun onDestroy() {
        // Корректно останавливаем сервер, чтобы освободить порт и ресурсы
        tilesServer?.stop()
        tilesServer = null

        mapView.onDestroy()
        super.onDestroy()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    // region Setup helpers

    /**
     * Копирует MBTiles из assets во внутреннее хранилище, если файла ещё нет.
     * Возвращает File на готовый mbtiles для использования.
     */
    private fun ensureMbtilesAvailable(assetName: String): File {
        val dst = getFileStreamPath(assetName)
        if (!dst.exists()) {
            assets.open(assetName).use { input ->
                dst.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        return dst
    }

    /**
     * Запускает локальный HTTP сервер, чтобы MapLibre мог читать тайлы через URL tilesUrl.
     * Возвращает инстанс сервера и сохраняет его в поле tilesServer.
     */
    private fun startTilesServer(mbtiles: File, port: Int): MbtilesHttpServer {
        val server = MbtilesHttpServer(port, mbtiles, assets)
        try {
            server.start(0, true)
        } catch (_: Throwable) {
            // Проглатываем — сервер попробует стартануть как daemon, ошибки видны в логах
        }
        tilesServer = server
        return server
    }

    /**
     * Считывает информацию из MBTiles metadata (min/maxzoom, bounds, center, vector_layers).
     */
    private fun readMbtilesInfo(mbtiles: File): MbtilesReader.Info {
        val reader = MbtilesReader(mbtiles)
        return try {
            reader.getInfo()
        } finally {
            reader.close()
        }
    }

    /**
     * Возвращает список vector_layers из metadata.
     * Если по какой-то причине пуст — подставляет известные слои S-57 как fallback.
     */
    private fun resolveVectorLayers(info: MbtilesReader.Info): List<String> {
        if (info.vectorLayers.isNotEmpty()) return info.vectorLayers
        return listOf(
            "BCNLAT", "BCNSPP", "BERTHS", "BRIDGE", "BUAARE", "BUISGL", "CANALS", "CBLARE", "COALNE", "DAYMAR",
            "DEPARE", "DEPCNT", "FNCLNE", "FSHGRD", "LAKARE", "LIGHTS", "LNDARE", "LNDELV", "LNDMRK", "LNDRGN",
            "M_NSYS", "PONTON", "RCRTCL", "RECTRC", "RESARE", "RIVERS", "ROADWY", "SEAARE", "SLCONS", "SLOTOP",
            "SOUNDG", "TOPMAR", "VEGATN", "WRECKS"
        )
    }

    /**
     * Собирает JSON стиля:
     * - vector source с tilesUrl, minzoom/maxzoom, scheme, tileSize
     * - нейтральные слои: линии/точки и контуры для полигонов (без заливки цветом)
     * - белый фон
     */
    private fun buildNeutralStyleJson(
        tilesUrl: String,
        info: MbtilesReader.Info,
        vectorLayers: List<String>
    ): String {
        val neutralLayersJson = vectorLayers.flatMap { lyr ->
            listOf(
                // Линии
                """
                {
                  "id": "line-$lyr",
                  "type": "line",
                  "source": "mbtiles",
                  "source-layer": "$lyr",
                  "paint": { "line-color": "#111111", "line-width": 0.8, "line-opacity": 1.0 }
                }
                """.trimIndent(),
                // Полигоны — только контур (fill-opacity=0, outline=#111)
                """
                {
                  "id": "fill-$lyr",
                  "type": "fill",
                  "source": "mbtiles",
                  "source-layer": "$lyr",
                  "paint": { "fill-color": "#000000", "fill-opacity": 0.0, "fill-outline-color": "#111111" }
                }
                """.trimIndent(),
                // Точки
                """
                {
                  "id": "pt-$lyr",
                  "type": "circle",
                  "source": "mbtiles",
                  "source-layer": "$lyr",
                  "paint": { "circle-radius": 2.0, "circle-color": "#111111", "circle-opacity": 1.0 }
                }
                """.trimIndent()
            )
        }.joinToString(",\n")

        return """
        {
          "version": 8,
          "name": "Minimal S-57 Default",
          "sources": {
            "mbtiles": {
              "type": "vector",
              "tiles": ["$tilesUrl"],
              "minzoom": ${info.minZoom},
              "maxzoom": ${info.maxZoom},
              "scheme": "xyz",
              "tileSize": 512
            }
          },
          "layers": [
            {
              "id": "bg",
              "type": "background",
              "paint": { "background-color": "#ffffff" }
            },
            $neutralLayersJson
          ]
        }
        """.trimIndent()
    }

    // endregion

    // region Map helpers

    /**
     * Настройка 2D-вида: запрет наклона/поворота и скрытие компаса.
     * Камеру дополнительно «зажимаем» в adjustCameraToMbtiles().
     */
    private fun configureUiFor2D(map: MapboxMap) {
        map.uiSettings.apply {
            isTiltGesturesEnabled = false
            isRotateGesturesEnabled = false
            isCompassEnabled = false
        }
    }

    /**
     * Автопозиционирование камеры:
     * - при наличии bounds: fitBounds на размеры MapView (используем Double-подписи API)
     * - иначе при наличии center: позиционируемся по center (+ zoom из metadata или 12.0)
     * - в конце всегда приводим tilt=0 и bearing=0 (вид сверху и север вверх)
     */
    private fun adjustCameraToMbtiles(view: MapView, map: MapboxMap, mbtiles: File) {
        val reader = MbtilesReader(mbtiles)
        val info = try {
            reader.getInfo()
        } finally {
            reader.close()
        }

        val bounds = info.bounds // [w,s,e,n]
        val center = info.center // [lon,lat,zoom?]

        if (bounds != null && bounds.size >= 4) {
            val sw = LatLng(bounds[1], bounds[0])
            val ne = LatLng(bounds[3], bounds[2])
            val llb = LatLngBounds.Builder().include(sw).include(ne).build()

            // fitBounds с Double-параметрами (как в текущей сборке проекта)
            view.post {
                val padding = 32
                val w = view.width.toDouble()
                val h = view.height.toDouble()
                if (w > 0.0 && h > 0.0) {
                    map.moveCamera(CameraUpdateFactory.newLatLngBounds(llb, w, h, padding))
                } else {
                    map.moveCamera(CameraUpdateFactory.newLatLngBounds(llb, padding))
                }
                forceNorthUp2D(map)
            }
        } else if (center != null && center.size >= 2) {
            val lon = center[0].toDouble()
            val lat = center[1].toDouble()
            val zoom: Double = (if (center.size >= 3) center[2] else 12.0).toDouble()
            map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom))
            forceNorthUp2D(map)
        }
    }

    /**
     * Принудительно выставляет 2D-ориентацию камеры (tilt=0) и север вверх (bearing=0).
     */
    private fun forceNorthUp2D(map: MapboxMap) {
        map.moveCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder(map.cameraPosition)
                    .bearing(0.0)
                    .tilt(0.0)
                    .build()
            )
        )
    }

    /**
     * Подключает кнопки увеличения/уменьшения масштаба из layout.
     */
    private fun wireZoomControls(map: MapboxMap) {
        findViewById<TextView>(R.id.zoomIn)?.setOnClickListener {
            map.animateCamera(CameraUpdateFactory.zoomIn())
        }
        findViewById<TextView>(R.id.zoomOut)?.setOnClickListener {
            map.animateCamera(CameraUpdateFactory.zoomOut())
        }
    }

    /**
     * Опциональный обработчик смены фонового цвета (светлый/тёмный) кликом по тексту MODE.
     * Не влияет на данные — только на цвет background слоя.
     */
    private fun wireModeToggle(map: MapboxMap, baseStyleJson: String) {
        val modeView = findViewById<TextView>(R.id.modeText)
        var isDark = false
        modeView?.setOnClickListener {
            isDark = !isDark
            val bgColor = if (isDark) "#222222" else "#f0f0f0"
            val styleJsonNew = baseStyleJson.replace(
                Regex("\"background-color\":\\s*\"#[0-9a-fA-F]{6}\""),
                "\"background-color\": \"$bgColor\""
            )
            map.setStyle(Style.Builder().fromJson(styleJsonNew)) {
                // После смены стиля возвращаем 2D/север вверх
                configureUiFor2D(map)
                forceNorthUp2D(map)
            }
        }
    }

    // endregion
}
