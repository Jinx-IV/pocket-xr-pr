package com.hayeco.flipspaces.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.hayeco.flipspaces.R
import com.hayeco.flipspaces.core.Look
import kotlin.math.abs

/*
 * Unreleased (Mike, 23 Dec 2026: "go through each Pocket XR Settings screens and make sure they have amazing design"):
 * what every Settings screen is built from, in the panel redesign's look (docs/VISUAL-DIRECTION.md, [Glass]): a page with
 * the accent's light low in one corner, cards of smoked glass with a rim lit from the top left, rows with an icon, and one
 * lit accent for what is on and for the one main button. Rows are at least 56 dp, whole rows take the tap, words wrap.
 */

private val ACCENT = Color(Look.ACCENT)
private val INK_2 = Color(Look.INK_2)
private val INK_3 = Color(Look.INK_3)
private val ENTER = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** A row's detail longer than this goes under the row. */
private const val LONG_DETAIL = 100

/** Text wider than this is hard to read: on a tablet or an unfolded phone the page keeps to the middle. */
private val PAGE_WIDTH = 640.dp

/** The gradient of [Glass.across]: falling from the top left, about 30 degrees off the vertical, whatever the shape. */
private fun across(size: Size, colors: IntArray, stops: FloatArray): Brush {
    val half = (abs(size.width * 0.5f) + abs(size.height * 0.866f)) / 2f
    val c = Offset(size.width / 2f, size.height / 2f)
    val d = Offset(0.5f * half, 0.866f * half)
    return Brush.linearGradient(*Array(colors.size) { stops[it] to Color(colors[it]) }, start = c - d, end = c + d)
}

internal fun litBrush(size: Size): Brush = across(size, Look.ON, Look.ON_STOPS)

/** Rings of falling light round a rounded box: what is lit glows, with no blur pass ([Glass.halo]). */
internal fun DrawScope.halo(topLeft: Offset, box: Size, radius: Float, reach: Float, color: Color, alpha: Float) {
    val rings = 12
    val step = reach / rings
    for (i in 0 until rings) {
        val out = step * (i + 0.5f)
        val fall = 1f - (i + 0.5f) / rings
        drawRoundRect(
            color.copy(alpha = alpha * fall * fall),
            Offset(topLeft.x - out, topLeft.y - out),
            Size(box.width + out * 2, box.height + out * 2),
            CornerRadius(radius + out),
            style = Stroke(step + 0.5f),
        )
    }
}

/** What a surface is made of. */
internal enum class Surface(val top: Color, val bottom: Color) {
    CARD(Color(0xFF1B1F28), Color(0xFF14171D)),
    RAISED(Color(0xFF252A36), Color(0xFF161920)),

    /** A card that asks for a tap: the accent's light behind the glass. */
    ASKS(Color(0xFF1D2A47), Color(0xFF161B2A)),

    /** Something went wrong. */
    PROBLEM(Color(0xFF331A20), Color(0xFF1D1417)),
}

/** Smoked glass: [surface]'s fill and the lit rim. */
internal fun Modifier.glass(surface: Surface = Surface.CARD, radius: Dp = Look.RADIUS_L.dp): Modifier = this
    .drawWithCache {
        val r = CornerRadius(minOf(radius.toPx(), size.minDimension / 2f))
        val fill = Brush.verticalGradient(listOf(surface.top, surface.bottom))
        val rim = across(size, Look.RIM_LIGHT, Look.RIM_STOPS)
        val w = 1.dp.toPx()
        onDrawWithContent {
            drawRoundRect(fill, cornerRadius = r)
            drawContent()
            drawRoundRect(rim, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r.x - w / 2), style = Stroke(w))
            if (surface == Surface.ASKS) drawRoundRect(ACCENT.copy(alpha = 0.35f), Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r.x - w / 2), style = Stroke(w))
        }
    }
    .clip(RoundedCornerShape(radius))

/** The page's still backdrop, [AmbientDrawable]'s light. */
private fun Modifier.ambient(): Modifier = drawWithCache {
    val reach = maxOf(size.width, size.height) * 0.62f
    fun light(color: Int, alpha: Float, at: Offset): Brush {
        val c = Color(color)
        return Brush.radialGradient(
            0f to c.copy(alpha = alpha), 0.4f to c.copy(alpha = alpha * 0.45f), 0.72f to c.copy(alpha = alpha * 0.12f), 1f to c.copy(alpha = 0f),
            center = at, radius = reach,
        )
    }
    val low = light(Look.ON_MID, 0.20f, Offset(0f, size.height))
    val high = light(Look.ON_EDGE, 0.16f, Offset(size.width, 0f))
    onDrawBehind {
        drawRect(Color(Look.PAGE))
        drawRect(low)
        drawRect(high)
    }
}

