package com.rojinyol.erisim

import org.json.JSONArray
import org.json.JSONObject
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.roundToInt

object WayfinderEngine {

    private data class NodeInfo(
        val id: String,
        val name: String,
        val zone: String,
        val floor: Int,
        val type: String,
        val tactileInfo: String,
        val description: String,
        val lat: Double,
        val lon: Double
    )

    private data class DirectedEdge(
        val edgeId: Int,
        val fromId: String,
        val toId: String,
        val distanceM: Double,
        val steps: Int,
        val bearingDeg: Int,
        val accessibleNoStairs: Boolean,
        val hasTactilePaving: Boolean,
        val hasStairs: Boolean,
        val stairCount: Int,
        val surfaceType: String,
        val instruction: String
    )

    private data class HazardInfo(
        val id: Int,
        val targetType: String,
        val targetId: String,
        val category: String,
        val description: String,
        val authorName: String,
        val lat: Double,
        val lon: Double,
        val radiusM: Int
    )

    private data class PathEntry(
        val nodeId: String,
        val cost: Double
    ) : Comparable<PathEntry> {
        override fun compareTo(other: PathEntry): Int = cost.compareTo(other.cost)
    }

    fun findRoute(
        moduleDetail: JSONObject,
        fromId: String,
        toId: String,
        avoidStairs: Boolean,
        preferTactile: Boolean,
        stepLengthCm: Int,
        currentHeadingDeg: Int
    ): JSONObject {
        if (!moduleDetail.optBoolean("ok", false)) return moduleDetail

        val nodesMap = mutableMapOf<String, NodeInfo>()
        val nodesArr = moduleDetail.optJSONArray("nodes") ?: JSONArray()
        for (i in 0 until nodesArr.length()) {
            val n = nodesArr.getJSONObject(i)
            val id = n.getString("node_id")
            nodesMap[id] = NodeInfo(
                id = id,
                name = n.getString("name"),
                zone = n.optString("zone", ""),
                floor = n.optInt("floor", 0),
                type = n.optString("node_type", "junction"),
                tactileInfo = n.optString("tactile_info", ""),
                description = n.optString("description", ""),
                lat = n.optDouble("lat", 0.0),
                lon = n.optDouble("lon", 0.0)
            )
        }

        if (!nodesMap.containsKey(fromId) || !nodesMap.containsKey(toId)) {
            return JSONObject().put("ok", false).put("error", "Başlangıç veya hedef noktası modülde bulunamadı.")
        }
        if (fromId == toId) {
            return JSONObject()
                .put("ok", true)
                .put("already_there", true)
                .put("total_steps", 0)
                .put("total_distance_m", 0.0)
                .put("summary_speech", "Zaten ${nodesMap[toId]?.name} noktasındasınız.")
                .put("steps", JSONArray())
        }

        val hazards = loadActiveHazards(moduleDetail)
        val adj = buildAdjacency(moduleDetail)

        val result = runDijkstra(nodesMap, adj, hazards, fromId, toId, avoidStairs, preferTactile, strictBlocked = true)
            ?: runDijkstra(nodesMap, adj, hazards, fromId, toId, avoidStairs = false, preferTactile = preferTactile, strictBlocked = true)
            ?: return JSONObject().put("ok", false).put("error", "Bu iki nokta arasında açık erişilebilir bir rota bulunamadı. Engel bildirimlerini kontrol edin.")

        val strideCm = stepLengthCm.coerceIn(40, 95)
        val stepsOut = JSONArray()
        var totalDist = 0.0
        var totalSteps = 0
        var prevHeading = if (currentHeadingDeg in 0..359) currentHeadingDeg else -1
        var stairWarning = false
        val warningsList = mutableListOf<String>()

        for ((idx, edge) in result.withIndex()) {
            val fromNode = nodesMap[edge.fromId]!!
            val toNode = nodesMap[edge.toId]!!
            val personalizedSteps = ((edge.distanceM * 100.0) / strideCm).roundToInt().coerceAtLeast(1)
            totalDist += edge.distanceM
            totalSteps += personalizedSteps
            if (edge.hasStairs) stairWarning = true

            val turnPhrase = if (prevHeading in 0..359) {
                describeTurn(prevHeading, edge.bearingDeg)
            } else {
                "Saat 12 yönünde (${compassText(edge.bearingDeg)})"
            }
            prevHeading = edge.bearingDeg

            val edgeHazards = matchingHazards(hazards, edge, fromNode, toNode)
            val hazardText = edgeHazards.joinToString(" ") {
                "Dikkat (${it.authorName} bildirimi): ${it.description}"
            }
            if (hazardText.isNotBlank()) warningsList.add(hazardText)

            val baseText = edge.instruction.ifBlank {
                "${fromNode.name} noktasından $turnPhrase $personalizedSteps adım (${edge.distanceM.roundToInt()} metre) ilerleyerek ${toNode.name} noktasına ulaşın."
            }
            val fullSpeech = buildString {
                append("${idx + 1}. Bölüm: ")
                append(turnPhrase).append(". ")
                append("Mesafe ${edge.distanceM.roundToInt()} metre, yaklaşık $personalizedSteps adım. ")
                append(baseText)
                if (edge.hasStairs) append(" Dikkat: ${edge.stairCount} basamaklı merdiven içerir.")
                if (edge.hasTactilePaving) append(" Kılavuz yüzey mevcut.")
                if (hazardText.isNotBlank()) append(" ").append(hazardText)
            }

            stepsOut.put(
                JSONObject()
                    .put("step_index", idx + 1)
                    .put("from_id", edge.fromId)
                    .put("from_name", fromNode.name)
                    .put("from_lat", fromNode.lat)
                    .put("from_lon", fromNode.lon)
                    .put("to_id", edge.toId)
                    .put("to_name", toNode.name)
                    .put("to_lat", toNode.lat)
                    .put("to_lon", toNode.lon)
                    .put("to_floor", toNode.floor)
                    .put("to_tactile_info", toNode.tactileInfo)
                    .put("distance_m", (edge.distanceM * 10).roundToInt() / 10.0)
                    .put("steps", personalizedSteps)
                    .put("bearing_deg", edge.bearingDeg)
                    .put("compass_label", compassText(edge.bearingDeg))
                    .put("turn_phrase", turnPhrase)
                    .put("has_tactile_paving", edge.hasTactilePaving)
                    .put("has_stairs", edge.hasStairs)
                    .put("stair_count", edge.stairCount)
                    .put("surface_type", edge.surfaceType)
                    .put("hazard_warning", hazardText)
                    .put("instruction", baseText)
                    .put("speech_text", fullSpeech)
            )
        }

        val startName = nodesMap[fromId]!!.name
        val endName = nodesMap[toId]!!.name
        val summary = buildString {
            append("$startName noktasından $endName hedefine ${result.size} bölümlü rota hazır. ")
            append("Toplam mesafe ${totalDist.roundToInt()} metre, yaklaşık $totalSteps adım. ")
            if (avoidStairs && stairWarning) {
                append("Uyarı: Merdivensiz alternatif kapalı olduğu için merdivenli rota seçildi. ")
            } else if (!stairWarning) {
                append("Rota tamamen merdivensizdir. ")
            }
            if (warningsList.isNotEmpty()) {
                append(warningsList.distinct().joinToString(" "))
            }
        }

        return JSONObject()
            .put("ok", true)
            .put("already_there", false)
            .put("from_name", startName)
            .put("to_name", endName)
            .put("total_distance_m", (totalDist * 10).roundToInt() / 10.0)
            .put("total_steps", totalSteps)
            .put("segment_count", result.size)
            .put("uses_stairs", stairWarning)
            .put("summary_speech", summary)
            .put("steps", stepsOut)
    }

