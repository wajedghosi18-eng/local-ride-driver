package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.auth.GoogleAuthHelper
import com.example.auth.GoogleSignInAccountResult
import com.example.localization.AppStrings
import com.example.ui.components.Base64DocumentImage
import com.example.ui.components.DriverAvatar
import com.example.ui.components.DriverTtsSpeaker
import com.example.ui.components.DriverWalkthroughCatalog
import com.example.ui.components.SpotlightRegistry
import com.example.ui.components.spotlightTarget
import com.example.ui.theme.OnlineGreen
import com.example.ui.theme.RapidoJetBlack
import com.example.ui.theme.RapidoYellow
import com.example.util.MediaAndLocationUtils
import com.example.viewmodel.OnboardingUiState
import com.example.viewmodel.OnboardingViewModel
import kotlinx.coroutines.launch

@Composable
fun NameMobileAndGmailStep(
  state: OnboardingUiState,
  strings: AppStrings,
  onNameChange: (String) -> Unit,
  onMobileChange: (String) -> Unit,
  onSignedIn: (GoogleSignInAccountResult) -> Unit,
  onContinueAlreadySignedIn: () -> Unit,
  onError: (String?) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var isSigningInWithGoogle by remember { mutableStateOf(false) }
  var showEmailCodeFallback by remember { mutableStateOf(false) }
  var driverEmail by remember { mutableStateOf(state.signedInEmail) }
  var activeOtp by remember { mutableStateOf<String?>(null) }
  var otpDigits by remember { mutableStateOf(List(4) { "" }) }
  var isSendingOtp by remember { mutableStateOf(false) }
  var focusedBoxIndex by remember { mutableStateOf(-1) }
  val focusRequesters = remember { List(4) { FocusRequester() } }

  fun launchGoogleSignIn() {
    isSigningInWithGoogle = true
    onError(null)
    scope.launch {
      val result = GoogleAuthHelper.signInWithGoogle(context)
      isSigningInWithGoogle = false
      result.onSuccess { account ->
        onSignedIn(account)
      }.onFailure { err ->
        val msg = err.localizedMessage ?: err.message ?: "Google Sign-In failed"
        showEmailCodeFallback = true
        onError(msg)
      }
    }
  }

  fun triggerSendOtp(emailToSend: String) {
    val cleanEmail = emailToSend.trim()
    if (!GoogleAuthHelper.isValidEmail(cleanEmail)) {
      onError(strings.invalidEmailError)
      return
    }
    driverEmail = cleanEmail
    isSendingOtp = true
    onError(null)
    val newOtp = GoogleAuthHelper.generateFourDigitOtp()
    scope.launch {
      val res = GoogleAuthHelper.sendEmailOtp(cleanEmail, newOtp)
      isSendingOtp = false
      res.onSuccess {
        activeOtp = newOtp
        otpDigits = List(4) { "" }
        onError(null)
      }.onFailure { err ->
        val msg = "${strings.otpSendFailedError} (${err.localizedMessage ?: err.message ?: "Error"})"
        Toast.makeText(context.applicationContext, msg, Toast.LENGTH_LONG).show()
        onError(msg)
      }
    }
  }

  fun verifyOtp(digits: List<String>) {
    val entered = digits.joinToString("")
    val expected = activeOtp ?: return
    if (entered.length < 4) return
    if (entered == expected) {
      onError(null)
      onSignedIn(GoogleAuthHelper.buildResultForEmail(context, driverEmail))
    } else {
      onError(strings.invalidOtpError)
    }
  }

  LaunchedEffect(activeOtp != null) {
    if (activeOtp != null) {
      runCatching { focusRequesters[0].requestFocus() }
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Image(
      painter = painterResource(id = R.drawable.img_driver_hero_banner),
      contentDescription = strings.appTitle,
      contentScale = ContentScale.Crop,
      modifier = Modifier
        .fillMaxWidth()
        .height(148.dp)
        .clip(RoundedCornerShape(20.dp)),
    )

    Text(
      text = strings.profileDetailsTitle,
      style = MaterialTheme.typography.headlineMedium,
      fontWeight = FontWeight.Bold,
    )
    Text(
      text = strings.profileDetailsSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    OutlinedTextField(
      value = state.fullName,
      onValueChange = onNameChange,
      label = { Text(strings.fullNameLabel) },
      placeholder = { Text(strings.fullNameHint) },
      leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("full_name_input"),
    )

    OutlinedTextField(
      value = state.mobileNumber,
      onValueChange = onMobileChange,
      label = { Text(strings.mobileNumberLabel) },
      placeholder = { Text(strings.mobileHint) },
      leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("mobile_number_input"),
    )

    if (state.isGmailAuthenticated && state.signedInEmail.isNotBlank()) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = OnlineGreen.copy(alpha = 0.12f),
        border = BorderStroke(1.2.dp, OnlineGreen),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = OnlineGreen,
          )
          Spacer(Modifier.width(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = strings.gmailSignedInPrefix,
              style = MaterialTheme.typography.labelMedium,
              color = OnlineGreen,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = state.signedInEmail,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }

    val isBusyAuth = isSigningInWithGoogle || state.isCheckingExistingProfile || isSendingOtp

    Button(
      onClick = { launchGoogleSignIn() },
      enabled = !isBusyAuth,
      colors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .height(56.dp)
        .testTag("continue_with_gmail_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      if (isSigningInWithGoogle || state.isCheckingExistingProfile) {
        CircularProgressIndicator(
          modifier = Modifier.size(22.dp),
          color = MaterialTheme.colorScheme.onPrimary,
          strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(
          text = if (state.isCheckingExistingProfile) strings.checkingProfile else strings.signingInWithGoogleBtn,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      } else {
        Icon(imageVector = Icons.Filled.AccountCircle, contentDescription = null)
        Spacer(Modifier.width(10.dp))
        Text(
          text = strings.continueWithGmailBtn,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    if (state.isGmailAuthenticated && state.signedInEmail.isNotBlank()) {
      OutlinedButton(
        onClick = onContinueAlreadySignedIn,
        enabled = !isBusyAuth,
        modifier = Modifier
          .fillMaxWidth()
          .height(52.dp)
          .testTag("step2_next_button"),
        shape = RoundedCornerShape(16.dp),
      ) {
        Text(strings.next, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      }
    }

    if (!showEmailCodeFallback && activeOtp == null) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
      ) {
        TextButton(
          onClick = { showEmailCodeFallback = true },
          enabled = !isBusyAuth,
          modifier = Modifier.minimumInteractiveComponentSize(),
        ) {
          Text(strings.orVerifyWithEmailCodeBtn, style = MaterialTheme.typography.labelLarge)
        }
      }
    }

    if (showEmailCodeFallback) {
      HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
      if (activeOtp == null) {
        OutlinedTextField(
          value = driverEmail,
          onValueChange = {
            driverEmail = it
            onError(null)
          },
          label = { Text(strings.gmailInputLabel) },
          placeholder = { Text(strings.gmailHint) },
          leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
          singleLine = true,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("gmail_address_input"),
        )
        OutlinedButton(
          onClick = { triggerSendOtp(driverEmail) },
          enabled = !isBusyAuth,
          modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .testTag("send_otp_button"),
          shape = RoundedCornerShape(14.dp),
        ) {
          Text(if (isSendingOtp) strings.sendingCodeBtn else strings.sendFourDigitCodeBtn)
        }
      } else {
        Text(
          text = "${strings.enterFourDigitCodePrefix} $driverEmail",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          for (i in 0 until 4) {
            val digit = otpDigits[i]
            val isFocused = focusedBoxIndex == i
            Surface(
              modifier = Modifier
                .size(width = 58.dp, height = 62.dp)
                .clickable { runCatching { focusRequesters[i].requestFocus() } },
              shape = RoundedCornerShape(14.dp),
              color = if (digit.isNotEmpty()) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
              } else {
                MaterialTheme.colorScheme.surface
              },
              border = BorderStroke(
                width = if (isFocused || digit.isNotEmpty()) 2.dp else 1.5.dp,
                color = if (isFocused || digit.isNotEmpty()) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.outline
                },
              ),
            ) {
              Box(contentAlignment = Alignment.Center) {
                BasicTextField(
                  value = digit,
                  onValueChange = { incoming ->
                    val digitsOnly = incoming.filter { it.isDigit() }
                    if (digitsOnly.length > 1) {
                      val filled = List(4) { idx -> digitsOnly.getOrNull(idx)?.toString() ?: "" }
                      otpDigits = filled
                      onError(null)
                      val nextFocus = filled.indexOfFirst { it.isEmpty() }.let { if (it == -1) 3 else it }
                      runCatching { focusRequesters[nextFocus].requestFocus() }
                      if (filled.all { it.length == 1 }) {
                        verifyOtp(filled)
                      }
                    } else {
                      val updated = otpDigits.toMutableList()
                      updated[i] = digitsOnly
                      otpDigits = updated
                      onError(null)
                      if (digitsOnly.isNotEmpty() && i < 3) {
                        runCatching { focusRequesters[i + 1].requestFocus() }
                      }
                      if (updated.all { it.length == 1 }) {
                        verifyOtp(updated)
                      }
                    }
                  },
                  singleLine = true,
                  textStyle = TextStyle(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = MaterialTheme.typography.headlineMedium.fontSize,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                  ),
                  cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                  modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequesters[i])
                    .onFocusChanged { if (it.isFocused) focusedBoxIndex = i }
                    .onPreviewKeyEvent { keyEvent ->
                      if (keyEvent.type == KeyEventType.KeyDown &&
                        keyEvent.key == Key.Backspace &&
                        otpDigits[i].isEmpty() &&
                        i > 0
                      ) {
                        val updated = otpDigits.toMutableList()
                        updated[i - 1] = ""
                        otpDigits = updated
                        runCatching { focusRequesters[i - 1].requestFocus() }
                        true
                      } else {
                        false
                      }
                    }
                    .testTag("otp_box_$i"),
                )
              }
            }
          }
        }

        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Filled.MarkEmailRead,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.secondary,
            )
            Spacer(Modifier.width(10.dp))
            Text(
              text = strings.otpSpamTip,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = { triggerSendOtp(driverEmail) },
            enabled = !isBusyAuth,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Text(if (isSendingOtp) strings.sendingCodeBtn else strings.resendCodeBtn)
          }
          TextButton(
            onClick = {
              activeOtp = null
              otpDigits = List(4) { "" }
              onError(null)
            },
            enabled = !isBusyAuth,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Text(strings.changeEmailBtn)
          }
        }
      }
    }

    Spacer(Modifier.height(12.dp))
  }
}

@Composable
fun AadhaarVerificationStep(
  state: OnboardingUiState,
  strings: AppStrings,
  viewModel: OnboardingViewModel,
  spotlightRegistry: SpotlightRegistry? = null,
  onContinue: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var pickingFront by remember { mutableStateOf(true) }
  var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

  fun savePickedAadhaarUri(uri: Uri?) {
    if (uri == null) return
    scope.launch {
      val b64 = MediaAndLocationUtils.compressUriToBase64(context, uri, maxDimension = 380, jpegQuality = 65)
      if (b64 != null) {
        if (pickingFront) viewModel.setAadhaarFront(b64) else viewModel.setAadhaarBack(b64)
      }
    }
  }

  val aadhaarPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri -> savePickedAadhaarUri(uri) }

  val takeAadhaarCameraLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.TakePicture()
  ) { success ->
    if (success) savePickedAadhaarUri(pendingCameraUri)
  }

  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      val uri = MediaAndLocationUtils.createTempCameraUri(
        context,
        if (pickingFront) "aadhaar_front" else "aadhaar_back",
      )
      pendingCameraUri = uri
      takeAadhaarCameraLauncher.launch(uri)
    } else {
      viewModel.setError(strings.cameraPermissionDenied)
    }
  }

  fun openGalleryForSide(isFront: Boolean) {
    pickingFront = isFront
    aadhaarPickerLauncher.launch(
      PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    )
  }

  fun openCameraForSide(isFront: Boolean) {
    pickingFront = isFront
    val granted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED
    if (granted) {
      val uri = MediaAndLocationUtils.createTempCameraUri(
        context,
        if (isFront) "aadhaar_front" else "aadhaar_back",
      )
      pendingCameraUri = uri
      takeAadhaarCameraLauncher.launch(uri)
    } else {
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = strings.aadhaarSectionTitle,
      style = MaterialTheme.typography.headlineMedium,
      fontWeight = FontWeight.Bold,
    )
    Text(
      text = strings.vehicleAndKycSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // Front side of your Aadhaar card with yellow Upload Photo button
    AadhaarSideUploadCard(
      title = strings.uploadAadhaarFront,
      uploadBtnLabel = if (state.aadhaarFrontBase64.isBlank()) strings.uploadPhotoYellowBtn else strings.retakePhotoBtn,
      uploadedLabel = strings.aadhaarUploaded,
      base64 = state.aadhaarFrontBase64,
      buttonTestTag = "upload_aadhaar_front_button",
      onUploadPhoto = { openGalleryForSide(isFront = true) },
      onCameraCapture = { openCameraForSide(isFront = true) },
      modifier = Modifier
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_aadhaar_front"),
    )

    // Back side of your Aadhaar card with yellow Upload Photo button
    AadhaarSideUploadCard(
      title = strings.uploadAadhaarBack,
      uploadBtnLabel = if (state.aadhaarBackBase64.isBlank()) strings.uploadPhotoYellowBtn else strings.retakePhotoBtn,
      uploadedLabel = strings.aadhaarUploaded,
      base64 = state.aadhaarBackBase64,
      buttonTestTag = "upload_aadhaar_back_button",
      onUploadPhoto = { openGalleryForSide(isFront = false) },
      onCameraCapture = { openCameraForSide(isFront = false) },
      modifier = Modifier
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_aadhaar_back"),
    )

    // Sample Aadhaar Guide Card
    SampleAadhaarGuideCard(
      title = strings.sampleAadhaarTitle,
      tip = strings.sampleAadhaarGuideTip,
    )

    // Enter Aadhaar Number (12 digits)
    OutlinedTextField(
      value = state.aadhaarNumber,
      onValueChange = { viewModel.updateAadhaarNumber(it) },
      label = { Text(strings.enterAadhaarNumberLabel) },
      placeholder = { Text(strings.aadhaarNumberHint) },
      leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
      supportingText = { Text("${state.aadhaarNumber.length} / 12") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
      singleLine = true,
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_aadhaar_number")
        .testTag("aadhaar_number_input"),
    )

    Button(
      onClick = onContinue,
      modifier = Modifier
        .fillMaxWidth()
        .height(54.dp)
        .spotlightTarget(spotlightRegistry, "onboarding_step6_next")
        .testTag("step6_next_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(strings.next, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }

    Spacer(Modifier.height(12.dp))
  }
}

@Composable
private fun AadhaarSideUploadCard(
  title: String,
  uploadBtnLabel: String,
  uploadedLabel: String,
  base64: String,
  buttonTestTag: String,
  onUploadPhoto: () -> Unit,
  onCameraCapture: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val hasDoc = base64.isNotBlank()
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(18.dp),
    color = if (hasDoc) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
    border = BorderStroke(
      width = if (hasDoc) 1.8.dp else 1.2.dp,
      color = if (hasDoc) OnlineGreen else MaterialTheme.colorScheme.outline,
    ),
    tonalElevation = 1.dp,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          Icon(
            imageVector = if (hasDoc) Icons.Filled.CheckCircle else Icons.Filled.Badge,
            contentDescription = null,
            tint = if (hasDoc) OnlineGreen else MaterialTheme.colorScheme.primary,
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
        }
        if (hasDoc) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = OnlineGreen.copy(alpha = 0.16f),
          ) {
            Text(
              text = uploadedLabel,
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = OnlineGreen,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
      }

      if (hasDoc) {
        Base64DocumentImage(
          base64 = base64,
          contentDescription = title,
          modifier = Modifier
            .fillMaxWidth()
            .height(126.dp)
            .clip(RoundedCornerShape(12.dp)),
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Button(
          onClick = onUploadPhoto,
          colors = ButtonDefaults.buttonColors(
            containerColor = RapidoYellow,
            contentColor = RapidoJetBlack,
          ),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag(buttonTestTag),
        ) {
          Icon(
            imageVector = Icons.Filled.PhotoLibrary,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = uploadBtnLabel,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.ExtraBold,
          )
        }

        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
          modifier = Modifier.size(48.dp),
        ) {
          IconButton(
            onClick = onCameraCapture,
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Icon(
              imageVector = Icons.Filled.CameraAlt,
              contentDescription = title,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun SampleAadhaarGuideCard(
  title: String,
  tip: String,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.primary,
        )
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = Color(0xFFFF9933).copy(alpha = 0.25f),
        ) {
          Text(
            text = "UIDAI FORMAT",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF9A3412),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column {
          Row(modifier = Modifier.fillMaxWidth().height(5.dp)) {
            Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFFFF9933)))
            Box(Modifier.weight(1f).fillMaxSize().background(Color.White))
            Box(Modifier.weight(1f).fillMaxSize().background(Color(0xFF138808)))
          }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Box(
              modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFFE5E7EB)),
              contentAlignment = Alignment.Center,
            ) {
              Icon(
                imageVector = Icons.Filled.Person,
                contentDescription = null,
                tint = Color(0xFF6B7280),
              )
            }
            Spacer(Modifier.width(12.dp))
            Column {
              Text(
                text = "Ramesh Kumar Das",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = RapidoJetBlack,
              )
              Text(
                text = "DOB: XX/XX/1992",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFF6B7280),
              )
              Spacer(Modifier.height(4.dp))
              Text(
                text = "1234  5678  9012",
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = RapidoJetBlack,
                letterSpacing = 1.2.sp,
              )
            }
          }
        }
      }

      Text(
        text = tip,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun PassportPhotoStep(
  state: OnboardingUiState,
  strings: AppStrings,
  ttsSpeaker: DriverTtsSpeaker,
  spotlightRegistry: SpotlightRegistry? = null,
  onPhotoCaptured: (String) -> Unit,
  onError: (String) -> Unit,
  onContinue: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

  // Auto-speak Hindi guidance when Step 7 opens
  LaunchedEffect(Unit) {
    ttsSpeaker.speak(DriverWalkthroughCatalog.PASSPORT_PHOTO_VOICE_HI)
  }

  DisposableEffect(Unit) {
    onDispose { ttsSpeaker.stop() }
  }

  fun handleSelectedUri(uri: Uri?) {
    if (uri == null) return
    scope.launch {
      val b64 = MediaAndLocationUtils.compressUriToBase64(context, uri, maxDimension = 360, jpegQuality = 70)
      if (b64 != null) onPhotoCaptured(b64)
    }
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri -> handleSelectedUri(uri) }

  val takePictureLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.TakePicture()
  ) { success ->
    if (success) handleSelectedUri(pendingCameraUri)
  }

  val cameraPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      val uri = MediaAndLocationUtils.createTempCameraUri(context, "passport")
      pendingCameraUri = uri
      takePictureLauncher.launch(uri)
    } else {
      onError(strings.cameraPermissionDenied)
    }
  }

  fun triggerCamera() {
    val granted = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED
    if (granted) {
      val uri = MediaAndLocationUtils.createTempCameraUri(context, "passport")
      pendingCameraUri = uri
      takePictureLauncher.launch(uri)
    } else {
      cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    Text(
      text = strings.passportStepTitle,
      style = MaterialTheme.typography.headlineMedium,
      fontWeight = FontWeight.Bold,
    )
    Text(
      text = strings.passportStepSubtitle,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // Top Passport Photo Tutorial Card
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      tonalElevation = 2.dp,
      modifier = Modifier
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_passport_tutorial"),
    ) {
      Column(modifier = Modifier.padding(16.dp)) {
        Text(
          text = strings.passportGuideHeader,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(10.dp))
        Image(
          painter = painterResource(id = R.drawable.img_passport_guide_demo),
          contentDescription = strings.passportGuideHeader,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .clip(RoundedCornerShape(14.dp)),
        )
        Spacer(Modifier.height(10.dp))
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = strings.passportTutorialChecklist,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
          )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = OnlineGreen, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(text = strings.passportGoodTip, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.Cancel, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(text = strings.passportBadTip, style = MaterialTheme.typography.bodySmall)
        }
      }
    }

    // Circular / Portrait Upload / Take Passport Photo Box
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(
        width = if (state.passportPhotoBase64.isNotBlank()) 2.dp else 1.2.dp,
        color = if (state.passportPhotoBase64.isNotBlank()) OnlineGreen else MaterialTheme.colorScheme.outline,
      ),
      modifier = Modifier
        .fillMaxWidth()
        .spotlightTarget(spotlightRegistry, "onboarding_passport_capture_box")
        .testTag("passport_photo_capture_box"),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (state.passportPhotoBase64.isNotBlank()) {
          DriverAvatar(
            base64Photo = state.passportPhotoBase64,
            contentDescription = strings.photoReadyBadge,
            size = 110.dp,
          )
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = OnlineGreen.copy(alpha = 0.14f),
          ) {
            Text(
              text = strings.photoReadyBadge,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = OnlineGreen,
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
          }
        } else {
          Box(
            modifier = Modifier
              .size(96.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
              .border(2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), CircleShape)
              .clickable { triggerCamera() },
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Filled.PhotoCamera,
              contentDescription = strings.uploadOrTakePassportBtn,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(38.dp),
            )
          }
          Text(
            text = strings.uploadOrTakePassportBtn,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Button(
            onClick = { triggerCamera() },
            colors = ButtonDefaults.buttonColors(
              containerColor = RapidoYellow,
              contentColor = RapidoJetBlack,
            ),
            modifier = Modifier
              .weight(1f)
              .height(50.dp)
              .testTag("take_selfie_button"),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(Icons.Filled.CameraAlt, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(strings.takeSelfieBtn, maxLines = 1, fontWeight = FontWeight.Bold)
          }

          OutlinedButton(
            onClick = {
              photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
              )
            },
            modifier = Modifier
              .weight(1f)
              .height(50.dp)
              .testTag("upload_passport_button"),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(Icons.Filled.PhotoLibrary, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(strings.uploadGalleryBtn, maxLines = 1, fontWeight = FontWeight.SemiBold)
          }
        }
      }
    }

    Spacer(Modifier.weight(1f, fill = true))

    Button(
      onClick = onContinue,
      modifier = Modifier
        .fillMaxWidth()
        .height(54.dp)
        .spotlightTarget(spotlightRegistry, "onboarding_step7_next")
        .testTag("step7_continue_button"),
      shape = RoundedCornerShape(16.dp),
    ) {
      Text(strings.next, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
  }
}
