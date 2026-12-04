package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.GoogleSignInAccountResult
import com.example.data.DriverPrefs
import com.example.data.DriverRepository
import com.example.model.AppLanguage
import com.example.model.DriverCatalog
import com.example.model.TotoColorOption
import com.example.model.TotoDriver
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OnboardingUiState(
  val currentStep: Int = 1,
  val language: AppLanguage = AppLanguage.EN,
  val fullName: String = "",
  val mobileNumber: String = "",
  val signedInUid: String = "",
  val signedInEmail: String = "",
  val isGmailAuthenticated: Boolean = false,
  val vehicleType: String = "Toto",
  val vehicleColor: String = "Yellow",
  val selectedColor: TotoColorOption = DriverCatalog.totoColors.first(),
  val district: String = DriverCatalog.westBengalDistricts.first(),
  val locality: String = "",
  val village: String = "",
  val pinCode: String = "",
  val lat: Double = 22.4257,
  val lng: Double = 87.3199,
  val aadhaarNumber: String = "",
  val aadhaarFrontBase64: String = "",
  val aadhaarBackBase64: String = "",
  val passportPhotoBase64: String = "",
  val termsAccepted: Boolean = false,
  val isDetectingGps: Boolean = false,
  val isCheckingExistingProfile: Boolean = false,
  val isSubmitting: Boolean = false,
  val errorMessage: String? = null,
)