    fun getNearbyNodes(
        moduleDetail: JSONObject,
        currentNodeId: String,
        headingDeg: Int,
        stepLengthCm: Int
    ): JSONObject {
        if (!moduleDetail.optBoolean("ok", false)) return moduleDetail

        val nodesMap = mutableMapOf<String, NodeInfo>()
        val nodesArr = moduleDetail.optJSONArray("nodes") ?: JSONArray()
        for (i in 0 until nodesArr.length()) {
            val n = nodesArr.getJSONObject(i)
            nodesMap[n.getString("node_id")] = NodeInfo(
                id = n.getString("node_id"),
                name = n.getString("name"),
                zone = n.optString("zone", ""),
                floor = n.optInt("floor", 0),
                type = n.optString("node_type", "junction"),
                tactileInfo = n.optString("tactile_info", ""),
                description = n.optString("description", ""),
                lat = n.optDouble("lat", 0.0),
                lon = n.optDouble("lon", 0.0)
            )
        }
        val current = nodesMap[currentNodeId]
            ?: return JSONObject().put("ok", false).put("error", "Mevcut nokta bulunamadı.")

        val hazards = loadActiveHazards(moduleDetail)
        val strideCm = stepLengthCm.coerceIn(40, 95)
        val nearby = JSONArray()
        val spokenParts = mutableListOf<String>()
        val edgesArr = moduleDetail.optJSONArray("edges") ?: JSONArray()
        val refHeading = if (headingDeg in 0..359) headingDeg else 0

        for (i in 0 until edgesArr.length()) {
            val e = edgesArr.getJSONObject(i)
            val f = e.getString("from_id")
            val t = e.getString("to_id")
            val neighborId: String
            val bearing: Int
            if (f == currentNodeId) {
                neighborId = t
                bearing = e.getInt("bearing_deg")
            } else if (t == currentNodeId) {
                neighborId = f
                bearing = (e.getInt("bearing_deg") + 180) % 360
            } else {
                continue
            }
            val nInfo = nodesMap[neighborId] ?: continue
            val dist = e.getDouble("distance_m")
            val steps = ((dist * 100.0) / strideCm).roundToInt().coerceAtLeast(1)
            val clockDir = clockFace(refHeading, bearing)
            val hasStairs = e.optBoolean("has_stairs", false)
            val hasTactile = e.optBoolean("has_tactile_paving", false)

            val hazText = hazards.filter {
                (it.targetType == "node" && (it.targetId == neighborId || it.targetId == currentNodeId)) ||
                    (it.targetType == "edge" && it.targetId == e.getInt("id").toString())
            }.joinToString(" ") { it.description }

            nearby.put(
                JSONObject()
                    .put("node_id", nInfo.id)
                    .put("name", nInfo.name)
                    .put("node_type", nInfo.type)
                    .put("clock_direction", clockDir)
                    .put("compass_label", compassText(bearing))
                    .put("steps", steps)
                    .put("distance_m", (dist * 10).roundToInt() / 10.0)
                    .put("has_stairs", hasStairs)
                    .put("has_tactile_paving", hasTactile)
                    .put("hazard", hazText)
            )
            spokenParts.add(
                "$clockDir yönünde ${dist.roundToInt()} metre ($steps adım) ileride ${nInfo.name}" +
                    (if (hasStairs) " (merdivenli)" else "") +
                    (if (hazText.isNotBlank()) " — Uyarı: $hazText" else "")
            )
        }

        val summary = if (spokenParts.isEmpty()) {
            "${current.name} çevresinde bağlı yakın nokta bulunamadı."
        } else {
            "Şu an ${current.name} noktasındasınız. ${current.tactileInfo} Çevrenizde: ${spokenParts.joinToString("; ")}."
        }

        return JSONObject()
            .put("ok", true)
            .put("current_name", current.name)
            .put("current_zone", current.zone)
            .put("current_tactile", current.tactileInfo)
            .put("nearby", nearby)
            .put("speech_text", summary)
    }

