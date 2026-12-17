package com.mc02.balance.keymap

import kotlin.math.abs

/**
 * Self-contained CRC-16/CCITT-FALSE (poly=0x1021, init=0xFFFF), matching `ds5_crc16_ccitt`
 * in `protocol/include/ds5_remote/protocol.h` byte-for-byte.
 */
fun crc16Ccitt(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
    var crc = 0xFFFF
    val end = (offset + length).coerceAtMost(data.size)
    for (i in offset until end) {
        crc = crc xor ((data[i].toInt() and 0xFF) shl 8)
        for (b in 0 until 8) {
            crc = if ((crc and 0x8000) != 0) {
                ((crc shl 1) xor 0x1021) and 0xFFFF
            } else {
                (crc shl 1) and 0xFFFF
            }
        }
    }
    return crc and 0xFFFF
}

/**
 * DualSense physical digital buttons matching `DS5_BTN_*` in `protocol.h`.
 */
enum class Ds5Button(
    val bit: Int,
    val mask: Int,
    val shortLabel: String,
    val displayName: String
) {
    CROSS(0, 1 shl 0, "×", "Cross (×)"),
    CIRCLE(1, 1 shl 1, "○", "Circle (○)"),
    SQUARE(2, 1 shl 2, "□", "Square (□)"),
    TRIANGLE(3, 1 shl 3, "△", "Triangle (△)"),
    L1(4, 1 shl 4, "L1", "L1 肩键"),
    R1(5, 1 shl 5, "R1", "R1 肩键"),
    L2_DIG(6, 1 shl 6, "L2", "L2 数字触发"),
    R2_DIG(7, 1 shl 7, "R2", "R2 数字触发"),
    L3(8, 1 shl 8, "L3", "L3 左摇杆按下"),
    R3(9, 1 shl 9, "R3", "R3 右摇杆按下"),
    UP(10, 1 shl 10, "↑", "十字键上"),
    DOWN(11, 1 shl 11, "↓", "十字键下"),
    LEFT(12, 1 shl 12, "←", "十字键左"),
    RIGHT(13, 1 shl 13, "→", "十字键右"),
    CREATE(14, 1 shl 14, "Share", "Create / Share"),
    OPTIONS(15, 1 shl 15, "Menu", "Options / Menu");

    companion object {
        fun fromBit(bit: Int): Ds5Button? = entries.firstOrNull { it.bit == bit }
    }
}

fun formatButtonMask(mask: Int): String {
    val cleanMask = mask and 0xFFFF
    if (cleanMask == 0) return "未绑定"
    val labels = Ds5Button.entries
        .filter { (cleanMask and it.mask) != 0 }
        .map { it.shortLabel }
    return if (labels.isEmpty()) "未绑定" else labels.joinToString(" + ")
}

/**
 * Physical DS5 axis source matching `DS5_SRC_*` (0..10) in `protocol.h`.
 */
enum class PhysicalAxisSource(
    val id: Int,
    val label: String,
    val shortCode: String
) {
    NONE(0, "未绑定", "NONE"),
    LX(1, "左摇杆 X (LX)", "LX"),
    LY(2, "左摇杆 Y (LY)", "LY"),
    RX(3, "右摇杆 X (RX)", "RX"),
    RY(4, "右摇杆 Y (RY)", "RY"),
    L2(5, "左扳机 (L2)", "L2"),
    R2(6, "右扳机 (R2)", "R2"),
    R2_MINUS_L2(7, "双扳机差 (R2 - L2)", "R2-L2"),
    DPAD_Y(8, "十字键上下 (D-Pad Y)", "DPAD_Y"),
    DPAD_X(9, "十字键左右 (D-Pad X)", "DPAD_X"),
    R1_MINUS_L1(10, "双肩键差 (R1 - L1)", "R1-L1");

    companion object {
        fun fromId(id: Int): PhysicalAxisSource = entries.firstOrNull { it.id == id } ?: NONE
    }
}

/**
 * Robot control axis slot matching `DS5_KEYMAP_AXIS_*` (0..5) in `protocol.h`.
 */
