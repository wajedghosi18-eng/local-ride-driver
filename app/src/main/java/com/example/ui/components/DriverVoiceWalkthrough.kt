package com.example.ui.components

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.data.DriverPrefs
import com.example.model.AppLanguage
import com.example.ui.theme.AssistantIndigo
import com.example.ui.theme.AssistantViolet
import com.example.ui.theme.RapidoJetBlack
import java.util.Locale
import kotlin.math.roundToInt

data class WalkthroughStep(
  val targetId: String,
  val textHi: String,
  val textBn: String,
  val textEn: String,
) {
  fun textFor(language: AppLanguage): String = when (language) {
    AppLanguage.HI -> textHi
    AppLanguage.BN -> textBn
    AppLanguage.EN -> textEn
  }
}

@Stable
class SpotlightRegistry {
  private val targets = mutableStateMapOf<String, Rect>()

  fun update(targetId: String, boundsInWindow: Rect) {
    if (boundsInWindow.width > 0f && boundsInWindow.height > 0f) {
      targets[targetId] = boundsInWindow
    }
  }

  fun rectFor(targetId: String): Rect? = targets[targetId]
}

fun Modifier.spotlightTarget(
  registry: SpotlightRegistry?,
  targetId: String,
): Modifier = if (registry == null) {
  this
} else {
  this.onGloballyPositioned { coords ->
    if (coords.isAttached) {
      registry.update(targetId, coords.boundsInWindow())
    }
  }
}

class DriverTtsSpeaker(context: Context) {
  private val appContext = context.applicationContext
  private var tts: TextToSpeech? = null
  private var isInitialized = false
  private var pendingText: String? = null

  var isSpeaking by mutableStateOf(false)
    private set

  init {
    try {
      tts = TextToSpeech(appContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
          isInitialized = true
          applyHindiLanguage(tts)
          configureProgressListener()
          val queuedText = pendingText
          if (!queuedText.isNullOrBlank()) {
            pendingText = null
            speakInternal(queuedText)
          }
        } else {
          Log.w(TAG, "TextToSpeech init failed with status=$status")
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "TextToSpeech constructor warning: ${e.message}")
    }
  }

  private fun applyHindiLanguage(engine: TextToSpeech?) {
    if (engine == null) return
    runCatching {
      val result = engine.setLanguage(HINDI_LOCALE)
      if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
        val plainHindi = Locale("hi")
        val fallbackResult = engine.isLanguageAvailable(plainHindi)
        if (fallbackResult >= TextToSpeech.LANG_AVAILABLE) {
          engine.setLanguage(plainHindi)
        }
      }
    }
  }

  private fun configureProgressListener() {
    runCatching {
      tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
          isSpeaking = true
        }

        override fun onDone(utteranceId: String?) {
          isSpeaking = false
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
          isSpeaking = false
        }

        override fun onError(utteranceId: String?, errorCode: Int) {
          isSpeaking = false
        }
      })
    }
  }

  fun speak(text: String) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    if (!isInitialized || tts == null) {
      pendingText = clean
      return
    }
    speakInternal(clean)
  }

  private fun speakInternal(text: String) {
    try {
      val engine = tts ?: return
      applyHindiLanguage(engine)
      engine.setSpeechRate(0.96f)
      val utteranceId = "driver_guide_${System.currentTimeMillis()}"
      val params = Bundle().apply {
        putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
      }
      engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
      isSpeaking = true
    } catch (e: Exception) {
      Log.w(TAG, "TTS speak warning: ${e.message}")
      isSpeaking = false
    }
  }

  fun stop() {
    pendingText = null
    isSpeaking = false
    runCatching { tts?.stop() }
  }

  fun release() {
    stop()
    runCatching { tts?.shutdown() }
    tts = null
  }

  private companion object {
    const val TAG = "DriverTtsSpeaker"
    val HINDI_LOCALE: Locale = Locale("hi", "IN")
  }
}

