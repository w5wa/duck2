package com.example.ui.screens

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.CallPhase
import com.example.data.VoipCallState
import com.example.ui.components.CyberPanel
import com.example.ui.components.CyberStatusPill
import com.example.ui.theme.CyberAmber
import com.example.ui.theme.CyberBorder
import com.example.ui.theme.CyberBorderBright
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.CyberMagenta
import com.example.ui.theme.CyberMint
import com.example.ui.theme.CyberRed
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.CyberSurfaceRaised
import com.example.ui.theme.CyberTextMuted
import com.example.ui.theme.CyberTextPrimary
import com.example.ui.theme.CyberTextSecondary
import com.example.ui.theme.CyberVoid
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.OrbitronFamily
import kotlin.math.abs
import kotlin.math.sin

/** Compact floating active-call bar shown while multitasking on Radar/Transfer/Logs/Config. */
@Composable
fun ActiveCallMiniBar(
  callState: VoipCallState,
  onExpand: () -> Unit,
  onHangup: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val accent =
    when (callState.phase) {
      CallPhase.CONNECTED -> CyberMint
      CallPhase.INCOMING_RINGING -> CyberMagenta
      CallPhase.OUTGOING_RINGING -> CyberCyan
      else -> CyberAmber
    }
  val timeStr = "%02d:%02d".format(callState.durationSec / 60, callState.durationSec % 60)

  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp)
        .clip(CutCornerShape(10.dp))
        .background(CyberSurfaceRaised.copy(alpha = 0.96f))
        .border(1.dp, accent.copy(alpha = 0.8f), CutCornerShape(10.dp))
        .clickable(onClick = onExpand)
        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
        .testTag("active_call_minibar"),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    CyberStatusPill(
      label =
        when (callState.phase) {
          CallPhase.CONNECTED -> timeStr
          CallPhase.INCOMING_RINGING -> "RINGING"
          CallPhase.OUTGOING_RINGING -> "DIALING"
          else -> "ENDED"
        },
      color = accent,
      pulsing = callState.isActive,
    )
    Spacer(Modifier.width(10.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = callState.peerName,
        style = MaterialTheme.typography.titleMedium,
        color = CyberTextPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = "UDP:${callState.peerPort}${callState.rttMs?.let { " · ${it}ms" } ?: ""}",
        fontFamily = JetBrainsMonoFamily,
        fontSize = 10.sp,
        color = CyberTextSecondary,
        maxLines = 1,
      )
    }
    IconButton(onClick = onHangup) {
      Icon(
        imageVector = Icons.Default.CallEnd,
        contentDescription = "Hang up call",
        tint = CyberRed,
        modifier = Modifier.size(22.dp),
      )
    }
  }
}

