# LabConsole v3 / Calm Precision

Android telemetry and bench console | com.labconsole.tuner.ui

## 01 / Operating model

Keep the current link, system state and STOP action visible as the operator moves through six modules. Use one stage per measurement, put settings beside or below it, and leave the signal visible during inspection. STOP dispatches immediately. Tapping a startup card edits a request. Only a completed, eligible hold can request engagement.

The kit is a Compose source library. Supply AndroidX Compose UI, Foundation with IndicationNodeFactory, Material 3, Kotlin with data objects, the Compose compiler plugin and coroutines. Package all thirteen files together. Provide Android font resources through jetBrainsMono(regularResId, boldResId). MonoDisplayFamily falls back to platform monospace when resources are absent. The offline showcase requests locally installed JetBrains Mono, then Consolas, Courier New and generic monospace. No font assets ship with the kit.

```kotlin
LabTheme(daylight = ui.daylight, mono = jetBrainsMono(regularId, boldId)) {
    LabAdaptiveScaffold(ui.tab, ui.telemetry, vm::selectTab, vm::stop, vm::dismiss) { width ->
        ConsoleDestination(width, ui, vm)
    }
}
```

ConsoleDestination, ui, vm and resource IDs are host integration points. Route LINK, POSE and SCOPE to host screens built with the primitives below. INPUT, POLICY and RECORD have composable blueprints. The HTML exercises all six with synthetic data. It performs no hardware I/O, writes no recording files and loses sessions on reload.

Separate packet processing from drawing. Timestamp packets and digital edges in a monotonic clock domain. Run the gate reducer on every sample before coalescing telemetry for display. Drive freshness from an independent timer so silence updates age. Publish immutable snapshots and isolate each fast value in its own node. Hold active transport, input draft, active profile, requested mode, actual state, scope window and stream session outside the destination. A view change cancels an unfinished press. It leaves an active recording running. Recheck eligibility at dispatch and use controller acknowledgement for actual state. The UI is a simulator and integration surface, with no authority to certify hardware safety.

## 02 / Dual palette

| Token | VOID | PAPER | Use |
|---|---|---|---|
| bg | #0A0C10 | #EAECEF | App canvas |
| surface | #11141B | #FFFFFF | Cards and stage |
| surfaceRaised | #181C26 | #F4F6F9 | Keys and data wells |
| hairline | #232834 | #C2C8D4 | Physical rules |
| matrixStrong | #3B4354 | #181C24 | Major ticks and datums |
| matrixFaint | #141820 | #EEF1F5 | Stage reference grid |
| ink | #EAEEF5 | #0B0E14 | Primary text |
| ink2 | #95A0B2 | #3D4554 | Descriptions |
| ink3 | #5E687A | #616B7D | Protocol tags |
| accent | #3B6EF5 | #1E4CE0 | Selection and curves |
| accentSoft | #6E95FF | #3B6EF5 | Accent lines |
| activeLime | #45FE01 | #45FE01 | Active bars and selected dock indices only |
| pass | #2ECB88 | #00A86B | Nominal fill |
| passInk | #2ECB88 | #007E4A | Nominal foreground |
| caution | #E5A238 | #E5A238 | Wait and reference fill |
| cautionInk | #E5A238 | #9B6200 | Wait foreground |
| fault | #E0524C | #D12020 | Halt and fault |
| safetyPlate | #FFD400 | #FFD400 | Stop mounting plate |
| secondaryViolet | #8E5BF5 | #7540E0 | Diagnostics |
| bleAccent | #E052A8 | #C4007A | BLE and frozen state |
| knockout | #EAEEF5 | #0B0E14 | Primary and ACK fill |
| onKnockout | #0A0C10 | #FFFFFF | Inverted text |
| trace1 | #FFD400 | #9B6200 | Solid |
| trace2 | #2ECB88 | #007E4A | Long dash |
| trace3 | #E052A8 | #C4007A | Short dash |
| trace4 | #6E95FF | #1E4CE0 | Dash dot |
| cad1 | #EAEEF5 | #0B0E14 | Chassis |
| cad2 | #2ECB88 | #007E4A | Right assembly |
| cad3 | #8E5BF5 | #7540E0 | Turret |
| cad4 | #E5A238 | #9B6200 | Upper stage |
| cad5 | #6E95FF | #1E4CE0 | Left assembly |
| faultSurface | #261012 | #FFFFFF | Fault wash |
| cautionSurface | #241A09 | #FFFFFF | Wait wash |
| passSurface | #0B241A | #FFFFFF | Nominal wash |
| accentSurface | #0D1633 | #FFFFFF | Selection wash |
| violetSurface | #1D1033 | #FFFFFF | Diagnostic wash |

