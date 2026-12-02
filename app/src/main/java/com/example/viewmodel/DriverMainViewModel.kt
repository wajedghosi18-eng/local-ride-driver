package com.example.viewmodel

import android.content.Context
import android.util.Log
import android.webkit.WebView
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ai.RideBengaliTranslator
import com.example.ai.RideTranslationState
import com.example.call.VoiceCallUiState
import com.example.call.WebRtcVoiceCallManager
import com.example.data.DriverPrefs
import com.example.data.DriverRepository
import com.example.model.AppLanguage
import com.example.model.DriverAppVersion
import com.example.model.RideMessage
import com.example.model.TotoDriver
import com.example.model.TotoRide
import com.example.model.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class DriverMainViewModel(
  private val repository: DriverRepository,
  private val prefs: DriverPrefs,
  private val currentUserId: String,
  appContext: Context? = null,
) : ViewModel() {

  private val _dismissedRideKeys = MutableStateFlow<Set<String>>(emptySet())
  private val voiceCallManager: WebRtcVoiceCallManager? = appContext?.let { ctx ->
    WebRtcVoiceCallManager(
      context = ctx,
      firestoreProvider = { repository.firestoreInstance() },
      userIdProvider = { currentUserId },
    )
  }
  val voiceCallState: StateFlow<VoiceCallUiState> =
    voiceCallManager?.callState ?: MutableStateFlow(VoiceCallUiState()).asStateFlow()

  val driverProfileState: StateFlow<UiState<TotoDriver?>> =
    repository.observeDriverProfile(currentUserId)
      .map<TotoDriver?, UiState<TotoDriver?>> { UiState.Success(it) }
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing driver profile", rootError)
        emit(UiState.Error(rootError.message ?: "Failed to load driver profile"))
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading,
      )

  @OptIn(ExperimentalCoroutinesApi::class)
  val pendingRidesState: StateFlow<UiState<List<TotoRide>>> =
    driverProfileState
      .map { state ->
        val driver = (state as? UiState.Success)?.data
        if (driver != null && driver.online) {
          Triple(true, driver.lat, driver.lng)
        } else {
          Triple(false, 0.0, 0.0)
        }
      }
      .distinctUntilChanged { old, new -> old.first == new.first }
      .flatMapLatest { (isOnline, lat, lng) ->
        if (!isOnline) {
          flowOf(UiState.Success(emptyList()))
        } else {
          combine(
            repository.observePendingRides(currentUserId, lat, lng),
            _dismissedRideKeys,
          ) { rides, dismissed ->
            val filtered = rides.filter { "${it.sourceCollection}/${it.id}" !in dismissed }
            UiState.Success(filtered) as UiState<List<TotoRide>>
          }.catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
              .filterIsInstance<FirebaseFirestoreException>()
              .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing pending rides", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to observe incoming rides"))
          }
        }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading,
      )

  val myRidesState: StateFlow<UiState<List<TotoRide>>> =
    repository.observeMyRides(currentUserId)
      .map<List<TotoRide>, UiState<List<TotoRide>>> { UiState.Success(it) }
      .catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
          .filterIsInstance<FirebaseFirestoreException>()
          .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, "Error observing my rides", rootError)
        emit(UiState.Error(rootError.message ?: "Failed to load ride history"))
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = UiState.Loading,
      )

  @OptIn(ExperimentalCoroutinesApi::class)
  val activeRideState: StateFlow<TotoRide?> =
    myRidesState
      .map { state ->
        (state as? UiState.Success)?.data?.firstOrNull {
          it.status.lowercase() in setOf("accepted", "arrived", "started", "ongoing", "in_progress")
        }?.id
      }
      .distinctUntilChanged()
      .flatMapLatest { activeId ->
        if (activeId.isNullOrBlank()) {
          flowOf(null)
        } else {
          repository.observeRideById(activeId)
            .catch { emit(null) }
        }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = null,
      )

  @OptIn(ExperimentalCoroutinesApi::class)
  val activeRideMessagesState: StateFlow<List<RideMessage>> =
    activeRideState
      .map { it?.id }
      .distinctUntilChanged()
      .flatMapLatest { activeId ->
        if (activeId.isNullOrBlank()) {
          flowOf(emptyList())
        } else {
          repository.observeRideMessages(activeId)
            .catch { emit(emptyList()) }
        }
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = emptyList(),
      )

  private val _language = MutableStateFlow(prefs.getLanguage())
  val language: StateFlow<AppLanguage> = _language.asStateFlow()

  private val _updateVersionToShow = MutableStateFlow<DriverAppVersion?>(null)
  val updateVersionToShow: StateFlow<DriverAppVersion?> = _updateVersionToShow.asStateFlow()

  private val _rideTranslations = MutableStateFlow<Map<String, RideTranslationState>>(emptyMap())
  val rideTranslations: StateFlow<Map<String, RideTranslationState>> = _rideTranslations.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _feedback = MutableSharedFlow<String>()
  val feedback: SharedFlow<String> = _feedback.asSharedFlow()

  init {
    checkAppUpdate()
    observeBengaliTranslations()
    observeVoiceCallSignaling()
  }

  private fun observeVoiceCallSignaling() {
    val manager = voiceCallManager ?: return
    viewModelScope.launch {
      activeRideState.collect { ride ->
        manager.observeRideSignaling(ride)
      }
    }
    viewModelScope.launch {
      manager.callEvents.collect { msg ->
        _feedback.emit(msg)
      }
    }
  }

  private fun observeBengaliTranslations() {
    viewModelScope.launch {
      combine(
        _language,
        activeRideState,
        pendingRidesState,
      ) { lang, activeRide, pendingState ->
        if (lang != AppLanguage.BN) {
          emptyList()
        } else {
          val pendingList = (pendingState as? UiState.Success)?.data.orEmpty().take(25)
          (listOfNotNull(activeRide) + pendingList).distinctBy { RideBengaliTranslator.cacheKeyFor(it) }
        }
      }.collect { ridesToTranslate ->
        ridesToTranslate.forEach { ride ->
          ensureBengaliTranslation(ride)
        }
      }
    }
  }

  private fun ensureBengaliTranslation(ride: TotoRide) {
    val key = RideBengaliTranslator.cacheKeyFor(ride)
    val cached = RideBengaliTranslator.getCached(ride)
    if (cached != null) {
      _rideTranslations.update { it + (key to RideTranslationState.Success(cached)) }
      return
    }
    val existing = _rideTranslations.value[key]
    if (existing is RideTranslationState.Loading || existing is RideTranslationState.Success) {
      return
    }
    viewModelScope.launch {
      _rideTranslations.update { it + (key to RideTranslationState.Loading) }
      val result = RideBengaliTranslator.translateRideToBengali(ride)
      result.onSuccess { translated ->
        _rideTranslations.update { it + (key to RideTranslationState.Success(translated)) }
      }.onFailure { err ->
        _rideTranslations.update {
          it + (key to RideTranslationState.Error(err.localizedMessage ?: "Translation failed"))
        }
      }
    }
  }

  private fun checkAppUpdate() {
    viewModelScope.launch {
      val result = repository.fetchLatestAppVersion()
      result.onSuccess { remoteVersion ->
        if (remoteVersion != null &&
          remoteVersion.apkDownloadUrl.isNotBlank() &&
          prefs.shouldShowUpdatePopup(
            latestVersionCode = remoteVersion.latestVersionCode,
            currentVersionCode = BuildConfig.VERSION_CODE.toLong(),
            forceUpdate = remoteVersion.forceUpdate,
          )
        ) {
          _updateVersionToShow.value = remoteVersion
        }
      }
    }
  }

  fun dismissUpdatePopup() {
    val current = _updateVersionToShow.value ?: return
    if (!current.forceUpdate) {
      prefs.dismissUpdateFor24Hours(current.latestVersionCode)
      _updateVersionToShow.value = null
    }
  }

  fun toggleOnline(isOnline: Boolean, lat: Double, lng: Double) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.updateOnlineStatus(currentUserId, isOnline, lat, lng)
      _isBusy.value = false
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Unable to update online status")
      }
    }
  }

  fun acceptRide(ride: TotoRide, driver: TotoDriver) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.acceptRide(ride, driver)
      _isBusy.value = false
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Ride may have already been taken")
      }
    }
  }

  fun startRideWithOtp(ride: TotoRide) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.startRide(ride)
      _isBusy.value = false
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Failed to start ride")
      }
    }
  }

  fun rejectRide(ride: TotoRide) {
    _dismissedRideKeys.update { it + "${ride.sourceCollection}/${ride.id}" }
    viewModelScope.launch {
      repository.rejectRide(ride)
    }
  }

  fun updateRideStatus(ride: TotoRide, status: String) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.updateRideStatus(ride, status)
      _isBusy.value = false
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Failed to update ride status")
      }
    }
  }

  fun sendRideTextMessage(ride: TotoRide, driver: TotoDriver, text: String) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    viewModelScope.launch {
      val res = repository.sendRideTextMessage(ride.id, driver, clean)
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Failed to send message")
      }
    }
  }

  fun sendRideVoiceMessage(
    ride: TotoRide,
    driver: TotoDriver,
    voiceBase64: String,
    durationSec: Int,
  ) {
    viewModelScope.launch {
      val res = repository.sendRideVoiceMessage(ride.id, driver, voiceBase64, durationSec)
      res.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Failed to send voice note")
      }
    }
  }

  fun changeLanguage(newLanguage: AppLanguage) {
    prefs.saveLanguage(newLanguage)
    _language.value = newLanguage
    viewModelScope.launch {
      repository.updateDriverProfile(currentUserId, mapOf("language" to newLanguage.code))
    }
  }

  fun saveEditedProfile(updates: Map<String, Any>, onSuccess: () -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.updateDriverProfile(currentUserId, updates)
      _isBusy.value = false
      res.onSuccess { onSuccess() }
        .onFailure { err ->
          _feedback.emit(err.localizedMessage ?: "Failed to update profile")
        }
    }
  }

  fun deleteProfile(onDeleted: () -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.deleteDriverProfile(currentUserId)
      _isBusy.value = false
      res.onSuccess {
        prefs.clearAllOnboarding()
        onDeleted()
      }.onFailure { err ->
        _feedback.emit(err.localizedMessage ?: "Failed to delete profile")
      }
    }
  }

  fun createVoiceCallWebView(context: Context): WebView? =
    voiceCallManager?.createConfiguredWebView(context)

  fun detachVoiceCallWebView(webView: WebView) {
    voiceCallManager?.detachWebView(webView)
  }

  fun startVoiceCall(ride: TotoRide, driver: TotoDriver, displayPassengerName: String) {
    voiceCallManager?.startOutgoingCall(ride, driver, displayPassengerName)
  }

  fun answerVoiceCall() {
    voiceCallManager?.answerIncomingCall()
  }

  fun toggleVoiceCallMute() {
    voiceCallManager?.toggleMute()
  }

  fun toggleVoiceCallSpeaker() {
    voiceCallManager?.toggleSpeaker()
  }

  fun endVoiceCall() {
    voiceCallManager?.endCall(notifyRemote = true)
  }

  override fun onCleared() {
    voiceCallManager?.release()
    super.onCleared()
  }

  private companion object {
    const val TAG = "DriverMainVM"
    const val STOP_TIMEOUT_MS = 5000L
  }
}
