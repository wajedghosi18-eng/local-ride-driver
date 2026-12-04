package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ElectricRickshaw
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PinDrop
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.data.DriverPrefs
import com.example.localization.AppStrings
import com.example.localization.stringsFor
import com.example.model.AppLanguage
import com.example.model.DriverCatalog
import com.example.ui.components.DriverAssistantVoiceSystem
import com.example.ui.components.DriverWalkthroughCatalog
import com.example.ui.components.SpotlightRegistry
import com.example.ui.components.TotoColorDot
import com.example.ui.components.rememberDriverTtsSpeaker
import com.example.util.MediaAndLocationUtils
import com.example.viewmodel.OnboardingUiState
import com.example.viewmodel.OnboardingViewModel
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
  viewModel: OnboardingViewModel,
  state: OnboardingUiState,
  prefs: DriverPrefs,
  onCompleted: (String) -> Unit,
) {
  val strings = remember(state.language) { stringsFor(state.language) }
  val spotlightRegistry = remember { SpotlightRegistry() }
  val ttsSpeaker = rememberDriverTtsSpeaker()

  BackHandler(enabled = state.currentStep > 1) {
    ttsSpeaker.stop()
    viewModel.previousStep()
  }

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      contentWindowInsets = WindowInsets.safeDrawing,
      containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentAlignment = Alignment.TopCenter,
      ) {
        Column(
          modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
          // Top Header + 8-Step Progress
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            if (state.currentStep > 1) {
              IconButton(
                onClick = {
                  ttsSpeaker.stop()
                  viewModel.previousStep()
                },
                modifier = Modifier
                  .minimumInteractiveComponentSize()
                  .testTag("onboarding_back_button"),
              ) {
                Icon(
                  imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                  contentDescription = strings.back,
                )
              }
            } else {
              Spacer(Modifier.size(48.dp))
            }

            Surface(
              shape = RoundedCornerShape(20.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Text(
                text = strings.stepLabel(state.currentStep, 8),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
              )
            }

            Spacer(Modifier.size(48.dp))
          }

          Spacer(Modifier.height(10.dp))

          LinearProgressIndicator(
            progress = { state.currentStep / 8f },
            modifier = Modifier
              .fillMaxWidth()
              .height(6.dp),
          )

          Spacer(Modifier.height(16.dp))

          if (!state.errorMessage.isNullOrBlank()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(12.dp),
              )
            }
            Spacer(Modifier.height(12.dp))
          }

          when (state.currentStep) {
            1 -> LanguageSelectionStep(
              selectedLanguage = state.language,
              strings = strings,
              onSelectAndAdvance = { lang ->
                viewModel.selectLanguage(lang)
                viewModel.nextStep()
              },
            )
            2 -> NameMobileAndGmailStep(
              state = state,
              strings = strings,
              onNameChange = { viewModel.updateFullName(it) },
              onMobileChange = { viewModel.updateMobileNumber(it) },
              onSignedIn = { accountResult ->
                viewModel.onGoogleAccountSignedIn(
                  accountResult = accountResult,
                  nameInvalidError = strings.invalidNameError,
                  mobileInvalidError = strings.invalidMobileError,
                  onExistingProfileFound = onCompleted,
                )
              },
              onContinueAlreadySignedIn = {
                when {
                  state.fullName.trim().length < 2 -> viewModel.setError(strings.invalidNameError)
                  state.mobileNumber.length < 10 -> viewModel.setError(strings.invalidMobileError)
                  else -> viewModel.nextStep()
                }
              },
              onError = { viewModel.setError(it) },
            )
            3 -> VehicleSelectionStep(
              selectedVehicle = state.vehicleType,
              strings = strings,
              onSelectAndAdvance = { vehicleLabel ->
                viewModel.selectVehicle(vehicleLabel)
                viewModel.nextStep()
              },
            )
            4 -> VehicleColorStep(
              state = state,
              strings = strings,
              onColorTextChange = { viewModel.updateVehicleColor(it) },
              onSelectChip = { viewModel.selectTotoColor(it) },
              onContinue = {
                if (state.vehicleColor.trim().isEmpty()) {
                  viewModel.setError(strings.invalidVehicleColorError)
                } else {
                  viewModel.nextStep()
                }
              },
            )
            5 -> AddressDetailsStep(
              state = state,
              strings = strings,
              viewModel = viewModel,
              onContinue = {
                when {
                  state.locality.trim().isEmpty() -> viewModel.setError(strings.invalidLocalityError)
                  state.village.trim().isEmpty() -> viewModel.setError(strings.invalidVillageError)
                  state.pinCode.length != 6 -> viewModel.setError(strings.invalidPinCodeError)
                  else -> viewModel.nextStep()
                }
              },
            )
            6 -> AadhaarVerificationStep(
              state = state,
              strings = strings,
              viewModel = viewModel,
              spotlightRegistry = spotlightRegistry,
              onContinue = {
                when {
                  state.aadhaarFrontBase64.isBlank() || state.aadhaarBackBase64.isBlank() -> {
                    viewModel.setError(strings.aadhaarPhotosRequiredError)
                  }
                  state.aadhaarNumber.length != 12 -> {
                    viewModel.setError(strings.invalidAadhaarNumberError)
                  }
                  else -> {
                    ttsSpeaker.stop()
                    viewModel.nextStep()
                  }
                }
              },
            )
            7 -> PassportPhotoStep(
              state = state,
              strings = strings,
              ttsSpeaker = ttsSpeaker,
              spotlightRegistry = spotlightRegistry,
              onPhotoCaptured = { viewModel.setPassportPhoto(it) },
              onError = { viewModel.setError(it) },
              onContinue = {
                if (state.passportPhotoBase64.isBlank()) {
                  viewModel.setError(strings.passportPhotoRequiredError)
                } else {
                  ttsSpeaker.stop()
                  viewModel.nextStep()
                }
              },
            )
            8 -> DisclaimerAndTermsStep(
              state = state,
              strings = strings,
              ttsSpeaker = ttsSpeaker,
              spotlightRegistry = spotlightRegistry,
              onTermsAcceptedChange = { viewModel.setTermsAccepted(it) },
              onSubmitAndStartDriving = {
                if (!state.termsAccepted) {
                  viewModel.setError(strings.termsMustAcceptError)
                } else {
                  ttsSpeaker.stop()
                  viewModel.completeRegistration(onCompleted)
                }
              },
            )
          }
        }
      }
    }

    // Show Captain Assistant Floating Speaker ONLY on Registration Steps 6, 7, and 8
    if (state.currentStep in 6..8) {
      val onboardingSteps = remember(state.currentStep) {
        DriverWalkthroughCatalog.onboardingStepsForStep(state.currentStep)
      }
      val autoPlayKey = if (state.currentStep == 6) "onboarding_aadhaar_kyc_v2" else null
      DriverAssistantVoiceSystem(
        screenKey = "onboarding_${state.currentStep}",
        autoPlayKey = autoPlayKey,
        language = state.language,
        steps = onboardingSteps,
        spotlightRegistry = spotlightRegistry,
        prefs = prefs,
        ttsSpeaker = ttsSpeaker,
      )
    }
  }
}

