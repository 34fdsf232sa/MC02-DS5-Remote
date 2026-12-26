package com.mc02.balance.kinematics

import kotlin.math.acos
import kotlin.math.sin
import kotlin.math.sqrt

data class GuideClipMeta(
    val id: String,
    val label: String,
    val badge: String,
    val durationMs: Float
)

data class GuidePhaseMark(
    val timeMs: Float,
    val label: String,
    val detail: String
)

/** Offline illustration only. Has no transport or telemetry dependency. */
class GuideAnimation(json: String) {
    private val clips: Map<String, List<FloatArray>>
    private val phaseMap: Map<String, List<GuidePhaseMark>>
    val availableClips: List<GuideClipMeta>

    init {
        val root = MiniJson.parseObject(json)
        require(root.bool("visual_only")) { "Guide animation must be visual_only" }
        require(root.array("columns").size == 26) { "Expected 26 columns" }

        val expected = listOf(
            "rear_hip",
            "shin_joint",
            "wheel",
            "front_hip",
            "two_hole_coupler_joint",
            "three_hole_rocker_joint",
            "upper_tie_joint"
        )
        val jointOrder = root.array("joint_order").map { it as String }
        require(jointOrder == listOf("left", "right").flatMap { side -> expected.map { "${side}_$it" } }) {
            "Unexpected joint_order"
        }

        val parsedClips = LinkedHashMap<String, List<FloatArray>>()
        for (key in CLIP_ORDER) {
            if (!root.containsKey(key)) {
                require(key !in REQUIRED_CLIPS) { "Missing required clip: $key" }
                continue
            }
            val array = root.array(key)
            val rows = List(array.size) { i ->
                val rowList = array[i].asList()
                require(rowList.size == 26) { "$key[$i] expected 26 floats" }
                FloatArray(26) { col -> rowList[col].asFloat() }.also { row ->
                    require(row.all(Float::isFinite)) { "$key[$i] contains non-finite value" }
                }
            }
            require(rows.size >= 2 && rows.first()[0] == 0f) { "$key must have >=2 frames starting at 0 ms" }
            require(rows.zipWithNext().all { (a, b) -> a[0] < b[0] }) { "$key timestamps must be strictly increasing" }
            require(rows.all { row -> (4..7).sumOf { row[it].toDouble() * row[it] } in 0.99..1.01 }) {
                "$key contains non-unit quaternion"
            }
            parsedClips[key] = rows
        }
        clips = parsedClips

        val metaById = mutableMapOf<String, GuideClipMeta>()
        val rawMeta = root["clip_meta"]
        when (rawMeta) {
            is List<*> -> {
                for (item in rawMeta) {
                    val obj = item as? Map<*, *> ?: continue
                    val id = obj["id"] as? String ?: continue
                    if (id !in clips) continue
                    val defaultMeta = DEFAULT_META[id]
                    val label = (obj["label"] as? String)?.takeIf { it.isNotBlank() } ?: defaultMeta?.first ?: id
                    val badge = (obj["badge"] as? String)?.takeIf { it.isNotBlank() } ?: defaultMeta?.second ?: ""
                    val dur = (obj["duration_ms"] as? Number)?.toFloat() ?: clips.getValue(id).last()[0]
                    metaById[id] = GuideClipMeta(id, label, badge, dur)
                }
            }
            is Map<*, *> -> {
                for ((k, v) in rawMeta) {
                    val id = k as? String ?: continue
                    val obj = v as? Map<*, *> ?: continue
                    if (id !in clips) continue
                    val defaultMeta = DEFAULT_META[id]
                    val label = (obj["label"] as? String)?.takeIf { it.isNotBlank() } ?: defaultMeta?.first ?: id
                    val badge = (obj["badge"] as? String)?.takeIf { it.isNotBlank() } ?: defaultMeta?.second ?: ""
                    val dur = (obj["duration_ms"] as? Number)?.toFloat() ?: clips.getValue(id).last()[0]
                    metaById[id] = GuideClipMeta(id, label, badge, dur)
                }
            }
        }
        availableClips = clips.keys.map { id ->
            metaById[id] ?: run {
                val (label, badge) = DEFAULT_META[id] ?: (id to "")
                GuideClipMeta(id, label, badge, clips.getValue(id).last()[0])
            }
        }

        val parsedPhases = mutableMapOf<String, List<GuidePhaseMark>>()
        val rawPhases = root["phases"] as? Map<*, *>
        if (rawPhases != null) {
            for ((k, v) in rawPhases) {
                val id = k as? String ?: continue
                if (id !in clips) continue
                val list = v as? List<*> ?: continue
                val marks = list.mapNotNull { item ->
                    val obj = item as? Map<*, *> ?: return@mapNotNull null
                    val timeMs = (obj["time_ms"] as? Number)?.toFloat() ?: return@mapNotNull null
                    val label = obj["label"] as? String ?: return@mapNotNull null
                    val detail = obj["detail"] as? String ?: ""
                    GuidePhaseMark(timeMs, label, detail)
                }.sortedBy { it.timeMs }
                parsedPhases[id] = marks
            }
        }
        phaseMap = parsedPhases
    }

    fun duration(clip: String): Float = clips.getValue(clip).last()[0]

    fun phases(clip: String): List<GuidePhaseMark> = phaseMap[clip].orEmpty()

    fun phaseAt(clip: String, timeMs: Float): GuidePhaseMark? {
        val marks = phaseMap[clip] ?: return null
        if (marks.isEmpty()) return null
        val t = timeMs.coerceIn(0f, duration(clip))
        return marks.lastOrNull { it.timeMs <= t + 1e-3f } ?: marks.first()
    }