PAPER uses surface for the five optional washes because the supplied daylight palette specifies no tint values. Separate those states by title, glyph or keyline. For contrast, linearize sRGB channels, combine with weights 0.2126, 0.7152 and 0.0722, then divide lighter luminance plus 0.05 by darker luminance plus 0.05. PAPER primary ink on bg and surface exceeds 12:1. This target covers primary reading surfaces. Black on every specified semantic fill cannot achieve 12:1. Keep the stipulated black state lettering, echo critical messages in primary ink on a neutral well, and retain explicit state words.

The v3 restraint rules take priority over earlier illustrative accents. Use lime only on 3.dp active bars and selected dock or rail pixel indices. Module indices use white on accent. Use amber for the attitude pointer and solid tolerance fills. Reserve 45-degree stripes for stale links over 500 ms and active interlocks. SOFT and in-band gauges remain flat. Use no shadows, gradients, blur, glow, floating badges or ripple animations.

## 03 / Typography and geometry

| Style | Family | Weight | Size / line in sp | Tracking in sp |
|---|---|---|---|---|
| telemetryHero | MonoDisplayFamily | Bold | 32 / 36 | -0.5 |
| telemetryLarge | MonoDisplayFamily | Bold | 20 / 24 | 0 |
| metricValue | MonoDisplayFamily | Bold | 16 / 20 | -0.2 |
| metricCompact | MonoDisplayFamily | Bold | 12 / 15 | 0 |
| codeTag | MonoDisplayFamily | Normal | 11 / 14 | 0.4 |
| microLabel | MonoDisplayFamily | Normal | 10 / 13 | 0.8 |
| titleModule | UiSansFamily | Bold | 17 / 22 | 0 |
| titlePanel | UiSansFamily | Bold | 14 / 19 | 0 |
| keyLabel | UiSansFamily | Bold | 14 / 18 | 0 |
| labelUi | UiSansFamily | SemiBold | 12 / 16 | 0 |
| bodyUi | UiSansFamily | Normal | 13 / 18 | 0 |

Set fontFeatureSettings = "tnum" on all mono styles. Use mono for axes, channel IDs, numbers, units, timestamps, counters and uppercase protocol tags such as LOCOMOTION // DWT // 500HZ. Use FontFamily.SansSerif for descriptive labels, checklist names and actions. Split a label, its live number and unit into adjacent nodes with stable widths. A limit reads 420 / 2000 us. A missing sample reads --. Never put a changing number inside the label string. At large font scales let rows grow or move the unit below the number.

| Measure | Contract |
|---|---|
| Base rhythm | Unit 4.dp, Module 8.dp, body interval 12.dp, Row 24.dp |
| Insets | ContentInset 14.dp, full modules 16.dp, PanelGap 16.dp on both axes |
| Targets | MinTouch 48.dp, PrimaryKey, DangerKey and HoldToConfirmKey 56.dp minimum |
| Marks | ActiveBar 3.dp, TickStrip 4.dp, Fiducial 4.dp square |
| Lines | hairlineDp() = (1f / density).dp, one physical pixel |
| Corners | CutCornerShape(0.dp) in extraSmall, small, medium, large and extraLarge |

