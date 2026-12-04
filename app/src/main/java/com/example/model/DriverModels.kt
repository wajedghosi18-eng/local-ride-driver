package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

enum class AppLanguage(val code: String, val nativeLabel: String, val englishLabel: String) {
  BN("bn", "বাংলা", "Bengali"),
  HI("hi", "हिंदी", "Hindi"),
  EN("en", "English", "English");

  companion object {
    fun fromCode(code: String?): AppLanguage =
      entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BN
  }
}

enum class VehicleType(val id: String) {
  TOTO("toto"),
  AUTO("auto"),
  BIKE("bike");

  companion object {
    fun fromId(id: String?): VehicleType =
      entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TOTO
  }
}

data class TotoColorOption(
  val id: String,
  val displayName: String,
  val primaryHex: String,
  val secondaryHex: String? = null,
)

object DriverCatalog {
  val westBengalDistricts: List<String> = listOf(
    "Paschim Medinipur",
    "Purba Medinipur",
    "Jhargram",
    "Bankura",
    "Purulia",
    "Howrah",
    "Hooghly",
    "North 24 Parganas",
    "South 24 Parganas",
    "Kolkata",
    "Nadia",
    "Murshidabad",
    "Birbhum",
    "Bardhaman",
    "Paschim Bardhaman",
    "Purba Bardhaman",
    "Malda",
    "Dakshin Dinajpur",
    "Uttar Dinajpur",
    "Jalpaiguri",
    "Darjeeling",
    "Kalimpong",
    "Alipurduar",
    "Cooch Behar",
  )

  val localTownsAndVillages: List<String> = listOf(
    "Chandra",
    "Bansol",
    "Beliya",
    "Chaladan",
    "Upar Danga",
    "Midnapore Town",
    "Kharagpur",
    "Salboni",
    "Keshpur",
    "Garhbeta",
    "Ghatal",
    "Belda",
    "Debra",
    "Sabang",
  )

  val totoColors: List<TotoColorOption> = listOf(
    TotoColorOption("Yellow", "Yellow", "#FBC02D"),
    TotoColorOption("Green", "Green", "#2E7D32"),
    TotoColorOption("Blue", "Blue", "#1E88E5"),
    TotoColorOption("Red", "Red", "#D32F2F"),
    TotoColorOption("White", "White", "#F5F5F5"),
    TotoColorOption("Silver/Grey", "Silver/Grey", "#90A4AE"),
    TotoColorOption("Black & Yellow", "Black & Yellow", "#212121", "#FBC02D"),
  )

  fun hexForColorName(colorName: String): String {
    val clean = colorName.trim()
    return totoColors.firstOrNull {
      it.displayName.equals(clean, ignoreCase = true) ||
        it.id.equals(clean, ignoreCase = true)
    }?.primaryHex ?: "#FBC02D"
  }
}

