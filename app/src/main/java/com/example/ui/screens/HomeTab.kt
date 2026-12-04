package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ElectricRickshaw
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.ai.RideBengaliTranslator
import com.example.ai.RideTranslationState
import com.example.localization.AppStrings
import com.example.model.AppLanguage
import com.example.model.RideMessage
import com.example.model.TotoDriver
import com.example.model.TotoRide
import com.example.model.UiState
import com.example.ui.components.DriverAvatar
import com.example.ui.components.LiveAreaMapCard
import com.example.ui.components.SpotlightRegistry
import com.example.ui.components.VoiceNotePlayerRow
import com.example.ui.components.spotlightTarget
import com.example.ui.theme.AmberCaptain
import com.example.ui.theme.CoralRed
import com.example.ui.theme.OfflineRed
import com.example.ui.theme.OfflineRedSurface
import com.example.ui.theme.OnlineGreen
import com.example.ui.theme.OnlineGreenSurface
import com.example.ui.theme.RapidoEmerald
import com.example.ui.theme.RapidoJetBlack
import com.example.ui.theme.RapidoYellow
import com.example.util.MediaAndLocationUtils
import com.example.util.RideRingtonePlayer
import com.example.util.VoiceNotePlayer
import com.example.util.VoiceNoteRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val RIDE_REQUEST_TIMEOUT_MS = 30_000L

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeTab(
  driver: TotoDriver,
  language: AppLanguage,
  strings: AppStrings,
  pendingRidesState: UiState<List<TotoRide>>,
  myRidesState: UiState<List<TotoRide>>,
  liveActiveRide: TotoRide?,
  activeRideMessages: List<RideMessage>,
  rideTranslations: Map<String, RideTranslationState>,
  isVoiceCallActive: Boolean = false,
  isBusy: Boolean,
  onToggleOnline: (Boolean, Double, Double) -> Unit,
  onAcceptRide: (TotoRide) -> Unit,
  onStartRideWithOtp: (TotoRide) -> Unit,
  onRejectRide: (TotoRide) -> Unit,
  onCompleteRide: (TotoRide) -> Unit,
  onCallPassenger: (TotoRide, String) -> Unit = { _, _ -> },
  onSendVoiceMessage: (TotoRide, String, Int) -> Unit,
  spotlightRegistry: SpotlightRegistry? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val ringtonePlayer = remember(context) { RideRingtonePlayer(context) }
  val voiceNotePlayer = remember { VoiceNotePlayer() }
  val voiceNoteRecorder = remember(context) { VoiceNoteRecorder(context) }
  var playingRideId by remember { mutableStateOf<String?>(null) }
  var alertedRideKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
  val firstSeenAtMillis = remember { mutableStateMapOf<String, Long>() }
  var expiredRideKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
  var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

  DisposableEffect(Unit) {
    onDispose {
      ringtonePlayer.stop()
      voiceNotePlayer.stop()
      voiceNoteRecorder.cancelRecording()
    }
  }

  val fallbackActiveRide = (myRidesState as? UiState.Success)?.data
    ?.firstOrNull { it.status.lowercase() in setOf("accepted", "arrived", "started", "ongoing", "in_progress") }

  val activeRide = if (liveActiveRide != null &&
    liveActiveRide.status.lowercase() in setOf("accepted", "arrived", "started", "ongoing", "in_progress")
  ) {
    liveActiveRide
  } else {
    fallbackActiveRide
  }

  val allPendingRides = if (driver.online && activeRide == null) {
    (pendingRidesState as? UiState.Success)?.data.orEmpty()
  } else {
    emptyList()
  }

  // Register firstSeenAtMillis for each ride request and prune rides removed from Firestore
  LaunchedEffect(allPendingRides, driver.online, activeRide == null) {
    if (!driver.online || activeRide != null) {
      firstSeenAtMillis.clear()
      expiredRideKeys = emptySet()
    } else {
      val currentKeys = allPendingRides.map { "${it.sourceCollection}/${it.id}" }.toSet()
      val seenTime = System.currentTimeMillis()
      currentKeys.forEach { key ->
        if (!firstSeenAtMillis.containsKey(key)) {
          firstSeenAtMillis[key] = seenTime
        }
      }
      val staleKeys = firstSeenAtMillis.keys.filter { it !in currentKeys }
      staleKeys.forEach { firstSeenAtMillis.remove(it) }
      if (expiredRideKeys.any { it !in currentKeys }) {
        expiredRideKeys = expiredRideKeys.intersect(currentKeys)
      }
    }
  }

  // Smooth 100ms ticker for 30s countdown bars
  LaunchedEffect(driver.online, activeRide == null, allPendingRides.isNotEmpty()) {
    if (driver.online && activeRide == null && allPendingRides.isNotEmpty()) {
      nowMillis = System.currentTimeMillis()
      while (isActive) {
        delay(100L)
        nowMillis = System.currentTimeMillis()
      }
    }
  }

  // Auto-dismiss requests whose 30s timer reached 0s
  LaunchedEffect(nowMillis, allPendingRides, driver.online, activeRide == null) {
    if (driver.online && activeRide == null && allPendingRides.isNotEmpty()) {
      val newlyExpired = allPendingRides.mapNotNull { ride ->
        val key = "${ride.sourceCollection}/${ride.id}"
        val seenAt = firstSeenAtMillis[key] ?: return@mapNotNull null
        if (nowMillis - seenAt >= RIDE_REQUEST_TIMEOUT_MS && key !in expiredRideKeys) key else null
      }
      if (newlyExpired.isNotEmpty()) {
        expiredRideKeys = expiredRideKeys + newlyExpired
      }
    }
  }

  val visiblePendingRides = allPendingRides.filter { ride ->
    "${ride.sourceCollection}/${ride.id}" !in expiredRideKeys
  }

  val visibleRideKeySnapshot = visiblePendingRides.map { "${it.sourceCollection}/${it.id}" }
  LaunchedEffect(visibleRideKeySnapshot, driver.online, activeRide == null) {
    if (driver.online && activeRide == null && visiblePendingRides.isNotEmpty()) {
      val visibleKeys = visibleRideKeySnapshot.toSet()
      if (visibleKeys.any { it !in alertedRideKeys }) {
        ringtonePlayer.playAlert()
      }
      alertedRideKeys = visibleKeys
    } else {
      alertedRideKeys = emptySet()
      ringtonePlayer.stop()
    }
  }

  fun performOnlineToggle(targetOnline: Boolean) {
    val hasFine = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    if (targetOnline && (hasFine || hasCoarse)) {
      scope.launch {
        val gps = MediaAndLocationUtils.fetchCurrentLocationAndVillage(context)
        onToggleOnline(true, gps?.lat ?: driver.lat, gps?.lng ?: driver.lng)
      }
    } else {
      onToggleOnline(targetOnline, driver.lat, driver.lng)
    }
  }

  val locationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestMultiplePermissions()
  ) {
    performOnlineToggle(true)
  }

  val rawVehicleType = driver.totoType.ifBlank { driver.vehicleType }.trim().lowercase()
  val vehicleBadgeLabel = if (rawVehicleType.contains("auto")) "Auto" else "E-Rickshaw"
  val vehicleBadgeIcon = if (rawVehicleType.contains("auto")) Icons.Filled.LocalTaxi else Icons.Filled.ElectricRickshaw
  val focusRide = activeRide ?: visiblePendingRides.firstOrNull()
  val focusTranslation = if (language == AppLanguage.BN && focusRide != null) {
    rideTranslations[RideBengaliTranslator.cacheKeyFor(focusRide)]
  } else {
    null
  }
  val mapPickupDisplay = (focusTranslation as? RideTranslationState.Success)?.fields?.pickupBn

  LazyColumn(
    modifier = Modifier
      .widthIn(max = 600.dp)
      .fillMaxSize(),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    // Top Status Header (Driver Photo, Name + Vehicle Type Badge, Clean ON Duty / OFF Duty Toggle)
    item(key = "top_status_header") {

    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 3.dp,
      border = BorderStroke(
        width = 1.5.dp,
        color = if (driver.online) OnlineGreen.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
      ),
    ) {
      Column(modifier = Modifier.padding(16.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          DriverAvatar(
            base64Photo = driver.passportPhotoBase64,
            contentDescription = driver.fullName,
            size = 56.dp,
          )
          Spacer(Modifier.width(12.dp))
          FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              text = driver.fullName,
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.align(Alignment.CenterVertically),
            )
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
              modifier = Modifier
                .align(Alignment.CenterVertically)
                .testTag("driver_vehicle_type_badge"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = vehicleBadgeIcon,
                  contentDescription = vehicleBadgeLabel,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                  text = vehicleBadgeLabel,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
            }
          }
        }

        Spacer(Modifier.height(14.dp))

        // Clean ON Duty / OFF Duty toggle bar
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = if (driver.online) OnlineGreenSurface else OfflineRedSurface,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Surface(
              shape = RoundedCornerShape(999.dp),
              color = if (driver.online) OnlineGreen else OfflineRed,
              modifier = Modifier.testTag("duty_status_badge"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                )
                Text(
                  text = if (driver.online) strings.onlineTitle else strings.offlineTitle,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  color = Color.White,
                )
              }
            }
            Switch(
              checked = driver.online,
              onCheckedChange = { wantOnline ->
                if (wantOnline) {
                  val hasCoarse = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                  ) == PackageManager.PERMISSION_GRANTED
                  if (!hasCoarse) {
                    locationPermissionLauncher.launch(
                      arrayOf(
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION,
                      )
                    )
                  } else {
                    performOnlineToggle(true)
                  }
                } else {
                  ringtonePlayer.stop()
                  performOnlineToggle(false)
                }
              },
              enabled = !isBusy,
              colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = OnlineGreen,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = OfflineRed,
              ),
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .spotlightTarget(spotlightRegistry, "home_online_switch")
                .testTag("online_status_switch"),
            )
          }
        }
      }
    }
    }

    // Live Area Map
    item(key = "live_area_map") {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .spotlightTarget(spotlightRegistry, "home_live_map"),
      ) {
        LiveAreaMapCard(
          village = driver.village,
          district = driver.district,
          isOnline = driver.online,
          lat = driver.lat,
          lng = driver.lng,
          activeOrPendingRide = focusRide,
          strings = strings,
          displayPickupLabel = mapPickupDisplay,
        )
      }
    }

    // Active Ride Screen (2-Stage Pickup -> Drop Turn-by-Turn Navigation + Voice/SMS + Trip Controls)
    if (activeRide != null) {
      item(key = "active_ride_card") {
        val ride = activeRide
        val translationState = if (language == AppLanguage.BN) {
          rideTranslations[RideBengaliTranslator.cacheKeyFor(ride)]
        } else {
          null
        }
        val translatedFields = (translationState as? RideTranslationState.Success)?.fields
        val displayPickupAddress = translatedFields?.pickupBn?.takeIf { it.isNotBlank() }
          ?: ride.pickupVillage
        val displayDestinationAddress = translatedFields?.destinationBn?.takeIf { it.isNotBlank() }
          ?: ride.destination
        val isTripInProgress = ride.status.trim().lowercase() in setOf("in_progress", "started", "ongoing")

        Surface(
          shape = RoundedCornerShape(22.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
          modifier = Modifier.testTag("active_ride_card"),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = strings.activeRideBanner,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (isTripInProgress) OnlineGreen else RapidoYellow,
                modifier = Modifier.testTag("active_ride_stage_badge"),
              ) {
                Text(
                  text = if (isTripInProgress) strings.goingToDropStageBadge else strings.goingToPickupStageBadge,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = if (isTripInProgress) Color.White else RapidoJetBlack,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
              }
            }

            RideRouteDetails(
              ride = ride,
              strings = strings,
              distanceLabel = formatDistanceText(driver.lat, driver.lng, ride.pickupLat, ride.pickupLng),
              translationState = translationState,
            )

            // 2-Stage Google Maps Turn-by-Turn Navigation Button (Pickup Leg -> Drop Leg)
            val navButtonText = if (isTripInProgress) {
              strings.navigateToDropLabel(displayDestinationAddress)
            } else {
              strings.navigateToPickupLabel(displayPickupAddress)
            }
            Button(
              onClick = {
                val launched = if (isTripInProgress) {
                  MediaAndLocationUtils.launchGoogleMapsNavigation(
                    context = context,
                    targetLat = ride.destLat,
                    targetLng = ride.destLng,
                    targetAddress = ride.destination,
                  )
                } else {
                  MediaAndLocationUtils.launchGoogleMapsNavigation(
                    context = context,
                    targetLat = ride.pickupLat,
                    targetLng = ride.pickupLng,
                    targetAddress = ride.pickupVillage,
                  )
                }
                if (!launched) {
                  Toast.makeText(context, strings.mapsLaunchFailedNote, Toast.LENGTH_SHORT).show()
                }
              },
              colors = ButtonDefaults.buttonColors(
                containerColor = OnlineGreen,
                contentColor = Color.White,
              ),
              contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
              modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .spotlightTarget(spotlightRegistry, "active_navigate_btn")
                .testTag("navigate_google_maps_button"),
              shape = RoundedCornerShape(14.dp),
            ) {
              Icon(Icons.Filled.Navigation, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(
                text = navButtonText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
              )
            }

            if (!isTripInProgress) {
              Button(
                onClick = {
                  ringtonePlayer.stop()
                  voiceNotePlayer.stop()
                  onStartRideWithOtp(ride)
                },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                  containerColor = RapidoYellow,
                  contentColor = RapidoJetBlack,
                ),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 56.dp)
                  .spotlightTarget(spotlightRegistry, "active_reached_pickup_btn")
                  .testTag("reached_pickup_start_trip_button"),
                shape = RoundedCornerShape(14.dp),
              ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                  text = strings.reachedPickupStartTripBtn,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }

            // Privacy-Protected In-App Internet Voice Call Button (No Phone Numbers, No ACTION_DIAL)
            val activePassengerDisplay = (translationState as? RideTranslationState.Success)
              ?.fields?.passengerNameBn?.takeIf { it.isNotBlank() }
              ?: ride.passengerName.ifBlank { "Passenger" }

            val callMicPermissionLauncher = rememberLauncherForActivityResult(
              contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
              if (granted) {
                ringtonePlayer.stop()
                voiceNotePlayer.stop()
                onCallPassenger(ride, activePassengerDisplay)
              } else {
                Toast.makeText(context, strings.voiceCallMicPermissionDenied, Toast.LENGTH_SHORT).show()
              }
            }

            Button(
              onClick = {
                val hasMic = ContextCompat.checkSelfPermission(
                  context,
                  Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                  ringtonePlayer.stop()
                  voiceNotePlayer.stop()
                  onCallPassenger(ride, activePassengerDisplay)
                } else {
                  callMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
              },
              enabled = !isBusy && !isVoiceCallActive,
              colors = ButtonDefaults.buttonColors(
                containerColor = RapidoEmerald,
                contentColor = Color.White,
              ),
              modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .spotlightTarget(spotlightRegistry, "active_call_passenger_btn")
                .testTag("voice_call_passenger_button"),
              shape = RoundedCornerShape(14.dp),
            ) {
              Icon(Icons.Filled.Call, contentDescription = strings.callPassengerBtn)
              Spacer(Modifier.width(8.dp))
              Text(
                text = strings.callPassengerBtn,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              Spacer(Modifier.width(8.dp))
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.22f),
              ) {
                Text(
                  text = strings.voiceCallNoNumberTag,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.SemiBold,
                  color = Color.White,
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                )
              }
            }

            VoiceNotePlayerRow(
              voiceNoteUrl = ride.voiceNoteUrl,
              isPlaying = playingRideId == ride.id,
              strings = strings,
              onTogglePlay = {
                voiceNotePlayer.togglePlay(
                  url = ride.voiceNoteUrl,
                  context = context,
                  onStateChanged = { isPlaying ->
                    playingRideId = if (isPlaying) ride.id else null
                  },
                )
              },
            )

            // Separate Send SMS & Dedicated Animated Voice Message Mic
            RideCommunicationSection(
              ride = ride,
              messages = activeRideMessages,
              strings = strings,
              voiceNotePlayer = voiceNotePlayer,
              voiceNoteRecorder = voiceNoteRecorder,
              playingId = playingRideId,
              onPlayingChanged = { playingRideId = it },
              onSendVoice = { b64, sec -> onSendVoiceMessage(ride, b64, sec) },
              spotlightRegistry = spotlightRegistry,
            )

            if (isTripInProgress) {
              Button(
                onClick = {
                  voiceNotePlayer.stop()
                  onCompleteRide(ride)
                },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                  containerColor = OnlineGreen,
                  contentColor = Color.White,
                ),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(54.dp)
                  .spotlightTarget(spotlightRegistry, "active_complete_ride_btn")
                  .testTag("home_complete_ride_button"),
                shape = RoundedCornerShape(14.dp),
              ) {
                Icon(Icons.Filled.Check, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                  strings.completeRide,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
              }
            }
          }
        }
      }
    }

    // Rapido Captain-Style Multi-Request Live Feed
    if (driver.online && activeRide == null && visiblePendingRides.isNotEmpty()) {
      item(key = "live_requests_header") {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = RapidoJetBlack,
            modifier = Modifier.testTag("live_requests_counter"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Box(
                modifier = Modifier
                  .size(9.dp)
                  .clip(CircleShape)
                  .background(RapidoYellow),
              )
              Text(
                text = strings.liveRequestsTitle(visiblePendingRides.size),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = RapidoYellow,
              )
            }
          }
        }
      }

      items(
        items = visiblePendingRides,
        key = { "${it.sourceCollection}/${it.id}" },
      ) { ride ->
        val rideKey = "${ride.sourceCollection}/${ride.id}"
        val seenAt = firstSeenAtMillis[rideKey] ?: nowMillis
        val elapsedMs = (nowMillis - seenAt).coerceAtLeast(0L)
        val remainingMs = (RIDE_REQUEST_TIMEOUT_MS - elapsedMs).coerceIn(0L, RIDE_REQUEST_TIMEOUT_MS)
        val remainingSeconds = ceil(remainingMs / 1000.0).toInt().coerceIn(0, 30)
        val progressFraction = (remainingMs / RIDE_REQUEST_TIMEOUT_MS.toFloat()).coerceIn(0f, 1f)

        val pendingTranslation = if (language == AppLanguage.BN) {
          rideTranslations[RideBengaliTranslator.cacheKeyFor(ride)]
        } else {
          null
        }

        RapidoCaptainRequestCard(
          ride = ride,
          strings = strings,
          distanceLabel = formatDistanceText(driver.lat, driver.lng, ride.pickupLat, ride.pickupLng),
          remainingSeconds = remainingSeconds,
          progressFraction = progressFraction,
          translationState = pendingTranslation,
          isPlayingVoice = playingRideId == ride.id,
          isBusy = isBusy,
          onTogglePlayVoice = {
            ringtonePlayer.stop()
            voiceNotePlayer.togglePlay(
              url = ride.voiceNoteUrl,
              context = context,
              onStateChanged = { isPlaying ->
                playingRideId = if (isPlaying) ride.id else null
              },
            )
          },
          onSkip = {
            ringtonePlayer.stop()
            voiceNotePlayer.stop()
            onRejectRide(ride)
          },
          onAccept = {
            ringtonePlayer.stop()
            voiceNotePlayer.stop()
            onAcceptRide(ride)
          },
        )
      }
    }

    // Waiting / Offline Empty Status Card
    if (activeRide == null && visiblePendingRides.isEmpty()) {
      item(key = "waiting_empty_card") {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
          ) {
            if (pendingRidesState is UiState.Loading && driver.online) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              Spacer(Modifier.width(10.dp))
            }
            Text(
              text = if (driver.online) strings.waitingForRidesOnline else strings.goOnlineToReceive,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun RapidoCaptainRequestCard(
  ride: TotoRide,
  strings: AppStrings,
  distanceLabel: String,
  remainingSeconds: Int,
  progressFraction: Float,
  translationState: RideTranslationState?,
  isPlayingVoice: Boolean,
  isBusy: Boolean,
  onTogglePlayVoice: () -> Unit,
  onSkip: () -> Unit,
  onAccept: () -> Unit,
) {
  val translatedFields = (translationState as? RideTranslationState.Success)?.fields
  val displayPassengerName = translatedFields?.passengerNameBn?.takeIf { it.isNotBlank() }
    ?: ride.passengerName.ifBlank { "Passenger" }
  val displayPickup = translatedFields?.pickupBn?.takeIf { it.isNotBlank() }
    ?: ride.pickupVillage
  val displayDestination = translatedFields?.destinationBn?.takeIf { it.isNotBlank() }
    ?: ride.destination

  val rawVehicle = ride.vehicleType.trim().lowercase()
  val vehicleLabel = if (rawVehicle.contains("auto")) "Auto" else "E-Rickshaw"
  val vehicleIcon = if (rawVehicle.contains("auto")) Icons.Filled.LocalTaxi else Icons.Filled.ElectricRickshaw

  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(
      width = 1.5.dp,
      color = if (remainingSeconds <= 10) AmberCaptain else RapidoEmerald.copy(alpha = 0.65f),
    ),
    tonalElevation = 5.dp,
    modifier = Modifier
      .fillMaxWidth()
      .testTag("incoming_ride_request_card_${ride.id}"),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Top Shrinking 30s Progress Bar Line
      LinearProgressIndicator(
        progress = { progressFraction },
        modifier = Modifier
          .fillMaxWidth()
          .height(6.dp)
          .testTag("ride_progress_bar_${ride.id}"),
        color = if (remainingSeconds <= 10) AmberCaptain else RapidoYellow,
        trackColor = RapidoEmerald.copy(alpha = 0.2f),
        strokeCap = StrokeCap.Butt,
      )

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        // Card Top Row: Vehicle Tag + Distance + Countdown Pill
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
          ) {
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = MaterialTheme.colorScheme.primaryContainer,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = vehicleIcon,
                  contentDescription = vehicleLabel,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(14.dp),
                )
                Text(
                  text = vehicleLabel,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(8.dp),
              color = OnlineGreenSurface,
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                Icon(
                  imageVector = Icons.Filled.NearMe,
                  contentDescription = strings.distanceLabel,
                  tint = Color(0xFF14532D),
                  modifier = Modifier.size(13.dp),
                )
                Text(
                  text = distanceLabel,
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = Color(0xFF14532D),
                )
              }
            }
          }

          Surface(
            shape = RoundedCornerShape(999.dp),
            color = if (remainingSeconds <= 8) OfflineRed else RapidoJetBlack,
            modifier = Modifier.testTag("ride_timer_${ride.id}"),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              Icon(
                imageVector = Icons.Filled.Timer,
                contentDescription = null,
                tint = if (remainingSeconds <= 8) Color.White else RapidoYellow,
                modifier = Modifier.size(14.dp),
              )
              Text(
                text = "${remainingSeconds}s",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = if (remainingSeconds <= 8) Color.White else RapidoYellow,
              )
            }
          }
        }

        // Translation loading / error note when Bengali mode is active
        if (translationState is RideTranslationState.Loading) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 2.dp)
            Text(
              text = strings.translatingToBengaliNote,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }
        } else if (translationState is RideTranslationState.Error) {
          Text(
            text = "${strings.translationErrorPrefix} ${translationState.message}",
            style = MaterialTheme.typography.labelSmall,
            color = OfflineRed,
          )
        }

        // Vertical Route Indicator (Green Pickup Dot -> Vertical Line -> Red Drop Pin)
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
          ) {
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              modifier = Modifier.width(24.dp),
            ) {
              Spacer(Modifier.height(4.dp))
              Box(
                modifier = Modifier
                  .size(12.dp)
                  .clip(CircleShape)
                  .background(RapidoEmerald),
              )
              Box(
                modifier = Modifier
                  .width(2.dp)
                  .height(28.dp)
                  .background(MaterialTheme.colorScheme.outlineVariant),
              )
              Icon(
                imageVector = Icons.Filled.LocationOn,
                contentDescription = strings.destinationLabel,
                tint = OfflineRed,
                modifier = Modifier.size(18.dp),
              )
            }
            Spacer(Modifier.width(10.dp))
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Column {
                Text(
                  text = strings.pickupLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = displayPickup,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              Column {
                Text(
                  text = strings.destinationLabel,
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                  text = displayDestination,
                  style = MaterialTheme.typography.bodyLarge,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }

        // Passenger Row
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Icon(
            imageVector = Icons.Filled.Person,
            contentDescription = strings.passengerLabel,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = displayPassengerName,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        VoiceNotePlayerRow(
          voiceNoteUrl = ride.voiceNoteUrl,
          isPlaying = isPlayingVoice,
          strings = strings,
          onTogglePlay = onTogglePlayVoice,
        )

        // Bottom Action Row: Skip + Rapido Yellow ACCEPT RIDE
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedButton(
            onClick = onSkip,
            enabled = !isBusy,
            colors = ButtonDefaults.outlinedButtonColors(
              contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
              .height(52.dp)
              .testTag("reject_ride_button_${ride.id}"),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(
              imageVector = Icons.Filled.Close,
              contentDescription = strings.skipRideBtn,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(strings.skipRideBtn, fontWeight = FontWeight.SemiBold)
          }

          Button(
            onClick = onAccept,
            enabled = !isBusy,
            colors = ButtonDefaults.buttonColors(
              containerColor = RapidoYellow,
              contentColor = RapidoJetBlack,
            ),
            modifier = Modifier
              .weight(1f)
              .height(52.dp)
              .testTag("accept_ride_button_${ride.id}"),
            shape = RoundedCornerShape(14.dp),
          ) {
            Icon(
              imageVector = Icons.Filled.Check,
              contentDescription = null,
              tint = RapidoJetBlack,
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = strings.acceptRide,
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.ExtraBold,
              color = RapidoJetBlack,
            )
          }
        }
      }
    }
  }
}

fun formatDistanceText(
  driverLat: Double,
  driverLng: Double,
  pickupLat: Double,
  pickupLng: Double,
): String {
  if (pickupLat == 0.0 && pickupLng == 0.0) return "Nearby"
  if (driverLat == 0.0 && driverLng == 0.0) return "Nearby"
  if (pickupLat !in -90.0..90.0 || pickupLng !in -180.0..180.0) return "Nearby"
  val earthRadiusKm = 6371.0
  val dLat = Math.toRadians(pickupLat - driverLat)
  val dLng = Math.toRadians(pickupLng - driverLng)
  val a = sin(dLat / 2) * sin(dLat / 2) +
    cos(Math.toRadians(driverLat)) * cos(Math.toRadians(pickupLat)) *
    sin(dLng / 2) * sin(dLng / 2)
  val km = earthRadiusKm * (2 * atan2(sqrt(a), sqrt(1 - a)))
  return if (km < 1.0) {
    "${(km * 1000).toInt().coerceAtLeast(10)} m away"
  } else {
    "${"%.1f".format(km)} km away"
  }
}

@Composable
fun RideRouteDetails(
  ride: TotoRide,
  strings: AppStrings,
  distanceLabel: String? = null,
  translationState: RideTranslationState? = null,
) {
  val translatedFields = (translationState as? RideTranslationState.Success)?.fields
  val displayPassengerName = translatedFields?.passengerNameBn?.takeIf { it.isNotBlank() }
    ?: ride.passengerName.ifBlank { "Passenger" }
  val displayPickup = translatedFields?.pickupBn?.takeIf { it.isNotBlank() }
    ?: ride.pickupVillage
  val displayDestination = translatedFields?.destinationBn?.takeIf { it.isNotBlank() }
    ?: ride.destination

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (translationState is RideTranslationState.Loading) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
        Text(
          text = strings.translatingToBengaliNote,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    } else if (translationState is RideTranslationState.Error) {
      Text(
        text = "${strings.translationErrorPrefix} ${translationState.message}",
        style = MaterialTheme.typography.labelSmall,
        color = OfflineRed,
      )
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.Person,
        contentDescription = strings.passengerLabel,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp),
      )
      Spacer(Modifier.width(8.dp))
      Column {
        Text(
          text = strings.passengerLabel,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = displayPassengerName,
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.LocationOn,
        contentDescription = strings.pickupLabel,
        tint = OnlineGreen,
        modifier = Modifier.size(20.dp),
      )
      Spacer(Modifier.width(8.dp))
      Column {
        Text(
          text = strings.pickupLabel,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = displayPickup,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = Icons.Filled.Flag,
        contentDescription = strings.destinationLabel,
        tint = OfflineRed,
        modifier = Modifier.size(20.dp),
      )
      Spacer(Modifier.width(8.dp))
      Column {
        Text(
          text = strings.destinationLabel,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = displayDestination,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.SemiBold,
        )
      }
    }

    if (!distanceLabel.isNullOrBlank()) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Filled.NearMe,
          contentDescription = strings.distanceLabel,
          tint = OnlineGreen,
          modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Column {
          Text(
            text = strings.distanceLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = distanceLabel,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
          )
        }
      }
    }
  }
}