Every cap, dot, endpoint, chip and panel is rectangular. The red actuator on the square yellow SafetyStopKey is the only circle. Use faceted hub geometry in the model. Draw the full matrix once in parent coordinates. Snap separators to physical pixels and omit child borders. Keep an empty final slot when needed for equal column widths.

## 04 / Component contracts

| Surface | API and behavior |
|---|---|
| Theme.kt, Color.kt, Type.kt, Shape.kt | LabTheme(daylight, mono, content) provides Lab.colors, Lab.type, LabShapes, LocalContentColor and the no-ripple indication. Use LabDimens throughout. |
| Panel.kt | ModuleIndexBand(index, title, tag) gives 20% to the pixel badge and 80% to the title. Panel(index, title, tag, content) draws top and bottom rules. PanelHeader has a 34.dp minimum height, 20 x 18.dp badge and right tag. |
| Panel.kt | ExposedMatrix(columns, count, modifier, rowHeight, cell) takes a zero-based index. MatrixCell(label, value, unit, dense) places label left, unit right, then the value. Use 10 x 8.dp insets or dense mode for chrome. |
| Keys.kt | PressInvertIndication uses 24% difference feedback on press. PrimaryKey(label, modifier, led, onClick) is knockout. SecondaryKey supports enabled. DangerKey immediately dispatches LOCK OUT or STOP & FLUSH. |
| Keys.kt | ToggleKey(label, checked, modifier, onChange) and SegmentedKeyChip(label, active, modifier, index, onClick) are controlled. HoldToConfirmKey(label, enabled, modifier, durationMs, onConfirm) advances ten haptic steps over 1200 ms by default. Releasing or losing eligibility cancels. |
| StatusBlock.kt | StatusBlock(text, fill, showDot, striped) supports a 5.dp square and typed Alert. LinkStatusBlock(link, ageMs, hz) uses OFFLINE outline, UDP pass, BLE pink, SIM caution, stale caution. SystemStateBlock(state) uses LOCKED knockout, ENGAGED caution, SOFT or ACTIVE pass, FAULT red. |
| StatusBlock.kt | ChecklistRow(name, detail, check) pairs an 8.dp square with PASS, WAIT or FAIL and separate detail. InterlockStrip(active, reason, lockOut) places a readable well and immediate lockout inside the hazard boundary. |
| InstrumentPrimitives.kt | InstrumentViewport(modifier, plot) clips to the frame with 8.dp grid and square fiducials. Give it a bounded height. BidirectionalGauge(value, tolerance) accepts normalized -1..1, uses a 10.dp track, 2.dp zero and half-scale ticks. |
| InstrumentPrimitives.kt | HairlineFader(value, range, reference, onChange) exposes a 42.dp instrument in a 48.dp target. Draw a 6.dp well, 12 x 26.dp slotted cap, lower ticks and optional amber notch and triangle. ScaleTickLabels(labels) follows the track. |
| InstrumentPrimitives.kt | ComputeBudgetGauge(last, peak, mean, hz) uses 20 blocks at 100 us each and a peak line. Pass below 500 us, caution from 500 through 1199 us and fault at 1200 us or more. Display uncapped values when the meter saturates. |
| InstrumentPrimitives.kt | HeartbeatTickStrip(packet, stale) advances one position per packet and freezes gray on stale. PixelNumeral(index, color, modifier) uses 5 x 7 digits. PixelAsterisk(color) uses a 5 x 5 beacon. |
| TopTelemetryBar.kt | TopTelemetryBar(data, compact, stop, dismiss) takes Telemetry. Here compact means the short single-row bar. Reserve 6f for BRAND, LINK, RX/UPTIME, STATE, LOOP/DWT and TORQUE/TEMP, 2f for the right-aligned SafetyStopKey. Pin a 4.dp strip below the matrix. FaultStrip adds 36.dp and AckStrip uses a 44.dp face in a 48.dp target. |
| IndexedDock.kt | LabAdaptiveScaffold(active, telemetry, select, stop, dismiss, screen) measures available width using BoxWithConstraints inside safe insets. IndexedDock(active, select) includes CalibrationTicks(active). IndexedNavRail(active, expanded, select) scrolls when height is limited. Hide navigation while IME is open. |
| InputMatrixPattern.kt | InputMatrixPattern(profile, raw, bits, edge, edit, apply) takes six normalized axes and twelve booleans. DigitalEdge(serial, channel) uses a unique serial and zero-based channel. Keep the latest draft in edit. Commit conflict-free profiles in apply. |
| PolicyConsoleBlueprint.kt | PolicyConsoleBlueprint(width, settings, data, dwellMs, reference, timing, bus, edit, dispatch) takes PolicySettings and GateSample. Call DwellGate.sample(data, nowMs) upstream. Dispatch PolicyAction events individually. Supply per-node BusResult values after ping. |
| RecorderScreenBlueprint.kt | RecorderScreenBlueprint(width, state, sessions, events, command, mark, inspect, delete) expects immutable StreamState, unique Session filenames and time-ordered Diagnostic records. Confirm deletion inline. Keep marker and flush events in the writer's ordering domain. |