/** A settings screen: the backdrop, a back arrow and [title] (none on the app's own first page), and [content]. */
@Composable
internal fun PageFrame(
    title: String?,
    snackbar: SnackbarHostState? = null,
    onBack: (() -> Unit)? = null,
    /** False on a device's own home, which has nothing behind it. */
    showBack: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    BoxWithConstraints(Modifier.fillMaxSize().ambient()) {
        val side = maxOf(16.dp, (maxWidth - PAGE_WIDTH) / 2)
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = Color(Look.INK),
            topBar = {
                if (title != null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(start = side - 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showBack) IconButton(onClick = { if (onBack != null) onBack() else back?.onBackPressed() }) {
                            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.tour_back), Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(if (showBack) 4.dp else 12.dp))
                        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    }
                }
            },
            snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        ) { inset ->
            val dir = LocalLayoutDirection.current
            content(
                PaddingValues(
                    start = side + inset.calculateStartPadding(dir),
                    end = side + inset.calculateEndPadding(dir),
                    top = inset.calculateTopPadding() + if (title == null) 20.dp else 6.dp,
                    bottom = inset.calculateBottomPadding() + 28.dp,
                ),
            )
        }
    }
}

/** A [PageFrame] whose content is a list of cards and groups. */
@Composable
internal fun SettingsPage(title: String?, snackbar: SnackbarHostState? = null, onBack: (() -> Unit)? = null, showBack: Boolean = true, content: LazyListScope.() -> Unit) {
    PageFrame(title, snackbar, onBack, showBack) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
    }
}

/** Collects a group's rows, so a hairline goes between them whichever are shown. */
internal class Rows {
    val all = mutableListOf<@Composable () -> Unit>()

    fun row(content: @Composable () -> Unit) {
        all += content
    }
}

/** A named card of rows, with an optional quiet [note] under it. */
@Composable
internal fun Group(title: String?, note: String? = null, rows: Rows.() -> Unit) {
    val list = Rows().apply(rows).all
    if (list.isEmpty()) return
    Column {
        if (title != null) GroupTitle(title)
        Column(Modifier.fillMaxWidth().glass()) {
            list.forEachIndexed { i, row ->
                if (i > 0) Hairline()
                row()
            }
        }
        if (note != null) Note(note)
    }
}

@Composable
internal fun GroupTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Color(Look.ACCENT_INK),
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 8.dp).semantics { heading() },
    )
}

/** Small print under a card. */
@Composable
internal fun Note(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = INK_2, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp))
}

@Composable
private fun Hairline() = Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Color(0x14FFFFFF)))

/** A card of free content. */
@Composable
internal fun GlassCard(surface: Surface = Surface.CARD, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass(surface).padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/** A card's title, an explanation under it. */
@Composable
internal fun CardText(title: String?, text: String? = null) {
    if (title != null) Text(title, style = MaterialTheme.typography.titleMedium)
    if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = INK_2)
}

@Composable
internal fun Small(text: String, color: Color = INK_2) = Text(text, style = MaterialTheme.typography.bodySmall, color = color)

/** Numbers and errors as they came, to be copied. */
@Composable
internal fun Mono(text: String) {
    SelectionContainer {
        Text(
            text,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = INK_2,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0x66000000)).padding(10.dp),
        )
    }
}

/** A row's picture: the icon in the accent's ink on a faint tile. */
@Composable
internal fun IconTile(icon: Int) {
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(ACCENT.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, Modifier.size(21.dp), tint = Color(Look.ACCENT_INK))
    }
}

@Composable
private fun RowBody(icon: Int?, title: String, detail: String?, modifier: Modifier, end: @Composable () -> Unit) {
    // A long explanation goes under the row, the card's full width, not in a narrow column beside the switch.
    val long = detail != null && detail.length > LONG_DETAIL
    Column(modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconTile(icon)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (!long && !detail.isNullOrEmpty()) Small(detail)
            }
            Spacer(Modifier.width(12.dp))
            end()
        }
        if (long) {
            Spacer(Modifier.height(8.dp))
            Small(detail)
        }
    }
}

/** Opens another screen. [value] is what is chosen there now. */
@Composable
internal fun NavRow(icon: Int?, title: String, detail: String? = null, value: String? = null, onClick: () -> Unit) {
    RowBody(icon, title, detail, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        if (value != null) {
            Text(value, style = MaterialTheme.typography.labelLarge, color = Color(Look.ACCENT_INK), textAlign = TextAlign.End, modifier = Modifier.padding(end = 6.dp))
        }
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Icon(painterResource(R.drawable.ic_right_arrow), null, Modifier.size(20.dp).scale(if (rtl) -1f else 1f, 1f), tint = INK_3)
    }
}

/** A setting that is on or off; the whole row switches it. */
@Composable
internal fun ToggleRow(icon: Int?, title: String, detail: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    RowBody(icon, title, detail, Modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange).alpha(if (enabled) 1f else 0.45f)) {
        GlassSwitch(on)
    }
}

