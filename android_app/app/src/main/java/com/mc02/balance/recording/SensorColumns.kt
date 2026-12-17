package com.mc02.balance.recording

import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.TelemetryExtFrame
import com.mc02.balance.protocol.TelemetryFrame
import com.mc02.balance.transport.WpmPowerTelemetry

/** The first 77 columns retain the legacy telemetry + bridge CSV order. Numeric conversions are locale independent. */
internal object SensorColumns {
    private val telemetry = (
        "time_s,roll_deg,pitch_deg,yaw_deg,gyro_y_rads,q_lf_rad,q_lr_rad,q_rf_rad,q_rr_rad," +
        "tau_lf_nm,tau_lr_nm,tau_rf_nm,tau_rr_nm,dq_wl_rads,dq_wr_rads,tau_wl_nm,tau_wr_nm," +
        "phone_epoch_ms,mc02_uptime_ms,seq,rl_mode,rl_fault,status_flags,config_flags," +
        "armed,hw_enabled,motor_online_mask,qw,qx,qy,qz,up_x,up_y,up_z,gyro_x_rads,gyro_z_rads," +
        "acc_x_mps2,acc_y_mps2,acc_z_mps2,p_lf_raw_rad,p_lr_raw_rad,p_rf_raw_rad,p_rr_raw_rad," +
        "cmd_vx_mps,cmd_wz_rads,cmd_dz_m,torque_scale_pct,imu_axis_code,loop_hz,infer_last_us," +
        "infer_max_us,max_motor_temp_c,ds5_battery,link_meta,wl_esc_id,wr_esc_id,wl_sign,wr_sign," +
        "last_request_seq,last_request_cmd,last_ack_seq,last_ack_cmd,last_ack_status"
    ).split(',')
    private val bridge = (
        "pico_phone_epoch_ms,pico_seq,pico_uptime_ms,pico_flags,pico_ds5_battery," +
        "ds5_lx,ds5_ly,ds5_rx,ds5_ry,ds5_l2,ds5_r2,ds5_buttons,mc02_rx_lo,uart_tx_lo"
    ).split(',')
    private val kinematics = (
        "l0_left_m,l0_right_m,phi0_left_rad,phi0_right_rad," +
        "hip_diff_l_rad,hip_diff_r_rad,knee_l_rad,knee_r_rad,acc_norm_mps2"
    ).split(',')
    private val ext = (
        "dq_lf_rads,dq_lr_rads,dq_rf_rads,dq_rr_rads," +
        "q_tgt_lf_rad,q_tgt_lr_rad,q_tgt_rf_rad,q_tgt_rr_rad," +
        "temp_lf_c,temp_lr_c,temp_rf_c,temp_rr_c,temp_wl_c,temp_wr_c," +
        "fault_lf,fault_lr,fault_rf,fault_rr," +
        "gimbal_yaw_rad,gimbal_pitch_rad,gimbal_dyaw_rads,gimbal_dpitch_rads,gimbal_tau_yaw_nm,gimbal_tau_pitch_nm," +
        "head_roll_deg,head_pitch_deg,head_yaw_deg," +
        "rl_act_0,rl_act_1,rl_act_2,rl_act_3,rl_act_4,rl_act_5," +
        "l0_mcu_l_m,l0_mcu_r_m,v_est_mps,stagger_mm,battery_v,bus_current_a,handoff_dwell_ms," +
        "standup_mode,standup_phase,chassis_mode,blend_weight_pct,guard_flags,active_keymap_id,active_keymap_hash"
    ).split(',')
    private val wpm = (
        "wpm_epoch_ms,wpm_voltage_v,wpm_current_a,wpm_power_w,wpm_board_temp_c,wpm_chip_temp_c," +
        "wpm_energy_mwh,wpm_charge_mah,wpm_meter_time_ms,wpm_output_on,wpm_protect_bypassed," +
        "wpm_protect_otp,wpm_protect_ovp,wpm_protect_uvp,wpm_protect_ocp," +
        "wpm_min_voltage_v,wpm_peak_current_a,wpm_peak_power_w,wpm_bus_sag_pct"
    ).split(',')
    private val marker = listOf("event_marker")

    val columns = telemetry + bridge + kinematics + ext + wpm + marker
    val header = columns.joinToString(",")
    val emptyBridge = ",".repeat(bridge.size - 1)
    val emptyExt = ",".repeat(ext.size - 1)
    val emptyWpm = ",".repeat(wpm.size - 1)

    init {
        check(telemetry.size == 63)
        check(bridge.size == 14)
        check(kinematics.size == 9)
        check(ext.size == 47)
        check(wpm.size == 19)
        check(marker.size == 1)
        check(columns.size == 153)
        check(columns.distinct().size == 153)
    }