## 05 / Adaptive layouts

Widths use available dp after safe insets. Compact below 600.dp uses a 96.dp two-row bar and six equal bottom destinations. Medium from 600.dp through 839.dp uses a 48.dp one-row bar and 72.dp rail. Expanded from 840.dp uses a 48.dp bar and 96.dp rail with sublabels. The 844 x 390 showcase qualifies as Expanded. Keep the stage scrollable below fixed chrome. Start with 16.dp gutters and 16.dp gaps. Where a panel cannot fit its controls, wrap by group or allow horizontal scrolling within that control strip.

The following tables define the target screen compositions. The Kotlin blueprints supply reusable state and control patterns with a vertical reading order. The two preview sizes demonstrate stacked and paired panels. Host screens can distribute sections across the indicated tracks.

### 01 LINK / Transport // UDP-BLE-SIM // Heartbeat

| Width | Placement |
|---|---|
| Compact | Stack selector and endpoint, 3 x 2 health matrix with heartbeat, then preferences. |
| Medium | Split endpoint and preferences evenly above a full-width 6 x 1 health row. |
| Expanded | Use two equal tracks for transport and preferences. Span health and the stale ruler across both. |

UDP LAN accepts host IP and port. BLE GATT scans for selectable peripherals with RSSI in dBm. LOCAL SIM offers NOMINAL_STAND, STEP_DISTURBANCE and JOINT_LIMIT_TEST. Switching transport locks output and requires reconnection. Show rate Hz, RTT ms, RX and TX packets, drop percent and protocol version. Freeze the strip after 500 ms of silence. Keep 20 / 50 Hz HUD rate independent from packet rate. VOID LAB, PAPER DAYLIGHT, audio and haptics apply across tabs.

### 02 INPUT / Operator // 6-axis // 12-ch bindings

| Width | Placement |
|---|---|
| Compact | Stack presets, schematic, six expandable curves and twelve digital rows. Keep conflict details above the list. |
| Medium | Give 40% to presets and schematic and 60% to the curve editor. Place digital rows below both. |
| Expanded | Pair the preset strip and schematic, then place curves left and bindings right. Keep commit next to the conflict summary. |

STANDARD, PRECISION, BENCH_SAFE and CUSTOM are draft choices until Apply. Show the active profile hash. The preview's three default (deadband, expo, scale) sets are (0.04, 0.30, 1.00), (0.08, 0.55, 0.65) and (0.12, 0.70, 0.25). Reset restores the standard mapping. The first two pads represent AX01/02 and AX03/04. Two scalar bars represent AX05/06. Show twelve digital cells with square state indicators.

Map AX01..06 to VX_CMD, WZ_CMD, Z_HEIGHT, PITCH_TRIM, AUX_A and AUX_B. For input x, deadband d in 0..0.25, expo e in 0..1 and scale s in 0.10..1.50, compute u = clamp((abs(x) - d) / (1 - d), 0, 1). Plot clamp(sign(x) * s * ((1 - e) * u + e * u^3) * polarity, -1, 1), where invert selects polarity -1. Place raw and shaped gauges next to the curve.

