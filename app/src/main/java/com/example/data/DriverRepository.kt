package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.auth.GoogleAuthHelper
import com.example.model.DriverAppVersion
import com.example.model.RideMessage
import com.example.model.TotoDriver
import com.example.model.TotoRide
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.GeoPoint
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DriverRepository(
  private val db: FirebaseFirestore?,
  private val auth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull(),
  private val fallbackUserId: String? = null,
  private val appContext: Context? = null,
) {
  constructor(context: Context) : this(
    db = safeFirestore(context),
    auth = safeAuth(context),
    appContext = context.applicationContext,
  )

  fun firestoreInstance(): FirebaseFirestore? =
    db ?: appContext?.let { safeFirestore(it) }

  private fun requireDb(): FirebaseFirestore =
    firestoreInstance()
      ?: throw IllegalStateException(
        lastInitError?.let { "Firebase Firestore is not initialized ($it)." }
          ?: "Firebase Firestore is not initialized."
      )

  private fun requireUserId(): String =
    auth?.currentUser?.uid
      ?: fallbackUserId?.takeIf { it.isNotBlank() }
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

  suspend fun getDriverProfile(uid: String): Result<TotoDriver?> {
    val path = "$COLLECTION_DRIVERS/$uid"
    return try {
      val firestore = requireDb()
      val currentUid = requireUserId()
      check(currentUid == uid) { "Signed-in user changed; refusing cross-user read." }
      val snap = firestore.collection(COLLECTION_DRIVERS).document(uid).get().await()
      if (!snap.exists()) {
        Result.success(null)
      } else {
        Result.success(
          snap.toObject(TotoDriver::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        )
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, path)
      Result.failure(e)
    }
  }

  suspend fun findDriverProfileByEmailOrUid(uid: String, email: String): Result<TotoDriver?> {
    val path = "$COLLECTION_DRIVERS/$uid"
    return try {
      val firestore = requireDb()
      if (uid.isNotBlank()) {
        val snap = runCatching {
          firestore.collection(COLLECTION_DRIVERS).document(uid).get().await()
        }.getOrNull()
        if (snap != null && snap.exists()) {
          return Result.success(
            snap.toObject(TotoDriver::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          )
        }
      }
      val trimmedEmail = email.trim()
      if (trimmedEmail.isNotBlank()) {
        val query = runCatching {
          firestore.collection(COLLECTION_DRIVERS)
            .whereEqualTo("email", trimmedEmail)
            .limit(1)
            .get()
            .await()
        }.getOrNull()
        val firstDoc = query?.documents?.firstOrNull()
        if (firstDoc != null && firstDoc.exists()) {
          return Result.success(
            firstDoc.toObject(TotoDriver::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          )
        }
        val lowerEmail = trimmedEmail.lowercase()
        if (lowerEmail != trimmedEmail) {
          val lowerQuery = runCatching {
            firestore.collection(COLLECTION_DRIVERS)
              .whereEqualTo("email", lowerEmail)
              .limit(1)
              .get()
              .await()
          }.getOrNull()
          val lowerDoc = lowerQuery?.documents?.firstOrNull()
          if (lowerDoc != null && lowerDoc.exists()) {
            return Result.success(
              lowerDoc.toObject(TotoDriver::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            )
          }
        }
      }
      Result.success(null)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, path)
      Result.failure(e)
    }
  }

  fun observeDriverProfile(uid: String): Flow<TotoDriver?> = flow {
    val firestore = requireDb()
    val currentUid = requireUserId()
    check(currentUid == uid) { "Signed-in user changed; refusing cross-user stream." }
    val path = "$COLLECTION_DRIVERS/$uid"
    emitAll(
      firestore.collection(COLLECTION_DRIVERS)
        .document(uid)
        .snapshots()
        .map { snap ->
          if (snap.exists()) {
            snap.toObject(TotoDriver::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
          } else {
            null
          }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.GET, path)
          }
          throw error
        }
    )
  }

  suspend fun saveDriverProfile(driver: TotoDriver): Result<Unit> {
    var path = COLLECTION_DRIVERS
    return try {
      val firestore = requireDb()
      val uid = driver.userId.takeIf { auth?.currentUser?.uid == null && it.isNotBlank() } ?: requireUserId()
      path = "$COLLECTION_DRIVERS/$uid"
      require(driver.fullName.trim().length in 2..100) { "Full name must be 2..100 chars" }
      require(driver.mobileNumber.trim().length in 10..15) { "Mobile must be 10..15 chars" }
      require(driver.district.trim().length in 2..80) { "District must be 2..80 chars" }
      require(driver.village.trim().length in 1..120) { "Village must be 1..120 chars" }

      val payload = driver.copy(
        fullName = driver.fullName.trim(),
        mobileNumber = driver.mobileNumber.trim(),
        district = driver.district.trim(),
        village = driver.village.trim(),
        vehicleNumber = driver.vehicleNumber.trim(),
        emergencyContact = driver.emergencyContact.trim(),
      ).toCreateMap(uid)

      firestore.collection(COLLECTION_DRIVERS).document(uid).set(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun updateOnlineStatus(
    uid: String,
    isOnline: Boolean,
    lat: Double,
    lng: Double,
  ): Result<Unit> {
    val path = "$COLLECTION_DRIVERS/$uid"
    return try {
      val firestore = requireDb()
      val currentUid = requireUserId()
      check(currentUid == uid) { "Signed-in user changed; refusing cross-user write." }
      firestore.collection(COLLECTION_DRIVERS)
        .document(uid)
        .update(
          mapOf(
            "isOnline" to isOnline,
            "lat" to lat.coerceIn(-90.0, 90.0),
            "lng" to lng.coerceIn(-180.0, 180.0),
            "updatedAt" to FieldValue.serverTimestamp(),
          )
        )
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun updateDriverProfile(
    uid: String,
    updates: Map<String, Any>,
  ): Result<Unit> {
    val path = "$COLLECTION_DRIVERS/$uid"
    return try {
      val firestore = requireDb()
      val currentUid = requireUserId()
      check(currentUid == uid) { "Signed-in user changed; refusing cross-user write." }
      val payload = updates.toMutableMap().apply {
        put("updatedAt", FieldValue.serverTimestamp())
      }
      firestore.collection(COLLECTION_DRIVERS).document(uid).update(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun deleteDriverProfile(uid: String): Result<Unit> {
    val path = "$COLLECTION_DRIVERS/$uid"
    return try {
      val firestore = requireDb()
      val currentUid = requireUserId()
      check(currentUid == uid) { "Signed-in user changed; refusing cross-user delete." }
      firestore.collection(COLLECTION_DRIVERS).document(uid).delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, path)
      Result.failure(e)
    }
  }

  fun observePendingRides(
    uid: String,
    driverLat: Double = 0.0,
    driverLng: Double = 0.0,
  ): Flow<List<TotoRide>> = callbackFlow {
    val firestore = requireDb()
    val currentUid = requireUserId()
    check(currentUid == uid) { "Signed-in user changed; refusing ride query." }

    val registration = firestore.collection(COLLECTION_RIDE_BOOKINGS)
      .addSnapshotListener { snapshot, error ->
        if (error != null) {
          Log.w(TAG, "Listener warning on $COLLECTION_RIDE_BOOKINGS: ${error.message}")
          handleFirestoreError(error, OperationType.LIST, COLLECTION_RIDE_BOOKINGS)
          trySend(emptyList())
          return@addSnapshotListener
        }
        if (snapshot == null) return@addSnapshotListener

        val matchingRides = snapshot.documents.mapNotNull { doc ->
          parseIncomingRideIfEligible(doc = doc, uid = uid)
        }.sortedWith(
          compareByDescending<TotoRide> { it.createdAt?.seconds ?: it.updatedAt?.seconds ?: 0L }
            .thenByDescending { it.createdAt?.nanoseconds ?: it.updatedAt?.nanoseconds ?: 0 }
        )

        trySend(matchingRides)
      }

    awaitClose {
      runCatching { registration.remove() }
    }
  }

  fun observeMyRides(uid: String): Flow<List<TotoRide>> = callbackFlow {
    val firestore = requireDb()
    val currentUid = requireUserId()
    check(currentUid == uid) { "Signed-in user changed; refusing my rides query." }

    val registration = firestore.collection(COLLECTION_RIDE_BOOKINGS)
      .addSnapshotListener { snapshot, error ->
        if (error != null) {
          Log.w(TAG, "My rides listener warning on $COLLECTION_RIDE_BOOKINGS: ${error.message}")
          handleFirestoreError(error, OperationType.LIST, COLLECTION_RIDE_BOOKINGS)
          trySend(emptyList())
          return@addSnapshotListener
        }
        if (snapshot == null) return@addSnapshotListener

        val driverRides = snapshot.documents.mapNotNull { doc ->
          val data = doc.data ?: return@mapNotNull null
          val assignedDriverId = (data["driverId"] as? String)?.trim().orEmpty()
          if (assignedDriverId != uid) return@mapNotNull null
          parseRideDocument(doc, COLLECTION_RIDE_BOOKINGS)
        }.sortedByDescending { it.updatedAt?.seconds ?: it.createdAt?.seconds ?: 0L }

        trySend(driverRides)
      }

    awaitClose {
      runCatching { registration.remove() }
    }
  }

  suspend fun acceptRide(ride: TotoRide, driver: TotoDriver): Result<Unit> {
    val collection = ride.sourceCollection.ifBlank { COLLECTION_RIDE_BOOKINGS }
    val path = "$collection/${ride.id}"
    return try {
      val firestore = requireDb()
      val uid = requireUserId()
      require(ride.id.isNotBlank()) { "Ride ID must not be blank" }

      // Fetch latest driver profile from toto_drivers/{driverId} to ensure real photoUrl/profilePhoto/avatarUrl
      val candidateDriverIds = listOf(driver.id, driver.userId, uid)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

      var remoteDriverData: Map<String, Any>? = null
      for (candidateId in candidateDriverIds) {
        val docSnap = try {
          firestore.collection(COLLECTION_DRIVERS).document(candidateId).get().await()
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(TAG, "Unable to fetch $COLLECTION_DRIVERS/$candidateId before accept: ${e.message}")
          null
        }
        if (docSnap != null && docSnap.exists()) {
          remoteDriverData = docSnap.data
          break
        }
      }

      fun firstNonBlank(vararg values: Any?): String =
        values.firstNotNullOfOrNull { raw ->
          (raw as? String)?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

      val rawRemoteOrModelPhoto = firstNonBlank(
        remoteDriverData?.get("photoUrl"),
        remoteDriverData?.get("profilePhoto"),
        remoteDriverData?.get("avatarUrl"),
        remoteDriverData?.get("driverPhotoUrl"),
        remoteDriverData?.get("captainPhoto"),
        remoteDriverData?.get("passportPhotoUrl"),
        remoteDriverData?.get("driverPhoto"),
        driver.photoUrl,
        driver.profilePhoto,
        driver.avatarUrl,
      )
      val normalizedRemoteOrModelPhoto = when {
        rawRemoteOrModelPhoto.isEmpty() -> ""
        !rawRemoteOrModelPhoto.startsWith("/") &&
          !rawRemoteOrModelPhoto.contains("://") &&
          !rawRemoteOrModelPhoto.startsWith("data:", ignoreCase = true) &&
          rawRemoteOrModelPhoto.length > 100 -> "data:image/jpeg;base64,$rawRemoteOrModelPhoto"
        else -> rawRemoteOrModelPhoto
      }

      val rawPassportBase64 = firstNonBlank(
        remoteDriverData?.get("passportPhotoBase64"),
        driver.passportPhotoBase64,
      )
      val normalizedPassportDataUrl = when {
        rawPassportBase64.isEmpty() -> ""
        rawPassportBase64.startsWith("http://", ignoreCase = true) ||
          rawPassportBase64.startsWith("https://", ignoreCase = true) ||
          rawPassportBase64.startsWith("data:image", ignoreCase = true) -> rawPassportBase64
        else -> "data:image/jpeg;base64,$rawPassportBase64"
      }

      val authOrPrefsPhotoUrl = firstNonBlank(
        auth?.currentUser?.photoUrl?.toString(),
        appContext?.let { DriverPrefs(it).getSavedPhotoUrl() },
      )

      val resolvedDriverPhotoUrl = firstNonBlank(
        normalizedRemoteOrModelPhoto,
        normalizedPassportDataUrl,
        authOrPrefsPhotoUrl,
      )

      val resolvedDriverName = firstNonBlank(
        remoteDriverData?.get("fullName"),
        remoteDriverData?.get("driverName"),
        remoteDriverData?.get("name"),
        driver.fullName,
        auth?.currentUser?.displayName,
        "Driver",
      ).take(100)

      val resolvedDriverPhone = firstNonBlank(
        remoteDriverData?.get("mobileNumber"),
        remoteDriverData?.get("phone"),
        driver.mobileNumber,
      )

      val resolvedDriverEmail = firstNonBlank(
        remoteDriverData?.get("email"),
        driver.email,
        auth?.currentUser?.email,
      )

      val resolvedTotoType = firstNonBlank(
        remoteDriverData?.get("totoType"),
        driver.totoType,
      )
      val resolvedRawVehicleType = firstNonBlank(
        remoteDriverData?.get("vehicleType"),
        driver.vehicleType,
      )
      val resolvedVehicleType = resolvedTotoType.ifBlank {
        when {
          resolvedRawVehicleType.contains("auto", ignoreCase = true) -> "Auto"
          resolvedRawVehicleType.contains("bike", ignoreCase = true) -> "Bike"
          else -> "E-Rickshaw"
        }
      }

      val resolvedVehicleColor = firstNonBlank(
        remoteDriverData?.get("vehicleColor"),
        remoteDriverData?.get("totoColor"),
        remoteDriverData?.get("totoColour"),
        driver.totoColor,
        "Yellow",
      )

      val resolvedVehicleNumber = firstNonBlank(
        remoteDriverData?.get("vehicleNumber"),
        remoteDriverData?.get("totoName"),
        driver.vehicleNumber,
      )

      val resolvedLat = (remoteDriverData?.get("lat") as? Number)?.toDouble() ?: driver.lat
      val resolvedLng = (remoteDriverData?.get("lng") as? Number)?.toDouble() ?: driver.lng

      val updates = mapOf(
        "status" to "accepted",
        "driverId" to uid,
        "driverName" to resolvedDriverName,
        "driverPhone" to resolvedDriverPhone,
        "driverEmail" to resolvedDriverEmail,
        "driverPhotoUrl" to resolvedDriverPhotoUrl,
        "captainPhoto" to resolvedDriverPhotoUrl,
        "driverPhoto" to resolvedDriverPhotoUrl.ifBlank { rawPassportBase64 },
        "vehicleType" to resolvedVehicleType,
        "vehicleColor" to resolvedVehicleColor,
        "totoColour" to resolvedVehicleColor,
        "totoName" to resolvedVehicleNumber,
        "totoType" to resolvedVehicleType,
        "driverLat" to resolvedLat.coerceIn(-90.0, 90.0),
        "driverLng" to resolvedLng.coerceIn(-180.0, 180.0),
        "driverStatusMessage" to "Captain is on the way",
        "driverUpdatedAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      val docRef = firestore.collection(collection).document(ride.id)
      firestore.runTransaction { transaction ->
        val snap = transaction.get(docRef)
        if (!snap.exists()) {
          throw IllegalStateException("Ride request no longer exists")
        }
        val currentStatus = (snap.getString("status") ?: "").trim().lowercase()
        val currentDriverId = (snap.getString("driverId") ?: "").trim()
        if (currentStatus !in PENDING_STATUSES || currentDriverId.isNotEmpty()) {
          throw IllegalStateException("Ride was already claimed by another captain")
        }
        transaction.update(docRef, updates)
        null
      }.await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun startRide(ride: TotoRide): Result<Unit> {
    val collection = ride.sourceCollection.ifBlank { COLLECTION_RIDE_BOOKINGS }
    val path = "$collection/${ride.id}"
    return try {
      val firestore = requireDb()
      requireUserId()
      require(ride.id.isNotBlank()) { "Ride ID must not be blank" }
      firestore.collection(collection).document(ride.id).update(
        mapOf(
          "status" to "in_progress",
          "otpVerified" to true,
          "driverStatusMessage" to "Trip in progress • Going to Drop",
          "startedAt" to FieldValue.serverTimestamp(),
          "driverUpdatedAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun rejectRide(ride: TotoRide): Result<Unit> {
    val collection = ride.sourceCollection.ifBlank { COLLECTION_RIDE_BOOKINGS }
    val path = "$collection/${ride.id}"
    return try {
      val firestore = requireDb()
      val uid = requireUserId()
      require(ride.id.isNotBlank()) { "Ride ID must not be blank" }
      firestore.collection(collection).document(ride.id).update(
        mapOf(
          "rejectedBy" to FieldValue.arrayUnion(uid),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
      ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  suspend fun updateRideStatus(ride: TotoRide, newStatus: String): Result<Unit> {
    val collection = ride.sourceCollection.ifBlank { COLLECTION_RIDE_BOOKINGS }
    val path = "$collection/${ride.id}"
    return try {
      val firestore = requireDb()
      requireUserId()
      require(ride.id.isNotBlank()) { "Ride ID must not be blank" }
      require(newStatus in setOf("arrived", "in_progress", "started", "completed", "cancelled")) { "Invalid target status" }
      val statusMessage = when (newStatus) {
        "arrived" -> "Captain has arrived at pickup"
        "in_progress", "started" -> "Trip in progress • Going to Drop"
        "completed" -> "Ride completed"
        else -> "Ride cancelled"
      }
      val updates = mutableMapOf<String, Any>(
        "status" to newStatus,
        "driverStatusMessage" to statusMessage,
        "driverUpdatedAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (newStatus == "arrived") {
        updates["arrivedAt"] = FieldValue.serverTimestamp()
      } else if (newStatus == "in_progress" || newStatus == "started") {
        updates["startedAt"] = FieldValue.serverTimestamp()
      } else if (newStatus == "completed") {
        updates["completedAt"] = FieldValue.serverTimestamp()
      }
      firestore.collection(collection).document(ride.id).update(updates).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, path)
      Result.failure(e)
    }
  }

  fun observeRideById(rideId: String): Flow<TotoRide?> = callbackFlow {
    val firestore = requireDb()
    requireUserId()
    if (rideId.isBlank()) {
      trySend(null)
      awaitClose {}
      return@callbackFlow
    }
    val registration = firestore.collection(COLLECTION_RIDE_BOOKINGS)
      .document(rideId)
      .addSnapshotListener { snapshot, error ->
        if (error != null) {
          Log.w(TAG, "Active ride listener warning on $COLLECTION_RIDE_BOOKINGS/$rideId: ${error.message}")
          return@addSnapshotListener
        }
        if (snapshot == null || !snapshot.exists()) {
          trySend(null)
        } else {
          trySend(parseRideDocument(snapshot, COLLECTION_RIDE_BOOKINGS))
        }
      }
    awaitClose {
      runCatching { registration.remove() }
    }
  }

  fun observeRideMessages(rideId: String): Flow<List<RideMessage>> = callbackFlow {
    val firestore = requireDb()
    requireUserId()
    if (rideId.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val path = "$COLLECTION_RIDE_BOOKINGS/$rideId/$SUBCOLLECTION_MESSAGES"
    val registration = firestore.collection(COLLECTION_RIDE_BOOKINGS)
      .document(rideId)
      .collection(SUBCOLLECTION_MESSAGES)
      .addSnapshotListener { snapshot, error ->
        if (error != null) {
          Log.w(TAG, "Messages listener warning on $path: ${error.message}")
          handleFirestoreError(error, OperationType.LIST, path)
          trySend(emptyList())
          return@addSnapshotListener
        }
        if (snapshot == null) return@addSnapshotListener
        val list = snapshot.documents.mapNotNull { doc ->
          parseRideMessage(doc)
        }.sortedWith(
          compareBy<RideMessage> { it.createdAt?.seconds ?: Long.MAX_VALUE }
            .thenBy { it.createdAt?.nanoseconds ?: Int.MAX_VALUE }
        )
        trySend(list)
      }
    awaitClose {
      runCatching { registration.remove() }
    }
  }

  suspend fun sendRideTextMessage(
    rideId: String,
    driver: TotoDriver,
    text: String,
  ): Result<Unit> {
    val path = "$COLLECTION_RIDE_BOOKINGS/$rideId/$SUBCOLLECTION_MESSAGES"
    return try {
      val firestore = requireDb()
      val uid = requireUserId()
      val clean = text.trim()
      require(rideId.isNotBlank() && clean.isNotEmpty()) { "Message must not be blank" }
      val payload = mapOf(
        "senderId" to uid,
        "senderRole" to "driver",
        "senderName" to driver.fullName.take(100),
        "type" to "text",
        "text" to clean.take(1000),
        "message" to clean.take(1000),
        "createdAt" to FieldValue.serverTimestamp(),
      )
      firestore.collection(COLLECTION_RIDE_BOOKINGS)
        .document(rideId)
        .collection(SUBCOLLECTION_MESSAGES)
        .add(payload)
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  suspend fun sendRideVoiceMessage(
    rideId: String,
    driver: TotoDriver,
    voiceBase64: String,
    durationSec: Int,
  ): Result<Unit> {
    val path = "$COLLECTION_RIDE_BOOKINGS/$rideId/$SUBCOLLECTION_MESSAGES"
    return try {
      val firestore = requireDb()
      val uid = requireUserId()
      require(rideId.isNotBlank() && voiceBase64.isNotBlank()) { "Voice note must not be blank" }
      val cleanAudio = voiceBase64.trim()
      val formattedDataUri = if (cleanAudio.startsWith("data:", ignoreCase = true)) {
        cleanAudio
      } else {
        "data:audio/mp4;base64,$cleanAudio"
      }
      val payload = mapOf(
        "senderId" to uid,
        "senderRole" to "driver",
        "senderName" to driver.fullName.take(100),
        "type" to "voice",
        "text" to "🎤 Voice Note (${durationSec}s)",
        "audioUrl" to formattedDataUri,
        "audioData" to formattedDataUri,
        "voiceBase64" to formattedDataUri,
        "audioBase64" to formattedDataUri,
        "durationSec" to durationSec.coerceAtLeast(1),
        "createdAt" to FieldValue.serverTimestamp(),
      )
      firestore.collection(COLLECTION_RIDE_BOOKINGS)
        .document(rideId)
        .collection(SUBCOLLECTION_MESSAGES)
        .add(payload)
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, path)
      Result.failure(e)
    }
  }

  private fun parseRideMessage(doc: DocumentSnapshot): RideMessage? {
    val data = doc.data ?: return null
    val text = listOf("text", "message", "body", "content")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      .orEmpty()
    val voiceBase64 = listOf("audioData", "voiceBase64", "audioBase64", "voiceData")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      .orEmpty()
    val voiceUrl = listOf("voiceUrl", "audioUrl", "voiceNoteUrl", "mediaUrl")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      .orEmpty()
    val rawType = (data["type"] as? String)?.trim()?.lowercase().orEmpty()
    val resolvedType = if (voiceBase64.isNotEmpty() || voiceUrl.isNotEmpty() || rawType == "voice" || rawType == "audio") {
      "voice"
    } else {
      "text"
    }
    val senderRole = listOf("senderRole", "role", "senderType")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } }
      ?: "passenger"
    val createdAt = parseTimestamp(data["createdAt"] ?: data["timestamp"] ?: data["sentAt"])
      ?: doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    return RideMessage(
      id = doc.id,
      senderId = (data["senderId"] as? String)?.trim().orEmpty(),
      senderRole = senderRole,
      senderName = (data["senderName"] as? String)?.trim().orEmpty(),
      type = resolvedType,
      text = text,
      voiceBase64 = voiceBase64,
      voiceUrl = voiceUrl,
      durationSec = (data["durationSec"] as? Number)?.toInt() ?: 0,
      createdAt = createdAt,
    )
  }

  private fun parseIncomingRideIfEligible(
    doc: DocumentSnapshot,
    uid: String,
  ): TotoRide? {
    val data = doc.data ?: return null
    val rawStatus = (data["status"] as? String)?.trim()?.lowercase().orEmpty()
    if (rawStatus !in PENDING_STATUSES) return null

    val assignedDriverId = (data["driverId"] as? String)?.trim().orEmpty()
    if (assignedDriverId.isNotEmpty()) return null

    val ride = parseRideDocument(doc, COLLECTION_RIDE_BOOKINGS)
    if (uid in ride.rejectedBy) return null

    return ride
  }

  private fun parseRideDocument(doc: DocumentSnapshot, sourceCollection: String): TotoRide {
    val data = doc.data ?: emptyMap()

    val passengerId = listOf("customerId", "passengerId", "userId")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      .orEmpty()

    val passengerName = listOf("customerName", "passengerName", "userName", "riderName", "name")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      ?: "Passenger"

    val passengerPhone = listOf("customerPhone", "maskedCustomerPhone", "passengerPhone", "userPhone", "phone", "mobile")
      .firstNotNullOfOrNull { key -> data[key]?.toString()?.trim()?.takeIf { it.isNotEmpty() } }
      .orEmpty()

    val pickupVillage = listOf("pickup", "pickupAddress", "pickupVillage", "pickupLocation", "from", "source")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      ?: "Nearby Pickup"

    val destination = listOf("destination", "dropAddress", "drop", "dropLocation", "to")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      ?: "Destination"

    val pickupLat = extractCoordinate(data, isLat = true)
    val pickupLng = extractCoordinate(data, isLat = false)
    val destLat = extractDestCoordinate(data, isLat = true)
    val destLng = extractDestCoordinate(data, isLat = false)

    val vehicleType = listOf("vehicleType", "vehicle", "rideType", "cabType")
      .firstNotNullOfOrNull { key -> (data[key] as? String)?.trim()?.takeIf { it.isNotEmpty() } }
      ?: "Toto"

    val rideOtp = listOf("otp", "rideOtp", "startOtp", "startPin", "pin")
      .firstNotNullOfOrNull { key ->
        when (val raw = data[key]) {
          is Number -> raw.toLong().toString()
          is String -> raw.trim().takeIf { it.isNotEmpty() }
          else -> null
        }
      }
      .orEmpty()

    val rejectedBy = (data["rejectedBy"] as? List<*>)
      ?.mapNotNull { it?.toString()?.trim()?.takeIf { id -> id.isNotEmpty() } }
      ?: emptyList()

    val createdAt = parseTimestamp(data["createdAt"] ?: data["timestamp"] ?: data["bookedAt"])
      ?: doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
    val updatedAt = parseTimestamp(data["driverUpdatedAt"] ?: data["updatedAt"])
      ?: doc.getTimestamp("driverUpdatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
      ?: doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

    return TotoRide(
      id = doc.id,
      sourceCollection = sourceCollection,
      passengerId = passengerId,
      passengerName = passengerName,
      passengerPhone = passengerPhone,
      pickupVillage = pickupVillage,
      destination = destination,
      pickupLat = pickupLat,
      pickupLng = pickupLng,
      destLat = destLat,
      destLng = destLng,
      voiceNoteUrl = (data["voiceNoteUrl"] as? String)?.trim().orEmpty(),
      status = (data["status"] as? String)?.trim()?.ifEmpty { "pending" } ?: "pending",
      driverId = (data["driverId"] as? String)?.trim().orEmpty(),
      driverName = (data["driverName"] as? String)?.trim().orEmpty(),
      vehicleType = vehicleType,
      rideOtp = rideOtp,
      district = (data["district"] as? String)?.trim().orEmpty(),
      rejectedBy = rejectedBy,
      createdAt = createdAt,
      updatedAt = updatedAt,
    )
  }

  private fun extractCoordinate(data: Map<String, Any>, isLat: Boolean): Double {
    val keys = if (isLat) {
      listOf("pickupLat", "customerLat", "passengerLat", "lat", "pickup_lat", "originLat")
    } else {
      listOf("pickupLng", "customerLng", "passengerLng", "lng", "pickup_lng", "originLng", "lon", "pickupLon")
    }
    for (key in keys) {
      val value = data[key]
      val parsed = (value as? Number)?.toDouble() ?: (value as? String)?.toDoubleOrNull()
      if (parsed != null && parsed != 0.0) return parsed
    }
    val nested = listOf("pickupCoords", "pickupLocationCoords", "pickupPoint", "customerLocation", "location")
      .firstNotNullOfOrNull { data[it] }
    return extractNestedLatLng(nested, isLat)
  }

  private fun extractDestCoordinate(data: Map<String, Any>, isLat: Boolean): Double {
    val keys = if (isLat) {
      listOf("destLat", "destinationLat", "dropLat", "drop_lat", "destination_lat", "toLat")
    } else {
      listOf("destLng", "destinationLng", "dropLng", "drop_lng", "destination_lng", "toLng", "destLon", "dropLon", "destinationLon")
    }
    for (key in keys) {
      val value = data[key]
      val parsed = (value as? Number)?.toDouble() ?: (value as? String)?.toDoubleOrNull()
      if (parsed != null && parsed != 0.0) return parsed
    }
    val nested = listOf("dropCoords", "destinationCoords", "dropPoint", "destinationPoint", "destinationLocation", "dropLocation")
      .firstNotNullOfOrNull { data[it] }
    return extractNestedLatLng(nested, isLat)
  }

  private fun extractNestedLatLng(nested: Any?, isLat: Boolean): Double {
    if (nested is GeoPoint) {
      return if (isLat) nested.latitude else nested.longitude
    }
    if (nested is Map<*, *>) {
      val nestedKeys = if (isLat) listOf("lat", "latitude") else listOf("lng", "lon", "longitude")
      for (k in nestedKeys) {
        val v = nested[k]
        val parsed = (v as? Number)?.toDouble() ?: (v as? String)?.toDoubleOrNull()
        if (parsed != null && parsed != 0.0) return parsed
      }
    }
    return 0.0
  }

  private fun parseTimestamp(raw: Any?): Timestamp? = when (raw) {
    is Timestamp -> raw
    is Number -> {
      val millis = raw.toLong()
      if (millis > 10_000_000_000L) Timestamp(millis / 1000L, ((millis % 1000L) * 1_000_000L).toInt())
      else Timestamp(millis, 0)
    }
    else -> null
  }

  suspend fun fetchLatestAppVersion(): Result<DriverAppVersion?> {
    val path = "$COLLECTION_APP_SETTINGS/$DOC_DRIVER_APP_VERSION"
    return try {
      val firestore = requireDb()
      requireUserId()
      val snap = firestore.collection(COLLECTION_APP_SETTINGS).document(DOC_DRIVER_APP_VERSION).get().await()
      if (!snap.exists()) {
        Result.success(null)
      } else {
        val data = snap.data ?: emptyMap()
        val version = DriverAppVersion(
          latestVersionCode = (data["latestVersionCode"] as? Number)?.toLong() ?: 1L,
          latestVersionName = data["latestVersionName"] as? String ?: "",
          apkDownloadUrl = data["apkDownloadUrl"] as? String ?: "",
          forceUpdate = data["forceUpdate"] as? Boolean ?: false,
          releaseNotes = data["releaseNotes"] as? String ?: "",
        )
        Result.success(version)
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.GET, path)
      Result.failure(e)
    }
  }

  companion object {
    private const val TAG = "DriverRepository"
    const val COLLECTION_DRIVERS = "toto_drivers"
    const val COLLECTION_RIDES = "toto_rides"
    const val COLLECTION_RIDE_BOOKINGS = "ride_bookings"
    const val SUBCOLLECTION_MESSAGES = "messages"
    private val PENDING_STATUSES = setOf("searching", "pending", "requested")
    const val COLLECTION_APP_SETTINGS = "app_settings"
    const val DOC_DRIVER_APP_VERSION = "driver_app_version"

    @Volatile
    private var lastInitError: String? = null

    private fun ensureFirebase(context: Context): Boolean =
      GoogleAuthHelper.ensureFirebaseInitialized(context)

    fun safeAuth(context: Context): FirebaseAuth? {
      return try {
        if (!ensureFirebase(context)) return null
        val app = FirebaseApp.getApps(context.applicationContext).firstOrNull()
        if (app != null) FirebaseAuth.getInstance(app) else Firebase.auth
      } catch (e: Exception) {
        e.printStackTrace()
        null
      }
    }

    fun safeFirestore(context: Context): FirebaseFirestore? {
      return try {
        val appCtx = context.applicationContext
        if (!ensureFirebase(appCtx)) {
          lastInitError = GoogleAuthHelper.lastInitError ?: "FirebaseApp failed to initialize"
          return null
        }
        val firebaseApp = FirebaseApp.getApps(appCtx).firstOrNull()
        if (firebaseApp == null) {
          lastInitError = "No FirebaseApp instances registered"
          return null
        }
        val activeProjectId = firebaseApp.options.projectId
        val dbId = runCatching { appCtx.getString(R.string.firestore_database_id).trim() }.getOrNull()
        val instance = if (
          activeProjectId == "local-deal-683e8" ||
          activeProjectId == "local-deal-663e8" ||
          dbId.isNullOrBlank()
        ) {
          FirebaseFirestore.getInstance(firebaseApp)
        } else {
          try {
            FirebaseFirestore.getInstance(firebaseApp, dbId)
          } catch (e: Exception) {
            e.printStackTrace()
            FirebaseFirestore.getInstance(firebaseApp)
          }
        }
        lastInitError = null
        instance
      } catch (e: Exception) {
        e.printStackTrace()
        lastInitError = "${e.javaClass.simpleName}: ${e.localizedMessage ?: e.message}"
        null
      }
    }

    fun createSafe(context: Context, fallbackUserId: String? = null): DriverRepository {
      val appCtx = context.applicationContext
      return DriverRepository(
        db = safeFirestore(appCtx),
        auth = safeAuth(appCtx),
        fallbackUserId = fallbackUserId,
        appContext = appCtx,
      )
    }
  }
}