    private fun loadActiveHazards(moduleDetail: JSONObject): List<HazardInfo> {
        val hazards = mutableListOf<HazardInfo>()
        val hazArr = moduleDetail.optJSONArray("hazards") ?: JSONArray()
        for (i in 0 until hazArr.length()) {
            val h = hazArr.getJSONObject(i)
            if (h.optBoolean("active", false)) {
                hazards.add(
                    HazardInfo(
                        id = h.getInt("id"),
                        targetType = h.getString("target_type"),
                        targetId = h.getString("target_id"),
                        category = h.getString("category"),
                        description = h.getString("description"),
                        authorName = h.optString("author_name", "Kullanıcı"),
                        lat = h.optDouble("lat", 0.0),
                        lon = h.optDouble("lon", 0.0),
                        radiusM = h.optInt("radius_m", 30)
                    )
                )
            }
        }
        return hazards
    }

    private fun buildAdjacency(moduleDetail: JSONObject): Map<String, List<DirectedEdge>> {
        val adj = mutableMapOf<String, MutableList<DirectedEdge>>()
        val edgesArr = moduleDetail.optJSONArray("edges") ?: JSONArray()
        for (i in 0 until edgesArr.length()) {
            val e = edgesArr.getJSONObject(i)
            val f = e.getString("from_id")
            val t = e.getString("to_id")
            val b = e.getInt("bearing_deg")
            val eid = e.getInt("id")
            val dist = e.getDouble("distance_m")
            val stp = e.getInt("steps")
            val noStairs = e.optBoolean("accessible_no_stairs", true)
            val tactile = e.optBoolean("has_tactile_paving", false)
            val hasStairs = e.optBoolean("has_stairs", false)
            val stairCount = e.optInt("stair_count", 0)
            val surface = e.optString("surface_type", "Normal Zemin")

            adj.getOrPut(f) { mutableListOf() }.add(
                DirectedEdge(eid, f, t, dist, stp, b, noStairs, tactile, hasStairs, stairCount, surface, e.optString("instruction_fwd", ""))
            )
            adj.getOrPut(t) { mutableListOf() }.add(
                DirectedEdge(eid, t, f, dist, stp, (b + 180) % 360, noStairs, tactile, hasStairs, stairCount, surface, e.optString("instruction_rev", ""))
            )
        }
        return adj
    }