/** Full-screen futuristic cyberpunk VoIP console sharing the same Dukto connection. */
@Composable
fun VoipCallOverlay(
  callState: VoipCallState,
  onMinimize: () -> Unit,
  onAnswer: () -> Unit,
  onReject: () -> Unit,
  onHangup: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleSpeaker: () -> Unit,
  onSendFileShortcut: () -> Unit,
) {
  val accent =
    when (callState.phase) {
      CallPhase.CONNECTED -> CyberMint
      CallPhase.INCOMING_RINGING -> CyberMagenta
      CallPhase.OUTGOING_RINGING -> CyberCyan
      else -> CyberAmber
    }
  val previewPainter =
    if (LocalInspectionMode.current) painterResource(R.drawable.img_node_core) else null

  val infinite = rememberInfiniteTransition(label = "voip_pulse")
  val pulse by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = 1f,
      animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing)),
      label = "ring_pulse",
    )
  val wavePhase by
    infinite.animateFloat(
      initialValue = 0f,
      targetValue = (Math.PI * 2).toFloat(),
      animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
      label = "wave_phase",
    )

  Box(
    modifier =
      Modifier
        .fillMaxSize()
        .background(
          Brush.verticalGradient(
            listOf(CyberVoid, accent.copy(alpha = 0.08f), CyberVoid)
          )
        )
        .statusBarsPadding()
        .navigationBarsPadding()
        .testTag("voip_call_overlay")
  ) {
    Column(
      modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      // ── Top Telemetry Bar ────────────────────────────────────────────────
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        IconButton(
          onClick = onMinimize,
          modifier = Modifier.testTag("voip_minimize_button"),
        ) {
          Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            contentDescription = "Minimize call screen",
            tint = CyberTextPrimary,
            modifier = Modifier.size(28.dp),
          )
        }
        CyberStatusPill(
          label = buildString {
            append(if (callState.encrypted) "AES-256" else "OPEN")
            append(" · ")
            append(
              when {
                callState.isWifiDirect -> "P2P"
                callState.isLoopback -> "LOOPBACK"
                else -> "UDP"
              }
            )
            append(":${callState.peerPort}")
          },
          color = if (callState.encrypted) CyberMint else accent,
          pulsing = callState.isActive,
        )
        Spacer(Modifier.size(48.dp))
      }

      // ── Center Node Avatar + Pulsing Rings ───────────────────────────────
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Box(
          modifier = Modifier.size(210.dp),
          contentAlignment = Alignment.Center,
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.34f
            val maxR = size.minDimension * 0.49f

            // Expanding wave rings
            val r1 = baseR + (maxR - baseR) * pulse
            val p2 = (pulse + 0.5f) % 1f
            val r2 = baseR + (maxR - baseR) * p2

            drawCircle(
              color = accent.copy(alpha = (1f - pulse) * 0.55f),
              radius = r1,
              center = c,
              style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
              color = accent.copy(alpha = (1f - p2) * 0.4f),
              radius = r2,
              center = c,
              style = Stroke(width = 1.5.dp.toPx()),
            )
            drawCircle(
              color = CyberBorderBright,
              radius = baseR + 4.dp.toPx(),
              center = c,
              style = Stroke(width = 1.5.dp.toPx()),
            )
          }
          AsyncImage(
            model = R.drawable.img_node_core,
            contentDescription = "Connected voice peer avatar",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier =
              Modifier
                .size(126.dp)
                .clip(CircleShape)
                .border(2.dp, accent, CircleShape),
          )
        }

        Text(
          text = callState.peerName.uppercase(),
          fontFamily = OrbitronFamily,
          fontSize = 22.sp,
          fontWeight = FontWeight.Bold,
          letterSpacing = 1.5.sp,
          color = CyberTextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${callState.peerIp}:${callState.peerPort}",
          fontFamily = JetBrainsMonoFamily,
          fontSize = 13.sp,
          color = accent,
        )

        val formattedTime = "%02d:%02d".format(callState.durationSec / 60, callState.durationSec % 60)
        Text(
          text =
            when (callState.phase) {
              CallPhase.CONNECTED -> formattedTime
              CallPhase.INCOMING_RINGING -> "INCOMING CALL"
              CallPhase.OUTGOING_RINGING -> "CALLING..."
              CallPhase.ENDED -> callState.statusDetail.ifBlank { "ENDED" }
              CallPhase.IDLE -> ""
            },
          fontFamily = OrbitronFamily,
          fontSize = 28.sp,
          fontWeight = FontWeight.Bold,
          color = if (callState.phase == CallPhase.CONNECTED) CyberMint else accent,
        )

        Text(
          text = callState.statusDetail,
          fontFamily = JetBrainsMonoFamily,
          fontSize = 11.sp,
          color = CyberTextSecondary,
        )
      }

      // ── Live Dual-Channel Audio Waveform Panel ───────────────────────────
      CyberPanel(
        accentColor = accent,
        borderColor = CyberBorder,
        padding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = "TX:${callState.packetsSent} · RX:${callState.packetsReceived}",
              fontFamily = JetBrainsMonoFamily,
              fontSize = 10.sp,
              color = CyberTextSecondary,
            )
            Text(
              text =
                callState.rttMs?.let { "RTT ${it} ms" }
                  ?: if (callState.phase == CallPhase.CONNECTED) "RTT -- ms" else "UDP STREAM",
              fontFamily = JetBrainsMonoFamily,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = CyberCyan,
            )
          }

          DualWaveformBars(
            txLevel = if (callState.isMuted) 0f else callState.txLevel,
            rxLevel = callState.rxLevel,
            phase = wavePhase,
            active = callState.phase == CallPhase.CONNECTED,
            modifier = Modifier.fillMaxWidth().height(54.dp),
          )
        }
      }

      // ── Action Controls ──────────────────────────────────────────────────
      if (callState.phase == CallPhase.INCOMING_RINGING) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          CallActionCircle(
            icon = Icons.Default.CallEnd,
            label = "DECLINE",
            bg = CyberRed,
            fg = Color.White,
            onClick = onReject,
            sizeDp = 72,
            tag = "voip_reject_button",
          )
          CallActionCircle(
            icon = Icons.Default.Call,
            label = "ANSWER",
            bg = CyberMint,
            fg = CyberVoid,
            onClick = onAnswer,
            sizeDp = 72,
            tag = "voip_answer_button",
          )
        }
      } else {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(18.dp),
          modifier = Modifier.padding(bottom = 10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
          ) {
            CallActionCircle(
              icon = if (callState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
              label = if (callState.isMuted) "MUTED" else "MUTE",
              bg = if (callState.isMuted) CyberMagenta else CyberSurfaceRaised,
              fg = if (callState.isMuted) CyberVoid else CyberTextPrimary,
              onClick = onToggleMute,
              tag = "voip_mute_button",
            )
            CallActionCircle(
              icon = if (callState.isSpeakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
              label = if (callState.isSpeakerOn) "SPEAKER" else "EARPIECE",
              bg = if (callState.isSpeakerOn) CyberCyan else CyberSurfaceRaised,
              fg = if (callState.isSpeakerOn) CyberVoid else CyberTextPrimary,
              onClick = onToggleSpeaker,
              tag = "voip_speaker_button",
            )
            CallActionCircle(
              icon = Icons.Default.FolderOpen,
              label = "SEND FILE",
              bg = CyberSurfaceRaised,
              fg = CyberCyan,
              onClick = onSendFileShortcut,
              tag = "voip_send_file_button",
            )
          }
          CallActionCircle(
            icon = Icons.Default.CallEnd,
            label = "HANG UP",
            bg = CyberRed,
            fg = Color.White,
            onClick = onHangup,
            sizeDp = 68,
            tag = "voip_hangup_button",
          )
        }
      }
    }
  }
}

