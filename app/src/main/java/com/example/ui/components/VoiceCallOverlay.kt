package com.example.ui.components

import android.content.Context
import android.view.View
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.call.VoiceCallStatus
import com.example.call.VoiceCallUiState
import com.example.localization.AppStrings
import com.example.ui.theme.CoralRed
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OnlineGreen
import com.example.ui.theme.RapidoEmerald
import com.example.ui.theme.RapidoJetBlack

@Composable
fun FloatingVoiceCallOverlay(
  callState: VoiceCallUiState,
  strings: AppStrings,
  onToggleMute: () -> Unit,
  onToggleSpeaker: () -> Unit,
  onAnswerCall: () -> Unit,
  onEndCall: () -> Unit,
  modifier: Modifier = Modifier,
) {
  AnimatedVisibility(
    visible = callState.status != VoiceCallStatus.IDLE,
    enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
    exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
    modifier = modifier
      .statusBarsPadding()
      .padding(horizontal = 14.dp, vertical = 10.dp)
      .widthIn(max = 580.dp)
      .fillMaxWidth(),
  ) {
    val infiniteTransition = rememberInfiniteTransition(label = "call_status_pulse")
    val dotAlpha by infiniteTransition.animateFloat(
      initialValue = 1.0f,
      targetValue = 0.25f,
      animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
      label = "call_dot_alpha",
    )

    val muteBgColor by animateColorAsState(
      targetValue = if (callState.isMuted) Color(0xFFF59E0B) else Color(0xFF1F2937),
      label = "mute_bg_color",
    )
    val speakerBgColor by animateColorAsState(
      targetValue = if (callState.isSpeakerOn) RapidoEmerald else Color(0xFF1F2937),
      label = "speaker_bg_color",
    )

    Surface(
      shape = RoundedCornerShape(20.dp),
      color = RapidoJetBlack,
      border = BorderStroke(1.5.dp, RapidoEmerald),
      shadowElevation = 12.dp,
      modifier = Modifier
        .fillMaxWidth()
        .testTag("floating_voice_call_overlay"),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f),
          ) {
            Box(
              modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(RapidoEmerald.copy(alpha = 0.2f)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Filled.Call,
                contentDescription = null,
                tint = RapidoEmerald,
                modifier = Modifier.size(20.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = callState.passengerName.ifBlank { strings.passengerLabel },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .alpha(if (callState.status == VoiceCallStatus.CONNECTED) 1f else dotAlpha)
                    .background(RapidoEmerald),
                )
                val statusText = when (callState.status) {
                  VoiceCallStatus.CALLING, VoiceCallStatus.CONNECTING -> strings.callingPassengerLabel
                  VoiceCallStatus.INCOMING -> strings.incomingVoiceCallLabel
                  VoiceCallStatus.CONNECTED -> "${strings.callConnectedLabel} ${formatCallTimer(callState.elapsedSeconds)}"
                  VoiceCallStatus.IDLE -> ""
                }
                Text(
                  text = statusText,
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.SemiBold,
                  color = RapidoEmerald,
                  modifier = Modifier.testTag("voice_call_status_text"),
                )
              }
            }
          }

          if (callState.status != VoiceCallStatus.INCOMING && callState.status != VoiceCallStatus.IDLE) {
            FilledIconButton(
              onClick = onToggleSpeaker,
              colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = speakerBgColor,
                contentColor = Color.White,
              ),
              modifier = Modifier
                .size(48.dp)
                .testTag("voice_call_speaker_button"),
            ) {
              Icon(
                imageVector = Icons.Filled.VolumeUp,
                contentDescription = strings.speakerBtn,
                modifier = Modifier.size(20.dp),
              )
            }
          }
        }

        if (callState.status == VoiceCallStatus.INCOMING) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onEndCall,
              colors = ButtonDefaults.buttonColors(
                containerColor = OfflineRed,
                contentColor = Color.White,
              ),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("voice_call_end_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(strings.endCallBtn, fontWeight = FontWeight.Bold)
            }

            Button(
              onClick = onAnswerCall,
              colors = ButtonDefaults.buttonColors(
                containerColor = OnlineGreen,
                contentColor = Color.White,
              ),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("voice_call_answer_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(strings.answerCallBtn, fontWeight = FontWeight.Bold)
            }
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = onToggleMute,
              colors = ButtonDefaults.buttonColors(
                containerColor = muteBgColor,
                contentColor = if (callState.isMuted) RapidoJetBlack else Color.White,
              ),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("voice_call_mute_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(
                imageVector = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = if (callState.isMuted) strings.unmuteMicBtn else strings.muteMicBtn,
                fontWeight = FontWeight.Bold,
              )
            }

            Button(
              onClick = onEndCall,
              colors = ButtonDefaults.buttonColors(
                containerColor = CoralRed,
                contentColor = Color.White,
              ),
              modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("voice_call_end_button"),
              shape = RoundedCornerShape(12.dp),
            ) {
              Icon(Icons.Filled.CallEnd, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(strings.endCallBtn, fontWeight = FontWeight.Bold)
            }
          }
        }
      }
    }
  }
}

fun formatCallTimer(totalSeconds: Long): String {
  val safe = totalSeconds.coerceAtLeast(0L)
  val mins = safe / 60L
  val secs = safe % 60L
  return "%02d:%02d".format(mins, secs)
}

@Composable
fun HiddenWebRtcAudioBridge(
  createWebView: (Context) -> WebView?,
  onDisposeWebView: (WebView) -> Unit,
  modifier: Modifier = Modifier,
) {
  var hostedWebView by remember { mutableStateOf<WebView?>(null) }

  DisposableEffect(Unit) {
    onDispose {
      runCatching {
        hostedWebView?.let(onDisposeWebView)
      }
      hostedWebView = null
    }
  }

  AndroidView(
    factory = { ctx ->
      runCatching {
        createWebView(ctx)?.also { hostedWebView = it }
      }.getOrNull() ?: View(ctx)
    },
    modifier = modifier
      .size(1.dp)
      .alpha(0f)
      .testTag("hidden_webrtc_audio_bridge"),
  )
}