/** The switch of the trackpad's Menu ([SwitchView]), lit when on. It only shows; its row takes the tap. */
@Composable
private fun GlassSwitch(on: Boolean) {
    val k by animateFloatAsState(if (on) 1f else 0f, tween(SwitchView.SLIDE_MS.toInt(), easing = ENTER), label = "switch")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier.size(46.dp, 28.dp).scale(if (rtl) -1f else 1f, 1f).drawWithCache {
            val lit = litBrush(size)
            val r = size.height / 2f
            onDrawBehind {
                if (k > 0f) halo(Offset.Zero, size, r, 9.dp.toPx(), ACCENT, 0.26f * k)
                drawRoundRect(Color(0x24FFFFFF), cornerRadius = CornerRadius(r))
                drawRoundRect(lit, cornerRadius = CornerRadius(r), alpha = k)
                drawCircle(Color.White.copy(alpha = 0.75f + 0.25f * k), r - size.height * 0.11f, Offset(r + (size.width - 2 * r) * k, r))
            }
        },
    )
}

/** One of a few: the chosen one is ringed and lit. */
@Composable
internal fun ChoiceRow(icon: Int?, title: String, detail: String?, selected: Boolean, onSelect: () -> Unit) {
    RowBody(icon, title, detail, Modifier.selectable(selected, role = Role.RadioButton, onClick = onSelect)) {
        Box(
            Modifier.size(24.dp).drawWithCache {
                val lit = litBrush(size)
                onDrawBehind {
                    if (selected) {
                        halo(Offset.Zero, size, size.width / 2f, 8.dp.toPx(), ACCENT, 0.26f)
                        drawCircle(lit)
                        drawCircle(Color.White, size.width * 0.2f)
                    } else {
                        drawCircle(INK_3, size.width / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    }
                }
            },
        )
    }
}

/**
 * A setting with a slider. [label] is "Name: value", or "Name: value (more)" as the app's strings have it in every
 * language: the name goes at the left, the value lit at the right, the rest under it with [detail].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SliderRow(
    icon: Int?,
    label: String,
    detail: String?,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    val words = LabelWords.of(label)
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp).alpha(if (enabled) 1f else 0.45f)) {
        // Read out by the slider itself, as its name and its value.
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                IconTile(icon)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(words.name, style = MaterialTheme.typography.bodyLarge)
                words.more?.let { Small(it) }
            }
            words.value?.let {
                Spacer(Modifier.width(12.dp))
                Text(it, style = MaterialTheme.typography.titleMedium, color = Color(Look.ACCENT_INK), textAlign = TextAlign.End)
            }
        }
        if (detail != null) {
            Spacer(Modifier.height(4.dp))
            Small(detail)
        }
        val interaction = remember { MutableInteractionSource() }
        Slider(
            value = value,
            onValueChange = onChange,
            enabled = enabled,
            valueRange = range,
            steps = steps,
            interactionSource = interaction,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = words.name
                words.value?.let { stateDescription = it }
            },
            thumb = {
                Box(
                    Modifier.size(24.dp).drawBehind {
                        halo(Offset.Zero, size, size.width / 2f, 8.dp.toPx(), ACCENT, 0.30f)
                        drawCircle(Color.White)
                    },
                )
            },
            track = { state ->
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val span = state.valueRange.endInclusive - state.valueRange.start
                val at = if (span <= 0f) 0f else ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
                Box(
                    Modifier.fillMaxWidth().height(8.dp).scale(if (rtl) -1f else 1f, 1f).drawBehind {
                        // The groove runs on under the knob at both ends.
                        val over = 12.dp.toPx()
                        val whole = Size(size.width + over * 2, size.height)
                        val r = CornerRadius(size.height / 2f)
                        drawRoundRect(Color(0x24FFFFFF), Offset(-over, 0f), whole, r)
                        drawRoundRect(
                            Brush.horizontalGradient(listOf(Color(Look.ON_EDGE), Color(Look.ON_MID), Color(Look.ON_LIGHT)), -over, size.width * at + 1f),
                            Offset(-over, 0f), Size(over + size.width * at, size.height), r,
                        )
                    },
                )
            },
        )
    }
}

/** The one main button of a card: the lit accent, glowing. */
@Composable
internal fun LitButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Capsule(text, true, modifier, enabled, onClick)

/** Any other button: raised glass. */
@Composable
internal fun GlassButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Capsule(text, false, modifier, enabled, onClick)

@Composable
private fun Capsule(text: String, lit: Boolean, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val down by interaction.collectIsPressedAsState()
    val give by animateFloatAsState(if (down) 0.97f else 1f, tween(if (down) 90 else 240, easing = ENTER), label = "press")
    val radius = 24.dp
    Box(
        modifier
            .scale(give)
            .alpha(if (enabled) 1f else 0.5f)
            .then(
                if (!lit) Modifier.glass(Surface.RAISED, radius)
                else Modifier.drawWithCache {
                    val r = minOf(radius.toPx(), size.minDimension / 2f)
                    val fill = litBrush(size)
                    val rim = across(size, Look.RIM_LIGHT, Look.RIM_STOPS)
                    val w = 1.dp.toPx()
                    onDrawBehind {
                        if (enabled) halo(Offset.Zero, size, r, 14.dp.toPx(), ACCENT, 0.24f)
                        drawRoundRect(fill, cornerRadius = CornerRadius(r))
                        drawRoundRect(rim, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(r - w / 2), style = Stroke(w))
                    }
                }.clip(RoundedCornerShape(radius)),
            )
            .clickable(interaction, androidx.compose.foundation.LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (lit) Color.White else Color(Look.INK), textAlign = TextAlign.Center)
    }
}

/** Something small that is on or off, among others like it. */
@Composable
internal fun GlassChip(text: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .alpha(if (enabled) 1f else 0.4f)
            .then(if (on) Modifier.clip(shape).drawWithCache { val b = litBrush(size); onDrawBehind { drawRect(b) } } else Modifier.glass(Surface.RAISED, 14.dp))
            .selectable(on, enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Color(Look.INK_2), textAlign = TextAlign.Center)
    }
}

