package com.mc02.balance.recording

import com.mc02.balance.protocol.AckFrame
import com.mc02.balance.protocol.BridgeStatusFrame
import com.mc02.balance.protocol.TelemetryFrame

/** The first 17 columns retain the scope CSV order. Numeric conversions are locale independent. */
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
    val header = (telemetry + bridge).joinToString(",")
    val emptyBridge = ",".repeat(bridge.size - 1)

    fun picoValues(f: BridgeStatusFrame, epochMs: Long) = with(f) {
        listOf<Number>(epochMs, seq, picoUptimeMs, bridgeFlags, ds5Battery, lx, ly, rx, ry,
            l2, r2, buttons, mc02RxFramesLo, uartTxFramesLo)
    }

    fun values(f: TelemetryFrame, epochMs: Long, seconds: Double, request: Pair<Int, Int>?,
               ack: AckFrame?) = with(f) {
        buildList<Number?> {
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
    }

    fun namedValues(values: List<Number?>, pico: Boolean = false) = buildString {
        val columns = if (pico) bridge else telemetry
        check(values.size == columns.size)
        values.forEachIndexed { i, value ->
            if (value != null) append(' ').append(columns[i]).append('=').append(value)
        }
    }
}
