package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Peer
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberBorderBright
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberMint
import com.example.ui.theme.CyberOnCyan
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceGlass
import com.example.ui.theme.CyberSurfaceRaised
import com.example.ui.theme.CyberTextMuted
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberTextSecondary
import com.example.ui.theme.CyberVoid
import com.example.ui.theme.JetBrainsMonoFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

fun tacticalCutShape(cut: Dp = 12.dp) = CutCornerShape(topStart = cut, bottomEnd = cut)

fun symmetricCutShape(cut: Dp = 8.dp) = CutCornerShape(cut)

/** Ambient obsidian backdrop with subtle tactical matrix grid, radial glow, and optional scanlines. */
@Composable
fun CyberBackdrop(
  gridEnabled: Boolean,
  scanlinesEnabled: Boolean,
  modifier: Modifier = Modifier,
  content: @Composable BoxScope.() -> Unit,
) {
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .background(CyberVoid)
        .drawBehind {
          // Subtle radial ambient blooms (top-right cyan, bottom-left magenta)
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(CyberCyan.copy(alpha = 0.085f), Color.Transparent),
                center = Offset(size.width * 0.92f, size.height * 0.06f),
                radius = size.width * 0.78f,
              ),
            radius = size.width * 0.78f,
            center = Offset(size.width * 0.92f, size.height * 0.06f),
          )
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(CyberMagenta.copy(alpha = 0.07f), Color.Transparent),
                center = Offset(size.width * 0.08f, size.height * 0.88f),
                radius = size.width * 0.7f,
              ),
            radius = size.width * 0.7f,
            center = Offset(size.width * 0.08f, size.height * 0.88f),
          )

          if (gridEnabled) {
            val step = 36.dp.toPx()
            val gridColor = CyberBorder.copy(alpha = 0.24f)
            var x = 0f
            while (x < size.width) {
              drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 0.7.dp.toPx())
              x += step
            }
            var y = 0f
            while (y < size.height) {
              drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 0.7.dp.toPx())
              y += step
            }
          }
        }
        .drawWithContent {
          drawContent()
          if (scanlinesEnabled) {
            val lineSpacing = 4.dp.toPx()
            val scanColor = Color.Black.copy(alpha = 0.14f)
            var y = 0f
            while (y < size.height) {
              drawLine(scanColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
              y += lineSpacing
            }
          }
        },
    content = content,
  )
}

/** Signature chamfered glass panel with corner reticle brackets inspired by iced/egui HUDs. */
@Composable
fun CyberPanel(
  modifier: Modifier = Modifier,
  cut: Dp = 12.dp,
  accentColor: Color = CyberCyan,
  borderColor: Color = CyberBorderBright,
  containerColor: Color = CyberSurfaceGlass,
  showBrackets: Boolean = true,
  padding: PaddingValues = PaddingValues(14.dp),
  onClick: (() -> Unit)? = null,
  content: @Composable BoxScope.() -> Unit,
) {
  val shape = tacticalCutShape(cut)
  val baseModifier =
    modifier
      .clip(shape)
      .background(containerColor)
      .border(width = 1.dp, color = borderColor.copy(alpha = 0.82f), shape = shape)
      .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
      .drawWithContent {
        drawContent()
        if (showBrackets) {
          val tick = 10.dp.toPx()
          val stroke = 1.8.dp.toPx()
          // Top-right corner bracket
          drawLine(
            accentColor.copy(alpha = 0.9f),
            Offset(size.width - tick, 1.dp.toPx()),
            Offset(size.width - 1.dp.toPx(), 1.dp.toPx()),
            strokeWidth = stroke,
          )
          drawLine(
            accentColor.copy(alpha = 0.9f),
            Offset(size.width - 1.dp.toPx(), 1.dp.toPx()),
            Offset(size.width - 1.dp.toPx(), tick),
            strokeWidth = stroke,
          )
          // Bottom-left corner bracket
          drawLine(
            accentColor.copy(alpha = 0.7f),
            Offset(1.dp.toPx(), size.height - tick),
            Offset(1.dp.toPx(), size.height - 1.dp.toPx()),
            strokeWidth = stroke,
          )
          drawLine(
            accentColor.copy(alpha = 0.7f),
            Offset(1.dp.toPx(), size.height - 1.dp.toPx()),
            Offset(tick, size.height - 1.dp.toPx()),
            strokeWidth = stroke,
          )
        }
      }
      .padding(padding)

  Box(modifier = baseModifier, content = content)
}

