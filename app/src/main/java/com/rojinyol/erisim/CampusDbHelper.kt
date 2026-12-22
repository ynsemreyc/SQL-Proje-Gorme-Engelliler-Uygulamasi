package com.rojinyol.erisim

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

class CampusDbHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "rojinyol_erisim.db"
        private const val DB_VERSION = 3

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            if ((lat1 == 0.0 && lon1 == 0.0) || (lat2 == 0.0 && lon2 == 0.0)) return 0.0
            val r = 6371000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }

        fun initialBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLon = Math.toRadians(lon2 - lon1)
            val y = sin(dLon) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
            val deg = Math.toDegrees(atan2(y, x)).roundToInt()
            return ((deg % 360) + 360) % 360
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS modules (
                module_id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                institution TEXT NOT NULL,
                region TEXT NOT NULL,
                category TEXT NOT NULL,
                version TEXT NOT NULL,
                description TEXT NOT NULL,
                default_node_id TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS nodes (
                module_id TEXT NOT NULL,
                node_id TEXT NOT NULL,
                name TEXT NOT NULL,
                zone TEXT NOT NULL,
                floor INTEGER NOT NULL,
                node_type TEXT NOT NULL,
                landmark_code TEXT NOT NULL,
                tactile_info TEXT NOT NULL,
                description TEXT NOT NULL,
                lat REAL NOT NULL DEFAULT 0.0,
                lon REAL NOT NULL DEFAULT 0.0,
                PRIMARY KEY (module_id, node_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS edges (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                module_id TEXT NOT NULL,
                from_id TEXT NOT NULL,
                to_id TEXT NOT NULL,
                distance_m REAL NOT NULL,
                steps INTEGER NOT NULL,
                bearing_deg INTEGER NOT NULL,
                accessible_no_stairs INTEGER NOT NULL,
                has_tactile_paving INTEGER NOT NULL,
                has_stairs INTEGER NOT NULL,
                stair_count INTEGER NOT NULL,
                surface_type TEXT NOT NULL,
                instruction_fwd TEXT NOT NULL,
                instruction_rev TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS hazards (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                module_id TEXT NOT NULL,
                target_type TEXT NOT NULL,
                target_id TEXT NOT NULL,
                category TEXT NOT NULL,
                description TEXT NOT NULL,
                author_name TEXT NOT NULL DEFAULT 'Kullanıcı',
                lat REAL NOT NULL DEFAULT 0.0,
                lon REAL NOT NULL DEFAULT 0.0,
                radius_m INTEGER NOT NULL DEFAULT 30,
                active INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS study_notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                course_name TEXT NOT NULL,
                title TEXT NOT NULL,
                exam_type TEXT NOT NULL,
                author_name TEXT NOT NULL,
                source_file TEXT NOT NULL,
                content_text TEXT NOT NULL,
                last_paragraph INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS hazards")
            db.execSQL("DROP TABLE IF EXISTS edges")
            db.execSQL("DROP TABLE IF EXISTS nodes")
            db.execSQL("DROP TABLE IF EXISTS modules")
        }
        onCreate(db)
    }

    fun ensureSeeded() {
        val db = writableDatabase
        val cursor = db.rawQuery("SELECT COUNT(*) FROM modules", null)
        var count = 0
        if (cursor.moveToFirst()) count = cursor.getInt(0)
        cursor.close()
        if (count == 0) {
            seedBuiltInModules()
        }
        val nc = db.rawQuery("SELECT COUNT(*) FROM study_notes", null)
        var noteCount = 0
        if (nc.moveToFirst()) noteCount = nc.getInt(0)
        nc.close()
        if (noteCount == 0) {
            seedSampleStudyNotes()
        }
    }

    private fun seedSampleStudyNotes() {
        saveStudyNote(
            courseName = "Eğitim Psikolojisi",
            title = "Vize Hazırlık — Gelişim Kuramları Özeti",
            examType = "Vize",
            authorName = "Ayşe (Sınıf Arkadaşı)",
            sourceFile = "egitim_psikolojisi_vize.pdf",
            contentText = "Bölüm 1: Bilişsel Gelişim ve Piaget. Jean Piaget'e göre çocuklar dünyayı şemalar aracılığıyla anlamlandırır. Özümleme, yeni bilginin var olan şemaya eklenmesidir; uyumsama ise yeni bilgiye göre mevcut şemanın değiştirilmesidir.\n\n" +
                "Bölüm 2: Piaget'in Dönemleri. Duyusal motor dönem 0-2 yaş aralığındadır ve temel kazanımı nesne sürekliliğidir. İşlem öncesi dönem 2-7 yaş arasındadır; benmerkezcilik ve korunum ilkesinin henüz kazanılmaması bu dönemin ayırt edici özelliğidir. Somut işlemler dönemi 7-11 yaş arasında tersine çevirebilme ve korunum kazanımı ile öne çıkar.\n\n" +
                "Bölüm 3: Vygotsky ve Yakınsal Gelişim Alanı. Lev Vygotsky öğrenmede sosyal etkileşimi merkeze alır. Yakınsal Gelişim Alanı, öğrencinin tek başına yapabildikleri ile bir rehber desteğiyle yapabilecekleri arasındaki farktır. Sınavda yapı iskelesi kavramı ile birlikte sıkça sorulur."
        )
        saveStudyNote(
            courseName = "Özel Eğitim ve Kaynaştırma",
            title = "Final Notları — Erişilebilir Öğretim Uyarlamaları",
            examType = "Final",
            authorName = "Mehmet (Gönüllü Not Paylaşımı)",
            sourceFile = "ozel_egitim_final.docx",
            contentText = "1. Bireyselleştirilmiş Eğitim Programı (BEP): Özel gereksinimli öğrencinin gelişim düzeyine göre hazırlanan yazılı öğretim planıdır. Aile, sınıf öğretmeni ve rehberlik birimi ortak çalışır.\n\n" +
                "2. Görme Yetersizliği Olan Öğrenciler İçin Uyarlamalar: Ders materyallerinin sesli kitap, büyük punto veya Braille kabartma formatında sunulması; sözlü yönergelerin somut ve net verilmesi esastır.\n\n" +
                "3. Evrensel Tasarım İlkeleri: Eğitim ortamları ve dijital kaynaklar baştan tüm öğrencilerin erişebileceği şekilde çoklu sunum ve çoklu ifade biçimleriyle tasarlanmalıdır."
        )
    }

    private fun seedBuiltInModules() {
        importModuleFromJson(buildMaunFullCampusModule(), overwrite = true)
        importModuleFromJson(buildHastaneMetroModule(), overwrite = true)

        // Ornek topluluk geri bildirim uyarilari
        reportHazard(
            moduleId = "maun_tam_kampus",
            targetType = "node",
            targetId = "gazze_mescidi",
            category = "roadwork",
            description = "Gazze Mescidi ile Kütüphane arasındaki yaya yolunda kaldırım taşları onarılıyor.",
            authorName = "Kampüs Gönüllüsü",
            lat = 38.77034,
            lon = 41.42366,
            radiusM = 35
        )
    }

    fun sanitizeId(raw: String?, fallback: String): String {
        val trMap = mapOf(
            'ç' to 'c', 'ğ' to 'g', 'ı' to 'i', 'ö' to 'o', 'ş' to 's', 'ü' to 'u',
            'Ç' to 'c', 'Ğ' to 'g', 'İ' to 'i', 'Ö' to 'o', 'Ş' to 's', 'Ü' to 'u'
        )
        val mapped = (raw ?: "").map { trMap[it] ?: it }.joinToString("")
        val cleaned = mapped
            .trim()
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9_]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        return if (cleaned.isEmpty()) fallback else cleaned.take(48)
    }

    fun listModules(): JSONArray {
        ensureSeeded()
        val db = readableDatabase
        val arr = JSONArray()
        val c = db.rawQuery(
            """
            SELECT m.module_id, m.name, m.institution, m.region, m.category, m.version,
                   m.description, m.default_node_id,
                   (SELECT COUNT(*) FROM nodes n WHERE n.module_id = m.module_id) AS node_count,
                   (SELECT COUNT(*) FROM edges e WHERE e.module_id = m.module_id) AS edge_count,
                   (SELECT COUNT(*) FROM hazards h WHERE h.module_id = m.module_id AND h.active = 1) AS hazard_count
            FROM modules m
            ORDER BY m.created_at ASC
            """.trimIndent(),
            null
        )
        while (c.moveToNext()) {
            arr.put(
                JSONObject()
                    .put("module_id", c.getString(0))
                    .put("name", c.getString(1))
                    .put("institution", c.getString(2))
                    .put("region", c.getString(3))
                    .put("category", c.getString(4))
                    .put("version", c.getString(5))
                    .put("description", c.getString(6))
                    .put("default_node_id", c.getString(7))
                    .put("node_count", c.getInt(8))
                    .put("edge_count", c.getInt(9))
                    .put("hazard_count", c.getInt(10))
            )
        }
        c.close()
        return arr
    }

    fun getModuleDetail(moduleId: String): JSONObject {
        ensureSeeded()
        val db = readableDatabase
        val modCursor = db.rawQuery(
            "SELECT module_id, name, institution, region, category, version, description, default_node_id FROM modules WHERE module_id = ?",
            arrayOf(moduleId)
        )
        if (!modCursor.moveToFirst()) {
            modCursor.close()
            return JSONObject().put("ok", false).put("error", "Modül bulunamadı: $moduleId")
        }
        val out = JSONObject()
            .put("ok", true)
            .put("module_id", modCursor.getString(0))
            .put("name", modCursor.getString(1))
            .put("institution", modCursor.getString(2))
            .put("region", modCursor.getString(3))
            .put("category", modCursor.getString(4))
            .put("version", modCursor.getString(5))
            .put("description", modCursor.getString(6))
            .put("default_node_id", modCursor.getString(7))
        modCursor.close()

        val nodes = JSONArray()
        val nc = db.rawQuery(
            "SELECT node_id, name, zone, floor, node_type, landmark_code, tactile_info, description, lat, lon FROM nodes WHERE module_id = ? ORDER BY floor ASC, name ASC",
            arrayOf(moduleId)
        )
        while (nc.moveToNext()) {
            nodes.put(
                JSONObject()
                    .put("node_id", nc.getString(0))
                    .put("name", nc.getString(1))
                    .put("zone", nc.getString(2))
                    .put("floor", nc.getInt(3))
                    .put("node_type", nc.getString(4))
                    .put("landmark_code", nc.getString(5))
                    .put("tactile_info", nc.getString(6))
                    .put("description", nc.getString(7))
                    .put("lat", nc.getDouble(8))
                    .put("lon", nc.getDouble(9))
            )
        }
        nc.close()
        out.put("nodes", nodes)

        val edges = JSONArray()
        val ec = db.rawQuery(
            """
            SELECT id, from_id, to_id, distance_m, steps, bearing_deg, accessible_no_stairs,
                   has_tactile_paving, has_stairs, stair_count, surface_type, instruction_fwd, instruction_rev
            FROM edges WHERE module_id = ?
            """.trimIndent(),
            arrayOf(moduleId)
        )
        while (ec.moveToNext()) {
            edges.put(
                JSONObject()
                    .put("id", ec.getInt(0))
                    .put("from_id", ec.getString(1))
                    .put("to_id", ec.getString(2))
                    .put("distance_m", ec.getDouble(3))
                    .put("steps", ec.getInt(4))
                    .put("bearing_deg", ec.getInt(5))
                    .put("accessible_no_stairs", ec.getInt(6) == 1)
                    .put("has_tactile_paving", ec.getInt(7) == 1)
                    .put("has_stairs", ec.getInt(8) == 1)
                    .put("stair_count", ec.getInt(9))
                    .put("surface_type", ec.getString(10))
                    .put("instruction_fwd", ec.getString(11))
                    .put("instruction_rev", ec.getString(12))
            )
        }
        ec.close()
        out.put("edges", edges)

        val hazards = JSONArray()
        val hc = db.rawQuery(
            "SELECT id, target_type, target_id, category, description, author_name, lat, lon, radius_m, active, created_at FROM hazards WHERE module_id = ? ORDER BY active DESC, id DESC",
            arrayOf(moduleId)
        )
        while (hc.moveToNext()) {
            hazards.put(
                JSONObject()
                    .put("id", hc.getInt(0))
                    .put("target_type", hc.getString(1))
                    .put("target_id", hc.getString(2))
                    .put("category", hc.getString(3))
                    .put("description", hc.getString(4))
                    .put("author_name", hc.getString(5))
                    .put("lat", hc.getDouble(6))
                    .put("lon", hc.getDouble(7))
                    .put("radius_m", hc.getInt(8))
                    .put("active", hc.getInt(9) == 1)
                    .put("created_at", hc.getLong(10))
            )
        }
        hc.close()
        out.put("hazards", hazards)
        return out
    }

    fun findNodeByLandmarkCode(moduleId: String, code: String): JSONObject {
        val clean = code.trim().uppercase(Locale.US)
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT node_id, name, zone, floor, description, lat, lon FROM nodes WHERE module_id = ? AND (UPPER(landmark_code) = ? OR UPPER(node_id) = ?) LIMIT 1",
            arrayOf(moduleId, clean, clean)
        )
        val res = JSONObject()
        if (c.moveToFirst()) {
            res.put("ok", true)
                .put("node_id", c.getString(0))
                .put("name", c.getString(1))
                .put("zone", c.getString(2))
                .put("floor", c.getInt(3))
                .put("description", c.getString(4))
                .put("lat", c.getDouble(5))
                .put("lon", c.getDouble(6))
        } else {
            res.put("ok", false).put("error", "İşaret kodu bulunamadı: $code")
        }
        c.close()
        return res
    }

    fun findNearestNode(moduleId: String, lat: Double, lon: Double): JSONObject {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT node_id, name, zone, floor, tactile_info, lat, lon FROM nodes WHERE module_id = ? AND lat != 0.0 AND lon != 0.0",
            arrayOf(moduleId)
        )
        var bestId = ""
        var bestName = ""
        var bestZone = ""
        var bestTactile = ""
        var bestLat = 0.0
        var bestLon = 0.0
        var bestDist = Double.MAX_VALUE
        while (c.moveToNext()) {
            val nLat = c.getDouble(5)
            val nLon = c.getDouble(6)
            val d = haversineMeters(lat, lon, nLat, nLon)
            if (d < bestDist) {
                bestDist = d
                bestId = c.getString(0)
                bestName = c.getString(1)
                bestZone = c.getString(2)
                bestTactile = c.getString(4)
                bestLat = nLat
                bestLon = nLon
            }
        }
        c.close()
        if (bestId.isEmpty()) {
            return JSONObject().put("ok", false).put("error", "Bu modülde GPS koordinatlı nokta bulunamadı.")
        }
        return JSONObject()
            .put("ok", true)
            .put("node_id", bestId)
            .put("name", bestName)
            .put("zone", bestZone)
            .put("tactile_info", bestTactile)
            .put("lat", bestLat)
            .put("lon", bestLon)
            .put("distance_m", (bestDist * 10.0).roundToInt() / 10.0)
    }

    fun reportHazard(
        moduleId: String,
        targetType: String,
        targetId: String,
        category: String,
        description: String,
        authorName: String = "Kullanıcı",
        lat: Double = 0.0,
        lon: Double = 0.0,
        radiusM: Int = 30
    ): JSONObject {
        val db = writableDatabase
        var hLat = lat
        var hLon = lon
        if (hLat == 0.0 && hLon == 0.0 && targetType == "node" && targetId.isNotBlank()) {
            val nc = db.rawQuery(
                "SELECT lat, lon FROM nodes WHERE module_id = ? AND node_id = ? LIMIT 1",
                arrayOf(moduleId, targetId)
            )
            if (nc.moveToFirst()) {
                hLat = nc.getDouble(0)
                hLon = nc.getDouble(1)
            }
            nc.close()
        }
        val cleanCat = when (category) {
            "blocked", "roadwork", "obstacle", "caution" -> category
            else -> "caution"
        }
        val cv = ContentValues().apply {
            put("module_id", moduleId)
            put("target_type", targetType)
            put("target_id", targetId)
            put("category", cleanCat)
            put("description", description.trim())
            put("author_name", authorName.trim().ifBlank { "Kullanıcı" })
            put("lat", hLat)
            put("lon", hLon)
            put("radius_m", radiusM.coerceIn(10, 150))
            put("active", 1)
            put("created_at", System.currentTimeMillis())
        }
        val id = db.insert("hazards", null, cv)
        return JSONObject().put("ok", id > 0).put("hazard_id", id)
    }

    fun resolveHazard(hazardId: Int): JSONObject {
        val db = writableDatabase
        val cv = ContentValues().apply { put("active", 0) }
        val updated = db.update("hazards", cv, "id = ?", arrayOf(hazardId.toString()))
        return JSONObject().put("ok", updated > 0)
    }

    fun addNode(
        moduleId: String,
        nodeIdRaw: String,
        name: String,
        zone: String,
        floor: Int,
        nodeType: String,
        landmarkCode: String,
        tactileInfo: String,
        description: String,
        lat: Double = 0.0,
        lon: Double = 0.0
    ): JSONObject {
        val nodeId = sanitizeId(nodeIdRaw.ifBlank { name }, "nokta_${System.currentTimeMillis() % 10000}")
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("module_id", moduleId)
            put("node_id", nodeId)
            put("name", name.trim())
            put("zone", zone.trim().ifBlank { "Ana Bina" })
            put("floor", floor)
            put("node_type", nodeType.ifBlank { "room" })
            put("landmark_code", landmarkCode.trim().uppercase(Locale.US))
            put("tactile_info", tactileInfo.trim())
            put("description", description.trim())
            put("lat", lat)
            put("lon", lon)
        }
        db.insertWithOnConflict("nodes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return JSONObject().put("ok", true).put("node_id", nodeId)
    }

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
    ): JSONObject {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("module_id", moduleId)
            put("from_id", fromId)
            put("to_id", toId)
            put("distance_m", distanceM.coerceAtLeast(1.0))
            put("steps", steps.coerceAtLeast(1))
            put("bearing_deg", ((bearingDeg % 360) + 360) % 360)
            put("accessible_no_stairs", if (hasStairs) 0 else 1)
            put("has_tactile_paving", if (hasTactilePaving) 1 else 0)
            put("has_stairs", if (hasStairs) 1 else 0)
            put("stair_count", if (hasStairs) stairCount.coerceAtLeast(1) else 0)
            put("surface_type", surfaceType.ifBlank { "İç Mekan Zemin" })
            put("instruction_fwd", instructionFwd.trim())
            put("instruction_rev", instructionRev.trim())
        }
        val id = db.insert("edges", null, cv)
        return JSONObject().put("ok", id > 0).put("edge_id", id)
    }

    fun createStarterModule(
        name: String,
        institution: String,
        region: String,
        floorCountIn: Int,
        roomsPerFloorIn: Int
    ): JSONObject {
        val floorCount = floorCountIn.coerceIn(1, 5)
        val roomsPerFloor = roomsPerFloorIn.coerceIn(2, 8)
        val moduleId = sanitizeId("${institution}_${name}", "ozel_modul_${System.currentTimeMillis() % 10000}")

        val nodes = JSONArray()
        val edges = JSONArray()

        nodes.put(node("ana_giris", "$name Ana Giriş", "Zemin Kat", 0, "entrance", "${moduleId.take(6).uppercase(Locale.US)}-GIRIS", "Giriş kapısından itibaren sarı kılavuz iz başlıyor.", "$institution - $name ana giriş noktası. Sağda danışma bulunur.", 0.0, 0.0))

        var prevHub = "ana_giris"
        for (f in 0 until floorCount) {
            val hubId = "kat_${f}_hol"
            val floorLabel = if (f == 0) "Zemin Kat" else "$f. Kat"
            nodes.put(node(hubId, "$floorLabel Asansör & Koridor Holü", floorLabel, f, if (f == 0) "junction" else "elevator", "${moduleId.take(6).uppercase(Locale.US)}-K$f", "Hissedilebilir yüzey asansör düğmelerine kadar uzanır.", "$floorLabel ana dağılım holü ve sesli asansör kapısı.", 0.0, 0.0))

            if (f == 0) {
                edges.put(edge("ana_giris", hubId, 10.0, 15, 0, true, false, 0, "Sarı Kılavuz İz", "Ana girişten kuzey yönünde kılavuz izi takip ederek 15 adım ilerleyin; zemin holüne ulaşacaksınız.", "Zemin holden güney yönünde 15 adım ilerleyerek ana çıkış kapısına ulaşın."))
            } else {
                edges.put(edge(prevHub, hubId, 5.0, 8, 90, true, false, 0, "Sesli Asansör", "Sesli asansöre binin ve $f. kat düğmesine basın. Kapıdan çıkınca $floorLabel holündesiniz.", "Sesli asansörle bir alt kata inin."))
            }
            prevHub = hubId

            for (r in 1..roomsPerFloor) {
                val roomId = "k${f}_oda_$r"
                val isLeft = r % 2 == 1
                val bearing = if (isLeft) 270 else 90
                val dist = (r * 6 + 4).toDouble()
                val steps = (dist / 0.65).toInt()
                val roomLabel = when {
                    f == 0 && r == 1 -> "Danışma ve Engelli Destek Noktası"
                    f == 0 && r == 2 -> "Engelsiz Lavabo"
                    else -> "Derslik / Ofis ${f}0$r"
                }
                val nType = when {
                    f == 0 && r == 1 -> "office"
                    f == 0 && r == 2 -> "restroom"
                    else -> "room"
                }
                nodes.put(node(roomId, roomLabel, floorLabel, f, nType, "${moduleId.take(6).uppercase(Locale.US)}-${f}0$r", "Kapı yanında kabartma Braille kapı etiketi bulunur.", "$floorLabel koridorunda yer alan $roomLabel.", 0.0, 0.0))
                edges.put(edge(hubId, roomId, dist, steps, bearing, true, false, 0, "Düz Koridor", "$floorLabel holünden ${if (isLeft) "sol" else "sağ"} koridora dönüp $steps adım ilerleyin. $roomLabel kapısındasiniz.", "$roomLabel kapısından koridora çıkıp $steps adım yürüyerek asansör holüne dönün."))
            }
        }

        val modJson = JSONObject()
            .put("module_id", moduleId)
            .put("name", name.trim())
            .put("institution", institution.trim())
            .put("region", region.trim().ifBlank { "Türkiye" })
            .put("category", "Özel Modül")
            .put("version", "1.0")
            .put("description", "$institution için üretilen modüler iç mekan haritası ($floorCount kat, kat başına $roomsPerFloor bölüm).")
            .put("default_node_id", "ana_giris")
            .put("nodes", nodes)
            .put("edges", edges)

        return importModuleFromJson(modJson, overwrite = true)
    }

    fun importModuleFromJsonString(rawJson: String): JSONObject {
        return try {
            val obj = JSONObject(rawJson)
            importModuleFromJson(obj, overwrite = true)
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", "Geçersiz JSON modülü: ${e.message}")
        }
    }

    fun importModuleFromJson(obj: JSONObject, overwrite: Boolean = true): JSONObject {
        val rawId = obj.optString("module_id", "")
        val name = obj.optString("name", "").ifBlank { return JSONObject().put("ok", false).put("error", "Modül adı eksik") }
        val moduleId = sanitizeId(rawId.ifBlank { name }, "modul_${System.currentTimeMillis() % 10000}")
        val nodes = obj.optJSONArray("nodes") ?: JSONArray()
        val edges = obj.optJSONArray("edges") ?: JSONArray()
        if (nodes.length() == 0) {
            return JSONObject().put("ok", false).put("error", "Modülde en az bir nokta (node) olmalıdır.")
        }

        val db = writableDatabase
        db.beginTransaction()
        try {
            if (overwrite) {
                db.delete("edges", "module_id = ?", arrayOf(moduleId))
                db.delete("nodes", "module_id = ?", arrayOf(moduleId))
                db.delete("modules", "module_id = ?", arrayOf(moduleId))
            }

            val defaultNodeId = obj.optString("default_node_id", nodes.getJSONObject(0).optString("node_id"))
            val modCv = ContentValues().apply {
                put("module_id", moduleId)
                put("name", name)
                put("institution", obj.optString("institution", "Kurum Belirtilmedi"))
                put("region", obj.optString("region", "Türkiye"))
                put("category", obj.optString("category", "Kampüs"))
                put("version", obj.optString("version", "1.0"))
                put("description", obj.optString("description", ""))
                put("default_node_id", defaultNodeId)
                put("created_at", System.currentTimeMillis())
            }
            db.insert("modules", null, modCv)

            for (i in 0 until nodes.length()) {
                val n = nodes.getJSONObject(i)
                val nCv = ContentValues().apply {
                    put("module_id", moduleId)
                    put("node_id", n.getString("node_id"))
                    put("name", n.getString("name"))
                    put("zone", n.optString("zone", "Ana Bölge"))
                    put("floor", n.optInt("floor", 0))
                    put("node_type", n.optString("node_type", "junction"))
                    put("landmark_code", n.optString("landmark_code", ""))
                    put("tactile_info", n.optString("tactile_info", ""))
                    put("description", n.optString("description", ""))
                    put("lat", n.optDouble("lat", 0.0))
                    put("lon", n.optDouble("lon", 0.0))
                }
                db.insertWithOnConflict("nodes", null, nCv, SQLiteDatabase.CONFLICT_REPLACE)
            }

            for (i in 0 until edges.length()) {
                val e = edges.getJSONObject(i)
                val hasStairs = e.optBoolean("has_stairs", false)
                val eCv = ContentValues().apply {
                    put("module_id", moduleId)
                    put("from_id", e.getString("from_id"))
                    put("to_id", e.getString("to_id"))
                    put("distance_m", e.optDouble("distance_m", 10.0))
                    put("steps", e.optInt("steps", 15))
                    put("bearing_deg", e.optInt("bearing_deg", 0))
                    put("accessible_no_stairs", if (e.optBoolean("accessible_no_stairs", !hasStairs)) 1 else 0)
                    put("has_tactile_paving", if (e.optBoolean("has_tactile_paving", false)) 1 else 0)
                    put("has_stairs", if (hasStairs) 1 else 0)
                    put("stair_count", e.optInt("stair_count", 0))
                    put("surface_type", e.optString("surface_type", "Normal Zemin"))
                    put("instruction_fwd", e.optString("instruction_fwd", ""))
                    put("instruction_rev", e.optString("instruction_rev", ""))
                }
                db.insert("edges", null, eCv)
            }
            db.setTransactionSuccessful()
            return JSONObject()
                .put("ok", true)
                .put("module_id", moduleId)
                .put("name", name)
                .put("node_count", nodes.length())
                .put("edge_count", edges.length())
        } finally {
            db.endTransaction()
        }
    }

    fun exportModuleJson(moduleId: String): String {
        val detail = getModuleDetail(moduleId)
        if (!detail.optBoolean("ok", false)) return detail.toString(2)
        detail.remove("ok")
        detail.remove("hazards")
        return detail.toString(2)
    }

    // -------------------------------------------------------------------------
    // GERCEK HARITA KOORDINATLI MUS ALPARSLAN UNIVERSITESI TAM KULLIYE MODULU
    // (Kaynak: harita.alparslan.edu.tr resmi yerleske koordinatlari)
    // -------------------------------------------------------------------------

    private fun buildMaunFullCampusModule(): JSONObject {
        val coords = mapOf(
            "cagri_bey_kapisi" to Pair(38.76961, 41.42859),
            "kyk_kiz_yurdu" to Pair(38.76787, 41.43575),
            "rektorluk" to Pair(38.76969, 41.42710),
            "alparslan_cami" to Pair(38.76630, 41.42650),
            "idari_hizmetler" to Pair(38.77007, 41.42589),
            "kongre_merkezi" to Pair(38.77101, 41.42604),
            "teknik_myo" to Pair(38.76941, 41.42540),
            "egitim_dogu_ek" to Pair(38.76864, 41.42504),
            "enstitu_binasi" to Pair(38.77035, 41.42476),
            "ogrenci_isleri" to Pair(38.77003, 41.42455),
            "kutuphane" to Pair(38.77139, 41.42453),
            "muhendislik_fak" to Pair(38.76976, 41.42424),
            "egitim_fak_giris" to Pair(38.76906, 41.42388),
            "engelsiz_birim" to Pair(38.76909, 41.42395),
            "egitim_kantin" to Pair(38.76902, 41.42380),
            "egitim_b104" to Pair(38.76912, 41.42388),
            "gazze_mescidi" to Pair(38.77034, 41.42366),
            "merkez_kavsak" to Pair(38.77035, 41.42290),
            "yemekhane" to Pair(38.77148, 41.42283),
            "dekanlik" to Pair(38.77135, 41.42172),
            "fen_edebiyat" to Pair(38.77072, 41.42138),
            "iibf" to Pair(38.77016, 41.42105),
            "iletisim_fak" to Pair(38.76982, 41.42095),
            "uygulama_spor_fak" to Pair(38.76936, 41.42188),
            "carsi_merkezi" to Pair(38.77088, 41.42017),
            "spor_salonu" to Pair(38.77030, 41.41812),
            "merkezi_lab" to Pair(38.77360, 41.42157),
            "aile_sagligi" to Pair(38.77414, 41.42184),
            "konukevi" to Pair(38.76736, 41.42201)
        )

        val names = mapOf(
            "cagri_bey_kapisi" to "Çağrı Bey Kapısı (Kampüs-Merkez Servis Durağı)",
            "kyk_kiz_yurdu" to "Muş Müştak Baba KYK Kız Öğrenci Yurdu",
            "rektorluk" to "Rektörlük Binası",
            "alparslan_cami" to "Sultan Muhammed Alparslan Camii",
            "idari_hizmetler" to "İdari Hizmetler & Sabahattin Zaim Salonu",
            "kongre_merkezi" to "1071 Malazgirt Kongre ve Kültür Merkezi",
            "teknik_myo" to "Teknik Bilimler & Sağlık Hizmetleri MYO",
            "egitim_dogu_ek" to "Eğitim Fakültesi (Hacı Bektaş-ı Veli Dersliği)",
            "enstitu_binasi" to "Ümmü Gülsüm Sak Enstitü Binası (Diş & Sağlık Bil.)",
            "ogrenci_isleri" to "Öğrenci İşleri & Yabancı Diller YO",
            "kutuphane" to "Merkezi Kütüphane & KARGEM",
            "muhendislik_fak" to "Mühendislik-Mimarlık Fakültesi",
            "egitim_fak_giris" to "Eğitim Fakültesi Ana Giriş (Nihat İnanç Derslikleri)",
            "engelsiz_birim" to "Engelsiz Öğrenci Birimi (Eğitim Fak. Zemin)",
            "egitim_kantin" to "Eğitim Fakültesi Kantini (Zemin Kat)",
            "egitim_b104" to "Eğitim Fakültesi B-104 Dersliği (1. Kat)",
            "gazze_mescidi" to "Gazze Mescidi",
            "merkez_kavsak" to "Külliye Merkez Yaya Kavşağı",
            "yemekhane" to "Personel ve Öğrenci Yemekhanesi",
            "dekanlik" to "2. Etap Dekanlık Binası",
            "fen_edebiyat" to "Fen Edebiyat Fakültesi (A & B Blok)",
            "iibf" to "İktisadi ve İdari Bilimler Fakültesi (C Blok)",
            "iletisim_fak" to "İletişim Fakültesi & Sosyal Bilimler MYO (D Blok)",
            "uygulama_spor_fak" to "Uygulamalı Bilimler & Spor Bilimleri Fak. (E Blok)",
            "carsi_merkezi" to "Çarşı Merkezi & Kız Yurdu Servis Durağı",
            "spor_salonu" to "Kapalı Spor Salonu & Yüzme Havuzu",
            "merkezi_lab" to "Merkezi Laboratuvar Binası",
            "aile_sagligi" to "Aile Sağlığı Merkezi",
            "konukevi" to "Konukevi & Restoran"
        )

        fun n(id: String, zone: String, floor: Int, type: String, code: String, tactile: String, desc: String): JSONObject {
            val c = coords[id]!!
            return node(id, names[id]!!, zone, floor, type, code, tactile, desc, c.first, c.second)
        }

        fun gEdge(
            from: String,
            to: String,
            tactile: Boolean = true,
            stairs: Boolean = false,
            stairCount: Int = 0,
            surface: String = "Kampüs Yaya Kaldırımı",
            customFwd: String = "",
            customRev: String = ""
        ): JSONObject {
            val c1 = coords[from]!!
            val c2 = coords[to]!!
            val dist = haversineMeters(c1.first, c1.second, c2.first, c2.second).coerceAtLeast(8.0)
            val steps = (dist / 0.65).roundToInt().coerceAtLeast(10)
            val brg = initialBearingDeg(c1.first, c1.second, c2.first, c2.second)
            val revBrg = (brg + 180) % 360
            val fwd = customFwd.ifBlank {
                "${names[from]} noktasından ${compassLabel(brg)} yönünde yaklaşık ${dist.roundToInt()} metre ($steps adım) ilerleyin; ${names[to]} noktasına ulaşacaksınız."
            }
            val rev = customRev.ifBlank {
                "${names[to]} noktasından ${compassLabel(revBrg)} yönünde yaklaşık ${dist.roundToInt()} metre ($steps adım) ilerleyin; ${names[from]} noktasına ulaşacaksınız."
            }
            return edge(from, to, (dist * 10.0).roundToInt() / 10.0, steps, brg, tactile, stairs, stairCount, surface, fwd, rev)
        }

        val nodes = JSONArray()
            .put(n("cagri_bey_kapisi", "Doğu Girişi", 0, "bus_stop", "MAUN-CAGRIBEY", "Ana nizamiye yanında sarı kılavuz yüzey ve güvenlik kulübesi bulunur.", "Muş-Diyarbakır yolu tarafındaki ana servis ve giriş kapısı."))
            .put(n("kyk_kiz_yurdu", "Doğu Yerleşke Dışı", 0, "entrance", "MAUN-KYK", "Yurt çıkışında yaya geçidi ve otobüs durağı vardır.", "Muş Müştak Baba KYK Kız Öğrenci Yurdu."))
            .put(n("rektorluk", "Doğu İdari Bölge", 0, "office", "MAUN-REKTORLUK", "Rektörlük girişinde rampa ve güvenlik danışması bulunur.", "Muş Alparslan Üniversitesi Rektörlük binası."))
            .put(n("alparslan_cami", "Güneydoğu Bölgesi", 0, "entrance", "MAUN-CAMI", "Avlu girişi düz taş zeminlidir.", "Sultan Muhammed Alparslan Camii."))
            .put(n("idari_hizmetler", "Merkez Doğu", 0, "office", "MAUN-IDARI", "Bina girişi geniş rampa ile sağlanır.", "İdari Hizmetler Binası, Bilgi İşlem ve SKS Daire Başkanlığı."))
            .put(n("kongre_merkezi", "Kuzeydoğu Bölgesi", 0, "entrance", "MAUN-KONGRE", "Kongre merkezi ana kapısı önünde düz meydan bulunur.", "1071 Malazgirt Kongre ve Kültür Merkezi."))
            .put(n("teknik_myo", "1. Etap Derslikler", 0, "room", "MAUN-TMYO", "Prof. Dr. Nihat İnanç Derslikleri doğu kanadı girişi.", "Teknik Bilimler MYO ve Sağlık Hizmetleri MYO."))
            .put(n("egitim_dogu_ek", "1. Etap Derslikler", 0, "room", "MAUN-EGITIM-DOGU", "Hacı Bektaş-ı Veli dersliği tarafındaki giriş.", "Eğitim Fakültesi doğu derslikleri."))
            .put(n("enstitu_binasi", "Merkez Kuzey", 0, "office", "MAUN-ENSTITU", "Ümmü Gülsüm Sak Enstitü Binası otomatik kapısı.", "Diş Hekimliği, Sağlık Bilimleri Fakültesi ve Enstitüler."))
            .put(n("ogrenci_isleri", "Merkez", 0, "office", "MAUN-OGRENCI", "Giriş holünde sol tarafta öğrenci işleri bankosu bulunur.", "Öğrenci İşleri Daire Başkanlığı ve Yabancı Diller YO."))
            .put(n("kutuphane", "Merkez Kuzey", 0, "entrance", "MAUN-KUTUPHANE", "Kütüphane rampası ve sesli asansör girişte yer alır.", "Merkezi Kütüphane ve KARGEM."))
            .put(n("muhendislik_fak", "1. Etap Derslikler", 0, "room", "MAUN-MUHENDISLIK", "Mühendislik-Mimarlık Fakültesi girişi, düz zemin.", "Mühendislik-Mimarlık Fakültesi."))
            .put(n("egitim_fak_giris", "Eğitim Fak. Zemin", 0, "entrance", "MAUN-EGITIM-GIRIS", "Engelli rampası sonrası otomatik çift kanatlı kapı, 3 adım solda danışma.", "Eğitim Fakültesi ana girişi (Farabi & Feqiye Teyran derslikleri)."))
            .put(n("engelsiz_birim", "Eğitim Fak. Zemin İç", 0, "office", "MAUN-ENGELSIZ", "Kapı yanında Braille kabartmalı oda plakası mevcut.", "Engelsiz Öğrenci Birimi."))
            .put(n("egitim_kantin", "Eğitim Fak. Zemin İç", 0, "canteen", "MAUN-KANTIN", "Sarı kılavuz iz kasa bankosunun önünde sona erer.", "Eğitim Fakültesi kantini ve dinlenme alanı."))
            .put(n("egitim_b104", "Eğitim Fak. 1. Kat İç", 1, "room", "MAUN-B104", "Sesli asansörle 1. kata çıkınca sol koridor 18 adım.", "B-104 Dersliği."))
            .put(n("gazze_mescidi", "Merkez Meydan", 0, "entrance", "MAUN-GAZZE", "Mescid önü kilit parke zeminlidir.", "Gazze Mescidi."))
            .put(n("merkez_kavsak", "Merkez Külliye", 0, "junction", "MAUN-MEYDAN", "Tüm fakülteleri ve yemekhaneyi birbirine bağlayan merkez yaya kavşağı.", "Külliye Merkez Yaya Kavşağı."))
            .put(n("yemekhane", "Merkez Kuzeybatı", 0, "canteen", "MAUN-YEMEKHANE", "Rampa girişi ve sesli kart okutma turnikesi bulunur.", "Personel ve Öğrenci Yemekhanesi."))
            .put(n("dekanlik", "2. Etap Merkez", 0, "office", "MAUN-DEKANLIK", "Dekanlık binası girişi otomatik kapılı ve rampalıdır.", "2. Etap Merkezi Derslikler Dekanlık Binası."))
            .put(n("fen_edebiyat", "2. Etap A-B Blok", 0, "room", "MAUN-FENEDEB", "A ve B Blok girişinde Braille yönlendirme levhası bulunur.", "Fen Edebiyat Fakültesi."))
            .put(n("iibf", "2. Etap C Blok", 0, "room", "MAUN-IIBF", "C Blok girişi düz zemin ve geniş kapılıdır.", "İktisadi ve İdari Bilimler Fakültesi."))
            .put(n("iletisim_fak", "2. Etap D Blok", 0, "room", "MAUN-ILETISIM", "D Blok girişinde danışma ve asansör bulunur.", "İletişim Fakültesi ve Sosyal Bilimler MYO."))
            .put(n("uygulama_spor_fak", "2. Etap E Blok", 0, "room", "MAUN-SPORFAK", "E Blok girişi güney koridora açılır.", "Uygulamalı Bilimler ve Spor Bilimleri Fakültesi."))
            .put(n("carsi_merkezi", "Batı Sosyal Alan", 0, "bus_stop", "MAUN-CARSI", "Kafeler, kırtasiye ve Kız Yurdu servis durağı önündedir.", "Çarşı Merkezi ve Kız Yurdu Servis Durağı."))
            .put(n("spor_salonu", "Batı Spor Bölgesi", 0, "entrance", "MAUN-SPOR", "Kapalı spor salonu ve havuz giriş rampası.", "Kapalı Spor Salonu ve Yüzme Havuzu."))
            .put(n("merkezi_lab", "Kuzey Araştırma", 0, "office", "MAUN-LAB", "Merkezi laboratuvar binası ön bahçesi.", "Merkezi Laboratuvar Binası."))
            .put(n("aile_sagligi", "Kuzey Sağlık", 0, "office", "MAUN-ASM", "Aile Sağlığı Merkezi giriş kapısı.", "Kampüs Aile Sağlığı Merkezi."))
            .put(n("konukevi", "Güney Yerleşke", 0, "entrance", "MAUN-KONUKEVI", "Konukevi ön giriş rampası ve restoran.", "Muş Alparslan Üniversitesi Konukevi."))

        val edges = JSONArray()
            .put(gEdge("kyk_kiz_yurdu", "cagri_bey_kapisi", true, false, 0, "Ana Yol Yaya Kaldırımı"))
            .put(gEdge("cagri_bey_kapisi", "rektorluk", true, false, 0, "Ana Kampüs Bulvarı"))
            .put(gEdge("cagri_bey_kapisi", "alparslan_cami", false, false, 0, "Güneydoğu Yaya Yolu"))
            .put(gEdge("rektorluk", "idari_hizmetler", true, false, 0, "Kaldırım + Kılavuz Şerit"))
            .put(gEdge("rektorluk", "alparslan_cami", false, false, 0, "Güney Yaya Yolu"))
            .put(gEdge("idari_hizmetler", "kongre_merkezi", true, false, 0, "Meydan Kaldırımı"))
            .put(gEdge("idari_hizmetler", "teknik_myo", true, false, 0, "Derslik Yaya Yolu"))
            .put(gEdge("idari_hizmetler", "enstitu_binasi", true, false, 0, "Kaldırım"))
            .put(gEdge("kongre_merkezi", "kutuphane", true, false, 0, "Kütüphane Bulvarı"))
            .put(gEdge("enstitu_binasi", "kutuphane", true, false, 0, "Kuzey Kaldırımı"))
            .put(gEdge("enstitu_binasi", "ogrenci_isleri", true, false, 0, "Düz Meydan Yolu"))
            .put(gEdge("teknik_myo", "egitim_dogu_ek", true, false, 0, "1. Etap Yaya Yolu"))
            .put(gEdge("teknik_myo", "ogrenci_isleri", true, false, 0, "Kaldırım"))
            .put(gEdge("egitim_dogu_ek", "egitim_fak_giris", true, false, 0, "Fakülte Ön Kaldırımı"))
            .put(gEdge("ogrenci_isleri", "muhendislik_fak", true, false, 0, "İç Yaya Yolu"))
            .put(gEdge("muhendislik_fak", "egitim_fak_giris", true, false, 0, "Fakülte Bahçe Yolu"))
            .put(gEdge("ogrenci_isleri", "gazze_mescidi", true, false, 0, "Meydan Kaldırımı"))
            .put(gEdge("kutuphane", "gazze_mescidi", true, false, 0, "Kütüphane Güney Yolu"))
            .put(gEdge("kutuphane", "yemekhane", true, false, 0, "Sarı Kılavuz İzli Yaya Yolu"))
            .put(gEdge("gazze_mescidi", "merkez_kavsak", true, false, 0, "Merkez Meydan Taş Yolu"))
            .put(gEdge("egitim_fak_giris", "merkez_kavsak", true, false, 0, "Engelli Rampası + Kılavuz İz"))
            .put(gEdge("merkez_kavsak", "yemekhane", true, false, 0, "Sarı Kılavuz İz"))
            .put(gEdge("merkez_kavsak", "uygulama_spor_fak", true, false, 0, "2. Etap Doğu Yolu"))
            .put(gEdge("merkez_kavsak", "konukevi", false, false, 0, "Güney Yaya Yolu"))
            .put(gEdge("yemekhane", "dekanlik", true, false, 0, "2. Etap Kuzey Yolu"))
            .put(gEdge("dekanlik", "fen_edebiyat", true, false, 0, "2. Etap İç Avlu"))
            .put(gEdge("fen_edebiyat", "iibf", true, false, 0, "2. Etap Blok Bağlantısı"))
            .put(gEdge("iibf", "iletisim_fak", true, false, 0, "2. Etap Blok Bağlantısı"))
            .put(gEdge("iletisim_fak", "uygulama_spor_fak", true, false, 0, "2. Etap Güney Yolu"))
            .put(gEdge("fen_edebiyat", "carsi_merkezi", true, false, 0, "Çarşı Yaya Yolu"))
            .put(gEdge("iletisim_fak", "carsi_merkezi", true, false, 0, "Çarşı Bağlantısı"))
            .put(gEdge("carsi_merkezi", "spor_salonu", true, false, 0, "Batı Spor Kaldırımı"))
            .put(gEdge("dekanlik", "merkezi_lab", true, false, 0, "Kuzey Yaya Yolu"))
            .put(gEdge("merkezi_lab", "aile_sagligi", true, false, 0, "Sağlık Merkezi Yolu"))
            // Egitim Fakultesi Ic Mekan (GPS'siz Adimli Rehber)
            .put(edge("egitim_fak_giris", "engelsiz_birim", 9.0, 14, 90, true, false, 0, "İç Mekan Sarı Kılavuz İz", "Eğitim Fakültesi danışmadan sağa (doğu koridoruna) dönün, 14 adım ilerleyin; Engelsiz Öğrenci Birimi kapısındasınız.", "Engelsiz Öğrenci Biriminden sola dönüp 14 adım ilerleyerek ana giriş holüne dönün."))
            .put(edge("egitim_fak_giris", "egitim_kantin", 18.0, 28, 270, true, false, 0, "İç Mekan Batı Koridoru", "Eğitim Fakültesi danışmadan sola (batı koridoruna) dönüp 28 adım ilerleyin; Fakülte Kantini sağınızdadır.", "Kantinden doğu yönüne 28 adım yürüyerek ana giriş holüne dönün."))
            .put(edge("egitim_fak_giris", "egitim_b104", 22.0, 34, 0, true, false, 0, "Sesli Asansör + 1. Kat Kılavuz İz", "Giriş holünden düz kuzeye 16 adım ilerleyip sesli asansörle 1. kata çıkın, sola 18 adım yürüyün; B-104 dersliği sağdadır.", "B-104 dersliğinden sağa 18 adım asansöre yürüyüp zemin kata inin ve giriş holüne dönün."))

        return JSONObject()
            .put("module_id", "maun_tam_kampus")
            .put("name", "Muş Alparslan Üniv. — Tam Külliye & İç Mekan")
            .put("institution", "Muş Alparslan Üniversitesi")
            .put("region", "Muş / Merkez Külliye (Gerçek Harita)")
            .put("category", "Tam Kampüs + İç Mekan")
            .put("version", "2.0")
            .put("description", "harita.alparslan.edu.tr gerçek koordinatlarıyla tüm Külliye binaları, fakülteler, yemekhane, kütüphane, yurt ve Eğitim Fakültesi iç mekanları.")
            .put("default_node_id", "egitim_fak_giris")
            .put("nodes", nodes)
            .put("edges", edges)
    }

    private fun buildHastaneMetroModule(): JSONObject {
        val nodes = JSONArray()
            .put(node("metro_turnike", "Metro Alt Geçit Turnikeleri", "Metro -2. Kat", -2, "entrance", "HST-METRO", "Sesli geçiş kapısı en sağdaki geniş turnikedir.", "Hastane bağlantılı metro istasyonu turnike bölgesi.", 0.0, 0.0))
            .put(node("metro_asansor", "İstasyon - Hastane Asansörü", "Metro -2. Kat", -2, "elevator", "HST-ASANSOR", "Braille tuşlu cam asansör.", "Hastane zemin katına bağlanan erişilebilir asansör.", 0.0, 0.0))
            .put(node("hastane_danisma", "Poliklinik Ana Danışma", "Hastane Zemin", 0, "entrance", "HST-DANISMA", "Karşılama bankosu 5 adım öndedir.", "Hastane zemin kat ana karşılama holü.", 0.0, 0.0))
            .put(node("goz_poliklinigi", "Göz Hastalıkları Polikliniği", "Hastane Zemin", 0, "room", "HST-GOZ", "Sıra çağrısı sesli anons ile yapılır.", "Göz polikliniği muayene ve kayıt alanı.", 0.0, 0.0))
            .put(node("eczane_cikis", "Ana Çıkış & Eczane Kapısı", "Hastane Dış", 0, "entrance", "HST-CIKIS", "Otomatik kapı sonrası rampa ile caddeye bağlanır.", "Hastane ana çıkışı ve eczaneler caddesi.", 0.0, 0.0))

        val edges = JSONArray()
            .put(edge("metro_turnike", "metro_asansor", 16.0, 25, 90, true, false, 0, "Metro Kabartma Şerit", "Turnikeden çıktıktan sonra sarı takip izini doğuya 25 adım izleyin; hastane asansörü önündesiniz.", "Asansörden batıya 25 adım yürüyerek metro turnikelerine ulaşın."))
            .put(edge("metro_asansor", "hastane_danisma", 8.0, 12, 0, true, false, 0, "Asansör + Zemin Hol", "Asansörle 0 (Zemin) kata çıkın, kuzeye 12 adım yürüyün. Hastane danışmasındasınız.", "Danışmadan güneye 12 adım yürüyüp metro asansörüne binin."))
            .put(edge("hastane_danisma", "goz_poliklinigi", 19.0, 29, 270, true, false, 0, "Mavi/Sarı Kılavuz İz", "Danışmadan batı koridoruna dönün ve kılavuz izi 29 adım izleyin. Göz Polikliniği kapısı sağdadır.", "Göz polikliniğinden doğuya 29 adım yürüyerek danışmaya dönün."))
            .put(edge("hastane_danisma", "eczane_cikis", 14.0, 21, 0, true, false, 0, "Otomatik Kapı + Rampa", "Danışmadan kuzeye 21 adım düz ilerleyin; otomatik çıkış kapısından caddeye ulaşırsınız.", "Ana girişten güneye 21 adım ilerleyerek danışmaya ulaşın."))

        return JSONObject()
            .put("module_id", "ornek_hastane_metro")
            .put("name", "Adaptif Örnek: Şehir Hastanesi & Metro")
            .put("institution", "Modüler Kurum Şablonu")
            .put("region", "Herhangi Bir İl / Bölge")
            .put("category", "Sağlık & Ulaşım")
            .put("version", "1.0")
            .put("description", "Üniversite dışında bir hastane ve yeraltı metro bağlantısı için uyarlanmış modül.")
            .put("default_node_id", "metro_turnike")
            .put("nodes", nodes)
            .put("edges", edges)
    }

    private fun compassLabel(deg: Int): String {
        val d = ((deg % 360) + 360) % 360
        return when {
            d < 23 || d >= 338 -> "Kuzey"
            d < 68 -> "Kuzeydoğu"
            d < 113 -> "Doğu"
            d < 158 -> "Güneydoğu"
            d < 203 -> "Güney"
            d < 248 -> "Güneybatı"
            d < 293 -> "Batı"
            else -> "Kuzeybatı"
        }
    }

    private fun node(
        id: String,
        name: String,
        zone: String,
        floor: Int,
        type: String,
        landmark: String,
        tactile: String,
        desc: String,
        lat: Double,
        lon: Double
    ): JSONObject = JSONObject()
        .put("node_id", id)
        .put("name", name)
        .put("zone", zone)
        .put("floor", floor)
        .put("node_type", type)
        .put("landmark_code", landmark)
        .put("tactile_info", tactile)
        .put("description", desc)
        .put("lat", lat)
        .put("lon", lon)

    private fun edge(
        from: String,
        to: String,
        dist: Double,
        steps: Int,
        bearing: Int,
        tactile: Boolean,
        stairs: Boolean,
        stairCount: Int,
        surface: String,
        fwd: String,
        rev: String
    ): JSONObject = JSONObject()
        .put("from_id", from)
        .put("to_id", to)
        .put("distance_m", dist)
        .put("steps", steps)
        .put("bearing_deg", bearing)
        .put("accessible_no_stairs", !stairs)
        .put("has_tactile_paving", tactile)
        .put("has_stairs", stairs)
        .put("stair_count", stairCount)
        .put("surface_type", surface)
        .put("instruction_fwd", fwd)
        .put("instruction_rev", rev)

    // -------------------------------------------------------------------------
    // DERS NOTLARI & SINAV HAZIRLIK PAYLASIM MOTORU
    // -------------------------------------------------------------------------

    fun listStudyNotes(): JSONArray {
        ensureSeeded()
        val db = readableDatabase
        val arr = JSONArray()
        val c = db.rawQuery(
            "SELECT id, course_name, title, exam_type, author_name, source_file, content_text, last_paragraph, created_at FROM study_notes ORDER BY id DESC",
            null
        )
        while (c.moveToNext()) {
            arr.put(
                JSONObject()
                    .put("id", c.getInt(0))
                    .put("course_name", c.getString(1))
                    .put("title", c.getString(2))
                    .put("exam_type", c.getString(3))
                    .put("author_name", c.getString(4))
                    .put("source_file", c.getString(5))
                    .put("content_text", c.getString(6))
                    .put("last_paragraph", c.getInt(7))
                    .put("created_at", c.getLong(8))
            )
        }
        c.close()
        return arr
    }

    fun saveStudyNote(
        courseName: String,
        title: String,
        examType: String,
        authorName: String,
        sourceFile: String,
        contentText: String
    ): JSONObject {
        val cleanText = contentText.trim()
        if (cleanText.isBlank()) {
            return JSONObject().put("ok", false).put("error", "Not içeriği boş olamaz.")
        }
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("course_name", courseName.trim().ifBlank { "Genel Ders" })
            put("title", title.trim().ifBlank { "Paylaşılan Ders Notu" })
            put("exam_type", examType.trim().ifBlank { "Vize" })
            put("author_name", authorName.trim().ifBlank { "Sınıf Arkadaşı" })
            put("source_file", sourceFile.trim().ifBlank { "metin_notu.txt" })
            put("content_text", cleanText)
            put("last_paragraph", 0)
            put("created_at", System.currentTimeMillis())
        }
        val id = db.insert("study_notes", null, cv)
        return JSONObject().put("ok", id > 0).put("id", id)
    }

    fun updateStudyNoteProgress(noteId: Int, paragraphIndex: Int): JSONObject {
        val db = writableDatabase
        val cv = ContentValues().apply { put("last_paragraph", paragraphIndex.coerceAtLeast(0)) }
        val updated = db.update("study_notes", cv, "id = ?", arrayOf(noteId.toString()))
        return JSONObject().put("ok", updated > 0)
    }

    fun deleteStudyNote(noteId: Int): JSONObject {
        val db = writableDatabase
        val deleted = db.delete("study_notes", "id = ?", arrayOf(noteId.toString()))
        return JSONObject().put("ok", deleted > 0)
    }
}