@Composable
fun rememberDriverTtsSpeaker(): DriverTtsSpeaker {
  val context = LocalContext.current
  val speaker = remember(context) { DriverTtsSpeaker(context) }
  DisposableEffect(speaker) {
    onDispose { speaker.release() }
  }
  return speaker
}

@Composable
fun BoxScope.DriverAssistantVoiceSystem(
  screenKey: String,
  autoPlayKey: String?,
  language: AppLanguage,
  steps: List<WalkthroughStep>,
  spotlightRegistry: SpotlightRegistry,
  prefs: DriverPrefs,
  ttsSpeaker: DriverTtsSpeaker,
  modifier: Modifier = Modifier,
) {
  if (steps.isEmpty()) return

  var isOverlayVisible by remember { mutableStateOf(false) }
  var currentStepIndex by remember { mutableIntStateOf(0) }
  var overlayOriginInWindow by remember { mutableStateOf(Offset.Zero) }

  fun startFromBeginning() {
    ttsSpeaker.stop()
    currentStepIndex = 0
    isOverlayVisible = true
    val firstHindiText = steps.firstOrNull()?.textHi.orEmpty()
    if (firstHindiText.isNotBlank()) {
      ttsSpeaker.speak(firstHindiText)
    }
  }

  fun closeWalkthrough() {
    ttsSpeaker.stop()
    isOverlayVisible = false
  }

  fun advanceOrClose() {
    ttsSpeaker.stop()
    val nextIdx = currentStepIndex + 1
    if (nextIdx >= steps.size) {
      isOverlayVisible = false
      currentStepIndex = 0
    } else {
      currentStepIndex = nextIdx
      val nextHindiText = steps[nextIdx].textHi
      if (nextHindiText.isNotBlank()) {
        ttsSpeaker.speak(nextHindiText)
      }
    }
  }

  // Stop speech if screenKey switches cleanly while overlay is dismissed
  LaunchedEffect(screenKey) {
    if (isOverlayVisible) {
      currentStepIndex = currentStepIndex.coerceIn(0, steps.lastIndex)
      val stepHindiText = steps[currentStepIndex].textHi
      ttsSpeaker.speak(stepHindiText)
    }
  }

  // Auto-Play on First Visit (tracked in SharedPreferences)
  LaunchedEffect(autoPlayKey) {
    if (!autoPlayKey.isNullOrBlank() && !prefs.hasWalkthroughAutoPlayed(autoPlayKey)) {
      prefs.markWalkthroughAutoPlayed(autoPlayKey)
      startFromBeginning()
    }
  }

  // Always-Accessible Floating Purple Speaker Tab pinned to the right edge
  AnimatedVisibility(
    visible = !isOverlayVisible,
    enter = fadeIn() + scaleIn(initialScale = 0.85f),
    exit = fadeOut() + scaleOut(targetScale = 0.85f),
    modifier = modifier
      .align(Alignment.CenterEnd)
      .padding(top = 56.dp),
  ) {
    FloatingPurpleSpeakerTab(
      language = language,
      onClick = { startFromBeginning() },
    )
  }

  // Dark Spotlight Walkthrough Overlay with 1-by-1 tap progression & top-right close pill
  AnimatedVisibility(
    visible = isOverlayVisible,
    enter = fadeIn(animationSpec = tween(220)),
    exit = fadeOut(animationSpec = tween(180)),
    modifier = Modifier.fillMaxSize(),
  ) {
    val safeIndex = currentStepIndex.coerceIn(0, steps.lastIndex)
    val activeStep = steps[safeIndex]
    val rawBounds = spotlightRegistry.rectFor(activeStep.targetId)
    val localBounds = rawBounds?.translate(-overlayOriginInWindow.x, -overlayOriginInWindow.y)
    val guidanceText = activeStep.textFor(language)

    val closeLabel = when (language) {
      AppLanguage.HI -> "✕ बंद करें"
      AppLanguage.BN -> "✕ বন্ধ করুন"
      AppLanguage.EN -> "✕ Close"
    }
    val tapNextHint = if (safeIndex == steps.lastIndex) {
      when (language) {
        AppLanguage.HI -> "समाप्त करने के लिए कहीं भी टैप करें ✓"
        AppLanguage.BN -> "শেষ করতে যেকোনো জায়গায় ট্যাপ করুন ✓"
        AppLanguage.EN -> "Tap anywhere to finish ✓"
      }
    } else {
      when (language) {
        AppLanguage.HI -> "आगे बढ़ने के लिए कहीं भी टैप करें →"
        AppLanguage.BN -> "এগিয়ে যেতে যেকোনো জায়গায় ট্যাপ করুন →"
        AppLanguage.EN -> "Tap anywhere for next →"
      }
    }

    val density = LocalDensity.current
    val spotlightPadPx = with(density) { 8.dp.toPx() }
    val spotlightRadiusPx = with(density) { 18.dp.toPx() }

    val pulseTransition = rememberInfiniteTransition(label = "spotlight_pulse")
    val haloAlpha by pulseTransition.animateFloat(
      initialValue = 0.45f,
      targetValue = 0.95f,
      animationSpec = infiniteRepeatable(
        animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
        repeatMode = RepeatMode.Reverse,
      ),
      label = "spotlight_halo_alpha",
    )

    BoxWithConstraints(
      modifier = Modifier
        .fillMaxSize()
        .onGloballyPositioned { coords ->
          if (coords.isAttached) {
            overlayOriginInWindow = coords.positionInWindow()
          }
        }
        .clickable(
          interactionSource = remember { MutableInteractionSource() },
          indication = null,
          onClick = { advanceOrClose() },
        )
        .testTag("voice_walkthrough_overlay"),
    ) {
      val rootWidthPx = with(density) { maxWidth.toPx() }
      val rootHeightPx = with(density) { maxHeight.toPx() }

      // Dark 72% Overlay + Clear Spotlight Cutout + Bright White Highlight Frame
      Canvas(
        modifier = Modifier
          .fillMaxSize()
          .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
      ) {
        drawRect(color = Color.Black.copy(alpha = 0.72f))

        if (localBounds != null && localBounds.width > 0f && localBounds.height > 0f) {
          val cutoutLeft = (localBounds.left - spotlightPadPx).coerceAtLeast(0f)
          val cutoutTop = (localBounds.top - spotlightPadPx).coerceAtLeast(0f)
          val cutoutRight = (localBounds.right + spotlightPadPx).coerceAtMost(size.width)
          val cutoutBottom = (localBounds.bottom + spotlightPadPx).coerceAtMost(size.height)
          val cutoutSize = Size(
            width = (cutoutRight - cutoutLeft).coerceAtLeast(1f),
            height = (cutoutBottom - cutoutTop).coerceAtLeast(1f),
          )
          val topLeft = Offset(cutoutLeft, cutoutTop)
          val corner = CornerRadius(spotlightRadiusPx, spotlightRadiusPx)

          drawRoundRect(
            color = Color.Transparent,
            topLeft = topLeft,
            size = cutoutSize,
            cornerRadius = corner,
            blendMode = BlendMode.Clear,
          )

          // Bright white spotlight border + soft outer white halo
          drawRoundRect(
            color = Color.White.copy(alpha = haloAlpha * 0.42f),
            topLeft = Offset((cutoutLeft - 4f).coerceAtLeast(0f), (cutoutTop - 4f).coerceAtLeast(0f)),
            size = Size(cutoutSize.width + 8f, cutoutSize.height + 8f),
            cornerRadius = CornerRadius(spotlightRadiusPx + 4f, spotlightRadiusPx + 4f),
            style = Stroke(width = 8f),
          )
          drawRoundRect(
            color = Color.White,
            topLeft = topLeft,
            size = cutoutSize,
            cornerRadius = corner,
            style = Stroke(width = 4.5f),
          )
        }
      }

      // Subtle Top-Right Close Pill ("✕ बंद करें")
      Surface(
        onClick = { closeWalkthrough() },
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.18f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.55f)),
        modifier = Modifier
          .align(Alignment.TopEnd)
          .statusBarsPadding()
          .padding(top = 12.dp, end = 16.dp)
          .minimumInteractiveComponentSize()
          .testTag("walkthrough_close_pill"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Text(
            text = closeLabel,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color.White,
          )
        }
      }

      // Guidance Card anchored cleanly above or below the spotlight target
      val isTargetInBottomHalf = localBounds != null && localBounds.center.y > rootHeightPx * 0.52f
      val cardAlignment = when {
        localBounds == null -> Alignment.Center
        isTargetInBottomHalf -> Alignment.TopCenter
        else -> Alignment.BottomCenter
      }
      val cardTopOffsetPx = if (localBounds != null && isTargetInBottomHalf) {
        (localBounds.top - with(density) { 210.dp.toPx() }).coerceAtLeast(with(density) { 78.dp.toPx() })
      } else {
        0f
      }
      val cardBottomPaddingDp = if (localBounds != null && !isTargetInBottomHalf) {
        val spaceBelowTarget = ((rootHeightPx - localBounds.bottom) / density.density).dp
        if (spaceBelowTarget > 190.dp) {
          (spaceBelowTarget - 175.dp).coerceIn(24.dp, 260.dp)
        } else {
          24.dp
        }
      } else {
        24.dp
      }

      val cardModifier = when {
        localBounds == null -> Modifier
          .align(Alignment.Center)
          .padding(horizontal = 20.dp)
        isTargetInBottomHalf -> Modifier
          .align(Alignment.TopCenter)
          .statusBarsPadding()
          .offset { IntOffset(0, cardTopOffsetPx.roundToInt().coerceAtLeast(0)) }
          .padding(horizontal = 18.dp)
        else -> Modifier
          .align(cardAlignment)
          .navigationBarsPadding()
          .padding(horizontal = 18.dp)
          .padding(bottom = cardBottomPaddingDp)
      }

      Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.White,
        border = BorderStroke(2.dp, AssistantIndigo.copy(alpha = 0.7f)),
        shadowElevation = 14.dp,
        modifier = cardModifier
          .widthIn(max = 520.dp)
          .fillMaxWidth()
          .testTag("walkthrough_guidance_card"),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(36.dp)
                  .clip(CircleShape)
                  .background(
                    Brush.linearGradient(
                      colors = listOf(AssistantIndigo, AssistantViolet),
                    )
                  ),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                  contentDescription = null,
                  tint = Color.White,
                  modifier = Modifier.size(19.dp),
                )
              }

              // Animated Sound-Wave Icon (|||||)
              AssistantSoundWaveBars(
                isAnimating = true,
                accentColor = AssistantIndigo,
                secondaryColor = AssistantViolet,
              )
            }

            Surface(
              shape = RoundedCornerShape(999.dp),
              color = AssistantIndigo.copy(alpha = 0.12f),
            ) {
              Text(
                text = "${safeIndex + 1} / ${steps.size}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = AssistantIndigo,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
              )
            }
          }

          Text(
            text = guidanceText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = RapidoJetBlack,
            modifier = Modifier.testTag("walkthrough_guidance_text"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = tapNextHint,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold,
              color = AssistantViolet,
            )

            // Quick Replay Step Button (always speaks in Hindi)
            Surface(
              onClick = {
                ttsSpeaker.stop()
                ttsSpeaker.speak(activeStep.textHi)
              },
              shape = RoundedCornerShape(999.dp),
              color = AssistantIndigo.copy(alpha = 0.1f),
              modifier = Modifier.testTag("walkthrough_replay_step_button"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                  contentDescription = null,
                  tint = AssistantIndigo,
                  modifier = Modifier.size(15.dp),
                )
                Text(
                  text = "🔊",
                  style = MaterialTheme.typography.labelMedium,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun FloatingPurpleSpeakerTab(
  language: AppLanguage,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val contentDesc = when (language) {
    AppLanguage.HI -> "वॉइस गाइड सुनें"
    AppLanguage.BN -> "ভয়েস গাইড শুনুন"
    AppLanguage.EN -> "Play voice guide"
  }
  val tabShape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)

  Box(
    modifier = modifier
      .shadow(elevation = 8.dp, shape = tabShape, clip = false)
      .clip(tabShape)
      .background(
        Brush.linearGradient(
          colors = listOf(AssistantIndigo, AssistantViolet),
        )
      )
      .minimumInteractiveComponentSize()
      .clickable(onClick = onClick)
      .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
      .testTag("floating_purple_speaker_button"),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
        contentDescription = contentDesc,
        tint = Color.White,
        modifier = Modifier.size(22.dp),
      )
      AssistantSoundWaveBars(
        isAnimating = true,
        accentColor = Color.White,
        secondaryColor = Color.White.copy(alpha = 0.85f),
        maxHeightDp = 16f,
        barWidthDp = 2.5f,
      )
    }
  }
}