Binding choices are UNASSIGNED, ENGAGE_GATE, LOCK_OUT, UPPER_STAGE_HOLD, POSTURE_RESTORE_A, POSTURE_RESTORE_B, REC_TOGGLE, REC_MARKER, SPEED_BOOST, HEIGHT_PRESET_LOW, HEIGHT_PRESET_NOM and FAULT_CLEAR. Capture arms one row. The next edge swaps its action with that channel to preserve the displaced binding. Tap a schematic cell or use 1..9, 0, - and = in the preview. Show every duplicate assigned action, block apply and offer reassignment. Repeated UNASSIGNED is valid.

### 03 POSE / Articulated // Sagittal // Joint limits

| Width | Placement |
|---|---|
| Compact | Lead with the model. Place cameras below, then both sagittal frames side by side, paired guards and the attitude panel. |
| Medium | Use 55% for model and cameras and 45% for sagittal frames. Pair guards with attitude below. |
| Expanded | Use two tracks with model and guards on the left, dual monitors and attitude on the right. Grow the model first as space increases. |

Project the mobileBase, upperStage, two upperLink and lowerLink assemblies, hubDrive outlines and ground plane in one frame. ISO supports horizontal orbit in the showcase. SIDE, FRONT and TOP use fixed projections. RESET returns to ISO. Keep camera controls outside. In each sagittal frame show ground reaction, followed by q_hip, q_knee, omega_drive and torque.

Plot differential q_knee - q_hip against the open interval (-1.16, +1.06) rad. Map zero to 1.16 / 2.22 of track width. Caution begins at -1.06 and +0.96 rad. Mark equality at either hard stop as LIMIT. Clamp the drawing only and retain the measured rad and deg values. The ADI uses accent sky, bg ground, a 5-deg ladder and amber reference. Show pitch and roll in deg, yaw rate in rad/s, upper-stage yaw in rad, base Z in m and estimated VX in m/s.

### 04 SCOPE / Tek 1-2-5 // 50Hz

| Width | Placement |
|---|---|
| Compact | Wrap channel groups into two rows. Follow with toolbar, full-width graticule, cursor values, legend and markers. |
| Medium | Use a single control strip above the full-width plot. Keep values and markers beneath it. |
| Expanded | Span the graticule across tracks. Pair legend and markers beneath it, keeping all controls off the stage. |

Offer IMU & ATT, TORQUE, KINEMATICS and POLICY & TIMING. Use a 2, 5 or 10 s window across ten major time divisions. Autoscale chooses the smallest 1, 2 or 5 times a power of ten that fits peak magnitude in 3.8 vertical divisions. Draw eight vertical-scale divisions and five minor intervals per major step. Emphasize zero. Trace patterns in pixels are solid, 12/6, 4/4 and 10/4/2/4. Preserve their order in the four-row legend with name, unit, sample, minimum and maximum. Use a 3.dp NOW square on the data edge and a BLE-colored FROZEN status outside. Freeze fixes the time endpoint. Clear discards visible history. Scrub with pointer or arrow keys. Draw only the cursor hairline in the plot. Put knockout values below. While recording, +M1 STEP, +M2 SLIP, +M3 CONTACT and +M4 NOTE write into the same session as RECORD.

### 05 POLICY / Locomotion // DWT // 500Hz

| Width | Placement |
|---|---|
| Compact | Place startup cards in two columns. Stack checks, operation, limits, timed bench and master gate in that order. |
| Medium | Use three startup columns. Pair gate with operation and limits. Stack timing and master keys below. |
| Expanded | Use three startup columns, then pair checks and operation, limits and timing. Keep LOCK OUT beside the engage control where width permits. |

