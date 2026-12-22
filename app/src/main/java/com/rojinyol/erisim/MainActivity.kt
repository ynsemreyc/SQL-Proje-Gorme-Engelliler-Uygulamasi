package com.rojinyol.erisim

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : Activity(), TextToSpeech.OnInitListener, SensorEventListener, LocationListener {

    private lateinit var dbHelper: CampusDbHelper
    private lateinit var webView: WebView
    private lateinit var modeLabel: TextView
    private lateinit var tts: TextToSpeech
    private var ttsReady = false
    private var speechRate = 1.0f
    private var pendingSpeech: String? = null

    private lateinit var sensorManager: SensorManager
    private var rotationSensor: Sensor? = null
    private var stepDetectorSensor: Sensor? = null
    private var accelSensor: Sensor? = null
    private var magSensor: Sensor? = null
    private var lightSensor: Sensor? = null

    private var locationManager: LocationManager? = null
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastAccuracy = 0f
    private var hasGpsFix = false

    private val accelValues = FloatArray(3)
    private val magValues = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false
    private var currentLux = -1f

    private var currentHeadingDeg = -1
    private var navSensorsActive = false
    private var sessionSteps = 0
    private var lastStepPeakMs = 0L
    private var lastUiPushMs = 0L

    private val prefsName = "rojinyol_prefs"
    private val keyServerUrl = "server_url"
    private val keyActiveModule = "active_module"
    private val reqVoiceCode = 9041
    private val reqLocPermCode = 9042
    private val reqDocPickCode = 9043

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        dbHelper = CampusDbHelper(applicationContext)
        dbHelper.ensureSeeded()

        tts = TextToSpeech(this, this)
        initSensors()
        initLocation()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.parseColor("#05070B"))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#0B1120"))
            val padH = dp(12)
            val padV = dp(10)
            setPadding(padH, padV, padH, padV)
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val appTitle = TextView(this).apply {
            text = "SQL Proje • Görme Engelliler Uygulaması"
            contentDescription = "SQL Proje Görme Engelliler İçin Modüler Mekânsal Erişilebilirlik Uygulaması"
            setTextColor(Color.parseColor("#FACC15"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

        modeLabel = TextView(this).apply {
            text = "GPS + Çevrimdışı Pusula & Adım Modu"
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        }

        titleCol.addView(appTitle)
        titleCol.addView(modeLabel)

        val btnStopTts = Button(this).apply {
            text = "Sustur"
            contentDescription = "Sesli okumayı durdur"
            isAllCaps = false
            setTextColor(Color.parseColor("#05070B"))
            setBackgroundColor(Color.parseColor("#38BDF8"))
            setPadding(dp(11), dp(6), dp(11), dp(6))
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            }
            layoutParams = lp
            setOnClickListener {
                stopSpeakingInternal()
                vibrateInternal("click")
            }
        }

        val btnServer = Button(this).apply {
            text = "Sunucu"
            contentDescription = "Yerel sunucu veya çevrimdışı mod ayarları"
            isAllCaps = false
            setTextColor(Color.parseColor("#05070B"))
            setBackgroundColor(Color.parseColor("#FACC15"))
            setPadding(dp(11), dp(6), dp(11), dp(6))
            setOnClickListener { showConnectionDialog() }
        }

        topBar.addView(titleCol)
        topBar.addView(btnStopTts)
        topBar.addView(btnServer)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            setBackgroundColor(Color.parseColor("#05070B"))
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                builtInZoomControls = false
                displayZoomControls = false
                setGeolocationEnabled(true)
            }
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun onReceivedError(
                    view: WebView?,
                    errorCode: Int,
                    description: String?,
                    failingUrl: String?
                ) {
                    if (failingUrl != null && !failingUrl.startsWith("file:///android_asset")) {
                        Toast.makeText(
                            this@MainActivity,
                            "Sunucuya bağlanılamadı ($description). Çevrimdışı rehbere dönülüyor.",
                            Toast.LENGTH_LONG
                        ).show()
                        loadLocalMobileApp()
                    }
                }
            }
            addJavascriptInterface(AndroidBridge(), "AndroidBridge")
        }

        root.addView(topBar)
        root.addView(webView)
        setContentView(root)

        ensureLocationPermissionAndStart(silent = true)

        val savedUrl = getSharedPreferences(prefsName, MODE_PRIVATE).getString(keyServerUrl, "") ?: ""
        if (savedUrl.isNotBlank()) {
            loadRemoteServer(savedUrl)
        } else {
            loadLocalMobileApp()
        }
    }

    private fun initSensors() {
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        stepDetectorSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT)
    }

    private fun initLocation() {
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    private fun hasLocationPermission(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    private fun ensureLocationPermissionAndStart(silent: Boolean) {
        if (!hasLocationPermission()) {
            if (!silent) {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    reqLocPermCode
                )
            }
            return
        }
        try {
            val lm = locationManager ?: return
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2500L, 2f, this)
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocationChanged(it) }
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, this)
                if (!hasGpsFix) {
                    lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)?.let { onLocationChanged(it) }
                }
            }
        } catch (_: Exception) {
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqLocPermCode && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            ensureLocationPermissionAndStart(silent = true)
            speakInternal("Konum izni verildi, gerçek GPS konumunuz alınıyor.", true)
        }
    }

    override fun onLocationChanged(location: Location) {
        lastLat = location.latitude
        lastLon = location.longitude
        lastAccuracy = location.accuracy
        hasGpsFix = true
        if (::webView.isInitialized) {
            webView.post {
                webView.evaluateJavascript(
                    "if(window.onNativeGpsUpdate) window.onNativeGpsUpdate($lastLat, $lastLon, $lastAccuracy);",
                    null
                )
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onResume() {
        super.onResume()
        registerSensors()
        ensureLocationPermissionAndStart(silent = true)
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }

    private fun registerSensors() {
        rotationSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        if (rotationSensor == null) {
            accelSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
            magSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        } else if (stepDetectorSensor == null) {
            accelSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        }
        stepDetectorSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        lightSensor?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        event ?: return
        var stepTriggered = false

        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> {
                currentLux = event.values[0]
            }
            Sensor.TYPE_ROTATION_VECTOR -> {
                val rotMatrix = FloatArray(9)
                val orientation = FloatArray(3)
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                val deg = Math.toDegrees(orientation[0].toDouble()).roundToInt()
                currentHeadingDeg = ((deg % 360) + 360) % 360
            }
            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelValues, 0, 3)
                hasAccel = true
                if (rotationSensor == null && hasMag) {
                    val r = FloatArray(9)
                    val i = FloatArray(9)
                    if (SensorManager.getRotationMatrix(r, i, accelValues, magValues)) {
                        val orientation = FloatArray(3)
                        SensorManager.getOrientation(r, orientation)
                        val deg = Math.toDegrees(orientation[0].toDouble()).roundToInt()
                        currentHeadingDeg = ((deg % 360) + 360) % 360
                    }
                }
                if (navSensorsActive && stepDetectorSensor == null) {
                    val mag = sqrt(
                        event.values[0] * event.values[0] +
                            event.values[1] * event.values[1] +
                            event.values[2] * event.values[2]
                    )
                    val now = System.currentTimeMillis()
                    if (mag > 12.6f && now - lastStepPeakMs > 420L) {
                        lastStepPeakMs = now
                        sessionSteps++
                        stepTriggered = true
                    }
                }
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magValues, 0, 3)
                hasMag = true
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                if (navSensorsActive) {
                    sessionSteps++
                    stepTriggered = true
                }
            }
        }

        val now = System.currentTimeMillis()
        if (::webView.isInitialized && (stepTriggered || now - lastUiPushMs > 450L)) {
            lastUiPushMs = now
            val heading = currentHeadingDeg
            val steps = sessionSteps
            val active = navSensorsActive
            webView.post {
                webView.evaluateJavascript(
                    "if(window.onNativeSensorUpdate) window.onNativeSensorUpdate($heading, $steps, $active);",
                    null
                )
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts.setLanguage(Locale("tr", "TR"))
            ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                ttsReady = tts.setLanguage(Locale.getDefault()) >= 0
            }
            tts.setSpeechRate(speechRate)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null && utteranceId.startsWith("note_") && ::webView.isInitialized) {
                        webView.post {
                            webView.evaluateJavascript("if(window.onNativeTtsNoteDone) window.onNativeTtsNoteDone();", null)
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {}
            })
            pendingSpeech?.let {
                pendingSpeech = null
                speakInternal(it, true)
            }
        }
    }

    private fun speakInternal(text: String, interrupt: Boolean, uttPrefix: String = "ry_") {
        if (text.isBlank()) return
        if (!::tts.isInitialized || !ttsReady) {
            pendingSpeech = text
            return
        }
        val mode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts.setSpeechRate(speechRate)
        tts.speak(text, mode, null, "${uttPrefix}${System.currentTimeMillis()}")
    }

    private fun stopSpeakingInternal() {
        pendingSpeech = null
        if (::tts.isInitialized) {
            tts.stop()
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateInternal(kind: String) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator == null || !vibrator.hasVibrator()) return

            val timings: LongArray = when (kind) {
                "step" -> longArrayOf(0, 45)
                "turn" -> longArrayOf(0, 90, 75, 90)
                "hazard" -> longArrayOf(0, 160, 80, 160, 80, 220)
                "arrived" -> longArrayOf(0, 130, 80, 280)
                else -> longArrayOf(0, 28)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
            } else {
                vibrator.vibrate(timings, -1)
            }
        } catch (_: Exception) {
        }
    }

    private fun loadLocalMobileApp() {
        modeLabel.text = "GPS + Çevrimdışı Pusula & Adım Modu"
        webView.loadUrl("file:///android_asset/mobile_app.html")
    }

    private fun loadRemoteServer(url: String) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "http://$url"
        modeLabel.text = "Uzak Modül Sunucusu: $normalized"
        webView.loadUrl(normalized)
    }

    private fun showConnectionDialog() {
        val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
        val current = prefs.getString(keyServerUrl, "http://192.168.1.100:8000") ?: ""

        val input = EditText(this).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(current)
            hint = "Örn: http://192.168.1.35:8000"
        }

        AlertDialog.Builder(this)
            .setTitle("Çalışma Modu Seçin")
            .setMessage(
                "Uygulama internet olmadan telefonun SQLite veritabanı ve sensörleriyle tam çevrimdışı çalışır. " +
                    "İsterseniz aynı Wi-Fi ağındaki yerel kampüs sunucusuna da bağlanabilirsiniz."
            )
            .setView(input)
            .setPositiveButton("Sunucuya Bağlan") { _, _ ->
                val target = input.text.toString().trim()
                if (target.isNotEmpty()) {
                    prefs.edit().putString(keyServerUrl, target).apply()
                    loadRemoteServer(target)
                }
            }
            .setNeutralButton("Çevrimdışı Mod") { _, _ ->
                prefs.edit().remove(keyServerUrl).apply()
                loadLocalMobileApp()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqVoiceCode && resultCode == RESULT_OK && data != null) {
            val matches = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank() && ::webView.isInitialized) {
                val escaped = JSONObject.quote(spoken)
                webView.post {
                    webView.evaluateJavascript(
                        "if(window.onNativeVoiceCommand) window.onNativeVoiceCommand($escaped);",
                        null
                    )
                }
            }
        } else if (requestCode == reqDocPickCode && resultCode == RESULT_OK && data != null) {
            val uri = data.data ?: return
            Thread {
                val res = DocumentTextExtractor.extractFromUri(contentResolver, uri)
                val json = JSONObject()
                    .put("ok", res.ok)
                    .put("file_name", res.fileName)
                    .put("file_type", res.fileType)
                    .put("text", res.text)
                    .put("error", res.error)
                    .toString()
                val escaped = JSONObject.quote(json)
                if (::webView.isInitialized) {
                    webView.post {
                        webView.evaluateJavascript(
                            "if(window.onNativeDocumentPicked) window.onNativeDocumentPicked(JSON.parse($escaped));",
                            null
                        )
                    }
                }
            }.start()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    inner class AndroidBridge {

        @JavascriptInterface
        fun getModules(): String {
            dbHelper.ensureSeeded()
            val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
            val active = prefs.getString(keyActiveModule, "maun_tam_kampus") ?: "maun_tam_kampus"
            return JSONObject()
                .put("ok", true)
                .put("active_module_id", active)
                .put("modules", dbHelper.listModules())
                .toString()
        }

        @JavascriptInterface
        fun setActiveModule(moduleId: String): String {
            getSharedPreferences(prefsName, MODE_PRIVATE)
                .edit()
                .putString(keyActiveModule, moduleId)
                .apply()
            return dbHelper.getModuleDetail(moduleId).toString()
        }

        @JavascriptInterface
        fun getModuleDetail(moduleId: String): String {
            return dbHelper.getModuleDetail(moduleId).toString()
        }

        @JavascriptInterface
        fun findNodeByCode(moduleId: String, code: String): String {
            return dbHelper.findNodeByLandmarkCode(moduleId, code).toString()
        }

        @JavascriptInterface
        fun findNearestNode(moduleId: String, lat: Double, lon: Double): String {
            return dbHelper.findNearestNode(moduleId, lat, lon).toString()
        }

        @JavascriptInterface
        fun requestGpsFix() {
            runOnUiThread { ensureLocationPermissionAndStart(silent = false) }
        }

        @JavascriptInterface
        fun getGpsSnapshot(): String {
            return JSONObject()
                .put("has_fix", hasGpsFix)
                .put("lat", lastLat)
                .put("lon", lastLon)
                .put("accuracy", lastAccuracy.toDouble())
                .toString()
        }

        @JavascriptInterface
        fun getAmbientLight(): String {
            return JSONObject()
                .put("available", lightSensor != null)
                .put("lux", currentLux.toDouble())
                .toString()
        }

        @JavascriptInterface
        fun findRoute(
            moduleId: String,
            fromId: String,
            toId: String,
            avoidStairs: Boolean,
            preferTactile: Boolean,
            stepLengthCm: Int
        ): String {
            val detail = dbHelper.getModuleDetail(moduleId)
            return WayfinderEngine.findRoute(
                moduleDetail = detail,
                fromId = fromId,
                toId = toId,
                avoidStairs = avoidStairs,
                preferTactile = preferTactile,
                stepLengthCm = stepLengthCm,
                currentHeadingDeg = currentHeadingDeg
            ).toString()
        }

        @JavascriptInterface
        fun getNearbyNodes(moduleId: String, currentNodeId: String, stepLengthCm: Int): String {
            val detail = dbHelper.getModuleDetail(moduleId)
            return WayfinderEngine.getNearbyNodes(
                moduleDetail = detail,
                currentNodeId = currentNodeId,
                headingDeg = currentHeadingDeg,
                stepLengthCm = stepLengthCm
            ).toString()
        }

        @JavascriptInterface
        fun reportHazard(
            moduleId: String,
            targetType: String,
            targetId: String,
            category: String,
            description: String,
            authorName: String,
            lat: Double,
            lon: Double,
            radiusM: Int
        ): String {
            return dbHelper.reportHazard(
                moduleId, targetType, targetId, category, description, authorName, lat, lon, radiusM
            ).toString()
        }

        @JavascriptInterface
        fun resolveHazard(hazardId: Int): String {
            return dbHelper.resolveHazard(hazardId).toString()
        }

        @JavascriptInterface
        fun addNode(
            moduleId: String,
            nodeId: String,
            name: String,
            zone: String,
            floor: Int,
            nodeType: String,
            landmarkCode: String,
            tactileInfo: String,
            description: String,
            lat: Double,
            lon: Double
        ): String {
            return dbHelper.addNode(
                moduleId, nodeId, name, zone, floor, nodeType, landmarkCode, tactileInfo, description, lat, lon
            ).toString()
        }

        @JavascriptInterface
        fun addEdge(
            moduleId: String,
            fromId: String,
            toId: String,
            distanceM: Double,
            steps: Int,
            bearingDeg: Int,
            hasTactilePaving: Boolean,
            hasStairs: Boolean,
            stairCount: Int,
            surfaceType: String,
            instructionFwd: String,
            instructionRev: String
        ): String {
            return dbHelper.addEdge(
                moduleId, fromId, toId, distanceM, steps, bearingDeg,
                hasTactilePaving, hasStairs, stairCount, surfaceType, instructionFwd, instructionRev
            ).toString()
        }

        @JavascriptInterface
        fun createStarterModule(
            name: String,
            institution: String,
            region: String,
            floorCount: Int,
            roomsPerFloor: Int
        ): String {
            val res = dbHelper.createStarterModule(name, institution, region, floorCount, roomsPerFloor)
            if (res.optBoolean("ok", false)) {
                setActiveModule(res.getString("module_id"))
            }
            return res.toString()
        }

        @JavascriptInterface
        fun importModuleJson(rawJson: String): String {
            val res = dbHelper.importModuleFromJsonString(rawJson)
            if (res.optBoolean("ok", false)) {
                setActiveModule(res.getString("module_id"))
            }
            return res.toString()
        }

        @JavascriptInterface
        fun exportModuleJson(moduleId: String): String {
            return dbHelper.exportModuleJson(moduleId)
        }

        @JavascriptInterface
        fun speak(text: String, interrupt: Boolean) {
            runOnUiThread { speakInternal(text, interrupt) }
        }

        @JavascriptInterface
        fun stopSpeak() {
            runOnUiThread { stopSpeakingInternal() }
        }

        @JavascriptInterface
        fun setSpeechRate(rate: Float) {
            speechRate = rate.coerceIn(0.6f, 1.8f)
            runOnUiThread {
                if (::tts.isInitialized && ttsReady) {
                    tts.setSpeechRate(speechRate)
                }
            }
        }

        @JavascriptInterface
        fun vibrate(kind: String) {
            runOnUiThread { vibrateInternal(kind) }
        }

        @JavascriptInterface
        fun startNavigationSensors(active: Boolean) {
            navSensorsActive = active
            if (active) {
                sessionSteps = 0
            }
        }

        @JavascriptInterface
        fun getSensorSnapshot(): String {
            return JSONObject()
                .put("heading_deg", currentHeadingDeg)
                .put("session_steps", sessionSteps)
                .put("nav_active", navSensorsActive)
                .put("has_compass", rotationSensor != null || (hasAccel && hasMag))
                .put("has_step_sensor", stepDetectorSensor != null || accelSensor != null)
                .toString()
        }

        @JavascriptInterface
        fun startVoiceCommand() {
            runOnUiThread {
                stopSpeakingInternal()
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Örn: Kütüphaneye git, Yemekhane, Neredeyim, Çevremi tara")
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, reqVoiceCode)
                } catch (_: ActivityNotFoundException) {
                    speakInternal("Bu cihazda ses tanıma servisi bulunamadı. Hızlı hedef butonlarını kullanabilirsiniz.", true)
                    webView.evaluateJavascript(
                        "if(window.onNativeVoiceUnavailable) window.onNativeVoiceUnavailable();",
                        null
                    )
                }
            }
        }

        @JavascriptInterface
        fun shareText(title: String, content: String) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, content)
            }
            runOnUiThread {
                startActivity(Intent.createChooser(intent, title))
            }
        }

        @JavascriptInterface
        fun speakNote(text: String) {
            runOnUiThread { speakInternal(text, true, "note_") }
        }

        @JavascriptInterface
        fun getStudyNotes(): String {
            return JSONObject()
                .put("ok", true)
                .put("notes", dbHelper.listStudyNotes())
                .toString()
        }

        @JavascriptInterface
        fun saveStudyNote(
            courseName: String,
            title: String,
            examType: String,
            authorName: String,
            sourceFile: String,
            contentText: String
        ): String {
            return dbHelper.saveStudyNote(courseName, title, examType, authorName, sourceFile, contentText).toString()
        }

        @JavascriptInterface
        fun updateStudyNoteProgress(noteId: Int, paragraphIndex: Int): String {
            return dbHelper.updateStudyNoteProgress(noteId, paragraphIndex).toString()
        }

        @JavascriptInterface
        fun deleteStudyNote(noteId: Int): String {
            return dbHelper.deleteStudyNote(noteId).toString()
        }

        @JavascriptInterface
        fun pickStudyDocument() {
            runOnUiThread {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf(
                            "application/pdf",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                            "text/plain",
                            "text/markdown"
                        )
                    )
                }
                try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, reqDocPickCode)
                } catch (_: Exception) {
                    speakInternal("Dosya seçici açılamadı.", true)
                }
            }
        }
    }
}