@Keep
@IgnoreExtraProperties
data class TotoDriver(
  @DocumentId val id: String = "",
  val userId: String = "",
  val uid: String = "",
  val email: String = "",
  val language: String = "en",
  val vehicleType: String = "Toto",
  val totoType: String = "",
  val district: String = "Paschim Medinipur",
  val locality: String = "",
  val village: String = "",
  val pinCode: String = "",
  val fullName: String = "",
  val mobileNumber: String = "",
  val mobile: String = "",
  val totoColor: String = "Yellow",
  val vehicleColor: String = "",
  val totoColorHex: String = "#FBC02D",
  val vehicleNumber: String = "",
  val emergencyContact: String = "",
  val photoUrl: String = "",
  val profilePhoto: String = "",
  val avatarUrl: String = "",
  val passportPhotoBase64: String = "",
  val passportPhotoUrl: String = "",
  val aadhaarNumber: String = "",
  val aadhaarFrontBase64: String = "",
  val aadhaarFrontUrl: String = "",
  val aadhaarBackBase64: String = "",
  val aadhaarBackUrl: String = "",
  val status: String = "pending_or_active",
  @get:PropertyName("isOnline")
  @PropertyName("isOnline")
  val online: Boolean = false,
  val lat: Double = 22.4257,
  val lng: Double = 87.3199,
  val termsAccepted: Boolean = false,
  val termsAcceptedAt: Timestamp? = null,
  val registrationCompleted: Boolean = false,
  val createdAt: Timestamp? = null,
  val updatedAt: Timestamp? = null,
) {
  fun resolvedPassportPhoto(): String =
    passportPhotoBase64.ifBlank { passportPhotoUrl }.ifBlank { photoUrl }

  fun resolvedMobile(): String = mobileNumber.ifBlank { mobile }

  fun resolvedVehicleColor(): String = vehicleColor.ifBlank { totoColor }

  fun isCompletedProfile(): Boolean =
    registrationCompleted ||
      aadhaarNumber.isNotBlank() ||
      (fullName.isNotBlank() && (termsAccepted || passportPhotoBase64.isNotBlank() || passportPhotoUrl.isNotBlank() || aadhaarFrontBase64.isNotBlank() || aadhaarFrontUrl.isNotBlank()))

  fun toCreateMap(resolvedUid: String): Map<String, Any> {
    val effectiveColor = vehicleColor.ifBlank { totoColor }.ifBlank { "Yellow" }
    val effectiveHex = totoColorHex.ifBlank { DriverCatalog.hexForColorName(effectiveColor) }
    val effectiveMobile = mobile.ifBlank { mobileNumber }.trim()
    val effectivePassport = passportPhotoUrl.ifBlank { passportPhotoBase64 }.takeIf { it.isNotBlank() }
    val effectiveAadhaarFront = aadhaarFrontUrl.ifBlank { aadhaarFrontBase64 }.takeIf { it.isNotBlank() }
    val effectiveAadhaarBack = aadhaarBackUrl.ifBlank { aadhaarBackBase64 }.takeIf { it.isNotBlank() }
    val map = mutableMapOf<String, Any?>(
      "userId" to resolvedUid,
      "uid" to resolvedUid,
      "email" to email,
      "language" to language,
      "vehicleType" to vehicleType,
      "district" to district,
      "locality" to locality.takeIf { it.isNotBlank() },
      "village" to village,
      "pinCode" to pinCode.takeIf { it.isNotBlank() },
      "fullName" to fullName,
      "mobileNumber" to effectiveMobile,
      "mobile" to effectiveMobile,
      "totoColor" to effectiveColor,
      "vehicleColor" to effectiveColor,
      "totoColorHex" to effectiveHex,
      "vehicleNumber" to vehicleNumber.takeIf { it.isNotBlank() },
      "emergencyContact" to emergencyContact.takeIf { it.isNotBlank() },
      "aadhaarNumber" to aadhaarNumber.takeIf { it.isNotBlank() },
      "passportPhotoBase64" to effectivePassport,
      "passportPhotoUrl" to effectivePassport,
      "aadhaarFrontBase64" to effectiveAadhaarFront,
      "aadhaarFrontUrl" to effectiveAadhaarFront,
      "aadhaarBackBase64" to effectiveAadhaarBack,
      "aadhaarBackUrl" to effectiveAadhaarBack,
      "status" to status,
      "isOnline" to online,
      "lat" to lat,
      "lng" to lng,
      "termsAccepted" to termsAccepted,
      "termsAcceptedAt" to if (termsAccepted) FieldValue.serverTimestamp() else null,
      "registrationCompleted" to registrationCompleted,
      "createdAt" to FieldValue.serverTimestamp(),
      "updatedAt" to FieldValue.serverTimestamp(),
    )
    @Suppress("UNCHECKED_CAST")
    return map.filterValues { it != null } as Map<String, Any>
  }
}

@Keep
@IgnoreExtraProperties
data class TotoRide(
  @DocumentId val id: String = "",
  val sourceCollection: String = "ride_bookings",
  val passengerId: String = "",
  val passengerName: String = "",
  val passengerPhone: String = "",
  val pickupVillage: String = "",
  val destination: String = "",
  val pickupLat: Double = 0.0,
  val pickupLng: Double = 0.0,
  val destLat: Double = 0.0,
  val destLng: Double = 0.0,
  val voiceNoteUrl: String = "",
  val status: String = "pending",
  val driverId: String = "",
  val driverName: String = "",
  val vehicleType: String = "Toto",
  val rideOtp: String = "",
  val district: String = "",
  val rejectedBy: List<String> = emptyList(),
  val createdAt: Timestamp? = null,
  val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class RideMessage(
  @DocumentId val id: String = "",
  val senderId: String = "",
  val senderRole: String = "driver",
  val senderName: String = "",
  val type: String = "text",
  val text: String = "",
  val voiceBase64: String = "",
  val voiceUrl: String = "",
  val durationSec: Int = 0,
  val createdAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class DriverAppVersion(
  val latestVersionCode: Long = 1L,
  val latestVersionName: String = "",
  val apkDownloadUrl: String = "",
  val forceUpdate: Boolean = false,
  val releaseNotes: String = "",
)

sealed interface UiState<out T> {
  data object Loading : UiState<Nothing>
  data class Success<T>(val data: T) : UiState<T>
  data class Error(val message: String) : UiState<Nothing>
}