    fun picoValues(f: BridgeStatusFrame, epochMs: Long) = with(f) {
        listOf<Number>(epochMs, seq, picoUptimeMs, bridgeFlags, ds5Battery, lx, ly, rx, ry,
            l2, r2, buttons, mc02RxFramesLo, uartTxFramesLo)
    }.also { check(it.size == bridge.size) }

    fun values(f: TelemetryFrame, epochMs: Long, seconds: Double, request: Pair<Int, Int>?,
               ack: AckFrame?) = with(f) {
        buildList<Number?>(telemetry.size) {
            add(seconds)
            addAll(listOf(rollDeg, pitchDeg, yawDeg, gyroRadS[1]))
            addAll(qHipRad.asList())
            addAll(tauHipNm.asList())
            addAll(dqWheelRadS.asList())
            addAll(tauWheelNm.asList())
            addAll(listOf(epochMs, uptimeMs, seq, rlMode, rlFault, statusFlags, configFlags))
            add(if (isArmed) 1 else 0)
            add(if (isHwEnabled) 1 else 0)
            add(motorOnlineMask)
            addAll(listOf(qw, qx, qy, qz))
            addAll(upInBody.asList())
            add(gyroRadS[0])
            add(gyroRadS[2])
            addAll(accMps2.asList())
            addAll(pHipRawRad.asList())
            addAll(listOf(cmdVxMps, cmdWzRadS, cmdDzM, torqueScalePct, imuAxisCode, loopHz,
                inferLastUs, inferMaxUs, maxMotorTempC, ds5Battery, linkMeta,
                leftWheelEscId, rightWheelEscId, leftWheelSign, rightWheelSign))
            addAll(listOf(request?.first, request?.second, ack?.seq, ack?.cmdId, ack?.status))
        }
    }.also { check(it.size == telemetry.size) }

    fun kinematicsValues(
        t: TelemetryFrame,
        left: ClosedChainLegPose?,
        right: ClosedChainLegPose?
    ): List<Number?> = listOf<Number?>(
        left?.virtualLengthM,
        right?.virtualLengthM,
        left?.virtualPitchRad,
        right?.virtualPitchRad,
        t.qHipRad[0] - t.qHipRad[1],
        t.qHipRad[2] - t.qHipRad[3],
        left?.kneeRelAngleRad,
        right?.kneeRelAngleRad,
        t.accNormMps2
    ).also { check(it.size == kinematics.size) }

    fun extValues(frame: TelemetryExtFrame?): List<Number?> {
        if (frame == null) return List(ext.size) { null }
        return buildList<Number?>(ext.size) {
            addAll(frame.dqHipRadS.asList())
            addAll(frame.qHipTargetRad.asList())
            addAll(frame.hipTempC.asList())
            addAll(frame.wheelTempC.asList())
            addAll(frame.hipFaultState.asList())
            add(frame.gimbalYawRad)
            add(frame.gimbalPitchRad)
            add(frame.gimbalDyawRadS)
            add(frame.gimbalDpitchRadS)
            addAll(frame.gimbalTauNm.asList())
            addAll(frame.headImuRpyDeg.asList())
            addAll(frame.rlAction.asList())
            addAll(frame.l0M.asList())
            add(frame.vEstMps)
            add(frame.staggerMm)
            add(frame.batteryV)
            add(frame.busCurrentA)
            add(frame.handoffDwellMs)
            add(frame.standupMode)
            add(frame.standupPhase)
            add(frame.chassisMode)
            add(frame.blendWeightPct)
            add(frame.guardFlags)
            add(frame.activeKeymapId)
            add(frame.activeKeymapHash)
        }.also { check(it.size == ext.size) }
    }

    fun wpmValues(f: WpmPowerTelemetry?, epochMs: Long): List<Number?> {
        if (f == null || !f.online) return List(wpm.size) { null }
        return listOf<Number?>(
            epochMs,
            f.voltageV,
            f.currentA,
            f.powerW,
            f.boardTempC,
            f.chipTempC,
            f.energyMwh,
            f.chargeMah,
            f.meterTimeMs,
            if (f.outputOn) 1 else 0,
            if (f.protectBypassed) 1 else 0,
            if (f.protectOtp) 1 else 0,
            if (f.protectOvp) 1 else 0,
            if (f.protectUvp) 1 else 0,
            if (f.protectOcp) 1 else 0,
            f.minVoltageV,
            f.peakCurrentA,
            f.peakPowerW,
            f.busSagPct
        ).also { check(it.size == wpm.size) }
    }

    /** RFC-4180 CSV field escaping. */
    fun escapeCsv(text: String): String {
        if (text.isEmpty()) return ""
        val needsQuotes = text.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (!needsQuotes) text else "\"${text.replace("\"", "\"\"")}\""
    }

    fun namedValues(values: List<Number?>, pico: Boolean = false) = buildString {
        val columns = if (pico) bridge else telemetry
        check(values.size == columns.size)
        values.forEachIndexed { i, value ->
            if (value != null) append(' ').append(columns[i]).append('=').append(value)
        }
    }
}
