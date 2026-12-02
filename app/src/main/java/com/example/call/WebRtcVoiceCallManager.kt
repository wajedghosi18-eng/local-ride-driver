package com.example.call

import android.content.Context
import android.media.AudioManager
import android.util.Log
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
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.JavaAudioDeviceModule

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

  private var audioDeviceModule: JavaAudioDeviceModule? = null
  private var peerConnectionFactory: PeerConnectionFactory? = null
  private var peerConnection: PeerConnection? = null
  private var audioSource: AudioSource? = null
  private var localAudioTrack: AudioTrack? = null

  private var timerJob: Job? = null
  private var previousAudioMode: Int = AudioManager.MODE_NORMAL
  private var previousSpeakerState: Boolean = false
  private var audioRoutingConfigured: Boolean = false

  private var appliedRemoteOfferSdp: String? = null
  private var appliedRemoteAnswerSdp: String? = null
  private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
  private val seenRemoteCandidateKeys = HashSet<String>()
  private var pendingIncomingOfferSdp: String? = null

  fun observeRideSignaling(ride: TotoRide?) {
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

      // Handle incoming call initiated by passenger while driver is idle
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
    }
  }

  fun startOutgoingCall(ride: TotoRide, driver: TotoDriver, displayPassengerName: String) {
    val firestore = firestoreProvider()
    if (firestore == null) {
      _callEvents.tryEmit("Unable to connect voice call right now.")
      return
    }
    if (_callState.value.status != VoiceCallStatus.IDLE) {
      return
    }

    val rideId = ride.id.trim()
    val sessionId = VoiceCallUiState.DEFAULT_SESSION_DOC_ID
    val driverUid = userIdProvider().ifBlank { driver.userId }
    val passengerLabel = displayPassengerName.ifBlank { ride.passengerName.ifBlank { "Passenger" } }

    observedRideId = rideId
    observedPassengerName = passengerLabel
    resetPeerResources()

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

        val pc = createPeerConnection(
          onIceCandidate = { candidate ->
            publishIceCandidate(
              firestore = firestore,
              rideId = rideId,
              sessionId = sessionId,
              subcollection = SUBCOLLECTION_OFFER_CANDIDATES,
              candidate = candidate,
              senderRole = "driver",
            )
          },
          onConnected = {
            markConnectedIfActive()
          },
          onFailed = {
            scope.launch {
              _callEvents.tryEmit("Voice call connection lost")
              endCall(notifyRemote = true)
            }
          },
        )

        if (pc == null) {
          _callEvents.tryEmit("Unable to initialize audio call")
          endCall(notifyRemote = false)
          return@launch
        }

        attachSessionListeners(
          firestore = firestore,
          rideId = rideId,
          sessionId = sessionId,
          isCaller = true,
        )

        val constraints = MediaConstraints().apply {
          mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
          mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }

        pc.createOffer(
          object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
              if (sdp == null) return
              pc.setLocalDescription(
                object : SimpleSdpObserver() {
                  override fun onSetSuccess() {
                    val sessionRef = firestore
                      .collection(COLLECTION_RIDE_BOOKINGS)
                      .document(rideId)
                      .collection(SUBCOLLECTION_VOICE_CALL)
                      .document(sessionId)

                    val payload = mapOf(
                      "status" to "calling",
                      "callerId" to driverUid,
                      "callerRole" to "driver",
                      "callerName" to driver.fullName.take(100),
                      "receiverRole" to "passenger",
                      "offer" to mapOf(
                        "type" to sdp.type.canonicalForm(),
                        "sdp" to sdp.description,
                      ),
                      "answer" to FieldValue.delete(),
                      "endedBy" to FieldValue.delete(),
                      "createdAt" to FieldValue.serverTimestamp(),
                      "updatedAt" to FieldValue.serverTimestamp(),
                    )
                    sessionRef.set(payload)
                      .addOnFailureListener { err ->
                        Log.w(TAG, "Failed to write voice call offer: ${err.message}")
                      }
                  }

                  override fun onSetFailure(error: String?) {
                    Log.w(TAG, "setLocalDescription failed: $error")
                  }
                },
                sdp,
              )
            }

            override fun onCreateFailure(error: String?) {
              Log.w(TAG, "createOffer failed: $error")
              scope.launch {
                _callEvents.tryEmit("Failed to start call")
                endCall(notifyRemote = false)
              }
            }
          },
          constraints,
        )
      } catch (e: Exception) {
        Log.e(TAG, "Error starting outgoing call", e)
        _callEvents.tryEmit("Unable to start voice call")
        endCall(notifyRemote = false)
      }
    }
  }

  fun answerIncomingCall() {
    val current = _callState.value
    if (current.status != VoiceCallStatus.INCOMING) return
    val firestore = firestoreProvider() ?: return
    val offerSdp = pendingIncomingOfferSdp
    if (offerSdp.isNullOrBlank()) {
      endCall(notifyRemote = true)
      return
    }

    _callState.update { it.copy(status = VoiceCallStatus.CONNECTING) }
    configureInCallAudio()

    scope.launch {
      try {
        val pc = createPeerConnection(
          onIceCandidate = { candidate ->
            publishIceCandidate(
              firestore = firestore,
              rideId = current.rideId,
              sessionId = current.sessionDocId,
              subcollection = SUBCOLLECTION_ANSWER_CANDIDATES,
              candidate = candidate,
              senderRole = "driver",
            )
          },
          onConnected = {
            markConnectedIfActive()
          },
          onFailed = {
            scope.launch {
              _callEvents.tryEmit("Voice call connection lost")
              endCall(notifyRemote = true)
            }
          },
        )
        if (pc == null) {
          endCall(notifyRemote = true)
          return@launch
        }

        attachSessionListeners(
          firestore = firestore,
          rideId = current.rideId,
          sessionId = current.sessionDocId,
          isCaller = false,
        )

        appliedRemoteOfferSdp = offerSdp
        pc.setRemoteDescription(
          object : SimpleSdpObserver() {
            override fun onSetSuccess() {
              flushPendingCandidates()
              val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
              }
              pc.createAnswer(
                object : SimpleSdpObserver() {
                  override fun onCreateSuccess(answerSdp: SessionDescription?) {
                    if (answerSdp == null) return
                    pc.setLocalDescription(
                      object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                          val sessionRef = firestore
                            .collection(COLLECTION_RIDE_BOOKINGS)
                            .document(current.rideId)
                            .collection(SUBCOLLECTION_VOICE_CALL)
                            .document(current.sessionDocId)

                          sessionRef.update(
                            mapOf(
                              "status" to "connected",
                              "answer" to mapOf(
                                "type" to answerSdp.type.canonicalForm(),
                                "sdp" to answerSdp.description,
                              ),
                              "answeredAt" to FieldValue.serverTimestamp(),
                              "updatedAt" to FieldValue.serverTimestamp(),
                            )
                          )
                          markConnectedIfActive()
                        }
                      },
                      answerSdp,
                    )
                  }
                },
                constraints,
              )
            }

            override fun onSetFailure(error: String?) {
              Log.w(TAG, "setRemoteDescription (offer) failed: $error")
              scope.launch { endCall(notifyRemote = true) }
            }
          },
          SessionDescription(SessionDescription.Type.OFFER, offerSdp),
        )
      } catch (e: Exception) {
        Log.e(TAG, "Error answering incoming call", e)
        endCall(notifyRemote = true)
      }
    }
  }

  fun toggleMute() {
    val current = _callState.value
    if (current.status == VoiceCallStatus.IDLE) return
    val nextMuted = !current.isMuted
    runCatching { localAudioTrack?.setEnabled(!nextMuted) }
    _callState.update { it.copy(isMuted = nextMuted) }
  }

  fun toggleSpeaker() {
    val current = _callState.value
    if (current.status == VoiceCallStatus.IDLE) return
    val nextSpeaker = !current.isSpeakerOn
    runCatching {
      val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      @Suppress("DEPRECATION")
      audioManager?.isSpeakerphoneOn = nextSpeaker
    }
    _callState.update { it.copy(isSpeakerOn = nextSpeaker) }
  }

  fun endCall(notifyRemote: Boolean = true) {
    val snapshot = _callState.value
    if (notifyRemote && snapshot.rideId.isNotBlank() && snapshot.sessionDocId.isNotBlank()) {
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
    }
    resetToIdle()
  }

  fun release() {
    endCall(notifyRemote = false)
    detachSignalingListeners()
    runCatching { peerConnectionFactory?.dispose() }
    peerConnectionFactory = null
    runCatching { audioDeviceModule?.release() }
    audioDeviceModule = null
    scope.cancel()
  }

  private fun attachSessionListeners(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
    isCaller: Boolean,
  ) {
    sessionListener?.remove()
    remoteCandidatesListener?.remove()

    val sessionRef = firestore
      .collection(COLLECTION_RIDE_BOOKINGS)
      .document(rideId)
      .collection(SUBCOLLECTION_VOICE_CALL)
      .document(sessionId)

    sessionListener = sessionRef.addSnapshotListener { snap, error ->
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
          peerConnection?.setRemoteDescription(
            object : SimpleSdpObserver() {
              override fun onSetSuccess() {
                flushPendingCandidates()
                markConnectedIfActive()
              }

              override fun onSetFailure(err: String?) {
                Log.w(TAG, "setRemoteDescription (answer) failed: $err")
              }
            },
            SessionDescription(SessionDescription.Type.ANSWER, answerSdp),
          )
        } else if (status in setOf("connected", "answered", "active")) {
          markConnectedIfActive()
        }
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
        if (error != null || snap == null) return@addSnapshotListener
        for (change in snap.documentChanges) {
          if (change.type != DocumentChange.Type.ADDED) continue
          val doc = change.document
          val cData = doc.data
          val candidateStr = (cData["candidate"] as? String)?.trim().orEmpty()
          val sdpMid = (cData["sdpMid"] as? String)?.trim().orEmpty()
          val sdpMLineIndex = (cData["sdpMLineIndex"] as? Number)?.toInt() ?: 0
          if (candidateStr.isEmpty()) continue
          val dedupeKey = "$sdpMid|$sdpMLineIndex|$candidateStr"
          if (!seenRemoteCandidateKeys.add(dedupeKey)) continue

          val candidate = IceCandidate(sdpMid, sdpMLineIndex, candidateStr)
          val pc = peerConnection
          if (pc != null && pc.remoteDescription != null) {
            runCatching { pc.addIceCandidate(candidate) }
          } else {
            pendingRemoteCandidates.add(candidate)
          }
        }
      }
  }

  private fun flushPendingCandidates() {
    val pc = peerConnection ?: return
    if (pc.remoteDescription == null) return
    val copy = pendingRemoteCandidates.toList()
    pendingRemoteCandidates.clear()
    copy.forEach { candidate ->
      runCatching { pc.addIceCandidate(candidate) }
    }
  }

  private fun createPeerConnection(
    onIceCandidate: (IceCandidate) -> Unit,
    onConnected: () -> Unit,
    onFailed: () -> Unit,
  ): PeerConnection? {
    val factory = ensureFactory() ?: return null
    val iceServers = listOf(
      PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
      PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
      PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
    )
    val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
      sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
      continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
    }

    val observer = object : PeerConnection.Observer {
      override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
      override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
        when (state) {
          PeerConnection.IceConnectionState.CONNECTED,
          PeerConnection.IceConnectionState.COMPLETED -> onConnected()
          PeerConnection.IceConnectionState.FAILED,
          PeerConnection.IceConnectionState.CLOSED -> onFailed()
          else -> Unit
        }
      }

      override fun onIceConnectionReceivingChange(receiving: Boolean) {}
      override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
      override fun onIceCandidate(candidate: IceCandidate?) {
        if (candidate != null) {
          onIceCandidate(candidate)
        }
      }

      override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
      override fun onAddStream(stream: MediaStream?) {}
      override fun onRemoveStream(stream: MediaStream?) {}
      override fun onDataChannel(channel: DataChannel?) {}
      override fun onRenegotiationNeeded() {}
      override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {}
    }

    val pc = factory.createPeerConnection(rtcConfig, observer) ?: return null
    peerConnection = pc

    val source = factory.createAudioSource(MediaConstraints())
    audioSource = source
    val track = factory.createAudioTrack("ARDAMSa0", source).apply {
      setEnabled(!_callState.value.isMuted)
    }
    localAudioTrack = track
    pc.addTrack(track, listOf("ARDAMS"))

    return pc
  }

  private fun ensureFactory(): PeerConnectionFactory? {
    peerConnectionFactory?.let { return it }
    return try {
      synchronized(WebRtcVoiceCallManager::class.java) {
        if (!factoryInitialized) {
          PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
              .setEnableInternalTracer(false)
              .createInitializationOptions()
          )
          factoryInitialized = true
        }
      }
      val adm = audioDeviceModule ?: JavaAudioDeviceModule.builder(appContext)
        .setUseHardwareAcousticEchoCanceler(true)
        .setUseHardwareNoiseSuppressor(true)
        .createAudioDeviceModule()
        .also { audioDeviceModule = it }

      PeerConnectionFactory.builder()
        .setAudioDeviceModule(adm)
        .createPeerConnectionFactory()
        .also { peerConnectionFactory = it }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to create PeerConnectionFactory", e)
      null
    }
  }

  private fun publishIceCandidate(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
    subcollection: String,
    candidate: IceCandidate,
    senderRole: String,
  ) {
    firestore.collection(COLLECTION_RIDE_BOOKINGS)
      .document(rideId)
      .collection(SUBCOLLECTION_VOICE_CALL)
      .document(sessionId)
      .collection(subcollection)
      .add(
        mapOf(
          "candidate" to candidate.sdp,
          "sdpMid" to candidate.sdpMid,
          "sdpMLineIndex" to candidate.sdpMLineIndex,
          "senderRole" to senderRole,
          "createdAt" to FieldValue.serverTimestamp(),
        )
      )
      .addOnFailureListener { err ->
        Log.w(TAG, "Failed to publish ICE candidate: ${err.message}")
      }
  }

  private suspend fun clearPreviousCandidates(
    firestore: FirebaseFirestore,
    rideId: String,
    sessionId: String,
  ) {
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
  }

  private fun markConnectedIfActive() {
    scope.launch {
      val current = _callState.value
      if (current.status == VoiceCallStatus.IDLE || current.status == VoiceCallStatus.CONNECTED) return@launch
      _callState.update { it.copy(status = VoiceCallStatus.CONNECTED, elapsedSeconds = 0L) }
      startDurationTimer()
    }
  }

  private fun startDurationTimer() {
    timerJob?.cancel()
    timerJob = scope.launch {
      val startedAt = System.currentTimeMillis()
      while (isActive && _callState.value.status == VoiceCallStatus.CONNECTED) {
        val elapsed = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
        _callState.update { it.copy(elapsedSeconds = elapsed) }
        delay(1000L)
      }
    }
  }

  private fun resetToIdle() {
    timerJob?.cancel()
    timerJob = null
    sessionListener?.remove()
    sessionListener = null
    remoteCandidatesListener?.remove()
    remoteCandidatesListener = null
    resetPeerResources()
    restoreAudioRouting()
    _callState.value = VoiceCallUiState()
  }

  private fun resetPeerResources() {
    appliedRemoteOfferSdp = null
    appliedRemoteAnswerSdp = null
    pendingIncomingOfferSdp = null
    pendingRemoteCandidates.clear()
    seenRemoteCandidateKeys.clear()
    runCatching { localAudioTrack?.setEnabled(false) }
    runCatching { localAudioTrack?.dispose() }
    localAudioTrack = null
    runCatching { audioSource?.dispose() }
    audioSource = null
    runCatching { peerConnection?.close() }
    runCatching { peerConnection?.dispose() }
    peerConnection = null
  }

  private fun detachSignalingListeners() {
    collectionListener?.remove()
    collectionListener = null
    sessionListener?.remove()
    sessionListener = null
    remoteCandidatesListener?.remove()
    remoteCandidatesListener = null
  }

  @Suppress("DEPRECATION")
  private fun configureInCallAudio() {
    runCatching {
      val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
      if (!audioRoutingConfigured) {
        previousAudioMode = audioManager.mode
        previousSpeakerState = audioManager.isSpeakerphoneOn
        audioRoutingConfigured = true
      }
      audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
      audioManager.isSpeakerphoneOn = false
    }
  }

  @Suppress("DEPRECATION")
  private fun restoreAudioRouting() {
    if (!audioRoutingConfigured) return
    runCatching {
      val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
      audioManager.isSpeakerphoneOn = previousSpeakerState
      audioManager.mode = previousAudioMode
      audioRoutingConfigured = false
    }
  }

  private fun extractSdp(raw: Any?): String? {
    val map = raw as? Map<*, *> ?: return null
    return (map["sdp"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
  }

  private open class SimpleSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription?) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
  }

  companion object {
    private const val TAG = "WebRtcVoiceCall"
    private const val COLLECTION_RIDE_BOOKINGS = "ride_bookings"
    private const val SUBCOLLECTION_VOICE_CALL = "voice_call"
    private const val SUBCOLLECTION_OFFER_CANDIDATES = "offerCandidates"
    private const val SUBCOLLECTION_ANSWER_CANDIDATES = "answerCandidates"

    @Volatile
    private var factoryInitialized = false
  }
}
