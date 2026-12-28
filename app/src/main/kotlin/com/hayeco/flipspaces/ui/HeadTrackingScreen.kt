package com.hayeco.flipspaces.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.hayeco.flipspaces.R
import com.hayeco.flipspaces.core.Look
import com.hayeco.flipspaces.core.spatial.AxisMap
import com.hayeco.flipspaces.core.spatial.HeadTrackingStatus
import com.hayeco.flipspaces.core.spatial.OneImuProtocol
import com.hayeco.flipspaces.core.spatial.Vec3
import com.hayeco.flipspaces.spatial.HeadLive
import kotlin.math.roundToInt

/** Facts read once when the screen opens. */
data class HeadTrackingFacts(val soc: String, val dynamicSensors: List<String>)

/**
 * 1.2.8 (Discussion #24, VITURE Beast glasses): the card for glasses that aren't XREAL's: the opt-in motion recording, and on
 * VITURE glasses the experimental reader with its two axis switches.
 */
data class OtherGlassesCard(
    /** The glasses a recording would read ("35CA:1201 "VITURE Beast""), null when none is plugged in. */
    val glasses: String?,
    val viture: Boolean,
    val vitureOn: Boolean,
    /** 1.2.12: the switch's name ([com.hayeco.flipspaces.core.spatial.VitureDevices.switchLabel]): no "Experimental" on the Beast. */
    val vitureLabel: String,
    /** 1.2.12: the glasses are a VITURE Beast, where the reader is on by default. */
    val vitureBeast: Boolean,
    val vitureAxes: com.hayeco.flipspaces.core.spatial.VitureAxes,
    val recording: Boolean,
    val motionLine: String?,
    val onViture: (Boolean) -> Unit,
    val onVitureAxes: (com.hayeco.flipspaces.core.spatial.VitureAxes) -> Unit,
    val onRecord: () -> Unit,
)