/** High-contrast primary chamfered cyber button with minimum 48.dp touch target. */
@Composable
fun CyberPrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  accentColor: Color = CyberCyan,
  contentColor: Color = CyberOnCyan,
  enabled: Boolean = true,
  tag: String? = null,
) {
  val shape = symmetricCutShape(8.dp)
  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = shape,
    color = if (enabled) accentColor else CyberSurfaceRaised,
    contentColor = if (enabled) contentColor else CyberTextMuted,
    modifier =
      modifier
        .heightIn(min = 48.dp)
        .border(
          width = 1.dp,
          color = if (enabled) accentColor.copy(alpha = 0.95f) else CyberBorder,
          shape = shape,
        )
        .then(if (tag != null) Modifier.testTag(tag) else Modifier),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
      }
      Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Tactical outlined button with minimum 48.dp touch target. */
@Composable
fun CyberOutlinedButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  accentColor: Color = CyberCyan,
  enabled: Boolean = true,
  tag: String? = null,
) {
  val shape = symmetricCutShape(8.dp)
  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = shape,
    color = CyberSurface.copy(alpha = 0.8f),
    contentColor = if (enabled) accentColor else CyberTextMuted,
    modifier =
      modifier
        .heightIn(min = 48.dp)
        .border(
          width = 1.dp,
          color = if (enabled) accentColor.copy(alpha = 0.65f) else CyberBorder,
          shape = shape,
        )
        .then(if (tag != null) Modifier.testTag(tag) else Modifier),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(7.dp))
      }
      Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/** Compact monospace status badge with optional pulsing LED dot. */
@Composable
fun CyberStatusPill(
  label: String,
  color: Color,
  modifier: Modifier = Modifier,
  pulsing: Boolean = false,
) {
  val infinite = rememberInfiniteTransition(label = "pill_pulse")
  val alpha by
    infinite.animateFloat(
      initialValue = 1f,
      targetValue = 0.25f,
      animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
      label = "pill_alpha",
    )

  Row(
    modifier =
      modifier
        .clip(CutCornerShape(4.dp))
        .background(color.copy(alpha = 0.14f))
        .border(1.dp, color.copy(alpha = 0.55f), CutCornerShape(4.dp))
        .padding(horizontal = 8.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      modifier =
        Modifier
          .size(6.dp)
          .clip(CircleShape)
          .background(color.copy(alpha = if (pulsing) alpha else 1f))
    )
    Spacer(Modifier.width(6.dp))
    Text(
      text = label.uppercase(),
      fontFamily = JetBrainsMonoFamily,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      letterSpacing = 0.8.sp,
      color = color,
      maxLines = 1,
    )
  }
}

/** Terminal-style section header (`// TITLE`). */
@Composable
fun CyberSectionHeader(
  title: String,
  modifier: Modifier = Modifier,
  accentColor: Color = CyberCyan,
  trailing: String? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = "//",
      style = MaterialTheme.typography.titleSmall,
      color = accentColor,
      fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.width(6.dp))
    Text(
      text = title.uppercase(),
      style = MaterialTheme.typography.titleSmall,
      color = CyberTextPrimary,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.width(10.dp))
    Box(
      modifier =
        Modifier
          .weight(1f)
          .height(1.dp)
          .background(
            Brush.horizontalGradient(
              listOf(accentColor.copy(alpha = 0.5f), Color.Transparent)
            )
          )
    )
    if (trailing != null) {
      Spacer(Modifier.width(8.dp))
      Text(
        text = trailing.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = CyberTextSecondary,
      )
    }
  }
}