@Composable
private fun RideCommunicationSection(
  ride: TotoRide,
  messages: List<RideMessage>,
  strings: AppStrings,
  voiceNotePlayer: VoiceNotePlayer,
  voiceNoteRecorder: VoiceNoteRecorder,
  playingId: String?,
  onPlayingChanged: (String?) -> Unit,
  onSendVoice: (String, Int) -> Unit,
  spotlightRegistry: SpotlightRegistry? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var isRecording by remember(ride.id) { mutableStateOf(false) }

  val toneGenerator = remember {
    runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 85) }.getOrNull()
  }
  DisposableEffect(toneGenerator) {
    onDispose {
      runCatching { toneGenerator?.release() }
    }
  }

  fun playMicClickBeep() {
    runCatching {
      toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
    }
  }

  fun beginVoiceRecording() {
    voiceNotePlayer.stop()
    onPlayingChanged(null)
    if (voiceNoteRecorder.startRecording()) {
      isRecording = true
    } else {
      Toast.makeText(context, strings.voiceNoteMicPermissionDenied, Toast.LENGTH_SHORT).show()
    }
  }

  fun stopAndSendRecording() {
    isRecording = false
    scope.launch {
      val recorded = voiceNoteRecorder.stopAndEncodeBase64()
      if (recorded != null) {
        onSendVoice(recorded.first, recorded.second)
      }
    }
  }

  val micPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission()
  ) { granted ->
    if (granted) {
      beginVoiceRecording()
    } else {
      Toast.makeText(context, strings.voiceNoteMicPermissionDenied, Toast.LENGTH_SHORT).show()
    }
  }

  val micScale by animateFloatAsState(
    targetValue = if (isRecording) 1.12f else 1.0f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "voice_mic_scale",
  )
  val micLiftOffset by animateDpAsState(
    targetValue = if (isRecording) (-6).dp else 0.dp,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "voice_mic_lift",
  )
  val micElevation by animateDpAsState(
    targetValue = if (isRecording) 12.dp else 4.dp,
    label = "voice_mic_elevation",
  )
  val micBgColor by animateColorAsState(
    targetValue = if (isRecording) CoralRed else RapidoYellow,
    animationSpec = tween(durationMillis = 200),
    label = "voice_mic_bg_color",
  )
  val micIconTint by animateColorAsState(
    targetValue = if (isRecording) Color.White else RapidoJetBlack,
    animationSpec = tween(durationMillis = 200),
    label = "voice_mic_icon_tint",
  )

  val infiniteTransition = rememberInfiniteTransition(label = "voice_recording_pulse")
  val pulseScale by infiniteTransition.animateFloat(
    initialValue = 1.0f,
    targetValue = 1.38f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "pulse_ring_scale",
  )
  val pulseAlpha by infiniteTransition.animateFloat(
    initialValue = 0.45f,
    targetValue = 0.0f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "pulse_ring_alpha",
  )

  Column(
    modifier = Modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // 1. Separate Send SMS Button (opens phone SMS app without displaying phone number)
    OutlinedButton(
      onClick = {
        val smsBody = "Hi ${ride.passengerName}, I accepted your ride and am on the way."
        if (!MediaAndLocationUtils.launchSms(context, ride.passengerPhone, smsBody)) {
          Toast.makeText(context, strings.phoneUnavailableNote, Toast.LENGTH_SHORT).show()
        }
      },
      colors = ButtonDefaults.outlinedButtonColors(
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.primary,
      ),
      border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
      modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
        .testTag("sms_customer_button"),
      shape = RoundedCornerShape(14.dp),
    ) {
      Icon(Icons.Filled.Sms, contentDescription = strings.smsCustomerBtn, tint = MaterialTheme.colorScheme.primary)
      Spacer(Modifier.width(8.dp))
      Text(strings.smsCustomerBtn, fontWeight = FontWeight.Bold)
    }

    // 2. Separate Dedicated Large Animated Voice Message Mic Control
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(
        width = if (isRecording) 1.5.dp else 1.dp,
        color = if (isRecording) CoralRed.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
      ),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Box(
          contentAlignment = Alignment.Center,
          modifier = Modifier.size(92.dp),
        ) {
          if (isRecording) {
            Box(
              modifier = Modifier
                .size(68.dp)
                .offset(y = micLiftOffset)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(CoralRed.copy(alpha = pulseAlpha)),
            )
          }

          Surface(
            onClick = {
              playMicClickBeep()
              if (isRecording) {
                stopAndSendRecording()
              } else {
                val hasMic = ContextCompat.checkSelfPermission(
                  context,
                  Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                  beginVoiceRecording()
                } else {
                  micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
              }
            },
            shape = CircleShape,
            color = micBgColor,
            shadowElevation = micElevation,
            modifier = Modifier
              .size(68.dp)
              .offset(y = micLiftOffset)
              .scale(micScale)
              .spotlightTarget(spotlightRegistry, "active_voice_mic_btn")
              .testTag(if (isRecording) "stop_send_voice_button" else "record_voice_note_button"),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                contentDescription = if (isRecording) strings.stopAndSendVoiceBtn else strings.voiceMessageLabel,
                tint = micIconTint,
                modifier = Modifier.size(30.dp),
              )
            }
          }
        }

        Text(
          text = strings.voiceMessageLabel,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = if (isRecording) CoralRed else MaterialTheme.colorScheme.onSurface,
        )

        AnimatedVisibility(visible = isRecording) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = OfflineRedSurface,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center,
            ) {
              LiveSoundWaveBars(color = CoralRed)
              Spacer(Modifier.width(10.dp))
              Text(
                text = strings.recordingShortLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = CoralRed,
              )
            }
          }
        }

      val voiceMessages = messages.filter {
        it.type == "voice" || it.voiceBase64.isNotBlank() || it.voiceUrl.isNotBlank()
      }
      if (voiceMessages.isNotEmpty()) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          voiceMessages.takeLast(4).forEach { msg ->
            val isDriverMsg = msg.senderRole.equals("driver", ignoreCase = true)
            val msgPlayKey = "msg_${msg.id}"
            val isThisPlaying = playingId == msgPlayKey

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = if (isDriverMsg) Arrangement.End else Arrangement.Start,
            ) {
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isDriverMsg) OnlineGreenSurface else MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.widthIn(max = 260.dp),
              ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                  Text(
                    text = if (isDriverMsg) strings.youLabel else (msg.senderName.ifBlank { ride.passengerName }),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (isDriverMsg) Color(0xFF14532D) else MaterialTheme.colorScheme.primary,
                  )
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    FilledIconButton(
                      onClick = {
                        voiceNotePlayer.togglePlay(
                          url = msg.voiceUrl,
                          base64Audio = msg.voiceBase64,
                          context = context,
                          key = msgPlayKey,
                          onStateChanged = { active ->
                            onPlayingChanged(if (active) msgPlayKey else null)
                          },
                        )
                      },
                      modifier = Modifier.size(36.dp),
                    ) {
                      Icon(
                        imageVector = if (isThisPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = strings.playVoiceNote,
                        modifier = Modifier.size(18.dp),
                      )
                    }
                    Icon(
                      imageVector = Icons.Filled.GraphicEq,
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                    Text(
                      text = msg.text.ifBlank { "🎤 Voice (${msg.durationSec.coerceAtLeast(1)}s)" },
                      style = MaterialTheme.typography.bodySmall,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
              }
            }
          }
        }
      }
      }
    }
  }
}

@Composable
private fun LiveSoundWaveBars(color: Color) {
  val infiniteTransition = rememberInfiniteTransition(label = "sound_wave_bars")
  val barSpecs = remember {
    listOf(
      Pair(280, 0),
      Pair(360, 80),
      Pair(240, 140),
      Pair(340, 40),
      Pair(300, 180),
    )
  }
  Row(
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalAlignment = Alignment.CenterVertically,
    modifier = Modifier.height(24.dp),
  ) {
    barSpecs.forEachIndexed { index, (duration, delayMs) ->
      val barHeightFraction by infiniteTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
          animation = tween(
            durationMillis = duration,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing,
          ),
          repeatMode = RepeatMode.Reverse,
        ),
        label = "wave_bar_$index",
      )
      Box(
        modifier = Modifier
          .width(4.dp)
          .height((22f * barHeightFraction).dp)
          .clip(RoundedCornerShape(999.dp))
          .background(color),
      )
    }
  }
}
