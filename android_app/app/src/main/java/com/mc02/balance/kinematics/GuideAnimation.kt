package com.mc02.balance.kinematics

import org.json.JSONObject
import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

/** Offline illustration only. Has no transport or telemetry dependency. */
class GuideAnimation(json: String) {
    private val root = JSONObject(json)
    private val clips: Map<String, List<FloatArray>>
    init {
        require(root.getBoolean("visual_only"))
        require(root.getJSONArray("columns").length() == 26)
        val expected = listOf("rear_hip", "shin_joint", "wheel", "front_hip", "two_hole_coupler_joint", "three_hole_rocker_joint", "upper_tie_joint")
        require((0..13).map { root.getJSONArray("joint_order").getString(it) } ==
            listOf("left", "right").flatMap { side -> expected.map { "${side}_$it" } })
        clips = listOf("manual", "stand").associateWith { key ->
            val array = root.getJSONArray(key)
            List(array.length()) { i ->
                val row = array.getJSONArray(i)
                require(row.length() == 26)
                FloatArray(26) { row.getDouble(it).toFloat() }.also { require(it.all(Float::isFinite)) }
            }.also { rows ->
                require(rows.size >= 2 && rows.first()[0] == 0f)
                require(rows.zipWithNext().all { (a,b) -> a[0] < b[0] })
                require(rows.all { row -> (4..7).sumOf { row[it].toDouble()*row[it] } in 0.99..1.01 })
            }
        }
    }

    fun duration(clip: String) = clips.getValue(clip).last()[0]

    fun sample(clip: String, timeMs: Float): FloatArray {
        val rows = clips.getValue(clip)
        val t = timeMs.coerceIn(0f, duration(clip))
        val upper = rows.indexOfFirst { it[0] >= t }.coerceAtLeast(1)
        val a = rows[upper-1]; val b = rows[upper]
        val f = (t-a[0]) / (b[0]-a[0])
        val out = FloatArray(26) { a[it] + (b[it]-a[it])*f }
        var dot = (4..7).sumOf { a[it].toDouble()*b[it] }.toFloat()
        val sign = if (dot < 0f) -1f else 1f
        dot = (dot*sign).coerceIn(-1f,1f)
        val theta = acos(dot)
        val wa = if (dot > 0.9995f) 1f-f else sin((1f-f)*theta)/sin(theta)
        val wb = if (dot > 0.9995f) f else sin(f*theta)/sin(theta)
        for (i in 4..7) out[i] = wa*a[i] + wb*sign*b[i]
        val norm = sqrt((4..7).sumOf { out[it].toDouble()*out[it] }).toFloat()
        for (i in 4..7) out[i] /= norm
        return out
    }
}
