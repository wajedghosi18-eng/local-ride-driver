package com.example.call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.model.TotoDriver
import com.example.model.TotoRide
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

enum class VoiceCallStatus {
  IDLE,
  CALLING,
  INCOMING,
  CONNECTING,
  CONNECTED,
}

data class VoiceCallUiState(
  val status: VoiceCallStatus = VoiceCallStatus.IDLE,
  val rideId: String = "",
  val sessionDocId: String = DEFAULT_SESSION_DOC_ID,
  val passengerName: String = "",
  val elapsedSeconds: Long = 0L,
  val isMuted: Boolean = false,
  val isSpeakerOn: Boolean = false,
  val isIncoming: Boolean = false,
) {
  companion object {
    const val DEFAULT_SESSION_DOC_ID = "session"
  }
}

class WebRtcVoiceCallManager(
  context: Context,
  private val firestoreProvider: () -> FirebaseFirestore?,
  private val userIdProvider: () -> String,
) {
  private val appContext = context.applicationContext
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private val _callState = MutableStateFlow(VoiceCallUiState())
  val callState: StateFlow<VoiceCallUiState> = _callState.asStateFlow()

  private val _callEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val callEvents: SharedFlow<String> = _callEvents.asSharedFlow()

  private var observedRideId: String? = null
  private var observedPassengerName: String = ""
  private var collectionListener: ListenerRegistration? = null
  private var sessionListener: ListenerRegistration? = null
  private var remoteCandidatesListener: ListenerRegistration? = null

  private var webView: WebView? = null
  private var isWebViewReady: Boolean = false
  private val pendingJsScripts = mutableListOf<String>()

  private var activeIsCaller: Boolean = true
  private var activeDriver: TotoDriver? = null
  private var timerJob: Job? = null
  private var previousAudioMode: Int = AudioManager.MODE_NORMAL
  private var previousSpeakerState: Boolean = false
  private var audioRoutingConfigured: Boolean = false

  private var appliedRemoteAnswerSdp: String? = null
  private val seenRemoteCandidateKeys = HashSet<String>()
  private var pendingIncomingOfferSdp: String? = null

  @SuppressLint("SetJavaScriptEnabled")
  fun createConfiguredWebView(context: Context): WebView {
    val wv = WebView(context)
    try {
      wv.setBackgroundColor(android.graphics.Color.TRANSPARENT)
      wv.settings.apply {
        javaScriptEnabled = true
        mediaPlaybackRequiresUserGesture = false
        domStorageEnabled = true
      }
      wv.addJavascriptInterface(WebRtcJsBridge(), "AndroidBridge")
      wv.webChromeClient = object : WebChromeClient() {
        override fun onPermissionRequest(request: PermissionRequest) {
          try {
            request.grant(request.resources)
          } catch (e: Exception) {
            Log.w(TAG, "WebView permission grant failed: ${e.message}")
            runCatching { request.deny() }
          }
        }

        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
          if (consoleMessage != null) {
            Log.d(TAG, "WebView JS [${consoleMessage.messageLevel()}]: ${consoleMessage.message()}")
          }
          return true
        }
      }
      wv.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView?, url: String?) {
          super.onPageFinished(view, url)
          scope.launch {
            try {
              if (webView === view) {
                isWebViewReady = true
                flushPendingScripts()
              }
            } catch (e: Exception) {
              Log.w(TAG, "Error flushing WebView scripts: ${e.message}")
            }
          }
        }
      }

      isWebViewReady = false
      webView = wv
      wv.loadDataWithBaseURL(
        "https://localride.internal/",
        WEBRTC_ENGINE_HTML,
        "text/html",
        "UTF-8",
        null,
      )
    } catch (e: Exception) {
      Log.e(TAG, "Failed to configure WebView WebRTC engine", e)
    }
    return wv
  }

  fun detachWebView(target: WebView) {
    try {
      if (webView === target) {
        webView = null
        isWebViewReady = false
      }
      target.removeJavascriptInterface("AndroidBridge")
      target.stopLoading()
      target.destroy()
    } catch (e: Exception) {
      Log.w(TAG, "Error detaching WebView: ${e.message}")
    }
  }

  fun observeRideSignaling(ride: TotoRide?) {
    try {
      val targetRideId = ride?.id?.trim().orEmpty()
      if (targetRideId.isEmpty()) {
        if (_callState.value.status != VoiceCallStatus.IDLE) {
          endCall(notifyRemote = true)
        }
        detachSignalingListeners()
        observedRideId = null
        observedPassengerName = ""
        return
      }

      observedPassengerName = ride?.passengerName?.ifBlank { "Passenger" } ?: "Passenger"
      if (observedRideId == targetRideId && collectionListener != null) {
        return
      }

      if (_callState.value.status != VoiceCallStatus.IDLE && _callState.value.rideId != targetRideId) {
        endCall(notifyRemote = true)
      }

      detachSignalingListeners()
      observedRideId = targetRideId

      val firestore = firestoreProvider() ?: return
      val voiceCallCollection = firestore
        .collection(COLLECTION_RIDE_BOOKINGS)
        .document(targetRideId)
        .collection(SUBCOLLECTION_VOICE_CALL)

      collectionListener = voiceCallCollection.addSnapshotListener { snapshot, error ->
        try {
          if (error != null) {
            Log.w(TAG, "Voice call signaling listener warning: ${error.message}")
            return@addSnapshotListener
          }
          if (snapshot == null) return@addSnapshotListener

          val currentState = _callState.value
          val activeDoc = snapshot.documents.firstOrNull { it.id == currentState.sessionDocId }
            ?: snapshot.documents.firstOrNull { it.id == VoiceCallUiState.DEFAULT_SESSION_DOC_ID }
            ?: snapshot.documents.firstOrNull()

          if (activeDoc == null || !activeDoc.exists()) {
            if (currentState.status == VoiceCallStatus.INCOMING) {
              resetToIdle()
            }
            return@addSnapshotListener
          }

          val data = activeDoc.data ?: return@addSnapshotListener
          val status = (data["status"] as? String)?.trim()?.lowercase().orEmpty()
          val callerRole = (data["callerRole"] as? String)?.trim()?.lowercase().orEmpty()
          val offerSdp = extractSdp(data["offer"]) ?: (data["offerSdp"] as? String)?.trim()

          if (currentState.status == VoiceCallStatus.IDLE &&
            callerRole == "passenger" &&
            status in setOf("calling", "ringing", "offering") &&
            !offerSdp.isNullOrBlank()
          ) {
            pendingIncomingOfferSdp = offerSdp
            _callState.value = VoiceCallUiState(
              status = VoiceCallStatus.INCOMING,
              rideId = targetRideId,
              sessionDocId = activeDoc.id,
              passengerName = observedPassengerName,
              isIncoming = true,
            )
            return@addSnapshotListener
          }

          if (currentState.status == VoiceCallStatus.INCOMING &&
            status in setOf("ended", "rejected", "declined", "cancelled")
          ) {
            resetToIdle()
          }
        } catch (e: Exception) {
          Log.w(TAG, "Error handling voice_call collection snapshot: ${e.message}")
        }
      }
    } catch (e: Exception) {
      Log.e(TAG, "observeRideSignaling failed safely", e)
    }
  }

  fun startOutgoingCall(ride: TotoRide, driver: TotoDriver, displayPassengerName: String) {
    try {
      val firestore = firestoreProvider()
      if (firestore == null) {
        _callEvents.tryEmit("Unable to connect voice call right now.")
        return
      }
      if (_callState.value.status != VoiceCallStatus.IDLE) {
        return
      }

      val rideId = ride.id.trim()
      if (rideId.isEmpty()) {
        _callEvents.tryEmit("Ride details unavailable for call.")
        return
      }

      val sessionId = VoiceCallUiState.DEFAULT_SESSION_DOC_ID
      val passengerLabel = displayPassengerName.ifBlank { ride.passengerName.ifBlank { "Passenger" } }

      observedRideId = rideId
      observedPassengerName = passengerLabel
      activeIsCaller = true
      activeDriver = driver
      appliedRemoteAnswerSdp = null
      seenRemoteCandidateKeys.clear()
      pendingJsScripts.clear()

      _callState.value = VoiceCallUiState(
        status = VoiceCallStatus.CALLING,
        rideId = rideId,
        sessionDocId = sessionId,
        passengerName = passengerLabel,
        elapsedSeconds = 0L,
        isMuted = false,
        isSpeakerOn = false,
        isIncoming = false,
      )

      configureInCallAudio()

      scope.launch {
        try {
          clearPreviousCandidates(firestore, rideId, sessionId)
          attachSessionListeners(
            firestore = firestore,
            rideId = rideId,
            sessionId = sessionId,
            isCaller = true,
          )
          evalWebRtcJs("window.localRideWebRtc && window.localRideWebRtc.startCall(false);")
        } catch (e: Exception) {
          Log.e(TAG, "Error starting outgoing WebView WebRTC call", e)
          _callEvents.tryEmit("Unable to start voice call")
          endCall(notifyRemote = false)
        }
      }
    } catch (e: Exception) {
      Log.e(TAG, "startOutgoingCall failed safely", e)
      _callEvents.tryEmit("Unable to start voice call")
      endCall(notifyRemote = false)
    }
  }

  fun answerIncomingCall() {
    try {
      val current = _callState.value
      if (current.status != VoiceCallStatus.INCOMING) return
      val firestore = firestoreProvider() ?: return
      val offerSdp = pendingIncomingOfferSdp
      if (offerSdp.isNullOrBlank()) {
        endCall(notifyRemote = true)
        return
      }

      activeIsCaller = false
      appliedRemoteAnswerSdp = null
      seenRemoteCandidateKeys.clear()
      pendingJsScripts.clear()

      _callState.update { it.copy(status = VoiceCallStatus.CONNECTING) }
      configureInCallAudio()

      scope.launch {
        try {
          attachSessionListeners(
            firestore = firestore,
            rideId = current.rideId,
            sessionId = current.sessionDocId,
            isCaller = false,
          )
          val quotedOffer = JSONObject.quote(offerSdp)
          evalWebRtcJs("window.localRideWebRtc && window.localRideWebRtc.acceptIncomingOffer($quotedOffer, false);")
        } catch (e: Exception) {
          Log.e(TAG, "Error answering incoming call", e)
          endCall(notifyRemote = true)
        }
      }
    } catch (e: Exception) {
      Log.e(TAG, "answerIncomingCall failed safely", e)
      endCall(notifyRemote = true)
    }
  }

  fun toggleMute() {
    try {
      val current = _callState.value
      if (current.status == VoiceCallStatus.IDLE) return
      val nextMuted = !current.isMuted
      _callState.update { it.copy(isMuted = nextMuted) }
      evalWebRtcJs("window.localRideWebRtc && window.localRideWebRtc.setMuted($nextMuted);")
    } catch (e: Exception) {
      Log.w(TAG, "toggleMute failed safely: ${e.message}")
    }
  }

  @Suppress("DEPRECATION")
  fun toggleSpeaker() {
    try {
      val current = _callState.value
      if (current.status == VoiceCallStatus.IDLE) return
      val nextSpeaker = !current.isSpeakerOn
      try {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
          audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
          audioManager.isSpeakerphoneOn = nextSpeaker
        }
      } catch (e: Exception) {
        Log.w(TAG, "AudioManager speakerphone toggle warning: ${e.message}")
      }
      _callState.update { it.copy(isSpeakerOn = nextSpeaker) }
    } catch (e: Exception) {
      Log.w(TAG, "toggleSpeaker failed safely: ${e.message}")
    }
  }

  fun endCall(notifyRemote: Boolean = true) {
    try {
      val snapshot = _callState.value
      if (notifyRemote && snapshot.rideId.isNotBlank() && snapshot.sessionDocId.isNotBlank()) {
        try {
          val firestore = firestoreProvider()
          val endStatus = if (snapshot.status == VoiceCallStatus.INCOMING) "rejected" else "ended"
          firestore?.collection(COLLECTION_RIDE_BOOKINGS)
            ?.document(snapshot.rideId)
            ?.collection(SUBCOLLECTION_VOICE_CALL)
            ?.document(snapshot.sessionDocId)
            ?.update(
              mapOf(
                "status" to endStatus,
                "endedBy" to "driver",
                "endedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
              )
            )
        } catch (e: Exception) {
          Log.w(TAG, "Failed updating call end status: ${e.message}")
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "endCall outer warning: ${e.message}")
    } finally {
      resetToIdle()
    }
  }

  fun release() {
    try {
      endCall(notifyRemote = false)
      detachSignalingListeners()
      webView?.let { wv ->
        runCatching { wv.removeJavascriptInterface("AndroidBridge") }
        runCatching { wv.stopLoading() }
        runCatching { wv.destroy() }
      }
      webView = null
      isWebViewReady = false
    } catch (e: Exception) {
      Log.w(TAG, "release failed safely: ${e.message}")
    } finally {
      scope.cancel()
    }
  }

  private fun evalWebRtcJs(script: String) {
    try {
      val wv = webView
      if (wv != null && isWebViewReady) {
        wv.evaluateJavascript(script, null)
      } else {
        pendingJsScripts.add(script)
      }
    } catch (e: Exception) {
      Log.w(TAG, "evaluateJavascript failed safely: ${e.message}")
    }
  }

  private fun flushPendingScripts() {
    try {
      val wv = webView ?: return
      if (!isWebViewReady || pendingJsScripts.isEmpty()) return
      val queue = pendingJsScripts.toList()
      pendingJsScripts.clear()
      queue.forEach { script ->
        runCatching { wv.evaluateJavascript(script, null) }
      }
    } catch (e: Exception) {
      Log.w(TAG, "flushPendingScripts warning: ${e.message}")
    }
  }

  private fun attachSessionListeners(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
    isCaller: Boolean,
  ) {
    try {
      sessionListener?.remove()
      remoteCandidatesListener?.remove()

      val sessionRef = firestore
        .collection(COLLECTION_RIDE_BOOKINGS)
        .document(rideId)
        .collection(SUBCOLLECTION_VOICE_CALL)
        .document(sessionId)

      sessionListener = sessionRef.addSnapshotListener { snap, error ->
        try {
          if (error != null) {
            Log.w(TAG, "Session listener warning: ${error.message}")
            return@addSnapshotListener
          }
          if (snap == null || !snap.exists()) return@addSnapshotListener
          val data = snap.data ?: return@addSnapshotListener
          val status = (data["status"] as? String)?.trim()?.lowercase().orEmpty()

          if (status in setOf("ended", "rejected", "declined", "cancelled")) {
            if (_callState.value.status != VoiceCallStatus.IDLE) {
              if (status in setOf("rejected", "declined")) {
                _callEvents.tryEmit("Call declined by passenger")
              }
              resetToIdle()
            }
            return@addSnapshotListener
          }

          if (isCaller) {
            val answerSdp = extractSdp(data["answer"]) ?: (data["answerSdp"] as? String)?.trim()
            if (!answerSdp.isNullOrBlank() && appliedRemoteAnswerSdp != answerSdp) {
              appliedRemoteAnswerSdp = answerSdp
              val quotedAnswer = JSONObject.quote(answerSdp)
              evalWebRtcJs("window.localRideWebRtc && window.localRideWebRtc.setRemoteAnswer('answer', $quotedAnswer);")
              markConnectedIfActive()
            } else if (status in setOf("connected", "answered", "active")) {
              markConnectedIfActive()
            }
          }
        } catch (e: Exception) {
          Log.w(TAG, "Session snapshot handling error: ${e.message}")
        }
      }

      val remoteCandidatesSubcollection = if (isCaller) {
        SUBCOLLECTION_ANSWER_CANDIDATES
      } else {
        SUBCOLLECTION_OFFER_CANDIDATES
      }

      remoteCandidatesListener = sessionRef
        .collection(remoteCandidatesSubcollection)
        .addSnapshotListener { snap, error ->
          try {
            if (error != null || snap == null) return@addSnapshotListener
            for (change in snap.documentChanges) {
              if (change.type != DocumentChange.Type.ADDED) continue
              val cData = change.document.data
              val candidateStr = (cData["candidate"] as? String)?.trim().orEmpty()
              val sdpMid = (cData["sdpMid"] as? String)?.trim().orEmpty()
              val sdpMLineIndex = (cData["sdpMLineIndex"] as? Number)?.toInt() ?: 0
              if (candidateStr.isEmpty()) continue
              val dedupeKey = "$sdpMid|$sdpMLineIndex|$candidateStr"
              if (!seenRemoteCandidateKeys.add(dedupeKey)) continue

              val qCand = JSONObject.quote(candidateStr)
              val qMid = JSONObject.quote(sdpMid)
              evalWebRtcJs(
                "window.localRideWebRtc && window.localRideWebRtc.addRemoteIceCandidate($qCand, $qMid, $sdpMLineIndex);"
              )
            }
          } catch (e: Exception) {
            Log.w(TAG, "Remote ICE listener warning: ${e.message}")
          }
        }
    } catch (e: Exception) {
      Log.w(TAG, "attachSessionListeners warning: ${e.message}")
    }
  }

  private fun publishIceCandidate(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
    subcollection: String,
    candidate: String,
    sdpMid: String,
    sdpMLineIndex: Int,
    senderRole: String,
  ) {
    try {
      firestore.collection(COLLECTION_RIDE_BOOKINGS)
        .document(rideId)
        .collection(SUBCOLLECTION_VOICE_CALL)
        .document(sessionId)
        .collection(subcollection)
        .add(
          mapOf(
            "candidate" to candidate,
            "sdpMid" to sdpMid,
            "sdpMLineIndex" to sdpMLineIndex,
            "senderRole" to senderRole,
            "createdAt" to FieldValue.serverTimestamp(),
          )
        )
        .addOnFailureListener { err ->
          Log.w(TAG, "Failed to publish ICE candidate: ${err.message}")
        }
    } catch (e: Exception) {
      Log.w(TAG, "publishIceCandidate failed safely: ${e.message}")
    }
  }

  private suspend fun clearPreviousCandidates(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
  ) {
    try {
      val sessionRef = firestore.collection(COLLECTION_RIDE_BOOKINGS)
        .document(rideId)
        .collection(SUBCOLLECTION_VOICE_CALL)
        .document(sessionId)

      listOf(SUBCOLLECTION_OFFER_CANDIDATES, SUBCOLLECTION_ANSWER_CANDIDATES).forEach { sub ->
        runCatching {
          val docs = sessionRef.collection(sub).get().await().documents
          docs.forEach { it.reference.delete() }
        }
      }
    } catch (e: Exception) {
      Log.w(TAG, "clearPreviousCandidates warning: ${e.message}")
    }
  }

  private fun markConnectedIfActive() {
    try {
      val current = _callState.value
      if (current.status == VoiceCallStatus.IDLE || current.status == VoiceCallStatus.CONNECTED) return
      _callState.update { it.copy(status = VoiceCallStatus.CONNECTED, elapsedSeconds = 0L) }
      startDurationTimer()
    } catch (e: Exception) {
      Log.w(TAG, "markConnectedIfActive warning: ${e.message}")
    }
  }

  private fun startDurationTimer() {
    timerJob?.cancel()
    timerJob = scope.launch {
      try {
        val startedAt = System.currentTimeMillis()
        while (isActive && _callState.value.status == VoiceCallStatus.CONNECTED) {
          val elapsed = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
          _callState.update { it.copy(elapsedSeconds = elapsed) }
          delay(1000L)
        }
      } catch (e: Exception) {
        Log.w(TAG, "Timer warning: ${e.message}")
      }
    }
  }

  private fun resetToIdle() {
    try {
      timerJob?.cancel()
      timerJob = null
      sessionListener?.remove()
      sessionListener = null
      remoteCandidatesListener?.remove()
      remoteCandidatesListener = null
      pendingJsScripts.clear()
      appliedRemoteAnswerSdp = null
      pendingIncomingOfferSdp = null
      seenRemoteCandidateKeys.clear()
      evalWebRtcJs("window.localRideWebRtc && window.localRideWebRtc.endWebRtc();")
      restoreAudioRouting()
      _callState.value = VoiceCallUiState()
    } catch (e: Exception) {
      Log.w(TAG, "resetToIdle warning: ${e.message}")
      _callState.value = VoiceCallUiState()
    }
  }

  private fun detachSignalingListeners() {
    runCatching { collectionListener?.remove() }
    collectionListener = null
    runCatching { sessionListener?.remove() }
    sessionListener = null
    runCatching { remoteCandidatesListener?.remove() }
    remoteCandidatesListener = null
  }

  @Suppress("DEPRECATION")
  private fun configureInCallAudio() {
    try {
      val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
      if (!audioRoutingConfigured) {
        previousAudioMode = audioManager.mode
        previousSpeakerState = audioManager.isSpeakerphoneOn
        audioRoutingConfigured = true
      }
      audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
      audioManager.isSpeakerphoneOn = false
    } catch (e: Exception) {
      Log.w(TAG, "configureInCallAudio failed safely: ${e.message}")
    }
  }

  @Suppress("DEPRECATION")
  private fun restoreAudioRouting() {
    if (!audioRoutingConfigured) return
    try {
      val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
      audioManager.isSpeakerphoneOn = previousSpeakerState
      audioManager.mode = previousAudioMode
      audioRoutingConfigured = false
    } catch (e: Exception) {
      Log.w(TAG, "restoreAudioRouting failed safely: ${e.message}")
      audioRoutingConfigured = false
    }
  }

  private fun extractSdp(raw: Any?): String? {
    val map = raw as? Map<*, *> ?: return null
    return (map["sdp"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
  }

  private inner class WebRtcJsBridge {
    @JavascriptInterface
    fun onOfferCreated(sdpType: String?, sdp: String?) {
      try {
        val offerSdp = sdp?.trim().orEmpty()
        if (offerSdp.isEmpty()) return
        scope.launch {
          try {
            val state = _callState.value
            if (state.status == VoiceCallStatus.IDLE || state.rideId.isBlank()) return@launch
            val firestore = firestoreProvider() ?: return@launch
            val driver = activeDriver
            val driverUid = userIdProvider().ifBlank { driver?.userId.orEmpty() }
            val sessionRef = firestore
              .collection(COLLECTION_RIDE_BOOKINGS)
              .document(state.rideId)
              .collection(SUBCOLLECTION_VOICE_CALL)
              .document(state.sessionDocId)

            val payload = mapOf(
              "status" to "calling",
              "callerId" to driverUid,
              "callerRole" to "driver",
              "callerName" to (driver?.fullName?.take(100) ?: "Driver"),
              "receiverRole" to "passenger",
              "offer" to mapOf(
                "type" to (sdpType?.ifBlank { "offer" } ?: "offer"),
                "sdp" to offerSdp,
              ),
              "answer" to FieldValue.delete(),
              "endedBy" to FieldValue.delete(),
              "createdAt" to FieldValue.serverTimestamp(),
              "updatedAt" to FieldValue.serverTimestamp(),
            )
            sessionRef.set(payload)
              .addOnFailureListener { err ->
                Log.w(TAG, "Failed writing WebRTC offer to Firestore: ${err.message}")
              }
          } catch (e: Exception) {
            Log.e(TAG, "Error handling onOfferCreated", e)
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "onOfferCreated bridge exception", e)
      }
    }

    @JavascriptInterface
    fun onAnswerCreated(sdpType: String?, sdp: String?) {
      try {
        val answerSdp = sdp?.trim().orEmpty()
        if (answerSdp.isEmpty()) return
        scope.launch {
          try {
            val state = _callState.value
            if (state.status == VoiceCallStatus.IDLE || state.rideId.isBlank()) return@launch
            val firestore = firestoreProvider() ?: return@launch
            val sessionRef = firestore
              .collection(COLLECTION_RIDE_BOOKINGS)
              .document(state.rideId)
              .collection(SUBCOLLECTION_VOICE_CALL)
              .document(state.sessionDocId)

            sessionRef.update(
              mapOf(
                "status" to "connected",
                "answer" to mapOf(
                  "type" to (sdpType?.ifBlank { "answer" } ?: "answer"),
                  "sdp" to answerSdp,
                ),
                "answeredAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
              )
            ).addOnFailureListener { err ->
              Log.w(TAG, "Failed writing WebRTC answer to Firestore: ${err.message}")
            }
            markConnectedIfActive()
          } catch (e: Exception) {
            Log.e(TAG, "Error handling onAnswerCreated", e)
          }
        }
      } catch (e: Exception) {
        Log.e(TAG, "onAnswerCreated bridge exception", e)
      }
    }

    @JavascriptInterface
    fun onLocalIceCandidate(candidate: String?, sdpMid: String?, sdpMLineIndex: Int) {
      try {
        val candStr = candidate?.trim().orEmpty()
        if (candStr.isEmpty()) return
        scope.launch {
          try {
            val state = _callState.value
            if (state.status == VoiceCallStatus.IDLE || state.rideId.isBlank()) return@launch
            val firestore = firestoreProvider() ?: return@launch
            val subcollection = if (activeIsCaller) {
              SUBCOLLECTION_OFFER_CANDIDATES
            } else {
              SUBCOLLECTION_ANSWER_CANDIDATES
            }
            publishIceCandidate(
              firestore = firestore,
              rideId = state.rideId,
              sessionId = state.sessionDocId,
              subcollection = subcollection,
              candidate = candStr,
              sdpMid = sdpMid.orEmpty(),
              sdpMLineIndex = sdpMLineIndex,
              senderRole = "driver",
            )
          } catch (e: Exception) {
            Log.w(TAG, "Error handling onLocalIceCandidate: ${e.message}")
          }
        }
      } catch (e: Exception) {
        Log.w(TAG, "onLocalIceCandidate bridge exception: ${e.message}")
      }
    }

    @JavascriptInterface
    fun onIceStateChanged(state: String?) {
      try {
        val normalized = state?.trim()?.lowercase().orEmpty()
        scope.launch {
          try {
            when (normalized) {
              "connected", "completed" -> markConnectedIfActive()
              "failed", "closed" -> {
                if (_callState.value.status == VoiceCallStatus.CONNECTED ||
                  _callState.value.status == VoiceCallStatus.CONNECTING
                ) {
                  _callEvents.tryEmit("Voice call disconnected")
                  endCall(notifyRemote = true)
                }
              }
            }
          } catch (e: Exception) {
            Log.w(TAG, "Error handling ICE state change: ${e.message}")
          }
        }
      } catch (e: Exception) {
        Log.w(TAG, "onIceStateChanged bridge exception: ${e.message}")
      }
    }

    @JavascriptInterface
    fun onCallError(message: String?) {
      try {
        Log.w(TAG, "WebView WebRTC reported error: $message")
        scope.launch {
          try {
            if (_callState.value.status != VoiceCallStatus.IDLE) {
              _callEvents.tryEmit("Voice call unavailable on this device")
              endCall(notifyRemote = true)
            }
          } catch (e: Exception) {
            Log.w(TAG, "Error handling onCallError cleanup: ${e.message}")
          }
        }
      } catch (e: Exception) {
        Log.w(TAG, "onCallError bridge exception: ${e.message}")
      }
    }
  }

  companion object {
    private const val TAG = "WebRtcVoiceCall"
    private const val COLLECTION_RIDE_BOOKINGS = "ride_bookings"
    private const val SUBCOLLECTION_VOICE_CALL = "voice_call"
    private const val SUBCOLLECTION_OFFER_CANDIDATES = "offerCandidates"
    private const val SUBCOLLECTION_ANSWER_CANDIDATES = "answerCandidates"

    private const val WEBRTC_ENGINE_HTML = """
<!DOCTYPE html>
<html>
<head><meta charset="utf-8" /></head>
<body>
<audio id="remoteAudio" autoplay playsinline></audio>
<script>
(function() {
  const rtcConfig = {
    iceServers: [
      { urls: 'stun:stun.l.google.com:19302' },
      { urls: 'stun:stun1.l.google.com:19302' },
      { urls: 'stun:stun2.l.google.com:19302' }
    ]
  };
  let pc = null;
  let localStream = null;
  let pendingIce = [];
  const remoteAudio = document.getElementById('remoteAudio');

  function safeErr(err) {
    try {
      const msg = (err && err.message) ? err.message : String(err || 'Unknown WebRTC error');
      if (window.AndroidBridge) {
        window.AndroidBridge.onCallError(msg);
      }
    } catch (_) {}
  }

  function cleanupPeer() {
    try {
      if (pc) {
        pc.onicecandidate = null;
        pc.ontrack = null;
        pc.oniceconnectionstatechange = null;
        pc.onconnectionstatechange = null;
        pc.close();
      }
    } catch (_) {}
    pc = null;
    try {
      if (localStream) {
        localStream.getTracks().forEach(t => {
          try { t.stop(); } catch (_) {}
        });
      }
    } catch (_) {}
    localStream = null;
    pendingIce = [];
    try {
      if (remoteAudio) {
        remoteAudio.srcObject = null;
      }
    } catch (_) {}
  }

  function setupPeerConnection() {
    const conn = new RTCPeerConnection(rtcConfig);
    conn.onicecandidate = (event) => {
      try {
        if (event && event.candidate && window.AndroidBridge) {
          window.AndroidBridge.onLocalIceCandidate(
            event.candidate.candidate || '',
            event.candidate.sdpMid || '',
            event.candidate.sdpMLineIndex || 0
          );
        }
      } catch (_) {}
    };
    conn.ontrack = (event) => {
      try {
        if (remoteAudio) {
          const stream = (event.streams && event.streams[0])
            ? event.streams[0]
            : new MediaStream([event.track]);
          remoteAudio.srcObject = stream;
          const p = remoteAudio.play();
          if (p && typeof p.catch === 'function') p.catch(() => {});
        }
      } catch (_) {}
    };
    conn.oniceconnectionstatechange = () => {
      try {
        if (window.AndroidBridge && conn) {
          window.AndroidBridge.onIceStateChanged(conn.iceConnectionState || '');
        }
      } catch (_) {}
    };
    conn.onconnectionstatechange = () => {
      try {
        if (window.AndroidBridge && conn) {
          window.AndroidBridge.onIceStateChanged(conn.connectionState || '');
        }
      } catch (_) {}
    };
    return conn;
  }

  async function flushIce() {
    if (!pc || !pc.remoteDescription) return;
    const queue = pendingIce.slice();
    pendingIce = [];
    for (const item of queue) {
      try {
        await pc.addIceCandidate(new RTCIceCandidate(item));
      } catch (_) {}
    }
  }

  async function acquireMic(muted) {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
      throw new Error('getUserMedia unavailable');
    }
    const stream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      },
      video: false
    });
    stream.getAudioTracks().forEach(t => { t.enabled = !muted; });
    return stream;
  }

  window.localRideWebRtc = {
    startCall: async function(muted) {
      try {
        cleanupPeer();
        localStream = await acquireMic(!!muted);
        pc = setupPeerConnection();
        localStream.getAudioTracks().forEach(track => pc.addTrack(track, localStream));
        const offer = await pc.createOffer({
          offerToReceiveAudio: true,
          offerToReceiveVideo: false
        });
        await pc.setLocalDescription(offer);
        if (window.AndroidBridge) {
          window.AndroidBridge.onOfferCreated(offer.type || 'offer', offer.sdp || '');
        }
      } catch (err) {
        cleanupPeer();
        safeErr(err);
      }
    },
    acceptIncomingOffer: async function(offerSdp, muted) {
      try {
        cleanupPeer();
        localStream = await acquireMic(!!muted);
        pc = setupPeerConnection();
        localStream.getAudioTracks().forEach(track => pc.addTrack(track, localStream));
        await pc.setRemoteDescription(new RTCSessionDescription({ type: 'offer', sdp: offerSdp }));
        await flushIce();
        const answer = await pc.createAnswer();
        await pc.setLocalDescription(answer);
        if (window.AndroidBridge) {
          window.AndroidBridge.onAnswerCreated(answer.type || 'answer', answer.sdp || '');
        }
      } catch (err) {
        cleanupPeer();
        safeErr(err);
      }
    },
    setRemoteAnswer: async function(sdpType, sdpText) {
      try {
        if (!pc) return;
        await pc.setRemoteDescription(new RTCSessionDescription({
          type: sdpType || 'answer',
          sdp: sdpText
        }));
        await flushIce();
      } catch (err) {
        safeErr(err);
      }
    },
    addRemoteIceCandidate: async function(candidateStr, sdpMid, sdpMLineIndex) {
      try {
        const cand = {
          candidate: candidateStr,
          sdpMid: sdpMid || '',
          sdpMLineIndex: Number(sdpMLineIndex || 0)
        };
        if (pc && pc.remoteDescription) {
          await pc.addIceCandidate(new RTCIceCandidate(cand));
        } else {
          pendingIce.push(cand);
        }
      } catch (_) {}
    },
    setMuted: function(muted) {
      try {
        if (localStream) {
          localStream.getAudioTracks().forEach(t => { t.enabled = !muted; });
        }
      } catch (_) {}
    },
    endWebRtc: function() {
      cleanupPeer();
    }
  };
})();
</script>
</body>
</html>
"""
  }
}
