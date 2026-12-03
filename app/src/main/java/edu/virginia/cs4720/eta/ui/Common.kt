package edu.virginia.cs4720.eta.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Typography
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import edu.virginia.cs4720.eta.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

// Palette from the ETA slides: cream paper, near-black lines, sage / mustard / sky blocks.
val Cream = Color(0xFFF5F0E2)      // page background
val Paper = Color(0xFFFBF8EF)      // boxes and cards on the page
val Ink = Color(0xFF1A1A1A)        // text and outlines
val Quiet = Color(0xFF5E5B53)      // secondary text
val Line = Color(0xFF1A1A1A)
val Fill = Color(0xFF1A1A1A)       // selected boxes (like the black bar on the title slide)
val OnFill = Cream                 // text on a selected box
val Tint = Color(0xFFEAE3D0)       // darker cream for quiet panels
val GridLine = Color(0xFFDCD3BC)
val Sage = Color(0xFFADBA85)
val Mustard = Color(0xFFF4C76B)
val Sky = Color(0xFFBBCDD2)
val Clay = Color(0xFFE2B6A3)

/** Each plan category gets one of the slide colors. */
fun categoryColor(category: String): Color = when (category) {
    "Class" -> Sky
    "Work" -> Sage
    "Errand" -> Mustard
    else -> Clay   // Social
}

// Alata for headings, Blinker for everything else (the slide fonts). Alata has one weight,
// so it's listed for every weight to stop Android drawing a fake bold.
val Alata = FontFamily(
    Font(R.font.alata_regular, FontWeight.Normal),
    Font(R.font.alata_regular, FontWeight.Medium),
    Font(R.font.alata_regular, FontWeight.SemiBold),
    Font(R.font.alata_regular, FontWeight.Bold),
)
val Blinker = FontFamily(
    Font(R.font.blinker_regular, FontWeight.Normal),
    Font(R.font.blinker_regular, FontWeight.Medium),
    Font(R.font.blinker_semibold, FontWeight.SemiBold),
    Font(R.font.blinker_bold, FontWeight.Bold),
)

private val Square = RoundedCornerShape(0.dp)

private fun etaTypography(): Typography {
    val base = Typography()
    fun TextStyle.body() = copy(fontFamily = Blinker)
    fun TextStyle.head() = copy(fontFamily = Alata)
    return Typography(
        displayLarge = base.displayLarge.head(), displayMedium = base.displayMedium.head(), displaySmall = base.displaySmall.head(),
        headlineLarge = base.headlineLarge.head(), headlineMedium = base.headlineMedium.head(), headlineSmall = base.headlineSmall.head(),
        titleLarge = base.titleLarge.head().copy(fontSize = 24.sp),
        titleMedium = base.titleMedium.body(), titleSmall = base.titleSmall.body(),
        bodyLarge = base.bodyLarge.body().copy(fontSize = 17.sp), bodyMedium = base.bodyMedium.body(), bodySmall = base.bodySmall.body(),
        labelLarge = base.labelLarge.body().copy(fontSize = 16.sp), labelMedium = base.labelMedium.body(), labelSmall = base.labelSmall.body(),
    )
}

@Composable
fun EtaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Fill,
            onPrimary = OnFill,
            primaryContainer = Tint,
            onPrimaryContainer = Ink,
            secondary = Quiet,
            onSecondary = OnFill,
            secondaryContainer = Mustard,
            onSecondaryContainer = Ink,
            background = Cream,
            onBackground = Ink,
            surface = Cream,
            onSurface = Ink,
            surfaceVariant = Tint,
            onSurfaceVariant = Quiet,
            surfaceContainer = Cream,
            surfaceContainerHigh = Paper,
            surfaceContainerHighest = Paper,
            surfaceContainerLow = Cream,
            surfaceContainerLowest = Paper,
            outline = Line,
            error = Ink,
        ),
        typography = etaTypography(),
        shapes = Shapes(extraSmall = Square, small = Square, medium = Square, large = Square, extraLarge = Square),
        content = content,
    )
}

/**
 * Line-art street map like the slide headers: patches of street grid at different angles,
 * a few thick main roads, and roundabouts. Drawn in code (fixed seed, so it never changes).
 */