@Composable
private fun DualWaveformBars(
  txLevel: Float,
  rxLevel: Float,
  phase: Float,
  active: Boolean,
  modifier: Modifier = Modifier,
) {
  Canvas(modifier = modifier) {
    val barCount = 26
    val spacing = size.width / barCount
    val barW = spacing * 0.56f
    val centerY = size.height / 2f

    for (i in 0 until barCount) {
      val norm = i.toFloat() / barCount
      val isTxSide = i < barCount / 2
      val level = if (isTxSide) txLevel else rxLevel
      val ambient = if (active) (0.09f + 0.06f * abs(sin(phase + i * 0.45f))) else 0.05f
      val envelope = abs(sin(norm * Math.PI + phase * (if (isTxSide) 1f else -1f))).toFloat()
      val hFactor = (ambient + level * 0.85f * (0.4f + 0.6f * envelope)).coerceIn(0.06f, 1f)
      val barH = size.height * hFactor
      val color = if (isTxSide) CyberCyan else CyberMagenta
      drawRoundRect(
        color = if (active) color.copy(alpha = 0.35f + 0.65f * hFactor) else CyberBorder,
        topLeft = Offset(i * spacing + (spacing - barW) / 2f, centerY - barH / 2f),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
      )
    }
  }
}

@Composable
private fun CallActionCircle(
  icon: ImageVector,
  label: String,
  bg: Color,
  fg: Color,
  onClick: () -> Unit,
  sizeDp: Int = 58,
  tag: String? = null,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Surface(
      onClick = onClick,
      shape = CircleShape,
      color = bg,
      contentColor = fg,
      modifier =
        Modifier
          .size(sizeDp.dp)
          .border(1.dp, fg.copy(alpha = 0.25f), CircleShape)
          .then(if (tag != null) Modifier.testTag(tag) else Modifier),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          imageVector = icon,
          contentDescription = label,
          modifier = Modifier.size(26.dp),
        )
      }
    }
    Text(
      text = label,
      fontFamily = JetBrainsMonoFamily,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      color = CyberTextSecondary,
    )
  }
}