    fun targetReferenceRow(): FloatArray = clips.getValue("manual").last().copyOf()

    fun sample(clip: String, timeMs: Float): FloatArray {
        val rows = clips.getValue(clip)
        val t = timeMs.coerceIn(0f, duration(clip))
        val upper = rows.indexOfFirst { it[0] >= t }.coerceAtLeast(1)
        val a = rows[upper - 1]
        val b = rows[upper]
        val f = (t - a[0]) / (b[0] - a[0])
        val out = FloatArray(26) { a[it] + (b[it] - a[it]) * f }
        var dot = (4..7).sumOf { a[it].toDouble() * b[it] }.toFloat()
        val sign = if (dot < 0f) -1f else 1f
        dot = (dot * sign).coerceIn(-1f, 1f)
        val theta = acos(dot)
        val wa = if (dot > 0.9995f) 1f - f else sin((1f - f) * theta) / sin(theta)
        val wb = if (dot > 0.9995f) f else sin(f * theta) / sin(theta)
        for (i in 4..7) out[i] = wa * a[i] + wb * sign * b[i]
        val norm = sqrt((4..7).sumOf { out[it].toDouble() * out[it] }).toFloat()
        for (i in 4..7) out[i] /= norm
        return out
    }

    companion object {
        private val REQUIRED_CLIPS = setOf("manual", "stand")
        private val CLIP_ORDER = listOf("calibrate", "manual", "stand", "stand_p5")
        private val DEFAULT_META = mapOf(
            "calibrate" to ("垂直标定" to "90°"),
            "manual" to ("手动摆放" to "+15CM"),
            "stand" to ("仿真起身" to "P2 RL"),
            "stand_p5" to ("P5 交接" to "LQR→RL")
        )
    }
}

private fun Map<String, Any?>.bool(key: String): Boolean =
    (this[key] as? Boolean) ?: error("Missing boolean key: $key")

@Suppress("UNCHECKED_CAST")
private fun Map<String, Any?>.array(key: String): List<Any?> =
    (this[key] as? List<Any?>) ?: error("Missing array key: $key")

@Suppress("UNCHECKED_CAST")
private fun Any?.asList(): List<Any?> =
    (this as? List<Any?>) ?: error("Expected JSON array")

private fun Any?.asFloat(): Float =
    (this as? Number)?.toFloat() ?: error("Expected JSON number")

/** Minimal dependency-free RFC 8259 parser so JVM unit tests do not hit Android org.json stubs. */
private class MiniJson private constructor(private val src: String) {
    private var pos = 0

    private fun skipWs() {
        while (pos < src.length) {
            when (src[pos]) {
                ' ', '\t', '\r', '\n' -> pos++
                else -> return
            }
        }
    }

    private fun parseValue(): Any? {
        skipWs()
        require(pos < src.length) { "Unexpected end of JSON" }
        return when (src[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> parseString()
            't' -> parseLiteral("true", true)
            'f' -> parseLiteral("false", false)
            'n' -> parseLiteral("null", null)
            '-', in '0'..'9' -> parseNumber()
            else -> error("Unexpected char '${src[pos]}' at index $pos")
        }
    }

    private fun parseLiteral(lit: String, value: Any?): Any? {
        require(src.startsWith(lit, pos)) { "Expected '$lit' at index $pos" }
        pos += lit.length
        return value
    }

    private fun parseObject(): Map<String, Any?> {
        pos++ // '{'
        val map = LinkedHashMap<String, Any?>()
        skipWs()
        if (pos < src.length && src[pos] == '}') {
            pos++
            return map
        }
        while (true) {
            skipWs()
            require(pos < src.length && src[pos] == '"') { "Expected string key at index $pos" }
            val key = parseString()
            skipWs()
            require(pos < src.length && src[pos] == ':') { "Expected ':' at index $pos" }
            pos++
            map[key] = parseValue()
            skipWs()
            require(pos < src.length) { "Unterminated object" }
            when (src[pos]) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> error("Expected ',' or '}' at index $pos")
            }
        }
    }

    private fun parseArray(): List<Any?> {
        pos++ // '['
        val list = ArrayList<Any?>()
        skipWs()
        if (pos < src.length && src[pos] == ']') {
            pos++
            return list
        }
        while (true) {
            list.add(parseValue())
            skipWs()
            require(pos < src.length) { "Unterminated array" }
            when (src[pos]) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> error("Expected ',' or ']' at index $pos")
            }
        }
    }

    private fun parseString(): String {
        pos++ // '"'
        val sb = StringBuilder()
        while (pos < src.length) {
            val ch = src[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                require(pos < src.length) { "Unterminated escape" }
                when (val esc = src[pos++]) {
                    '"', '\\', '/' -> sb.append(esc)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        require(pos + 4 <= src.length) { "Invalid unicode escape" }
                        val code = src.substring(pos, pos + 4).toInt(16)
                        sb.append(code.toChar())
                        pos += 4
                    }
                    else -> error("Invalid escape '\\$esc'")
                }
            } else {
                sb.append(ch)
            }
        }
        error("Unterminated string")
    }

    private fun parseNumber(): Double {
        val start = pos
        if (src[pos] == '-') pos++
        while (pos < src.length && src[pos] in '0'..'9') pos++
        if (pos < src.length && src[pos] == '.') {
            pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
            pos++
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        return src.substring(start, pos).toDouble()
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun parseObject(json: String): Map<String, Any?> {
            val parser = MiniJson(json)
            val result = parser.parseValue()
            parser.skipWs()
            require(parser.pos == json.length) { "Trailing characters at index ${parser.pos}" }
            return (result as? Map<String, Any?>) ?: error("Root JSON value must be an object")
        }
    }
}
