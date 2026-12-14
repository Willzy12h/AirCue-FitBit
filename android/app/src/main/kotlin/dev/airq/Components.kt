package dev.airq

import airq.Pattern
import airq.pulses
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val day = lightColorScheme(
    background = Color(0xFFFFF6EF), onBackground = Color(0xFF2B1F1C),
    surface = Color.White, onSurface = Color(0xFF2B1F1C),
    surfaceVariant = Color(0xFFFFEBE1), onSurfaceVariant = Color(0xFF705E56),
    primary = Color(0xFFC63822), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3D7), onPrimaryContainer = Color(0xFF8A2718),
    secondary = Color(0xFFC63822), secondaryContainer = Color(0xFFFFE3D7), onSecondaryContainer = Color(0xFF8A2718),
    surfaceContainerHigh = Color.White, outlineVariant = Color(0xFFF0E4DB)
)
private val night = darkColorScheme(
    background = Color(0xFF071819), onBackground = Color(0xFFF0FBF6),
    surface = Color(0xFF102A2A), onSurface = Color(0xFFF0FBF6),
    surfaceVariant = Color(0xFF173E38), onSurfaceVariant = Color(0xFFA5C1BB),
    primary = Color(0xFF63EDC6), onPrimary = Color(0xFF062923),
    primaryContainer = Color(0xFF173E38), onPrimaryContainer = Color(0xFF97FADB),
    secondary = Color(0xFF63EDC6), secondaryContainer = Color(0xFF173E38), onSecondaryContainer = Color(0xFF97FADB),
    surfaceContainerHigh = Color(0xFF102A2A), outlineVariant = Color(0xFF24423F)
)

val ink: ColorScheme @Composable get() = MaterialTheme.colorScheme
val isNight: Boolean @Composable get() = ink.background == night.background
val corners = RoundedCornerShape(22.dp)

@Composable fun AirTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) night else day, content = content)
}

enum class IconPath(val path: String) {
    Logo("M20 12a8.5 8.5 0 1 0-8.5 8.5c1.4 0 2.8-.4 4-1M16 16l5 5M8 11v2m3.5-5v8m3.5-6v3"),
    Settings("M9 4l1-2h4l1 2 2 1 2.5-.1 2 3.6-1.4 2v3l1.4 2-2 3.6-2.5-.1-2 1-1 2h-4l-1-2-2-1-2.5.1-2-3.6 1.4-2v-3l-1.4-2 2-3.6L7 5z M15.5 12a3.5 3.5 0 1 1-7 0 3.5 3.5 0 0 1 7 0"),
    Add("M5 12h14M12 5v14"),
    Bell("M4 17h16l-2-4V9a6 6 0 0 0-12 0v4zM10 20a2.5 2.5 0 0 0 4 0"),
    Moon("M21 13A9.5 9.5 0 1 1 11 3 7.8 7.8 0 0 0 21 13ZM17 3v5m-2.5-2.5h5"),
    Pause("M9 6v12m6-12v12"),
    Play("M7 4l12 8-12 8z"),
    Band("M9 2h6l1 4H8zM8 18h8l-1 4H9z M7 6h10q1 0 1 2v8q0 2-1 2H7q-1 0-1-2V8q0-2 1-2ZM10 12h4"),
    Tick("M4 12l5 5L20 6"),
    Lock("M6 10h12q2 0 2 2v7q0 2-2 2H6q-2 0-2-2v-7q0-2 2-2ZM8 10V7a4 4 0 0 1 8 0v3M12 14v3"),
    Info("M12 11v5m0-9v.1M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0"),
    Bt("M6 7l11 10-5 5V2l5 5L6 17"),
    Phone("M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2ZM10 18h4"),
    List("M4 5h16M4 12h16M4 19h16"),
    Vibrate("M9 5h6q1 0 1 1v12q0 1-1 1H9q-1 0-1-1V6q0-1 1-1ZM5 8v8M2 10v4m17-6v8m3-6v4"),
    Sun("M16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1"),
    Reset("M3 4v6h6M3.5 10a8.6 8.6 0 1 1 2 8"),
    Next("M9 5l7 7-7 7"),
    Back("M20 12H4m7-7-7 7 7 7"),
    Sync("M3 12a9 9 0 0 1 16-6l2 3m0-6v6h-6M21 12a9 9 0 0 1-16 6l-2-3m0 6v-6h6"),
    Close("M6 6l12 12M18 6 6 18")
}