@Composable
private fun AssistantSoundWaveBars(
  isAnimating: Boolean,
  accentColor: Color,
  secondaryColor: Color,
  maxHeightDp: Float = 22f,
  barWidthDp: Float = 3.5f,
) {
  val infiniteTransition = rememberInfiniteTransition(label = "assistant_sound_wave")
  val barSpecs = remember {
    listOf(
      Pair(290, 0),
      Pair(360, 70),
      Pair(240, 140),
      Pair(330, 40),
      Pair(280, 110),
    )
  }

  Row(
    horizontalArrangement = Arrangement.spacedBy(3.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.height(maxHeightDp.dp),
  ) {
    barSpecs.forEachIndexed { index, (duration, delayMs) ->
      val heightFraction by infiniteTransition.animateFloat(
        initialValue = 0.30f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
          animation = tween(
            durationMillis = duration,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing,
          ),
          repeatMode = RepeatMode.Reverse,
        ),
        label = "assistant_wave_bar_$index",
      )
      val effectiveFraction = if (isAnimating) heightFraction else 0.4f
      Box(
        modifier = Modifier
          .width(barWidthDp.dp)
          .height((maxHeightDp * effectiveFraction).dp)
          .clip(RoundedCornerShape(999.dp))
          .background(if (index % 2 == 0) accentColor else secondaryColor),
      )
    }
  }
}