Each card reserves 62% for identity and description and 38% for its specification. IDLE_DAMP gives passive damping at 0 N*m drive. STAND_NOMINAL targets 0.24 m. CROUCH_LOW targets 0.14 m. SELF_RIGHT_FWD and SELF_RIGHT_REV indicate front and rear recovery. 360_RESTORE indicates a full turn.

| Check | Pass condition |
|---|---|
| IMU orientation | Both absolute pitch and roll below 0.25 rad |
| Link freshness | Age below 150 ms and at least 45 Hz |
| Joint pose window | All joints inside the controller handoff band |
| Actuator bus ready | Every node online, zero errors |
| Thermal envelope | Hottest coil below 65 degC |
| Operator hold-enable | Input asserted |

Require continuous 6 / 6 for 500 ms. Reset on failure or a sampling gap of 150 ms. The showcase approximates the pose window with the two differential guards. Production receives the independent controller verdict. LOCKED prevents engagement. SOFT_START and ACTIVE_POLICY accept a 1200 ms engage hold once eligible. BENCH_TEST enables 3.0 s step and 5.0 s sinusoid holds. Keep LOCK OUT immediate and cancel an unfinished hold on release or loss of eligibility. A bus readiness ping reports each node's status and latency.

Upper-stage hold fixes the reference to the base frame. Output scale spans 0..100% with MCU notch. VX MAX spans 0..2.5 m/s, WZ MAX 0..4 rad/s and Z HEIGHT 0.12..0.32 m. Put LAST, MAX, MEAN in us and LOOP in Hz below the 2000 us meter.

### 06 RECORD / Stream // 115-col // Diagnostics

| Width | Placement |
|---|---|
| Compact | Pin the sub-view switch above a two-column stats grid, stream key, automation, markers and sessions. EVENT LOG fills the rest with a scrolling terminal. |
| Medium | Span the five metrics across one row. Pair controls with sessions. Put filters and pause in a scrollable strip above the log. |
| Expanded | Use a full-width stats row with controls, then pair markers and sessions. Allow the log to use both columns. |

STREAM REC uses a 115-COL SCHEMA badge and CSV.GZ // UNLIMITED tag. Show elapsed hh:mm:ss, rows, size MB, write KB/s and free GB. START STREAM opens a session. STOP & FLUSH finalizes it. Auto on engage and split 100 MB are independent. Preview size estimates assume 480 bytes per row and a simulated 32 GB volume. The host should stream incrementally to storage and report actual capacity and write errors. A session has no fixed duration. List filename, duration, rows, size, marker count, inspect and confirmed delete. Store millisecond timestamps and names for NOMINAL, STEP, SLIP and FAULT_NOTE.

EVENT LOG offers ALL, INFO, CAUTION and FAULT filters. Pause scroll keeps ingest running. Clear affects only the terminal. Use HH:MM:SS.mmm, severity block, [LINK], [POLICY], [BUS] or [REC], then body. The preview retains the latest 500 diagnostic events in memory.

## 06 / Review sequence

1. Open ui_preview_v3.html locally. It starts in VOID with POSE selected. Check both viewports and palettes. Rotate ISO and select SIDE, then RESET.
2. Pause RX in LINK. Observe the gray strip after 500 ms. Resume, then select JOINT_LIMIT_TEST and inspect POSE guards. Return to NOMINAL_STAND.
3. In INPUT create duplicate actions, resolve one to UNASSIGNED, then arm Capture and trigger a numbered channel. Expand an axis and vary expo.
4. In RECORD enable Auto on engage. Select SOFT_START in POLICY, assert hold-enable and wait for 500 / 500 ms. Release an engage press early, then complete a second hold. Inspect the recording marker strip in SCOPE.
5. Freeze, scrub and stamp STEP. Flush in RECORD, inspect the session and filter EVENT LOG. Exercise STOP and reset through LINK.
6. On an Android host, verify density scaling, 599/600 and 839/840 dp transitions, IME, large font settings, focus, haptic cancellation and controller rejection paths. The offline preview cannot validate those platform behaviors.