enum class RobotAxis(
    val index: Int,
    val label: String,
    val code: String,
    val unit: String
) {
    VX(0, "前进/后退速度", "VX", "m/s"),
    WZ(1, "底盘转向角速度", "WZ", "rad/s"),
    DZ(2, "目标腿高偏移", "DZ", "m"),
    GIMBAL_YAW(3, "云台偏航角速度", "GIMBAL_YAW", "rad/s"),
    GIMBAL_PITCH(4, "云台俯仰角速度", "GIMBAL_PITCH", "rad/s"),
    AUX_ROLL(5, "辅助横滚/扩展轴", "AUX_ROLL", "rad");

    companion object {
        const val COUNT = 6
    }
}

/**
 * Robot action slot matching `DS5_KEYMAP_ACT_*` (0..11) in `protocol.h`.
 */
enum class RobotAction(
    val index: Int,
    val label: String,
    val code: String,
    val critical: Boolean = false
) {
    DEADMAN_ENABLE(0, "死区使能 (Deadman)", "DEADMAN_ENABLE", critical = true),
    ESTOP_CUT(1, "紧急停机 (E-Stop)", "ESTOP_CUT", critical = true),
    STANDUP_TRIGGER(2, "触发站起", "STANDUP_TRIGGER"),
    CROUCH_TOGGLE(3, "蹲伏/低姿切换", "CROUCH_TOGGLE"),
    SPIN_TOGGLE(4, "小陀螺切换", "SPIN_TOGGLE"),
    CHASSIS_MODE_CYCLE(5, "底盘模式轮切", "CHASSIS_MODE_CYCLE"),
    JUMP_TRIGGER(6, "跳跃触发", "JUMP_TRIGGER"),
    RECOVERY_360(7, "360° 自扶正", "RECOVERY_360"),
    BOOST_SPRINT(8, "加速冲刺", "BOOST_SPRINT"),
    GIMBAL_RECENTER(9, "云台回中", "GIMBAL_RECENTER"),
    HEIGHT_PRESET_CYCLE(10, "腿高预设轮切", "HEIGHT_PRESET_CYCLE"),
    RECORD_MARKER(11, "录制标记打点", "RECORD_MARKER");

    companion object {
        const val COUNT = 12
    }
}

/**
 * Single axis mapping rule with deadzone, invert, cubic expo, and output scale.
 */
data class AxisBinding(
    val source: PhysicalAxisSource,
    val invert: Boolean = false,
    val deadzonePct: Int = 5,
    val expoPct: Int = 15,
    val scalePct: Int = 100
) {
    fun evaluate(rawInput: Float): Float {
        if (source == PhysicalAxisSource.NONE) return 0f
        val clamped = rawInput.coerceIn(-1f, 1f)
        val dz = deadzonePct.coerceIn(0, 40) / 100f
        val absIn = abs(clamped)
        if (absIn <= dz) return 0f

        var y = if (dz > 0f) {
            val rescaled = (absIn - dz) / (1f - dz)
            if (clamped < 0f) -rescaled else rescaled
        } else {
            clamped
        }

        if (invert) {
            y = -y
        }

        val e = expoPct.coerceIn(0, 100) / 100f
        if (e > 0f) {
            y = (1f - e) * y + e * y * y * y
        }

        val scale = scalePct.coerceIn(0, 200) / 100f
        return (y * scale).coerceIn(-2f, 2f)
    }

    fun sampleCurve(steps: Int = 41): List<Pair<Float, Float>> {
        val count = steps.coerceAtLeast(2)
        return List(count) { idx ->
            val x = -1f + 2f * idx / (count - 1)
            x to evaluate(x)
        }
    }

    internal fun normalized(): AxisBinding = copy(
        deadzonePct = deadzonePct.coerceIn(0, 40),
        expoPct = expoPct.coerceIn(0, 100),
        scalePct = scalePct.coerceIn(0, 200)
    )
}

enum class ConflictSeverity {
    ERROR,
    WARN
}

data class KeymapConflict(
    val severity: ConflictSeverity,
    val message: String
)