@Composable fun Glyph(icon: IconPath, colour: Color = ink.primary, size: Int = 23) {
    val line = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(Modifier.size(size.dp)) {
        scale(this.size.width / 24f, this.size.height / 24f, Offset.Zero) {
            drawPath(line, colour, style = Stroke(
                width = if (icon == IconPath.Logo) 2.55f else 1.85f,
                cap = StrokeCap.Round, join = StrokeJoin.Round
            ))
        }
    }
}

@Composable fun Brand(title: String, root: Boolean, back: () -> Unit, settings: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        if (root) {
            Glyph(IconPath.Logo, size = 31)
            Spacer(Modifier.width(8.dp))
        } else {
            IconButton(onClick = back, modifier = Modifier.semantics { contentDescription = "Back" }) {
                Glyph(IconPath.Back, ink.onBackground)
            }
        }
        Text(title, Modifier.weight(1f), color = ink.onBackground, fontWeight = FontWeight.Bold,
            fontSize = if (root) 30.sp else 23.sp, letterSpacing = (-0.8).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (root) IconButton(onClick = settings, modifier = Modifier.semantics { contentDescription = "Settings" }) {
            Glyph(IconPath.Settings, ink.onBackground, 25)
        }
    }
}

@Composable fun Panel(body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(corners).background(ink.surface), content = body)
}

@Composable fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 14.sp, lineHeight = 20.sp, color = ink.onSurfaceVariant)
}

@Composable fun Note(text: String) {
    Row(Modifier.fillMaxWidth().clip(corners).background(ink.primaryContainer).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Glyph(IconPath.Info, ink.onPrimaryContainer, 20)
        Text(text, color = ink.onPrimaryContainer, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable fun Section(text: String) {
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = ink.onBackground,
        letterSpacing = (-0.3).sp, modifier = Modifier.padding(start = 3.dp, top = 4.dp))
}

@Composable fun RuleLine() = HorizontalDivider(color = ink.outlineVariant, modifier = Modifier.padding(start = 16.dp))

@Composable fun Choice(
    title: String, detail: String = "", icon: IconPath? = null, selected: Boolean? = null,
    lead: (@Composable () -> Unit)? = null, end: (@Composable () -> Unit)? = null,
    click: () -> Unit
) {
    Row(Modifier.fillMaxWidth().background(if (selected == true) ink.primaryContainer else Color.Transparent)
        .then(if (selected == null) Modifier.clickable(role = Role.Button, onClick = click)
            else Modifier.selectable(selected, role = Role.RadioButton, onClick = click))
        .heightIn(min = 56.dp).padding(horizontal = 15.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Glyph(icon)
        lead?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink.onSurface,
                lineHeight = 21.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Hint(detail)
        }
        when {
            end != null -> end()
            selected != null -> RadioButton(selected = selected, onClick = null)
            else -> Glyph(IconPath.Next, ink.onSurfaceVariant, 17)
        }
    }
}

@Composable fun CheckRow(title: String, detail: String = "", on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change)
        .heightIn(min = 60.dp).padding(horizontal = 15.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = ink.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 21.sp)
            if (detail.isNotEmpty()) Hint(detail)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable fun Action(
    text: String, modifier: Modifier = Modifier, icon: IconPath? = null,
    primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit
) {
    val fg = if (primary) ink.onPrimary else ink.onPrimaryContainer
    val bg = if (primary) ink.primary else ink.primaryContainer
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        if (icon != null && LocalDensity.current.fontScale <= 1.3f) {
            Glyph(icon, LocalContentColor.current, 20)
            Spacer(Modifier.width(7.dp))
        }
        Text(text, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable fun PairActions(
    left: String, right: String, leftIcon: IconPath? = null, rightIcon: IconPath? = null,
    canLeft: Boolean = true, canRight: Boolean = true, first: () -> Unit, second: () -> Unit
) {
    if (LocalDensity.current.fontScale > 1.4f) {
        Action(left, icon = leftIcon, primary = false, enabled = canLeft, onClick = first)
        Action(right, icon = rightIcon, enabled = canRight, onClick = second)
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Action(left, Modifier.weight(1f), leftIcon, false, canLeft, first)
        Action(right, Modifier.weight(1f), rightIcon, true, canRight, second)
    }
}

@Composable fun AppIcon(pkg: String) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.packageManager.getApplicationIcon(pkg).toBitmap(120, 120).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
        icon?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize()) } ?: Glyph(IconPath.Bell)
    }
}