@Composable
fun MapLines(modifier: Modifier = Modifier, seed: Long = 4720) {
    Canvas(modifier.background(Cream).clipToBounds()) {
        val rnd = java.util.Random(seed)
        val w = size.width
        val h = size.height
        val far = (w + h)
        val thin = 1.2.dp.toPx()
        // Neighborhoods: a street grid inside an oval, each at its own angle.
        repeat(9) {
            val cx = rnd.nextFloat() * w
            val cy = rnd.nextFloat() * h
            val rx = (0.25f + rnd.nextFloat() * 0.35f) * w
            val ry = (0.35f + rnd.nextFloat() * 0.5f) * h
            val angle = rnd.nextFloat() * PI.toFloat()
            val gap = (10 + rnd.nextInt(14)).dp.toPx()
            clipPath(Path().apply { addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }) {
                for (turn in 0..1) {
                    val a = angle + turn * (PI.toFloat() / 2) + (rnd.nextFloat() - 0.5f) * 0.3f
                    val dx = cos(a); val dy = sin(a)
                    var t = -far
                    while (t < far) {
                        val px = cx - dy * t; val py = cy + dx * t
                        drawLine(Ink.copy(alpha = 0.8f), Offset(px - dx * far, py - dy * far), Offset(px + dx * far, py + dy * far), thin)
                        t += gap * (0.7f + rnd.nextFloat() * 0.8f)
                    }
                }
            }
        }
        // Main roads: thick curves from one edge to another.
        repeat(5) {
            val path = Path().apply {
                moveTo(rnd.nextFloat() * w, if (it % 2 == 0) -10f else h + 10f)
                cubicTo(
                    rnd.nextFloat() * w, rnd.nextFloat() * h,
                    rnd.nextFloat() * w, rnd.nextFloat() * h,
                    if (it % 2 == 0) w + 10f else -10f, rnd.nextFloat() * h,
                )
            }
            drawPath(path, Ink, style = Stroke(width = (3 + rnd.nextInt(3)).dp.toPx(), cap = StrokeCap.Round))
        }
        // Roundabouts.
        repeat(3) {
            val c = Offset(rnd.nextFloat() * w, rnd.nextFloat() * h)
            val r = (5 + rnd.nextInt(6)).dp.toPx()
            drawCircle(Cream, r, c)
            drawCircle(Ink, r, c, style = Stroke(2.5.dp.toPx()))
        }
    }
}

/** The three color squares from the title slide. */
@Composable
fun ColorSquares(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 22.dp) {
    Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        listOf(Sage, Mustard, Sky).forEach {
            Box(Modifier.size(size).background(it).border(1.dp, Line))
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RectangleShape,
        border = BorderStroke(1.dp, Line),
        colors = ButtonDefaults.buttonColors(
            containerColor = Fill, contentColor = OnFill,
            disabledContainerColor = Tint, disabledContentColor = Quiet,
        ),
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = RectangleShape,
        border = BorderStroke(1.dp, Line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Paper, contentColor = Ink),
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

/** A row of boxes where exactly one is selected (filled black, cream text). */
@Composable
fun ChoiceRow(
    options: List<Pair<String, String>>,   // value to label
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().border(1.dp, Line)) {
        options.forEachIndexed { i, (value, label) ->
            val on = value == selected
            if (i > 0) Box(Modifier.width(1.dp).height(44.dp).background(Line))
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .background(if (on) Fill else Paper)
                    .selectable(selected = on, onClick = { onSelect(value) }, role = Role.RadioButton),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) OnFill else Ink, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** A single on/off box (used for repeat days). */
@Composable
fun ToggleBox(label: String, on: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(44.dp)
            .border(1.dp, Line)
            .background(if (on) Fill else Paper)
            .toggleable(value = on, onValueChange = { onToggle() }, role = Role.Checkbox),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp, color = if (on) OnFill else Ink, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Ink)
}

/** Message box for errors and notices (pale mustard). */
@Composable
fun NoticeBox(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().border(1.dp, Line).background(Color(0xFFFBE7BE)).padding(10.dp)) {
        Text(text, fontSize = 14.sp, color = Ink)
    }
}

object Fmt {
    private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun time(t: LocalTime): String = t.format(timeFormat)

    /** Distances in miles (feet when short). */
    fun distance(meters: Double): String {
        val ft = meters * 3.28084
        return if (ft < 528) "${(ft / 10).roundToInt() * 10} ft"
        else String.format(Locale.US, "%.2f mi", meters / 1609.344)
    }

    fun minutes(seconds: Long): String {
        val m = ceil(seconds / 60.0).toLong().coerceAtLeast(0)
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }

    /** Walking speed in miles per hour, from meters per second. */
    fun pace(metersPerSecond: Double): String = String.format(Locale.US, "%.1f mph", metersPerSecond * 2.23694)

    fun mode(mode: String): String = when (mode) {
        "bike" -> "Bike"
        "bus" -> "Bus"
        else -> "Walk"
    }
}

/** Real share into other apps (Messages, email, etc.). */
fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "Share ETA"))
}