/** A state in a word or two, its dot lit when all is well. */
@Composable
internal fun StatusLine(text: String, good: Boolean) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            // Beside the first line when the words wrap.
            Modifier.padding(top = 6.dp).size(8.dp).drawBehind {
                if (good) halo(Offset.Zero, size, size.width / 2f, 6.dp.toPx(), ACCENT, 0.5f)
                drawCircle(if (good) ACCENT else INK_3)
            },
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (good) Color(Look.ACCENT_INK) else INK_2)
    }
}

/** One of a few steps in order: its number, or a lit tick once it is done. */
@Composable
internal fun StepLine(number: Int, text: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(28.dp).drawWithCache {
                val lit = litBrush(size)
                onDrawBehind {
                    if (done) drawCircle(lit) else drawCircle(INK_3, size.width / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                }
            },
            contentAlignment = Alignment.Center,
        ) { Text(if (done) "✓" else "$number", style = MaterialTheme.typography.labelLarge, color = if (done) Color.White else INK_2) }
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = if (done) INK_2 else Color(Look.INK))
    }
}

/** A part closed until asked for: Advanced, Developer, a long explanation. */
@Composable
internal fun Opener(icon: Int?, title: String, open: Boolean, onToggle: () -> Unit) {
    val turn by animateFloatAsState(if (open) 1f else 0f, tween(240, easing = ENTER), label = "open")
    val said = stringResource(if (open) R.string.home_hide else R.string.home_show)
    RowBody(icon, title, null, Modifier.clickable(role = Role.Button, onClickLabel = said, onClick = onToggle)) {
        Icon(painterResource(R.drawable.ic_right_arrow), null, Modifier.size(20.dp).rotate(90f + 180f * turn), tint = INK_2)
    }
}

/** An [Opener] in a card of its own, with what it opens inside. */
@Composable
internal fun OpenerCard(icon: Int?, title: String, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass()) {
        Opener(icon, title, open, onToggle)
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), content = content)
        }
    }
}

/** An error, in Android's own words. */
@Composable
internal fun ProblemCard(title: String, text: String) {
    GlassCard(Surface.PROBLEM) {
        CardText(title)
        Mono(text)
    }
}

/** A setting's words, taken apart at the colon its string has in every language ("Window glow: 70 %"). */
internal class LabelWords(val name: String, val value: String?, val more: String?) {
    companion object {
        fun of(label: String): LabelWords {
            val (name, rest) = split(label)
            if (rest == null) return LabelWords(name, null, null)
            val open = rest.indexOfFirst { it == '(' || it == '（' }
            if (open <= 0 || !(rest.endsWith(')') || rest.endsWith('）'))) return LabelWords(name, rest, null)
            return LabelWords(name, rest.substring(0, open).trim(), capital(rest.substring(open + 1, rest.length - 1).trim()))
        }

        /** Before and after the first colon ("Hand ray: the hand aims"); no second part without one. */
        fun split(text: String): Pair<String, String?> {
            val at = text.indexOfFirst { it == ':' || it == '：' }
            if (at <= 0) return text to null
            val after = text.substring(at + 1).trim()
            return if (after.isEmpty()) text to null else text.substring(0, at).trim() to capital(after)
        }

        /** What a switch does now, without the "On:" its switch already shows. */
        fun withoutState(text: String): String = split(text).second ?: text

        private fun capital(s: String) = s.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