/** Live animated cyberpunk radar sweep visualizing active UDP listening and peer blips. */
@Composable
fun CyberRadarCanvas(
  peers: List<Peer>,
  listening: Boolean,
  modifier: Modifier = Modifier,
) {
  val infinite = rememberInfiniteTransition(label = "radar_sweep")
  val sweepAngle by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = 360f,
      animationSpec = infiniteRepeatable(tween(durationMillis = 3200, easing = LinearEasing)),
      label = "sweep_angle",
    )
  val pingScale by
    infinite.animateFloat(
      initialValue = 0.25f,
      targetValue = 1.0f,
      animationSpec = infiniteRepeatable(tween(durationMillis = 2200, easing = LinearEasing)),
      label = "ping_scale",
    )

  Canvas(modifier = modifier) {
    val cx = size.width / 2f
    val cy = size.height / 2f
    val radius = min(cx, cy) * 0.92f
    val center = Offset(cx, cy)

    // Subtle radar fill
    drawCircle(
      brush =
        Brush.radialGradient(
          colors = listOf(CyberCyan.copy(alpha = 0.12f), CyberVoid.copy(alpha = 0.6f)),
          center = center,
          radius = radius,
        ),
      radius = radius,
      center = center,
    )

    // Concentric range rings
    listOf(0.33f, 0.66f, 1f).forEach { factor ->
      drawCircle(
        color = if (listening) CyberCyan.copy(alpha = 0.24f) else CyberBorder.copy(alpha = 0.45f),
        radius = radius * factor,
        center = center,
        style = Stroke(width = if (factor == 1f) 1.3.dp.toPx() else 0.8.dp.toPx()),
      )
    }

    // Expanding pulse wave
    if (listening) {
      drawCircle(
        color = CyberCyan.copy(alpha = (1f - pingScale) * 0.35f),
        radius = radius * pingScale,
        center = center,
        style = Stroke(width = 1.2.dp.toPx()),
      )
    }

    // Crosshairs
    drawLine(
      color = CyberCyan.copy(alpha = 0.16f),
      start = Offset(cx - radius, cy),
      end = Offset(cx + radius, cy),
      strokeWidth = 0.8.dp.toPx(),
    )
    drawLine(
      color = CyberCyan.copy(alpha = 0.16f),
      start = Offset(cx, cy - radius),
      end = Offset(cx, cy + radius),
      strokeWidth = 0.8.dp.toPx(),
    )

    // Rotating degree ticks along outer rim
    for (deg in 0 until 360 step 15) {
      val rad = deg * (PI / 180.0)
      val inner = if (deg % 45 == 0) radius * 0.90f else radius * 0.95f
      drawLine(
        color = CyberCyan.copy(alpha = if (deg % 45 == 0) 0.5f else 0.22f),
        start = Offset((cx + cos(rad) * inner).toFloat(), (cy + sin(rad) * inner).toFloat()),
        end = Offset((cx + cos(rad) * radius).toFloat(), (cy + sin(rad) * radius).toFloat()),
        strokeWidth = 1.dp.toPx(),
      )
    }

    // Rotating sweep wedge
    if (listening) {
      rotate(degrees = sweepAngle, pivot = center) {
        drawArc(
          brush =
            Brush.sweepGradient(
              0.0f to Color.Transparent,
              0.80f to Color.Transparent,
              1.0f to CyberCyan.copy(alpha = 0.38f),
              center = center,
            ),
          startAngle = -55f,
          sweepAngle = 55f,
          useCenter = true,
          topLeft = Offset(cx - radius, cy - radius),
          size = Size(radius * 2f, radius * 2f),
        )
        drawLine(
          color = CyberCyan,
          start = center,
          end = Offset(cx + radius, cy),
          strokeWidth = 1.8.dp.toPx(),
          cap = StrokeCap.Round,
        )
      }
    }

    // Plot peer blips deterministically from peer id hash
    peers.forEach { peer ->
      val hash = peer.id.hashCode()
      val angleRad = ((hash and 0x7FFF) % 360) * (PI / 180.0)
      val dist = radius * (0.34f + (((hash ushr 8) and 0xFF) / 255f) * 0.52f)
      val px = (cx + cos(angleRad) * dist).toFloat()
      val py = (cy + sin(angleRad) * dist).toFloat()
      val blipColor = when {
        peer.isLoopback -> CyberMint
        peer.isManual -> CyberMagenta
        else -> CyberCyan
      }
      drawCircle(color = blipColor.copy(alpha = 0.28f), radius = 10.dp.toPx(), center = Offset(px, py))
      drawCircle(color = blipColor, radius = 4.dp.toPx(), center = Offset(px, py))
    }

    // Center local node beacon
    drawCircle(color = CyberMagenta.copy(alpha = 0.26f), radius = 9.dp.toPx(), center = center)
    drawCircle(color = CyberMagenta, radius = 3.5.dp.toPx(), center = center)
  }
}

/** Segmented neon progress meter for active TCP transfers. */
@Composable
fun CyberProgressBar(
  progress: Float,
  accentColor: Color = CyberCyan,
  modifier: Modifier = Modifier,
) {
  val clamped = progress.coerceIn(0f, 1f)
  Canvas(
    modifier =
      modifier
        .fillMaxWidth()
        .height(10.dp)
  ) {
    val bgPath = Path().apply {
      addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
    }
    drawPath(bgPath, color = CyberSurfaceRaised)
    drawRect(
      brush =
        Brush.horizontalGradient(
          listOf(accentColor, CyberMagenta)
        ),
      size = Size(width = size.width * clamped, height = size.height),
    )
    // Segmented vertical ticks
    val tickStep = 14.dp.toPx()
    var x = tickStep
    while (x < size.width) {
      drawLine(
        color = CyberVoid.copy(alpha = 0.65f),
        start = Offset(x, 0f),
        end = Offset(x, size.height),
        strokeWidth = 2.dp.toPx(),
      )
      x += tickStep
    }
    drawRect(
      color = CyberBorderBright,
      size = size,
      style = Stroke(width = 1.dp.toPx()),
    )
  }
}
