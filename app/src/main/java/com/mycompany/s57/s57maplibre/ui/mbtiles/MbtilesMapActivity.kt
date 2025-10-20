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

    private lateinit var s52Applier: S52PaletteApplier
    private var paletteModes: List<String> = emptyList()
    private var currentPaletteIndex: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Mapbox.getInstance(applicationContext)
        setContentView(R.layout.activity_mbtiles_map)

        mapView = findViewById(R.id.mapView)
        mapView.onCreate(savedInstanceState)

        // Init S-52 palette applier and available modes
        s52Applier = S52PaletteApplier(this)
        paletteModes = s52Applier.modes.ifEmpty { listOf("DAY_BRIGHT", "DAY_BLACKBACK", "DAY_WHITEBACK", "DUSK", "NIGHT") }
        currentPaletteIndex = 0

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
            map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                // Применяем S-52 палитру выбранного режима (по умолчанию первый из доступных)
                val initialMode = paletteModes.getOrNull(currentPaletteIndex) ?: "DAY_BRIGHT"
                s52Applier.apply(style, initialMode)
                configureUiFor2D(mapboxMap)
                adjustCameraToMbtiles(mapView, mapboxMap, mbtilesFile)
                wireZoomControls(mapboxMap)
                wireModeToggle(mapboxMap) // переключение режимов палитры на лету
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
        // Отдельный fill-LNDARE должен рисоваться сразу над фоном, чтобы не перекрывать другие объекты
        val lndareFillJson = """
            {
              "id": "fill-LNDARE",
              "type": "fill",
              "source": "mbtiles",
              "source-layer": "LNDARE",
              "paint": { "fill-color": "#000000", "fill-opacity": 0.0, "fill-outline-color": "rgba(0,0,0,0)" }
            }
        """.trimIndent()

        val neutralLayersJson = vectorLayers.flatMap { lyr ->
            when {
                lyr.equals("LNDARE", ignoreCase = true) -> {
                    // Для LNDARE: fill-слой вынесен отдельно сразу после bg; линию тоже вынесем отдельно наверх.
                    // Здесь оставляем только точки (debug).
                    listOf(
                        // Точки (скрыты)
                        """
                        {
                          "id": "pt-$lyr",
                          "type": "circle",
                          "source": "mbtiles",
                          "source-layer": "$lyr",
                          "paint": { "circle-radius": 2.0, "circle-color": "#111111", "circle-opacity": 0.0 }
                        }
                        """.trimIndent()
                    )
                }
                lyr.equals("COALNE", ignoreCase = true) -> {
                    // Для COALNE: линию вынесем отдельно наверх. Здесь оставляем только точки (скрыты).
                    listOf(
                        // Точки (скрыты)
                        """
                        {
                          "id": "pt-$lyr",
                          "type": "circle",
                          "source": "mbtiles",
                          "source-layer": "$lyr",
                          "paint": { "circle-radius": 2.0, "circle-color": "#111111", "circle-opacity": 0.0 }
                        }
                        """.trimIndent()
                    )
                }
                else -> {
                    if (lyr.equals("DEPCNT", ignoreCase = true)) {
                        // Для DEPCNT: только линии, без pt-слоя
                        listOf(
                            // Линия safety (VALDCO == 2.0)
                            """
                            {
                              "id": "line-DEPCNT-safety",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "DEPCNT",
                              "filter": ["==", ["get", "VALDCO"], 2.0],
                              "paint": { "line-color": "#111111", "line-width": 2.0, "line-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            // Остальные изобаты (тонкая линия)
                            """
                            {
                              "id": "line-DEPCNT",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "DEPCNT",
                              "filter": ["!=", ["get", "VALDCO"], 2.0],
                              "paint": { "line-color": "#111111", "line-width": 0.8, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else if (lyr.equals("DEPARE", ignoreCase = true)) {
                        // DEPARE: intertidal, shallow (≤2.0), safe (>2.0)
                        listOf(
                            // DEPARE-intertidal: зелёный (по палитре DEPIT). Критерий: DRVAL2 == 0.
                            """
                            {
                              "id": "fill-DEPARE-intertidal",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "DEPARE",
                              "filter": ["==", ["coalesce", ["get", "DRVAL2"], 0], 0],
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            // DEPARE-shallow: мелководье (≤2.0)
                            """
                            {
                              "id": "fill-DEPARE-shallow",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "DEPARE",
                              "filter": ["all", [">", ["coalesce", ["get", "DRVAL2"], -9999], 0], ["<=", ["coalesce", ["get", "DRVAL2"], -9999], 2.0]],
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            // DEPARE-medium: средние глубины (2.0 < DRVAL1 ≤ 10.0)
                            """
                            {
                              "id": "fill-DEPARE-medium",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "DEPARE",
                              "filter": ["all", [">", ["coalesce", ["get", "DRVAL1"], -9999], 2.0], ["<=", ["coalesce", ["get", "DRVAL1"], 9999], 10.0]],
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            // DEPARE-safe: безопасная вода (>10.0)
                            """
                            {
                              "id": "fill-DEPARE-safe",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "DEPARE",
                              "filter": [">", ["coalesce", ["get", "DRVAL1"], -9999], 10.0],
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            // Контур DEPARE (тонкий)
                            """
                            {
                              "id": "outline-DEPARE",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "DEPARE",
                              "paint": { "line-color": "#000000", "line-width": 0.5, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else if (lyr.equals("LAKARE", ignoreCase = true)) {
                        // LAKARE: водоёмы (озёра и т.п.) — тонируем как «средняя вода» по палитре
                        listOf(
                            """
                            {
                              "id": "fill-LAKARE",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "LAKARE",
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            """
                            {
                              "id": "outline-LAKARE",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "LAKARE",
                              "paint": { "line-color": "#000000", "line-width": 0.5, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else if (lyr.equals("SEAARE", ignoreCase = true)) {
                        // SEAARE: морские/водные площади — аналогично LAKARE
                        listOf(
                            """
                            {
                              "id": "fill-SEAARE",
                              "type": "fill",
                              "source": "mbtiles",
                              "source-layer": "SEAARE",
                              "paint": { "fill-color": "#000000", "fill-opacity": 1.0 }
                            }
                            """.trimIndent(),
                            """
                            {
                              "id": "outline-SEAARE",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "SEAARE",
                              "paint": { "line-color": "#000000", "line-width": 0.5, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else if (lyr.equals("LNDRGN", ignoreCase = true)) {
                        // LNDRGN: область суши/ландшафт — диагностика: красный контур, без точек/заливки
                        listOf(
                            """
                            {
                              "id": "line-LNDRGN",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "LNDRGN",
                              "paint": { "line-color": "#FF0000", "line-width": 0.8, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else if (lyr.equals("LNDELV", ignoreCase = true)) {
                        // LNDELV: рельеф суши — только линии, без точек
                        listOf(
                            """
                            {
                              "id": "line-LNDELV",
                              "type": "line",
                              "source": "mbtiles",
                              "source-layer": "LNDELV",
                              "paint": { "line-color": "#111111", "line-width": 0.8, "line-opacity": 1.0 }
                            }
                            """.trimIndent()
                        )
                    } else {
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
                    }
                }
            }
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
            $lndareFillJson,
            $neutralLayersJson,
            {
              "id": "line-LNDARE",
              "type": "line",
              "source": "mbtiles",
              "source-layer": "LNDARE",
              "paint": { "line-color": "#FF0000", "line-width": 0.8, "line-opacity": 1.0 }
            },
            {
              "id": "line-COALNE",
              "type": "line",
              "source": "mbtiles",
              "source-layer": "COALNE",
              "paint": { "line-color": "#111111", "line-width": 0.8, "line-opacity": 1.0 }
            }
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
    private fun wireModeToggle(map: MapboxMap) {
        val modeView = findViewById<TextView>(R.id.modeText)
        fun updateLabel() {
            val name = paletteModes.getOrNull(currentPaletteIndex) ?: "MODE"
            modeView?.text = name
        }
        updateLabel()
        modeView?.setOnClickListener {
            if (paletteModes.isEmpty()) return@setOnClickListener
            currentPaletteIndex = (currentPaletteIndex + 1) % paletteModes.size
            updateLabel()
            map.getStyle { style ->
                val mode = paletteModes.getOrNull(currentPaletteIndex) ?: return@getStyle
                s52Applier.apply(style, mode)
            }
        }
    }

    // endregion
}