@Composable
fun HeadTrackingScreen(
    status: HeadTrackingStatus,
    live: HeadLive?,
    networks: List<String>,
    ethernet: List<String>,
    connectResult: String?,
    /** 0.5.5: each route tried in the last round and how it ended; [route] is the one in use. */
    attempts: List<String>,
    route: String?,
    /** 0.5.6: in plain words whether the glasses answered on the IMU port, null before a try. */
    answer: String?,
    facts: HeadTrackingFacts,
    axes: AxisMap,
    predictMs: Int,
    onAxes: (AxisMap) -> Unit,
    onPredict: (Int) -> Unit,
    onRecentre: () -> Unit,
    onRetry: () -> Unit,
    /** 0.5.12: the display delay calibration's runs, whether it is saved, and the check in the Space. */
    delayRuns: List<Float> = emptyList(),
    delayCalibrated: Boolean = false,
    delayCheck: Boolean = false,
    /** 0.5.12: the Space's head timing line, null while no Space draws. */
    timing: String? = null,
    onDelayCheck: (Boolean) -> Unit = {},
    onSaveRun: () -> Unit = {},
    onClearRuns: () -> Unit = {},
    /** 0.5.15: the level calibration and the per-row pose settings. */
    levelCheck: Boolean = false,
    levelResult: String? = null,
    levelCalibrated: Boolean = false,
    // 1.6.24: the glasses' model name, when a usual tilt is used until a level is saved
    levelDefaultModel: String? = null,
    mountRollDeg: Float = 0f,
    mountPitchDeg: Float = 0f,
    onLevelCheck: (Boolean) -> Unit = {},
    onSaveLevel: () -> Unit = {},
    onClearLevel: () -> Unit = {},
    recalibrateResult: String? = null,
    onRecalibrate: () -> Unit = {},
    rowPose2d: Boolean = true,
    rowPoseSbs: Boolean = true,
    onRowPose: (sbs: Boolean, on: Boolean) -> Unit = { _, _ -> },
    /** 0.5.25: the per-eye late warp in side by side 3D. */
    lateWarpSbs: Boolean = true,
    onLateWarp: (Boolean) -> Unit = {},
    /** 1.1.10: the whole screen as text ([com.hayeco.flipspaces.core.spatial.HeadDiagnosticsText]), copied or shared in full. */
    onCopyAll: () -> Unit = {},
    onShare: () -> Unit = {},
    /** 1.1.14: the logs and this screen's text in one zip on an email to Mike ([com.hayeco.flipspaces.SendLogs]). */
    onSendLogs: () -> Unit = {},
    onSaveLogs: () -> Unit = {},
    /** 1.2.8: glasses that aren't XREAL's ([OtherGlassesCard]); null hides the card. */
    other: OtherGlassesCard? = null,
    /** 1.6.12: taps on the glasses: two recentre, three open or close the launcher. */
    taps: Boolean = false,
    onTaps: (Boolean) -> Unit = {},
    /** 1.6.17: Tap sensitivity, percent. */
    tapSensitivity: Int = 100,
    onTapSensitivity: (Int) -> Unit = {},
) {
    val ok = status is HeadTrackingStatus.Streaming
    SettingsPage(stringResource(R.string.head_title)) {
        item {
            GlassCard {
                GlassesArt(ok)
                Text(stringResource(if (ok) R.string.head_works else R.string.head_not_running), style = MaterialTheme.typography.titleLarge)
                SelectionContainer { StatusLine(status.summary, ok) }
                if (route != null) Small(stringResource(R.string.head_route, route))
                if (!ok && answer != null) Small(answer)
                if (!ok) Small(stringResource(R.string.head_without_it))
                ButtonPair {
                    if (ok) LitButton(stringResource(R.string.head_recentre), Modifier.weight(1f).fillMaxHeight(), onClick = onRecentre)
                    if (ok) GlassButton(stringResource(R.string.head_try_again), Modifier.weight(1f).fillMaxHeight(), onClick = onRetry)
                    else LitButton(stringResource(if (status is HeadTrackingStatus.UsbPermission) R.string.head_allow_usb else R.string.head_try_again), Modifier.weight(1f).fillMaxHeight(), onClick = onRetry)
                }
            }
        }
        // 1.1.10 (a tester could copy only the start of one line): everything on this screen, in full.
        item {
            GlassCard {
                ButtonPair {
                    GlassButton(stringResource(R.string.head_copy_all), Modifier.weight(1f).fillMaxHeight(), onClick = onCopyAll)
                    GlassButton(stringResource(R.string.head_share), Modifier.weight(1f).fillMaxHeight(), onClick = onShare)
                }
                GlassButton(com.hayeco.flipspaces.core.LogBundle.BUTTON, Modifier.fillMaxWidth(), onClick = onSendLogs)
                Small(com.hayeco.flipspaces.core.LogBundle.WHAT_IS_SENT)
                GlassButton(stringResource(R.string.set_save_logs), Modifier.fillMaxWidth(), onClick = onSaveLogs)
            }
        }
        item {
            Group(null) {
                row { ToggleRow(R.drawable.ic_set_glasses, stringResource(R.string.head_taps), stringResource(R.string.head_taps_help), taps, onChange = onTaps) }
                if (taps) row {
                    // "Tap sensitivity 100 %": its value stands apart in no language, so it stays in the name.
                    SliderRow(null, stringResource(R.string.head_tap_sensitivity, tapSensitivity), stringResource(R.string.head_tap_sensitivity_help), tapSensitivity.toFloat(), 25f..300f, 10) {
                        onTapSensitivity((it / 25f).roundToInt() * 25)
                    }
                }
            }
        }
        if (other != null) item { OtherGlasses(other) }
        item {
            Step(
                stringResource(R.string.head_step_network),
                stringResource(
                    when (status) {
                        is HeadTrackingStatus.NoNetwork -> R.string.head_net_not_found
                        is HeadTrackingStatus.OneWithoutNetwork -> R.string.head_net_not_found
                        // 1.1.10: these glasses have no USB network for head tracking; nothing is missing.
                        is HeadTrackingStatus.HidGlasses -> R.string.head_net_hid
                        is HeadTrackingStatus.VitureNotYet -> R.string.head_net_viture
                        HeadTrackingStatus.TurnedOff -> R.string.head_net_turned_off
                        HeadTrackingStatus.Searching, HeadTrackingStatus.Off -> R.string.head_net_looking
                        else -> R.string.head_net_found
                    },
                ),
                networks.ifEmpty { listOf(stringResource(R.string.head_nothing_listed)) } +
                    listOf(stringResource(com.hayeco.flipspaces.platform.helper.HelperFix.res(R.string.head_usb_ethernet, R.string.head_usb_ethernet_helper))) +
                    ethernet.ifEmpty { listOf(stringResource(R.string.head_not_needed)) },
            )
        }
        item {
            Step(
                "2. TCP ${OneImuProtocol.HOST}:${OneImuProtocol.STREAM_PORT}",
                listOfNotNull(answer, connectResult).joinToString("\n").ifEmpty { stringResource(R.string.head_not_tried) },
                listOf(stringResource(com.hayeco.flipspaces.platform.helper.HelperFix.res(R.string.head_routes_order, R.string.head_routes_order_helper))) +
                    attempts.ifEmpty { listOf(stringResource(R.string.head_none_tried)) },
            )
        }
        item {
            val counts = live?.counts
            Step(
                stringResource(R.string.head_step_reports),
                if (live == null) stringResource(R.string.head_none_yet) else stringResource(R.string.head_reports_rate, live.rateHz),
                if (counts == null) emptyList() else listOf(
                    "${counts.imu} IMU, ${counts.magnetometer} magnetometer, ${counts.unknownType} unknown type, " +
                        "${counts.badLength} other length, ${counts.droppedBytes} bytes skipped of ${counts.bytes}",
                ),
            )
        }
        item {
            GlassCard {
                CardText(stringResource(R.string.head_step_orientation), if (live == null) stringResource(R.string.head_no_pose) else null)
                if (live != null) {
                    Text(
                        "yaw %+7.1f   pitch %+6.1f   roll %+6.1f".format(live.yaw, live.pitch, live.roll),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(Look.ACCENT_INK),
                    )
                    Small(stringResource(R.string.head_turn_hint))
                    Mono(
                        "gyro rad/s   ${fmt(live.gyro)}${if (live.still) "   (still)" else ""}\n" +
                            "bias rad/s   ${fmt(live.gyroBias)}\n" +
                            "accel raw    ${fmt(live.rawAccel)}",
                    )
                    val suggested = AxisMap.suggest(live.rawAccel)
                    if (live.still && suggested.isNotEmpty() && axes !in suggested) {
                        Small(stringResource(R.string.head_gravity_wrong, suggested.joinToString { it.label }), MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        item {
            GlassCard {
                CardText(stringResource(R.string.head_axis_layout))
                Small(stringResource(R.string.head_axis_hint))
                Chips { AxisMap.entries.forEach { m -> GlassChip(m.text, axes == m) { onAxes(m) } } }
            }
        }
        item {
            Group(null) {
                row {
                    SliderRow(null, stringResource(R.string.head_display_delay, predictMs), null, predictMs.toFloat(), 0f..40f) { onPredict(it.toInt()) }
                }
                row {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusLine(stringResource(if (delayCalibrated) R.string.head_delay_calibrated else R.string.head_delay_not_calibrated), delayCalibrated)
                        Small(stringResource(R.string.head_delay_howto))
                        CheckButtons(
                            stringResource(if (delayCheck) R.string.head_stop_check else R.string.head_check_delay), { onDelayCheck(!delayCheck) },
                            stringResource(R.string.head_save_run), delayCheck, onSaveRun,
                            stringResource(R.string.head_clear_runs), true, onClearRuns,
                        )
                        if (delayRuns.isNotEmpty()) Small(stringResource(R.string.head_runs, delayRuns.joinToString { "%.0f ms".format(it) }))
                        timing?.let { Mono(it) }
                    }
                }
            }
        }
        item {
            GlassCard {
                CardText(
                    stringResource(R.string.head_level),
                    if (levelCalibrated) stringResource(R.string.head_level_calibrated, mountRollDeg, mountPitchDeg)
                    else if (levelDefaultModel != null) stringResource(R.string.head_level_default, levelDefaultModel, mountPitchDeg)
                    else stringResource(R.string.head_level_not_calibrated),
                )
                Small(stringResource(R.string.head_level_howto))
                CheckButtons(
                    stringResource(if (levelCheck) R.string.head_stop_level else R.string.head_check_level), { onLevelCheck(!levelCheck) },
                    stringResource(R.string.head_save_level), levelCheck, onSaveLevel,
                    stringResource(R.string.head_clear), levelCalibrated, onClearLevel,
                )
                levelResult?.let { Small(it) }
            }
        }
        item {
            GlassCard {
                GlassButton(stringResource(R.string.head_recalibrate_glasses), Modifier.fillMaxWidth(), onClick = onRecalibrate)
                Small(stringResource(R.string.head_recalibrate_howto))
                recalibrateResult?.let { Small(it) }
            }
        }
        item {
            GlassCard {
                CardText(null, stringResource(R.string.head_row_pose))
                Chips {
                    GlassChip(stringResource(R.string.head_in_2d), rowPose2d) { onRowPose(false, !rowPose2d) }
                    GlassChip(stringResource(R.string.head_in_3d_sbs), rowPoseSbs) { onRowPose(true, !rowPoseSbs) }
                    GlassChip(stringResource(R.string.head_late_warp), lateWarpSbs) { onLateWarp(!lateWarpSbs) }
                }
                Small(stringResource(R.string.head_row_pose_hint))
            }
        }
        item {
            Step(
                stringResource(R.string.head_other_checks),
                stringResource(R.string.head_chip, facts.soc),
                listOf(
                    stringResource(
                        R.string.head_dynamic_sensors,
                        facts.dynamicSensors.ifEmpty { listOf(stringResource(R.string.head_none)) }.joinToString("; "),
                    ),
                    stringResource(R.string.head_protocol),
                ),
            )
        }
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** A calibration's three buttons: start or stop it, save what it reads, forget what was saved. */
@Composable
private fun CheckButtons(check: String, onCheck: () -> Unit, save: String, canSave: Boolean, onSave: () -> Unit, clear: String, canClear: Boolean, onClear: () -> Unit) {
    GlassButton(check, Modifier.fillMaxWidth(), onClick = onCheck)
    ButtonPair {
        GlassButton(save, Modifier.weight(1f).fillMaxHeight(), enabled = canSave, onClick = onSave)
        GlassButton(clear, Modifier.weight(1f).fillMaxHeight(), enabled = canClear, onClick = onClear)
    }
}

@Composable
private fun OtherGlasses(o: OtherGlassesCard) {
    Group(stringResource(R.string.head_other_title)) {
        row {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusLine(o.glasses?.let { stringResource(R.string.head_plugged_in, it) } ?: stringResource(R.string.head_no_other_glasses), o.glasses != null)
                Small(stringResource(R.string.head_other_explain))
                GlassButton(
                    stringResource(if (o.recording) R.string.head_recording else R.string.head_record_20s),
                    Modifier.fillMaxWidth(),
                    enabled = o.glasses != null && !o.recording && !(o.viture && o.vitureOn),
                    onClick = o.onRecord,
                )
                o.motionLine?.let { SelectionContainer { Small(it) } }
            }
        }
        if (o.viture) {
            row {
                ToggleRow(
                    R.drawable.ic_set_head, o.vitureLabel,
                    stringResource(if (o.vitureBeast) R.string.head_viture_beast_note else R.string.head_viture_experimental_note),
                    o.vitureOn, onChange = o.onViture,
                )
            }
            row {
                Column(Modifier.padding(16.dp)) {
                    Chips {
                        GlassChip(stringResource(R.string.head_flip_up_down), o.vitureAxes.flipUpDown, o.vitureOn) { o.onVitureAxes(o.vitureAxes.copy(flipUpDown = !o.vitureAxes.flipUpDown)) }
                        GlassChip(stringResource(R.string.head_swap_turn_tilt), o.vitureAxes.swapTurnTilt, o.vitureOn) { o.onVitureAxes(o.vitureAxes.copy(swapTurnTilt = !o.vitureAxes.swapTurnTilt)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step(title: String, result: String, details: List<String>) {
    GlassCard {
        CardText(title)
        SelectionContainer { CardText(null, result) }
        if (details.isNotEmpty()) Mono(details.joinToString("\n"))
    }
}

private fun fmt(v: Vec3) = "%+8.3f %+8.3f %+8.3f".format(v.x, v.y, v.z)
