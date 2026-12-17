package com.mc02.balance.keymap

/**
 * Built-in RoboMaster competition & MC02 stock keymap presets matching
 * `ds5_keymap_get_preset()` in `firmware/pico_bridge/src/keymap.c` byte-for-byte.
 */
object TeamKeymapPresets {

    private val UNBOUND_AXIS = AxisBinding(
        source = PhysicalAxisSource.NONE,
        invert = false,
        deadzonePct = 0,
        expoPct = 0,
        scalePct = 0
    )

    val MC02_DEFAULT = GamepadProfile(
        id = "preset_mc02_default",
        name = "MC02 原厂标准",
        presetId = 0,
        teamTag = "MC02 DEFAULT",
        description = "DM-MC02 官方默认直连键位：左摇杆前后、右摇杆转向、双扳机差控腿高、L1 死区使能。",
        isBuiltIn = true,
        persistToFlash = true,
        deadmanLatchMode = false,
        axes = listOf(
            AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 6, expoPct = 15, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RX, invert = false, deadzonePct = 6, expoPct = 20, scalePct = 100),
            AxisBinding(PhysicalAxisSource.R2_MINUS_L2, invert = false, deadzonePct = 3, expoPct = 0, scalePct = 100),
            UNBOUND_AXIS,
            UNBOUND_AXIS,
            UNBOUND_AXIS
        ),
        actionMasks = listOf(
            Ds5Button.L1.mask,
            Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask,
            Ds5Button.TRIANGLE.mask,
            Ds5Button.CROSS.mask,
            Ds5Button.CIRCLE.mask,
            Ds5Button.R1.mask,
            Ds5Button.SQUARE.mask,
            Ds5Button.L3.mask,
            Ds5Button.R3.mask,
            Ds5Button.UP.mask,
            Ds5Button.DOWN.mask,
            Ds5Button.LEFT.mask
        )
    )

    val YUELU_RM = GamepadProfile(
        id = "preset_yuelu_rm",
        name = "跃鹿 YueLu 风格",
        presetId = 1,
        teamTag = "YUELU DT7",
        description = "湖南大学跃鹿 DT7 手感复刻：左杆底盘平动+转向、右杆双轴云台控制（Pitch 反向）、双扳机调高。",
        isBuiltIn = true,
        persistToFlash = true,
        deadmanLatchMode = false,
        axes = listOf(
            AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 5, expoPct = 20, scalePct = 100),
            AxisBinding(PhysicalAxisSource.LX, invert = false, deadzonePct = 6, expoPct = 15, scalePct = 90),
            AxisBinding(PhysicalAxisSource.R2_MINUS_L2, invert = false, deadzonePct = 4, expoPct = 0, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RX, invert = false, deadzonePct = 4, expoPct = 10, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RY, invert = true, deadzonePct = 4, expoPct = 10, scalePct = 85),
            UNBOUND_AXIS
        ),
        actionMasks = listOf(
            Ds5Button.L1.mask,
            Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask,
            Ds5Button.TRIANGLE.mask,
            Ds5Button.CROSS.mask,
            Ds5Button.CIRCLE.mask,
            Ds5Button.R1.mask,
            Ds5Button.SQUARE.mask,
            Ds5Button.L3.mask,
            Ds5Button.R3.mask,
            Ds5Button.UP.mask,
            Ds5Button.DOWN.mask,
            Ds5Button.LEFT.mask
        )
    )

    val SCUT_FPS = GamepadProfile(
        id = "preset_scut_fps",
        name = "华南虎 SCUT-RL FPS 风格",
        presetId = 2,
        teamTag = "SCUT-RL",
        description = "华南理工大学华南虎高机动 FPS 手感：右杆高敏云台、L2 反向控高+蹲伏、R1 小陀螺、× 键快速跳跃。",
        isBuiltIn = true,
        persistToFlash = true,
        deadmanLatchMode = false,
        axes = listOf(
            AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 5, expoPct = 15, scalePct = 100),
            AxisBinding(PhysicalAxisSource.LX, invert = false, deadzonePct = 6, expoPct = 10, scalePct = 80),
            AxisBinding(PhysicalAxisSource.L2, invert = true, deadzonePct = 4, expoPct = 0, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RX, invert = false, deadzonePct = 3, expoPct = 25, scalePct = 110),
            AxisBinding(PhysicalAxisSource.RY, invert = false, deadzonePct = 3, expoPct = 20, scalePct = 90),
            UNBOUND_AXIS
        ),
        actionMasks = listOf(
            Ds5Button.L1.mask,
            Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask,
            Ds5Button.TRIANGLE.mask,
            Ds5Button.L2_DIG.mask,
            Ds5Button.R1.mask,
            Ds5Button.CIRCLE.mask,
            Ds5Button.CROSS.mask,
            Ds5Button.SQUARE.mask,
            Ds5Button.R2_DIG.mask,
            Ds5Button.R3.mask,
            Ds5Button.UP.mask,
            Ds5Button.DOWN.mask
        )
    )

    val SJTU_COMP = GamepadProfile(
        id = "preset_sjtu_comp",
        name = "交龙 SJTU 轮腿风格",
        presetId = 3,
        teamTag = "SJTU COMP",
        description = "上海交通大学交龙轮腿对抗预设：LY 速度、RX 转向、RY 独立控腿高、LX 偏航与十字键俯仰。",
        isBuiltIn = true,
        persistToFlash = true,
        deadmanLatchMode = false,
        axes = listOf(
            AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 5, expoPct = 15, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RX, invert = false, deadzonePct = 5, expoPct = 20, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RY, invert = false, deadzonePct = 6, expoPct = 10, scalePct = 100),
            AxisBinding(PhysicalAxisSource.LX, invert = false, deadzonePct = 6, expoPct = 15, scalePct = 85),
            AxisBinding(PhysicalAxisSource.DPAD_Y, invert = false, deadzonePct = 0, expoPct = 0, scalePct = 60),
            UNBOUND_AXIS
        ),
        actionMasks = listOf(
            Ds5Button.L1.mask,
            Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask,
            Ds5Button.TRIANGLE.mask,
            Ds5Button.CROSS.mask,
            Ds5Button.R2_DIG.mask,
            Ds5Button.R1.mask,
            Ds5Button.SQUARE.mask,
            Ds5Button.CIRCLE.mask,
            Ds5Button.L2_DIG.mask,
            Ds5Button.R3.mask,
            Ds5Button.UP.mask,
            Ds5Button.LEFT.mask
        )
    )

    val HKUST_WL = GamepadProfile(
        id = "preset_hkust_wl",
        name = "港科大 ENTERPRIZE 越障",
        presetId = 4,
        teamTag = "HKUST WL",
        description = "香港科技大学 ENTERPRIZE 越障预设：高响应转向与双扳机腿高差、R1 肩键瞬时起跳、△ 键 360° 扶正。",
        isBuiltIn = true,
        persistToFlash = true,
        deadmanLatchMode = false,
        axes = listOf(
            AxisBinding(PhysicalAxisSource.LY, invert = false, deadzonePct = 5, expoPct = 20, scalePct = 100),
            AxisBinding(PhysicalAxisSource.RX, invert = false, deadzonePct = 5, expoPct = 25, scalePct = 100),
            AxisBinding(PhysicalAxisSource.R2_MINUS_L2, invert = false, deadzonePct = 4, expoPct = 0, scalePct = 100),
            AxisBinding(PhysicalAxisSource.LX, invert = false, deadzonePct = 6, expoPct = 15, scalePct = 90),
            AxisBinding(PhysicalAxisSource.RY, invert = false, deadzonePct = 5, expoPct = 15, scalePct = 85),
            UNBOUND_AXIS
        ),
        actionMasks = listOf(
            Ds5Button.L1.mask,
            Ds5Button.CREATE.mask or Ds5Button.OPTIONS.mask,
            Ds5Button.CROSS.mask,
            Ds5Button.DOWN.mask,
            Ds5Button.CIRCLE.mask,
            Ds5Button.LEFT.mask,
            Ds5Button.R1.mask,
            Ds5Button.TRIANGLE.mask,
            Ds5Button.R3.mask,
            Ds5Button.SQUARE.mask,
            Ds5Button.UP.mask,
            Ds5Button.RIGHT.mask
        )
    )

    val ALL: List<GamepadProfile> = listOf(
        MC02_DEFAULT,
        YUELU_RM,
        SCUT_FPS,
        SJTU_COMP,
        HKUST_WL
    )

    fun byPresetId(presetId: Int): GamepadProfile =
        ALL.firstOrNull { it.presetId == presetId } ?: MC02_DEFAULT

    fun byId(id: String): GamepadProfile? =
        ALL.firstOrNull { it.id == id }
}