/**
 * Full gamepad keymap profile matching `ds5_keymap_frame_t` (64 bytes, 0x04 / 0x87).
 */
data class GamepadProfile(
    val id: String,
    val name: String,
    val presetId: Int,
    val teamTag: String,
    val description: String,
    val isBuiltIn: Boolean,
    val persistToFlash: Boolean = true,
    val deadmanLatchMode: Boolean = false,
    val axes: List<AxisBinding>,
    val actionMasks: List<Int>
) {
    fun computeHash(): Int {
        val body = encodeSemanticBody()
        return crc16Ccitt(body, 0, body.size)
    }

    fun detectConflicts(): List<KeymapConflict> {
        val conflicts = mutableListOf<KeymapConflict>()
        val masks = normalizedActionMasks()
        val axisList = normalizedAxes()

        val deadmanMask = masks[RobotAction.DEADMAN_ENABLE.index]
        val estopMask = masks[RobotAction.ESTOP_CUT.index]

        if (deadmanMask == 0) {
            conflicts += KeymapConflict(
                ConflictSeverity.ERROR,
                "死区使能 (DEADMAN_ENABLE) 未绑定按键，出于安全考虑禁止空绑"
            )
        }
        if ((deadmanMask and estopMask) != 0) {
            conflicts += KeymapConflict(
                ConflictSeverity.ERROR,
                "死区使能 (DEADMAN_ENABLE) 与紧急停机 (ESTOP_CUT) 按键位掩码重叠 (${formatButtonMask(deadmanMask and estopMask)})"
            )
        }
        if (axisList[RobotAxis.VX.index].source == PhysicalAxisSource.NONE) {
            conflicts += KeymapConflict(
                ConflictSeverity.WARN,
                "前进/后退轴 (VX) 未绑定物理输入源"
            )
        }

        for (i in 0 until RobotAction.COUNT) {
            val m1 = masks[i]
            if (m1 == 0) continue
            for (j in (i + 1) until RobotAction.COUNT) {
                if (m1 == masks[j]) {
                    val act1 = RobotAction.entries[i].label
                    val act2 = RobotAction.entries[j].label
                    conflicts += KeymapConflict(
                        ConflictSeverity.WARN,
                        "动作「$act1」与「$act2」绑定了相同按键 (${formatButtonMask(m1)})"
                    )
                }
            }
        }
        return conflicts
    }

    fun toWireFrame(seq: Int): ByteArray = encodeWireFrame(MSG_KEYMAP_CFG_UP, seq)

    internal fun encodeWireFrame(msgType: Int, seq: Int): ByteArray {
        val frame = ByteArray(WIRE_FRAME_SIZE)
        frame[0] = SOF0
        frame[1] = SOF1
        frame[2] = (msgType and 0xFF).toByte()
        frame[3] = (seq and 0xFF).toByte()

        val body = encodeSemanticBody()
        System.arraycopy(body, 0, frame, 4, body.size)

        val hash = crc16Ccitt(frame, 4, SEMANTIC_BODY_SIZE)
        frame[54] = (hash and 0xFF).toByte()
        frame[55] = ((hash ushr 8) and 0xFF).toByte()
        // bytes 56..61 reserved (0)

        val crc = crc16Ccitt(frame, 0, WIRE_FRAME_SIZE - 2)
        frame[62] = (crc and 0xFF).toByte()
        frame[63] = ((crc ushr 8) and 0xFF).toByte()
        return frame
    }

    /**
     * 50-byte semantic payload: preset_id (1B) + profile_flags (1B) + axes[6] (24B) + action_masks[12] (24B).
     * Matches `ds5_keymap_compute_hash` input span `[offsetof(preset_id)..offsetof(keymap_hash))` in `keymap.c`.
     */
    internal fun encodeSemanticBody(): ByteArray {
        val body = ByteArray(SEMANTIC_BODY_SIZE)
        body[0] = (presetId and 0xFF).toByte()
        val flags = (if (persistToFlash) FLAG_PERSIST_FLASH else 0) or
            (if (deadmanLatchMode) FLAG_DEADMAN_LATCH else 0)
        body[1] = flags.toByte()

        val axisList = normalizedAxes()
        for (i in 0 until RobotAxis.COUNT) {
            val bind = axisList[i]
            val off = 2 + i * 4
            val halfExpo = (bind.expoPct.coerceIn(0, 100) / 2) and 0x7F
            val flagsExpo = (if (bind.invert) 1 else 0) or (halfExpo shl 1)
            body[off] = (bind.source.id and 0xFF).toByte()
            body[off + 1] = (flagsExpo and 0xFF).toByte()
            body[off + 2] = bind.deadzonePct.coerceIn(0, 40).toByte()
            body[off + 3] = bind.scalePct.coerceIn(0, 200).toByte()
        }

        val masks = normalizedActionMasks()
        for (i in 0 until RobotAction.COUNT) {
            val off = 26 + i * 2
            val m = masks[i] and 0xFFFF
            body[off] = (m and 0xFF).toByte()
            body[off + 1] = ((m ushr 8) and 0xFF).toByte()
        }
        return body
    }

    internal fun matchesSemanticLayout(other: GamepadProfile): Boolean {
        if (deadmanLatchMode != other.deadmanLatchMode) return false
        if (presetId != PRESET_CUSTOM && other.presetId != PRESET_CUSTOM && presetId != other.presetId) {
            return false
        }
        val a = encodeSemanticBody()
        val b = other.encodeSemanticBody()
        // Compare bytes [2..49] (axes[6] + actionMasks[12]), ignoring presetId/persistToFlash bits
        for (i in 2 until SEMANTIC_BODY_SIZE) {
            if (a[i] != b[i]) return false
        }
        return true
    }

    private fun normalizedAxes(): List<AxisBinding> = List(RobotAxis.COUNT) { idx ->
        (axes.getOrNull(idx) ?: AxisBinding(PhysicalAxisSource.NONE, false, 0, 0, 0)).normalized()
    }

    private fun normalizedActionMasks(): List<Int> = List(RobotAction.COUNT) { idx ->
        (actionMasks.getOrNull(idx) ?: 0) and 0xFFFF
    }

    companion object {
        const val SOF0: Byte = 0xA5.toByte()
        const val SOF1: Byte = 0x5A.toByte()
        const val MSG_KEYMAP_CFG_UP = 0x04
        const val MSG_KEYMAP_CFG_DOWN = 0x87
        const val WIRE_FRAME_SIZE = 64
        const val SEMANTIC_BODY_SIZE = 50
        const val PRESET_CUSTOM = 255
        const val FLAG_PERSIST_FLASH = 1 shl 0
        const val FLAG_DEADMAN_LATCH = 1 shl 1

        fun fromWireFrame(
            bytes: ByteArray,
            existing: List<GamepadProfile> = emptyList()
        ): GamepadProfile? {
            if (bytes.size != WIRE_FRAME_SIZE) return null
            if (bytes[0] != SOF0 || bytes[1] != SOF1) return null
            val msgType = bytes[2].toInt() and 0xFF
            if (msgType != MSG_KEYMAP_CFG_UP && msgType != MSG_KEYMAP_CFG_DOWN) return null

            val wireCrc = (bytes[62].toInt() and 0xFF) or ((bytes[63].toInt() and 0xFF) shl 8)
            val calcCrc = crc16Ccitt(bytes, 0, WIRE_FRAME_SIZE - 2)
            if (wireCrc != calcCrc) return null

            val presetId = bytes[4].toInt() and 0xFF
            val profileFlags = bytes[5].toInt() and 0xFF
            val persistToFlash = (profileFlags and FLAG_PERSIST_FLASH) != 0
            val deadmanLatchMode = (profileFlags and FLAG_DEADMAN_LATCH) != 0

            val axes = List(RobotAxis.COUNT) { i ->
                val base = 6 + i * 4
                val source = PhysicalAxisSource.fromId(bytes[base].toInt() and 0xFF)
                val flagsExpo = bytes[base + 1].toInt() and 0xFF
                val invert = (flagsExpo and 0x01) != 0
                val expoPct = ((flagsExpo ushr 1) and 0x7F).coerceIn(0, 50) * 2
                val deadzonePct = (bytes[base + 2].toInt() and 0xFF).coerceIn(0, 40)
                val scalePct = (bytes[base + 3].toInt() and 0xFF).coerceIn(0, 200)
                AxisBinding(
                    source = source,
                    invert = invert,
                    deadzonePct = deadzonePct,
                    expoPct = expoPct,
                    scalePct = scalePct
                )
            }

            val actionMasks = List(RobotAction.COUNT) { i ->
                val base = 30 + i * 2
                (bytes[base].toInt() and 0xFF) or ((bytes[base + 1].toInt() and 0xFF) shl 8)
            }

            val wireHash = (bytes[54].toInt() and 0xFF) or ((bytes[55].toInt() and 0xFF) shl 8)
            val hashHex = wireHash.toString(16).uppercase().padStart(4, '0')
            val decoded = GamepadProfile(
                id = "wire_${presetId}_$hashHex",
                name = if (presetId == PRESET_CUSTOM) "自定义遥测同步 ($hashHex)" else "预设 #$presetId ($hashHex)",
                presetId = presetId,
                teamTag = if (presetId == PRESET_CUSTOM) "CUSTOM" else "PRESET-$presetId",
                description = "从 Pico 2 W 下行帧 (0x${msgType.toString(16).uppercase()}) 解析",
                isBuiltIn = false,
                persistToFlash = persistToFlash,
                deadmanLatchMode = deadmanLatchMode,
                axes = axes,
                actionMasks = actionMasks
            )

            // Prefer matching built-in or existing user profile (ignoring wire 2% expo quantization and persist flag)
            val matched = existing.firstOrNull { candidate ->
                candidate.matchesSemanticLayout(decoded)
            }
            return matched?.copy(persistToFlash = persistToFlash) ?: decoded
        }

        fun toJson(profile: GamepadProfile): String {
            val sb = StringBuilder(1024)
            appendProfileJson(sb, profile)
            return sb.toString()
        }

        fun fromJson(json: String): GamepadProfile {
            val parsed = PureJsonParser(json).parseValue()
            val obj = parsed as? Map<*, *>
                ?: throw IllegalArgumentException("Keymap JSON root must be an object")
            return profileFromJsonMap(obj)
        }

        internal fun toJsonList(profiles: List<GamepadProfile>): String {
            val sb = StringBuilder(profiles.size * 512 + 16)
            sb.append('[')
            profiles.forEachIndexed { index, profile ->
                if (index > 0) sb.append(',')
                appendProfileJson(sb, profile)
            }
            sb.append(']')
            return sb.toString()
        }

        internal fun fromJsonList(json: String): List<GamepadProfile> {
            val trimmed = json.trim()
            if (trimmed.isEmpty()) return emptyList()
            val parsed = PureJsonParser(trimmed).parseValue()
            val arr = parsed as? List<*>
                ?: throw IllegalArgumentException("Keymap list JSON root must be an array")
            return arr.map { item ->
                val obj = item as? Map<*, *>
                    ?: throw IllegalArgumentException("Keymap list entry must be an object")
                profileFromJsonMap(obj)
            }
        }

        private fun appendProfileJson(sb: StringBuilder, profile: GamepadProfile) {
            sb.append('{')
            appendJsonField(sb, "id", profile.id); sb.append(',')
            appendJsonField(sb, "name", profile.name); sb.append(',')
            appendJsonKey(sb, "presetId"); sb.append(profile.presetId); sb.append(',')
            appendJsonField(sb, "teamTag", profile.teamTag); sb.append(',')
            appendJsonField(sb, "description", profile.description); sb.append(',')
            appendJsonKey(sb, "isBuiltIn"); sb.append(profile.isBuiltIn); sb.append(',')
            appendJsonKey(sb, "persistToFlash"); sb.append(profile.persistToFlash); sb.append(',')
            appendJsonKey(sb, "deadmanLatchMode"); sb.append(profile.deadmanLatchMode); sb.append(',')

            appendJsonKey(sb, "axes")
            sb.append('[')
            val axes = profile.normalizedAxes()
            axes.forEachIndexed { idx, axis ->
                if (idx > 0) sb.append(',')
                sb.append('{')
                appendJsonField(sb, "source", axis.source.name); sb.append(',')
                appendJsonKey(sb, "invert"); sb.append(axis.invert); sb.append(',')
                appendJsonKey(sb, "deadzonePct"); sb.append(axis.deadzonePct); sb.append(',')
                appendJsonKey(sb, "expoPct"); sb.append(axis.expoPct); sb.append(',')
                appendJsonKey(sb, "scalePct"); sb.append(axis.scalePct)
                sb.append('}')
            }
            sb.append("],")

            appendJsonKey(sb, "actionMasks")
            sb.append('[')
            val masks = profile.normalizedActionMasks()
            masks.forEachIndexed { idx, mask ->
                if (idx > 0) sb.append(',')
                sb.append(mask)
            }
            sb.append(']')
            sb.append('}')
        }

        private fun profileFromJsonMap(obj: Map<*, *>): GamepadProfile {
            val id = (obj["id"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing or blank 'id'")
            val name = (obj["name"] as? String)?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing or blank 'name'")
            val presetId = (obj["presetId"] as? Number)?.toInt() ?: PRESET_CUSTOM
            val teamTag = (obj["teamTag"] as? String) ?: "CUSTOM"
            val description = (obj["description"] as? String) ?: ""
            val isBuiltIn = (obj["isBuiltIn"] as? Boolean) ?: false
            val persistToFlash = (obj["persistToFlash"] as? Boolean) ?: true
            val deadmanLatchMode = (obj["deadmanLatchMode"] as? Boolean) ?: false

            val rawAxes = obj["axes"] as? List<*>
                ?: throw IllegalArgumentException("Missing 'axes' array")
            if (rawAxes.size != RobotAxis.COUNT) {
                throw IllegalArgumentException("Expected ${RobotAxis.COUNT} axes, got ${rawAxes.size}")
            }
            val axes = rawAxes.map { entry ->
                val map = entry as? Map<*, *>
                    ?: throw IllegalArgumentException("Axis entry must be an object")
                val sourceVal = map["source"]
                val source = when (sourceVal) {
                    is String -> PhysicalAxisSource.entries.firstOrNull { it.name == sourceVal }
                        ?: throw IllegalArgumentException("Unknown PhysicalAxisSource: $sourceVal")
                    is Number -> PhysicalAxisSource.fromId(sourceVal.toInt())
                    else -> throw IllegalArgumentException("Missing axis 'source'")
                }
                val invert = (map["invert"] as? Boolean) ?: false
                val deadzonePct = ((map["deadzonePct"] as? Number)?.toInt() ?: 0).coerceIn(0, 40)
                val expoPct = ((map["expoPct"] as? Number)?.toInt() ?: 0).coerceIn(0, 100)
                val scalePct = ((map["scalePct"] as? Number)?.toInt() ?: 100).coerceIn(0, 200)
                AxisBinding(
                    source = source,
                    invert = invert,
                    deadzonePct = deadzonePct,
                    expoPct = expoPct,
                    scalePct = scalePct
                )
            }

            val rawMasks = obj["actionMasks"] as? List<*>
                ?: throw IllegalArgumentException("Missing 'actionMasks' array")
            if (rawMasks.size != RobotAction.COUNT) {
                throw IllegalArgumentException("Expected ${RobotAction.COUNT} actionMasks, got ${rawMasks.size}")
            }
            val actionMasks = rawMasks.map { entry ->
                val num = entry as? Number
                    ?: throw IllegalArgumentException("actionMask entry must be a number")
                num.toInt() and 0xFFFF
            }

            return GamepadProfile(
                id = id,
                name = name,
                presetId = presetId,
                teamTag = teamTag,
                description = description,
                isBuiltIn = isBuiltIn,
                persistToFlash = persistToFlash,
                deadmanLatchMode = deadmanLatchMode,
                axes = axes,
                actionMasks = actionMasks
            )
        }

        private fun appendJsonKey(sb: StringBuilder, key: String) {
            appendJsonString(sb, key)
            sb.append(':')
        }

        private fun appendJsonField(sb: StringBuilder, key: String, value: String) {
            appendJsonKey(sb, key)
            appendJsonString(sb, value)
        }

        private fun appendJsonString(sb: StringBuilder, value: String) {
            sb.append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            sb.append("\\u")
                            sb.append(ch.code.toString(16).padStart(4, '0'))
                        } else {
                            sb.append(ch)
                        }
                    }
                }
            }
            sb.append('"')
        }
    }
}

