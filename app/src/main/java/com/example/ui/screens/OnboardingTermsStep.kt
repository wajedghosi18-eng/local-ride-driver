package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.localization.AppStrings
import com.example.ui.components.DriverTtsSpeaker
import com.example.ui.components.DriverWalkthroughCatalog
import com.example.ui.components.SpotlightRegistry
import com.example.ui.components.spotlightTarget
import com.example.ui.theme.OnlineGreen
import com.example.viewmodel.OnboardingUiState

@Composable
fun DisclaimerAndTermsStep(
  state: OnboardingUiState,
  strings: AppStrings,
  ttsSpeaker: DriverTtsSpeaker,
  spotlightRegistry: SpotlightRegistry? = null,
  onTermsAcceptedChange: (Boolean) -> Unit,
  onSubmitAndStartDriving: () -> Unit,
) {
  // Auto-speak Hindi Captain Assistant instruction immediately on opening this final screen
  LaunchedEffect(Unit) {
    ttsSpeaker.speak(DriverWalkthroughCatalog.TERMS_DISCLAIMER_VOICE_HI)
  }

  DisposableEffect(Unit) {
    onDispose {
      ttsSpeaker.stop()
    }
  }

  val scrollState = rememberScrollState()

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Scrollable Disclaimer & Terms Card
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
      tonalElevation = 2.dp,
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_terms_card")
        .testTag("terms_disclaimer_card"),
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        // Distinct Header Banner inside the card
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .background(
              Brush.linearGradient(
                colors = listOf(
                  MaterialTheme.colorScheme.primaryContainer,
                  MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                )
              )
            )
            .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Box(
              modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Filled.Gavel,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(22.dp),
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = strings.termsTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Spacer(Modifier.height(2.dp))
              Text(
                text = strings.termsSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
              )
            }
          }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))

        // Scrollable 6 Points List
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 18.dp, vertical = 16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          strings.termsClauses.forEachIndexed { index, clause ->
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
              border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
              ) {
                Surface(
                  shape = CircleShape,
                  color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                  modifier = Modifier.size(28.dp),
                ) {
                  Box(contentAlignment = Alignment.Center) {
                    Text(
                      text = "${index + 1}",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.ExtraBold,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
                Column(
                  modifier = Modifier.weight(1f),
                  verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                  Text(
                    text = clause.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                  )
                  Text(
                    text = clause.body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }

    // Prominent Mandatory "I Agree" Checkbox Card
    Surface(
      shape = RoundedCornerShape(16.dp),
      color = if (state.termsAccepted) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
      } else {
        MaterialTheme.colorScheme.surface
      },
      border = BorderStroke(
        width = if (state.termsAccepted) 1.8.dp else 1.2.dp,
        color = if (state.termsAccepted) {
          OnlineGreen
        } else {
          MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
        },
      ),
      modifier = Modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .spotlightTarget(spotlightRegistry, "onboarding_terms_agree_checkbox")
        .clickable(enabled = !state.isSubmitting) {
          onTermsAcceptedChange(!state.termsAccepted)
        }
        .testTag("terms_agree_row"),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Checkbox(
          checked = state.termsAccepted,
          onCheckedChange = if (state.isSubmitting) null else onTermsAcceptedChange,
          colors = CheckboxDefaults.colors(
            checkedColor = OnlineGreen,
            checkmarkColor = Color.White,
          ),
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("terms_agree_checkbox"),
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = strings.termsAgreeCheckboxLabel,
          style = MaterialTheme.typography.bodyMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
      }
    }

    // Final "Submit & Start Driving" Button (disabled with alpha = 0.5f until agreed)
    Button(
      onClick = onSubmitAndStartDriving,
      enabled = state.termsAccepted && !state.isSubmitting,
      colors = ButtonDefaults.buttonColors(
        containerColor = OnlineGreen,
        contentColor = Color.White,
        disabledContainerColor = OnlineGreen,
        disabledContentColor = Color.White,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .height(56.dp)
        .alpha(if (state.termsAccepted) 1f else 0.5f)
        .spotlightTarget(spotlightRegistry, "onboarding_submit_start_driving")
        .testTag("submit_start_driving_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      if (state.isSubmitting) {
        CircularProgressIndicator(
          modifier = Modifier.size(22.dp),
          color = Color.White,
          strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = strings.savingProfile,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      } else {
        Icon(
          imageVector = if (state.termsAccepted) Icons.Filled.CheckCircle else Icons.Filled.VerifiedUser,
          contentDescription = null,
          modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = strings.submitAndStartDrivingBtn,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      }
    }
  }
}