    private fun runDijkstra(
        nodesMap: Map<String, NodeInfo>,
        adj: Map<String, List<DirectedEdge>>,
        hazards: List<HazardInfo>,
        fromId: String,
        toId: String,
        avoidStairs: Boolean,
        preferTactile: Boolean,
        strictBlocked: Boolean
    ): List<DirectedEdge>? {
        val dist = mutableMapOf<String, Double>()
        val prevEdge = mutableMapOf<String, DirectedEdge>()
        val pq = PriorityQueue<PathEntry>()

        dist[fromId] = 0.0
        pq.add(PathEntry(fromId, 0.0))

        while (pq.isNotEmpty()) {
            val cur = pq.poll() ?: break
            if (cur.cost > (dist[cur.nodeId] ?: Double.MAX_VALUE)) continue
            if (cur.nodeId == toId) break

            for (edge in adj[cur.nodeId].orEmpty()) {
                val fn = nodesMap[edge.fromId] ?: continue
                val tn = nodesMap[edge.toId] ?: continue
                if (avoidStairs && edge.hasStairs) continue

                val edgeHazards = matchingHazards(hazards, edge, fn, tn)
                if (strictBlocked && edgeHazards.any { it.category == "blocked" }) continue

                var weight = edge.distanceM
                if (edge.hasStairs) weight += 35.0
                if (preferTactile && !edge.hasTactilePaving) weight += 12.0
                if (edgeHazards.any { it.category == "caution" || it.category == "roadwork" || it.category == "obstacle" }) {
                    weight += 110.0
                }

                val nextCost = cur.cost + weight
                if (nextCost < (dist[edge.toId] ?: Double.MAX_VALUE)) {
                    dist[edge.toId] = nextCost
                    prevEdge[edge.toId] = edge
                    pq.add(PathEntry(edge.toId, nextCost))
                }
            }
        }

        if (!prevEdge.containsKey(toId)) return null
        val path = mutableListOf<DirectedEdge>()
        var cursor = toId
        while (cursor != fromId) {
            val e = prevEdge[cursor] ?: break
            path.add(e)
            cursor = e.fromId
        }
        return path.reversed()
    }

    private fun matchingHazards(
        hazards: List<HazardInfo>,
        edge: DirectedEdge,
        fromNode: NodeInfo,
        toNode: NodeInfo
    ): List<HazardInfo> {
        return hazards.filter { h ->
            val byId = (h.targetType == "node" && (h.targetId == edge.toId || h.targetId == edge.fromId)) ||
                (h.targetType == "edge" && h.targetId == edge.edgeId.toString())
            val byGps = h.lat != 0.0 && h.lon != 0.0 && (
                (toNode.lat != 0.0 && CampusDbHelper.haversineMeters(h.lat, h.lon, toNode.lat, toNode.lon) <= h.radiusM) ||
                    (fromNode.lat != 0.0 && CampusDbHelper.haversineMeters(h.lat, h.lon, fromNode.lat, fromNode.lon) <= h.radiusM)
                )
            byId || byGps
        }
    }

    private fun describeTurn(fromDeg: Int, toDeg: Int): String {
        val delta = ((toDeg - fromDeg + 540) % 360) - 180
        val absDelta = abs(delta)
        return when {
            absDelta <= 22 -> "Düz ilerleyin (Saat 12 yönü)"
            delta in 23..58 -> "Hafif sağa dönün (Saat 1-2 yönü)"
            delta in 59..122 -> "Sağa dönün (Saat 3 yönü)"
            delta > 122 -> "Arkaya sağdan dönün (Saat 5-6 yönü)"
            delta in -58..-23 -> "Hafif sola dönün (Saat 10-11 yönü)"
            delta in -122..-59 -> "Sola dönün (Saat 9 yönü)"
            else -> "Arkaya soldan dönün (Saat 6-7 yönü)"
        }
    }

    private fun clockFace(refDeg: Int, targetDeg: Int): String {
        val rel = ((targetDeg - refDeg + 360) % 360)
        val hour = ((rel + 15) / 30) % 12
        return "Saat ${if (hour == 0) 12 else hour}"
    }

    private fun compassText(deg: Int): String {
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
}