/**
 * Pure-Kotlin recursive-descent JSON parser (no `org.json` dependency, safe in JVM unit tests).
 */
private class PureJsonParser(private val input: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (pos < input.length) {
            throw IllegalArgumentException("Unexpected trailing character at index $pos: '${input[pos]}'")
        }
        return value
    }

    private fun readValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) {
            throw IllegalArgumentException("Unexpected end of JSON input")
        }
        return when (val ch = input[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't', 'f' -> readBoolean()
            'n' -> readNull()
            '-', in '0'..'9' -> readNumber()
            else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
        }
    }

    private fun readObject(): Map<String, Any?> {
        expect('{')
        skipWhitespace()
        val map = LinkedHashMap<String, Any?>()
        if (peek() == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') {
                throw IllegalArgumentException("Expected string key at index $pos")
            }
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            map[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
            }
        }
    }

    private fun readArray(): List<Any?> {
        expect('[')
        skipWhitespace()
        val list = ArrayList<Any?>()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            list += readValue()
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) {
                        throw IllegalArgumentException("Unterminated escape sequence in string")
                    }
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) {
                                throw IllegalArgumentException("Incomplete unicode escape at index $pos")
                            }
                            val hex = input.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16)
                                ?: throw IllegalArgumentException("Invalid unicode escape: \\u$hex")
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape character '\\$esc' at index ${pos - 1}")
                    }
                }
                else -> {
                    if (ch.code < 0x20) {
                        throw IllegalArgumentException("Unescaped control char in JSON string at index ${pos - 1}")
                    }
                    sb.append(ch)
                }
            }
        }
        throw IllegalArgumentException("Unterminated JSON string")
    }

    private fun readBoolean(): Boolean {
        return if (input.startsWith("true", pos)) {
            pos += 4
            true
        } else if (input.startsWith("false", pos)) {
            pos += 5
            false
        } else {
            throw IllegalArgumentException("Invalid boolean literal at index $pos")
        }
    }

    private fun readNull(): Any? {
        if (input.startsWith("null", pos)) {
            pos += 4
            return null
        }
        throw IllegalArgumentException("Invalid null literal at index $pos")
    }

    private fun readNumber(): Number {
        val start = pos
        if (input[pos] == '-') pos++
        if (pos >= input.length || input[pos] !in '0'..'9') {
            throw IllegalArgumentException("Invalid number at index $start")
        }
        if (input[pos] == '0') {
            pos++
        } else {
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        var isFloat = false
        if (pos < input.length && input[pos] == '.') {
            isFloat = true
            pos++
            if (pos >= input.length || input[pos] !in '0'..'9') {
                throw IllegalArgumentException("Invalid fraction in number at index $start")
            }
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            isFloat = true
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            if (pos >= input.length || input[pos] !in '0'..'9') {
                throw IllegalArgumentException("Invalid exponent in number at index $start")
            }
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        val token = input.substring(start, pos)
        return if (isFloat) {
            token.toDouble()
        } else {
            token.toLongOrNull() ?: token.toDouble()
        }
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
            pos++
        }
    }

    private fun peek(): Char {
        if (pos >= input.length) {
            throw IllegalArgumentException("Unexpected end of JSON input")
        }
        return input[pos]
    }

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            val actual = if (pos < input.length) "'${input[pos]}'" else "EOF"
            throw IllegalArgumentException("Expected '$expected' at index $pos, found $actual")
        }
        pos++
    }
}