@Composable
private fun LanguageSelectionStep(
  selectedLanguage: AppLanguage,
  strings: AppStrings,
  onSelectAndAdvance: (AppLanguage) -> Unit,
) {
  val orderedLanguages = remember {
    listOf(
      AppLanguage.EN to "English",
      AppLanguage.HI to "हिंदी (Hindi)",
      AppLanguage.BN to "বাংলা (Bangla)",
    )
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.Translate,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(28.dp),
      )
      Spacer(Modifier.width(10.dp))
      Text(
        text = strings.chooseLanguageTitle,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    Text(
      text = strings.chooseLanguageSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(6.dp))

    Column(
      verticalArrangement = Arrangement.spacedBy(14.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      orderedLanguages.forEach { (lang, displayLabel) ->
        val isSelected = lang == selectedLanguage
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("lang_card_${lang.code}")
            .clickable { onSelectAndAdvance(lang) },
          shape = RoundedCornerShape(18.dp),
          color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
          border = BorderStroke(
            width = if (isSelected) 2.dp else 1.2.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
          ),
          tonalElevation = if (isSelected) 3.dp else 1.dp,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = displayLabel,
              fontSize = 20.sp,
              fontWeight = FontWeight.Bold,
              color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            if (isSelected) {
              Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = displayLabel,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(26.dp),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun VehicleSelectionStep(
  selectedVehicle: String,
  strings: AppStrings,
  onSelectAndAdvance: (String) -> Unit,
) {
  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = strings.selectVehicleTitle,
      style = MaterialTheme.typography.headlineMedium,
      fontWeight = FontWeight.Bold,
    )
    Text(
      text = strings.selectVehicleSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Spacer(Modifier.height(6.dp))

    VehicleOptionCard(
      icon = Icons.Filled.ElectricRickshaw,
      title = strings.vehicleTotoTitle,
      description = strings.vehicleTotoDesc,
      selected = selectedVehicle.equals("Toto", ignoreCase = true),
      testTag = "vehicle_card_toto",
      onClick = { onSelectAndAdvance("Toto") },
    )

    VehicleOptionCard(
      icon = Icons.Filled.LocalTaxi,
      title = strings.vehicleAutoTitle,
      description = strings.vehicleAutoDesc,
      selected = selectedVehicle.equals("Auto", ignoreCase = true),
      testTag = "vehicle_card_auto",
      onClick = { onSelectAndAdvance("Auto") },
    )
  }
}

@Composable
private fun VehicleOptionCard(
  icon: ImageVector,
  title: String,
  description: String,
  selected: Boolean,
  testTag: String,
  onClick: () -> Unit,
) {
  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .minimumInteractiveComponentSize()
      .testTag(testTag)
      .clickable(onClick = onClick),
    shape = RoundedCornerShape(18.dp),
    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
    border = BorderStroke(
      width = if (selected) 2.dp else 1.2.dp,
      color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
    ),
    tonalElevation = if (selected) 3.dp else 1.dp,
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 18.dp, vertical = 20.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
      ) {
        Icon(
          imageVector = icon,
          contentDescription = title,
          tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(12.dp).size(28.dp),
        )
      }
      Spacer(Modifier.width(16.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          fontSize = 20.sp,
          fontWeight = FontWeight.Bold,
          color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(2.dp))
        Text(
          text = description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (selected) {
        Icon(
          imageVector = Icons.Filled.CheckCircle,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(26.dp),
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VehicleColorStep(
  state: OnboardingUiState,
  strings: AppStrings,
  onColorTextChange: (String) -> Unit,
  onSelectChip: (com.example.model.TotoColorOption) -> Unit,
  onContinue: () -> Unit,
) {
  val isAuto = state.vehicleType.equals("Auto", ignoreCase = true)

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.Palette,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(28.dp),
      )
      Spacer(Modifier.width(10.dp))
      Text(
        text = strings.enterVehicleColorTitle(isAuto),
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    Text(
      text = strings.enterVehicleColorSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedTextField(
      value = state.vehicleColor,
      onValueChange = onColorTextChange,
      label = { Text(strings.vehicleColorFieldLabel) },
      placeholder = { Text(strings.vehicleColorHint) },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("vehicle_color_input"),
    )

    Text(
      text = strings.quickTapColorsLabel,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      DriverCatalog.totoColors.forEach { option ->
        val isSelected = state.vehicleColor.trim().equals(option.displayName, ignoreCase = true)
        FilterChip(
          selected = isSelected,
          onClick = { onSelectChip(option) },
          leadingIcon = {
            TotoColorDot(
              hex = option.primaryHex,
              secondaryHex = option.secondaryHex,
              size = 16.dp,
            )
          },
          label = {
            Text(
              text = strings.localizedColor(option.displayName, state.language),
              fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            )
          },
          modifier = Modifier
            .minimumInteractiveComponentSize()
            .testTag("color_chip_${option.id.lowercase().replace(" ", "_")}"),
        )
      }
    }

    Spacer(Modifier.weight(1f, fill = true))

    Button(
      onClick = onContinue,
      modifier = Modifier
        .fillMaxWidth()
        .height(54.dp)
        .testTag("step4_next_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(strings.next, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
  }
}

@Composable
private fun AddressDetailsStep(
  state: OnboardingUiState,
  strings: AppStrings,
  viewModel: OnboardingViewModel,
  onContinue: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var showDistrictPicker by remember { mutableStateOf(false) }

  fun triggerGps() {
    viewModel.setGpsDetecting(true)
    scope.launch {
      val res = MediaAndLocationUtils.fetchCurrentLocationAndVillage(context)
      if (res != null) {
        viewModel.setGpsResult(res.lat, res.lng, res.villageOrTown)
      } else {
        viewModel.setGpsDetecting(false)
        viewModel.setError(strings.gpsPermissionDenied)
      }
    }
  }

  val locationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions()
  ) { grants ->
    val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
      grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    if (granted) {
      triggerGps()
    } else {
      viewModel.setError(strings.gpsPermissionDenied)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.PinDrop,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(28.dp),
      )
      Spacer(Modifier.width(10.dp))
      Text(
        text = strings.addressDetailsTitle,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
      )
    }

    Text(
      text = strings.addressDetailsSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // District Selector Box (Searchable West Bengal Districts Dialog)
    Surface(
      modifier = Modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .clickable { showDistrictPicker = true }
        .testTag("district_selector_button"),
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Filled.LocationCity,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.width(12.dp))
          Column {
            Text(
              text = strings.districtFieldLabel,
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = state.district,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
          }
        }
        Icon(
          imageVector = Icons.Filled.ArrowDropDown,
          contentDescription = strings.districtFieldLabel,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    OutlinedButton(
      onClick = {
        val hasFine = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
          context,
          Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
          triggerGps()
        } else {
          locationPermissionLauncher.launch(
            arrayOf(
              Manifest.permission.ACCESS_COARSE_LOCATION,
              Manifest.permission.ACCESS_FINE_LOCATION,
            )
          )
        }
      },
      enabled = !state.isDetectingGps,
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
        .testTag("use_gps_button"),
      shape = RoundedCornerShape(14.dp),
    ) {
      if (state.isDetectingGps) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(strings.detectingGps)
      } else {
        Icon(imageVector = Icons.Filled.GpsFixed, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(strings.useCurrentGps)
      }
    }

    OutlinedTextField(
      value = state.locality,
      onValueChange = { viewModel.updateLocality(it) },
      label = { Text(strings.localityFieldLabel) },
      placeholder = { Text(strings.localityFieldHint) },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("locality_input"),
    )

    OutlinedTextField(
      value = state.village,
      onValueChange = { viewModel.updateVillage(it) },
      label = { Text(strings.villageFieldLabel) },
      placeholder = { Text(strings.villageFieldHint) },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("village_input"),
    )

    OutlinedTextField(
      value = state.pinCode,
      onValueChange = { viewModel.updatePinCode(it) },
      label = { Text(strings.pinCodeFieldLabel) },
      placeholder = { Text(strings.pinCodeFieldHint) },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("pin_code_input"),
    )

    Spacer(Modifier.weight(1f, fill = true))

    Button(
      onClick = onContinue,
      modifier = Modifier
        .fillMaxWidth()
        .height(54.dp)
        .testTag("step5_next_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(strings.next, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
  }

  if (showDistrictPicker) {
    DistrictPickerDialog(
      selectedDistrict = state.district,
      strings = strings,
      onSelect = { district ->
        viewModel.selectDistrict(district)
        showDistrictPicker = false
      },
      onDismiss = { showDistrictPicker = false },
    )
  }
}

@Composable
private fun DistrictPickerDialog(
  selectedDistrict: String,
  strings: AppStrings,
  onSelect: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var query by remember { mutableStateOf("") }
  val filtered = remember(query) {
    val q = query.trim()
    if (q.isEmpty()) DriverCatalog.westBengalDistricts
    else DriverCatalog.westBengalDistricts.filter { it.contains(q, ignoreCase = true) }
  }

  Dialog(onDismissRequest = onDismiss) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 6.dp,
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 520.dp),
    ) {
      Column(
        modifier = Modifier.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = strings.selectDistrictTitle,
          style = MaterialTheme.typography.titleLarge,
          fontWeight = FontWeight.Bold,
        )
        OutlinedTextField(
          value = query,
          onValueChange = { query = it },
          leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
          placeholder = { Text(strings.searchDistrictHint) },
          singleLine = true,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("district_search_input"),
        )
        Column(
          modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          filtered.forEach { district ->
            val isSelected = district == selectedDistrict
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onSelect(district) },
              shape = RoundedCornerShape(12.dp),
              color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = district,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                )
                if (isSelected) {
                  Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.End,
        ) {
          TextButton(onClick = onDismiss) {
            Text(strings.cancel)
          }
        }
      }
    }
  }
}