@Composable fun Marks(pattern: Pattern?, large: Boolean = false, playing: Int = -1) {
    val width = if (large) 9 else 4
    val height = if (large) 36 else 15
    val gap = if (pattern == Pattern.SPACED_DOUBLE) 16 else 5
    Row(horizontalArrangement = Arrangement.spacedBy((if (large) gap * 2 else gap).dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (pattern == null) Text("–", color = ink.onPrimaryContainer)
        repeat(pattern?.pulses ?: 0) { i ->
            val alpha = if (playing < 0 || playing == i) 1f else .25f
            Box(Modifier.size(width.dp, height.dp).clip(CircleShape).background(ink.primary.copy(alpha)))
        }
    }
}

@Composable fun HeaderWave(active: Boolean, modifier: Modifier = Modifier) {
    val dark = isNight
    val stroke = if (dark) Color(0xFF38F5C2) else Color(0xFFCF3D21)
    val shine = if (dark) Color(0xFFFFDE87) else Color(0xFFFFF1A8)
    val colour = remember(dark) { Brush.horizontalGradient(listOf(stroke, shine, stroke, shine), endX = 320f) }
    val waves = remember(active) {
        List(29) { i ->
            val t = i / 28f
            fun y(value: Float) = 43f + value * (if (active) 1f else .18f)
            Path().apply {
                moveTo(-12f, y(-8f + 29*t))
                cubicTo(35f, y(20f - 25*t), 58f, y(-62f + 60*t), 106f, y(-12f + 24*t))
                cubicTo(154f,y(38f - 12*t), 165f, y(56f - 42*t), 204f, y(3f - 31*t))
                cubicTo(243f, y(-50f - 20*t), 265f, y(-26f + 89*t), 339f, y(1f - 18*t))
            }
        }
    }
    Canvas(modifier.fillMaxWidth()) {
        scale(size.width / 320f, size.height / 84f, Offset.Zero) {
            waves.forEach { drawPath(it, colour, alpha = if (active) .75f else .24f, style = Stroke(1.1f)) }
        }
    }
}

@Composable fun Hero(
    heading: String, status: String, on: Boolean, active: Boolean, click: () -> Unit, change: (Boolean) -> Unit
) {
    val dark = isNight
    val text = if (dark) Color(0xFFE7FFF7) else Color(0xFF421C17)
    val colours = if (dark) listOf(Color(0xFF102F2F), Color(0xFF175044))
        else listOf(Color(0xFFFFCF9A), Color(0xFFFF8569))
    Column(Modifier.fillMaxWidth().clip(corners).background(Brush.linearGradient(colours))) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 9.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = click).heightIn(min = 58.dp),
                verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(heading, color = text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Glyph(IconPath.Next, text, 14)
                }
                Text(status, fontWeight = FontWeight.SemiBold, color = text, fontSize = 21.sp, lineHeight = 25.sp,
                    letterSpacing = (-0.55).sp, maxLines = 2)
            }
            Switch(on, change, Modifier.semantics { contentDescription = "Alert switch" },
                colors = SwitchDefaults.colors(checkedTrackColor = if (dark) ink.primary else text,
                    checkedThumbColor = ink.onPrimary))
        }
        HeaderWave(active, Modifier.height(85.dp))
    }
}