object DriverWalkthroughCatalog {
  fun onboardingStepsForStep(step: Int): List<WalkthroughStep> = when (step) {
    1 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_lang_list",
        textHi = "अपनी पसंदीदा भाषा चुनें — বাংলা, हिंदी या English।",
        textBn = "আপনার পছন্দের ভাষা বেছে নিন — বাংলা, हिंदी বা English।",
        textEn = "Choose your preferred language: Bengali, Hindi, or English.",
      ),
      WalkthroughStep(
        targetId = "onboarding_step1_continue",
        textHi = "भाषा चुनने के बाद आगे बढ़ने के लिए 'जारी रखें' बटन दबाएं।",
        textBn = "ভাষা বেছে নেওয়ার পর এগিয়ে যেতে 'এগিয়ে যান' বোতামে ট্যাপ করুন।",
        textEn = "Tap Continue to go to the next step.",
      ),
    )
    2 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_vehicle_toto",
        textHi = "आप जो गाड़ी चलाते हैं उसे चुनें — टोटो / ई-रिक्शा, ऑटो या बाइक।",
        textBn = "আপনি যে গাড়ি চালান সেটি বেছে নিন — টোটো / ই-রিকশা, অটো বা বাইক।",
        textEn = "Select the vehicle you drive: Toto / E-Rickshaw, Auto, or Bike.",
      ),
      WalkthroughStep(
        targetId = "onboarding_step2_continue",
        textHi = "गाड़ी चुनने के बाद 'आगे बढ़ें' बटन पर टैप करें।",
        textBn = "গাড়ি বেছে নেওয়ার পর 'পরবর্তী' বোতামে ট্যাপ করুন।",
        textEn = "Tap Next after choosing your vehicle.",
      ),
    )
    3 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_district_search",
        textHi = "यहाँ अपने ज़िले का नाम लिखकर खोजें या नीचे सूची से चुनें।",
        textBn = "এখানে আপনার জেলার নাম লিখে খুঁজুন বা নিচের তালিকা থেকে বেছে নিন।",
        textEn = "Search your district here or select it from the list below.",
      ),
      WalkthroughStep(
        targetId = "onboarding_step3_continue",
        textHi = "अपना ज़िला चुनने के बाद 'आगे बढ़ें' बटन दबाएं।",
        textBn = "জেলা বেছে নেওয়ার পর 'পরবর্তী' বোতামে ট্যাপ করুন।",
        textEn = "Tap Next after selecting your district.",
      ),
    )
    4 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_use_gps",
        textHi = "अपना स्टैंड तुरंत सेट करने के लिए 'वर्तमान GPS उपयोग करें' पर टैप करें।",
        textBn = "আপনার স্ট্যান্ড স্বয়ংক্রিয়ভাবে পেতে 'বর্তমান GPS ব্যবহার করুন' ট্যাপ করুন।",
        textEn = "Tap Use Current GPS to detect your pickup stand automatically.",
      ),
      WalkthroughStep(
        targetId = "onboarding_village_input",
        textHi = "आप चाहें तो यहाँ अपने गाँव या बाज़ार का नाम लिख सकते हैं और आगे बढ़ सकते हैं।",
        textBn = "অথবা এখানে আপনার গ্রাম বা বাজারের নাম লিখে এগিয়ে যান।",
        textEn = "Or type your village or town name here, then tap Next.",
      ),
    )
    5 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_gmail_input",
        textHi = "साइन-इन करने के लिए यहाँ अपना Gmail पता दर्ज करें।",
        textBn = "সাইন-ইন করতে এখানে আপনার Gmail ঠিকানা লিখুন।",
        textEn = "Enter your Gmail address here to sign in.",
      ),
      WalkthroughStep(
        targetId = "onboarding_send_otp",
        textHi = "कोड पाने के लिए इस बटन पर टैप करें। पहले से रजिस्टर्ड होने पर सीधे होम खुलेगा।",
        textBn = "কোড পেতে এই বোতামে ট্যাপ করুন। আগে রেজিস্টার করা থাকলে সরাসরি হোম খুলবে।",
        textEn = "Tap here to send the 4-digit code or sign into your existing profile.",
      ),
    )
    6 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_fullname",
        textHi = "यहाँ अपना पूरा नाम लिखें ताकि यात्री आपको पहचान सकें।",
        textBn = "এখানে আপনার পুরো নাম লিখুন যাতে যাত্রী আপনাকে চিনতে পারেন।",
        textEn = "Enter your full name so passengers can recognize you.",
      ),
      WalkthroughStep(
        targetId = "onboarding_mobile",
        textHi = "यहाँ अपना मोबाइल नंबर दर्ज करें और 'आगे बढ़ें' पर टैप करें।",
        textBn = "আপনার ১০-সংখ্যার মোবাইল নম্বর লিখে 'পরবর্তী' বোতামে ট্যাপ করুন।",
        textEn = "Enter your 10-digit mobile number and tap Next.",
      ),
    )
    7 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_take_selfie",
        textHi = "साफ़ रोशनी में अपनी पासपोर्ट फ़ोटो लेने के लिए 'सेल्फ़ी लें' दबाएं।",
        textBn = "পরিষ্কার আলোতে নিজের পাসপোর্ট ছবি তুলতে 'সেলফি তুলুন' বোতামে ট্যাপ করুন।",
        textEn = "Tap Take Selfie to capture a clear passport-style photo.",
      ),
      WalkthroughStep(
        targetId = "onboarding_upload_photo",
        textHi = "या गैलरी से साफ़ फ़ोटो चुनें और 'आगे बढ़ें' पर टैप करें।",
        textBn = "অথবা গ্যালারি থেকে পরিষ্কার ছবি বেছে নিয়ে 'পরবর্তী' ট্যাপ করুন।",
        textEn = "Or upload a clear photo from your gallery, then tap Next.",
      ),
    )
    8 -> listOf(
      WalkthroughStep(
        targetId = "onboarding_toto_colors",
        textHi = "अपने टोटो का सही रंग चुनें ताकि यात्री आपकी गाड़ी आसानी से पहचान सकें।",
        textBn = "আপনার টোটোর সঠিক রঙ বেছে নিন যাতে যাত্রী সহজে গাড়ি চিনতে পারেন।",
        textEn = "Select your Toto color so passengers can recognize your vehicle.",
      ),
      WalkthroughStep(
        targetId = "onboarding_aadhaar_front",
        textHi = "यहाँ टैप करके आधार कार्ड के आगे के हिस्से का फोटो लें।",
        textBn = "KYC সম্পন্ন করতে আধার কার্ডের সামনের দিকের ছবি আপলোড করুন।",
        textEn = "Upload the front side of your Aadhaar card for KYC.",
      ),
      WalkthroughStep(
        targetId = "onboarding_aadhaar_back",
        textHi = "यहाँ टैप करके आधार कार्ड के पीछे के हिस्से का फोटो लें।",
        textBn = "এবার আধার কার্ডের পেছনের দিকের পরিষ্কার ছবি আপলোড করুন।",
        textEn = "Now upload the back side of your Aadhaar card.",
      ),
      WalkthroughStep(
        targetId = "onboarding_complete_reg",
        textHi = "अब नियम और शर्तें देखने के लिए 'आगे बढ़ें' बटन पर टैप करें।",
        textBn = "এবার নিয়ম ও শর্তাবলী দেখতে 'পরবর্তী' বোতামে ট্যাপ করুন।",
        textEn = "Tap Next to review the Toto Captain Terms & Conditions.",
      ),
    )
    else -> listOf(
      WalkthroughStep(
        targetId = "onboarding_terms_card",
        textHi = TERMS_DISCLAIMER_VOICE_HI,
        textBn = "অনুগ্রহ করে টোটো চালকের নিয়ম ও শর্তাবলী মন দিয়ে পড়ুন এবং নিচে 'আমি সম্মত' বক্সে টিক দিয়ে রেজিস্ট্রেশন সম্পূর্ণ করুন।",
        textEn = "Please carefully read the Toto Captain Terms & Conditions, check the I Agree box below, and tap Submit & Start Driving.",
      ),
      WalkthroughStep(
        targetId = "onboarding_terms_agree_checkbox",
        textHi = "सभी नियम पढ़ने के बाद नीचे 'मैं सहमत हूँ' के बॉक्स पर टिक लगाएं।",
        textBn = "সব নিয়ম পড়ার পর নিচের 'আমি সম্মত' বক্সে টিক দিন।",
        textEn = "After reading the terms, check the I Agree box below.",
      ),
      WalkthroughStep(
        targetId = "onboarding_submit_start_driving",
        textHi = "सबमिट करने के लिए यहाँ टैप करें और अपनी राइड शुरू करें।",
        textBn = "রেজিস্ট্রেশন জমা দিয়ে ড্রাইভিং শুরু করতে এখানে ট্যাপ করুন।",
        textEn = "Tap Submit & Start Driving to complete registration and go online.",
      ),
    )
  }

  const val TERMS_DISCLAIMER_VOICE_HI =
    "कृपया टोटो चालक के नियम और शर्तों को ध्यान से पढ़ें, और नीचे 'मैं सहमत हूँ' के बॉक्स पर टिक लगाकर रजिस्ट्रेशन पूरा करें।"

  fun homeDutySteps(): List<WalkthroughStep> = listOf(
    WalkthroughStep(
      targetId = "home_online_switch",
      textHi = "नई सवारी पाने के लिए इस स्विच को ON Duty करें।",
      textBn = "নতুন রাইড পেতে এই সুইচটি ON Duty করুন।",
      textEn = "Turn ON Duty here to start receiving nearby passenger requests.",
    ),
    WalkthroughStep(
      targetId = "home_live_map",
      textHi = "यहाँ आपका लाइव स्टैंड और आस-पास की राइड्स दिखती हैं।",
      textBn = "এখানে আপনার লাইভ স্ট্যান্ড ও কাছাকাছি রাইডগুলো দেখতে পাবেন।",
      textEn = "Your live stand location and nearby pickup details appear here.",
    ),
  )

  fun activeRideSteps(isTripInProgress: Boolean): List<WalkthroughStep> = listOf(
    WalkthroughStep(
      targetId = "active_navigate_btn",
      textHi = if (isTripInProgress) {
        "गंतव्य तक सीधा रास्ता देखने के लिए 'Navigate to Drop' दबाएं।"
      } else {
        "यात्री के पिकअप स्थान तक सीधा रास्ता देखने के लिए 'Navigate to Pickup' दबाएं।"
      },
      textBn = if (isTripInProgress) {
        "গন্তব্যে পৌঁছানোর রাস্তা দেখতে 'Navigate to Drop' বোতামে ট্যাপ করুন।"
      } else {
        "যাত্রীর পিকআপ লোকেশনে যেতে 'Navigate to Pickup' বোতামে ট্যাপ করুন।"
      },
      textEn = if (isTripInProgress) {
        "Tap Navigate to Drop for turn-by-turn Google Maps directions to the destination."
      } else {
        "Tap Navigate to Pickup for turn-by-turn Google Maps directions to the passenger."
      },
    ),
    if (isTripInProgress) {
      WalkthroughStep(
        targetId = "active_complete_ride_btn",
        textHi = "गंतव्य पर पहुँचकर यात्रा पूरी करने के लिए हरा 'COMPLETE RIDE' दबाएं।",
        textBn = "গন্তব্যে পৌঁছে ট্রিপ শেষ করতে সবুজ 'COMPLETE RIDE' বোতাম ট্যাপ করুন।",
        textEn = "When you reach the destination, tap COMPLETE RIDE to finish the trip.",
      )
    } else {
      WalkthroughStep(
        targetId = "active_reached_pickup_btn",
        textHi = "यात्री के पास पहुँचने और उनके बैठने पर 'Reached Pickup / Start Trip' दबाएं।",
        textBn = "যাত্রীর কাছে পৌঁছে যাত্রী গাড়িতে উঠলে 'পিকআপে পৌঁছেছি / ট্রিপ শুরু করুন' ট্যাপ করুন।",
        textEn = "Tap Reached Pickup / Start Trip once the passenger boards your vehicle.",
      )
    },
    WalkthroughStep(
      targetId = "active_call_passenger_btn",
      textHi = "बिना नंबर दिखे यात्री से वॉइस कॉल पर बात करने के लिए यहाँ टैप करें।",
      textBn = "ফোন নম্বর না দেখিয়েই যাত্রীর সাথে ভয়েস কলে কথা বলতে এখানে ট্যাপ করুন।",
      textEn = "Tap Call Passenger for a privacy-protected voice call with no phone numbers.",
    ),
    WalkthroughStep(
      targetId = "active_voice_mic_btn",
      textHi = "यात्री को तुरंत वॉइस मैसेज भेजने के लिए इस माइक बटन को दबाएं।",
      textBn = "যাত্রীকে দ্রুত ভয়েস মেসেজ পাঠাতে এই মাইক বোতামে ট্যাপ করুন।",
      textEn = "Tap this Voice Message mic button to record and send a quick voice note.",
    ),
  )
}