class OnboardingViewModel(
  private val repository: DriverRepository,
  private val prefs: DriverPrefs,
) : ViewModel() {

  private fun safeCurrentUser(): FirebaseUser? = try {
    Firebase.auth.currentUser
  } catch (e: Exception) {
    e.printStackTrace()
    null
  }

  private val _state = MutableStateFlow(
    run {
      val existingUser = safeCurrentUser()
      val savedUid = prefs.getSavedUserId().orEmpty()
      val savedEmail = prefs.getSavedEmail().orEmpty()
      val savedName = prefs.getSavedDisplayName().orEmpty()
      OnboardingUiState(
        language = if (prefs.hasSelectedLanguage()) prefs.getLanguage() else AppLanguage.EN,
        currentStep = 1,
        signedInUid = existingUser?.uid ?: savedUid,
        signedInEmail = existingUser?.email ?: savedEmail,
        isGmailAuthenticated = existingUser != null || savedEmail.isNotBlank(),
        fullName = existingUser?.displayName ?: savedName,
      )
    }
  )
  val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

  fun selectLanguage(lang: AppLanguage) {
    prefs.saveLanguage(lang)
    _state.update { it.copy(language = lang, errorMessage = null) }
  }

  fun updateFullName(name: String) {
    _state.update { it.copy(fullName = name, errorMessage = null) }
  }

  fun updateMobileNumber(mobile: String) {
    val digitsOnly = mobile.filter { it.isDigit() }.take(10)
    _state.update { it.copy(mobileNumber = digitsOnly, errorMessage = null) }
  }

  fun selectVehicle(vehicleTypeLabel: String) {
    val normalized = if (vehicleTypeLabel.equals("Auto", ignoreCase = true)) "Auto" else "Toto"
    _state.update { it.copy(vehicleType = normalized, errorMessage = null) }
  }

  fun updateVehicleColor(colorText: String) {
    val matchedOption = DriverCatalog.totoColors.firstOrNull {
      it.displayName.equals(colorText.trim(), ignoreCase = true) ||
        it.id.equals(colorText.trim(), ignoreCase = true)
    } ?: _state.value.selectedColor
    _state.update {
      it.copy(
        vehicleColor = colorText,
        selectedColor = matchedOption,
        errorMessage = null,
      )
    }
  }

  fun selectTotoColor(option: TotoColorOption) {
    _state.update {
      it.copy(
        vehicleColor = option.displayName,
        selectedColor = option,
        errorMessage = null,
      )
    }
  }

  fun selectDistrict(district: String) {
    _state.update { it.copy(district = district, errorMessage = null) }
  }

  fun updateLocality(locality: String) {
    _state.update { it.copy(locality = locality, errorMessage = null) }
  }

  fun updateVillage(village: String) {
    _state.update { it.copy(village = village, errorMessage = null) }
  }

  fun updatePinCode(pin: String) {
    val digitsOnly = pin.filter { it.isDigit() }.take(6)
    _state.update { it.copy(pinCode = digitsOnly, errorMessage = null) }
  }

  fun setGpsDetecting(detecting: Boolean) {
    _state.update { it.copy(isDetectingGps = detecting, errorMessage = null) }
  }

  fun setGpsResult(lat: Double, lng: Double, areaName: String) {
    _state.update { s ->
      s.copy(
        lat = lat,
        lng = lng,
        locality = s.locality.ifBlank { areaName },
        village = s.village.ifBlank { areaName },
        isDetectingGps = false,
        errorMessage = null,
      )
    }
  }

  fun updateAadhaarNumber(aadhaar: String) {
    val digitsOnly = aadhaar.filter { it.isDigit() }.take(12)
    _state.update { it.copy(aadhaarNumber = digitsOnly, errorMessage = null) }
  }

  fun setAadhaarFront(base64: String) {
    _state.update { it.copy(aadhaarFrontBase64 = base64, errorMessage = null) }
  }

  fun setAadhaarBack(base64: String) {
    _state.update { it.copy(aadhaarBackBase64 = base64, errorMessage = null) }
  }

  fun setPassportPhoto(base64: String) {
    _state.update { it.copy(passportPhotoBase64 = base64, errorMessage = null) }
  }

  fun setTermsAccepted(accepted: Boolean) {
    _state.update { it.copy(termsAccepted = accepted, errorMessage = null) }
  }

  fun setError(message: String?) {
    _state.update { it.copy(errorMessage = message) }
  }

  fun nextStep() {
    _state.update { s ->
      s.copy(currentStep = (s.currentStep + 1).coerceAtMost(8), errorMessage = null)
    }
  }

  fun previousStep() {
    _state.update { s ->
      s.copy(currentStep = (s.currentStep - 1).coerceAtLeast(1), errorMessage = null)
    }
  }

  fun goToStep(step: Int) {
    _state.update { it.copy(currentStep = step.coerceIn(1, 8), errorMessage = null) }
  }

  fun onGoogleAccountSignedIn(
    accountResult: GoogleSignInAccountResult,
    nameInvalidError: String,
    mobileInvalidError: String,
    onExistingProfileFound: (String) -> Unit,
  ) {
    val user = safeCurrentUser()
    val effectiveUid = user?.uid?.takeIf { it.isNotBlank() } ?: accountResult.uid
    val effectiveEmail = user?.email?.takeIf { it.isNotBlank() } ?: accountResult.email
    val effectiveName = _state.value.fullName.trim().ifBlank {
      user?.displayName?.takeIf { it.isNotBlank() } ?: accountResult.displayName
    }
    val effectivePhoto = accountResult.photoUrl

    // Store UID & email transiently (isLoggedIn stays false until completed profile or Step 8 submit)
    prefs.saveSignedInSession(
      uid = effectiveUid,
      email = effectiveEmail,
      displayName = effectiveName,
      photoUrl = effectivePhoto,
      isLoggedIn = false,
    )

    _state.update {
      it.copy(
        isCheckingExistingProfile = true,
        signedInUid = effectiveUid,
        signedInEmail = effectiveEmail,
        isGmailAuthenticated = true,
        fullName = it.fullName.ifBlank { effectiveName },
        errorMessage = null,
      )
    }

    viewModelScope.launch {
      val result = repository.findDriverProfileByEmailOrUid(effectiveUid, effectiveEmail)
      result.onSuccess { existing ->
        if (existing != null && existing.isCompletedProfile()) {
          val resolvedUid = existing.userId.ifBlank { existing.uid }.ifBlank { effectiveUid }
          prefs.saveSignedInSession(
            uid = resolvedUid,
            email = existing.email.ifBlank { effectiveEmail },
            displayName = existing.fullName.ifBlank { effectiveName },
            photoUrl = effectivePhoto.ifBlank { existing.photoUrl },
            isLoggedIn = true,
          )
          prefs.saveLanguage(AppLanguage.fromCode(existing.language))
          prefs.setRegistrationCompleted(true)
          prefs.setLoggedIn(true)
          _state.update { it.copy(isCheckingExistingProfile = false, errorMessage = null) }
          onExistingProfileFound(resolvedUid)
        } else {
          // Brand-new driver: advance to Step 3 only if Name and 10-digit Mobile are valid
          val latest = _state.value
          when {
            latest.fullName.trim().length < 2 -> _state.update {
              it.copy(isCheckingExistingProfile = false, errorMessage = nameInvalidError)
            }
            latest.mobileNumber.length < 10 -> _state.update {
              it.copy(isCheckingExistingProfile = false, errorMessage = mobileInvalidError)
            }
            else -> _state.update {
              it.copy(
                isCheckingExistingProfile = false,
                currentStep = 3,
                errorMessage = null,
              )
            }
          }
        }
      }.onFailure { err ->
        Log.w(TAG, "Profile lookup warning after Gmail Sign-In: ${err.message}", err)
        val latest = _state.value
        when {
          latest.fullName.trim().length < 2 -> _state.update {
            it.copy(isCheckingExistingProfile = false, errorMessage = nameInvalidError)
          }
          latest.mobileNumber.length < 10 -> _state.update {
            it.copy(isCheckingExistingProfile = false, errorMessage = mobileInvalidError)
          }
          else -> _state.update {
            it.copy(
              isCheckingExistingProfile = false,
              currentStep = 3,
              errorMessage = null,
            )
          }
        }
      }
    }
  }

  fun completeRegistration(onCompleted: (String) -> Unit) {
    val user = safeCurrentUser()
    val s = _state.value
    val uid = user?.uid?.takeIf { it.isNotBlank() }
      ?: s.signedInUid.ifBlank { prefs.getSavedUserId().orEmpty() }
    val email = user?.email?.takeIf { it.isNotBlank() }
      ?: s.signedInEmail.ifBlank { prefs.getSavedEmail().orEmpty() }

    if (uid.isBlank() || email.isBlank()) {
      _state.update { it.copy(currentStep = 2, errorMessage = "Please sign in with Gmail first.") }
      return
    }
    if (s.fullName.trim().length < 2 || s.mobileNumber.length < 10) {
      _state.update { it.copy(currentStep = 2, errorMessage = "Full name and 10-digit mobile are required.") }
      return
    }
    if (!s.termsAccepted) {
      _state.update { it.copy(currentStep = 8, errorMessage = "Please read and accept the Terms & Conditions.") }
      return
    }

    val effectiveColor = s.vehicleColor.trim().ifBlank { s.selectedColor.displayName }
    val effectiveHex = DriverCatalog.hexForColorName(effectiveColor)

    _state.update { it.copy(isSubmitting = true, errorMessage = null) }
    viewModelScope.launch {
      val driver = TotoDriver(
        userId = uid,
        uid = uid,
        email = email,
        language = s.language.code,
        vehicleType = s.vehicleType,
        district = s.district,
        locality = s.locality.trim(),
        village = s.village.trim().ifBlank { s.locality.trim().ifBlank { s.district } },
        pinCode = s.pinCode.trim(),
        fullName = s.fullName.trim(),
        mobileNumber = s.mobileNumber.trim(),
        mobile = s.mobileNumber.trim(),
        totoColor = effectiveColor,
        vehicleColor = effectiveColor,
        totoColorHex = effectiveHex,
        passportPhotoBase64 = s.passportPhotoBase64,
        passportPhotoUrl = s.passportPhotoBase64,
        aadhaarNumber = s.aadhaarNumber.trim(),
        aadhaarFrontBase64 = s.aadhaarFrontBase64,
        aadhaarFrontUrl = s.aadhaarFrontBase64,
        aadhaarBackBase64 = s.aadhaarBackBase64,
        aadhaarBackUrl = s.aadhaarBackBase64,
        status = "active",
        online = true,
        lat = s.lat,
        lng = s.lng,
        termsAccepted = true,
        registrationCompleted = true,
      )
      val saveResult = repository.saveDriverProfile(driver)
      saveResult.onSuccess {
        prefs.saveSignedInSession(
          uid = uid,
          email = email,
          displayName = s.fullName.trim(),
          photoUrl = prefs.getSavedPhotoUrl().orEmpty(),
          isLoggedIn = true,
        )
        prefs.saveLanguage(s.language)
        prefs.setRegistrationCompleted(true)
        prefs.setLoggedIn(true)
        _state.update { it.copy(isSubmitting = false) }
        onCompleted(uid)
      }.onFailure { err ->
        _state.update {
          it.copy(
            isSubmitting = false,
            errorMessage = err.localizedMessage ?: "Failed to save driver profile",
          )
        }
      }
    }
  }

  private companion object {
    const val TAG = "OnboardingVM"
  }
}
