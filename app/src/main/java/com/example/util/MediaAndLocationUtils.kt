package com.example.util

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Geocoder
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Base64
import android.util.Log
import androidx.core.content.FileProvider
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object MediaAndLocationUtils {
  private const val TAG = "MediaLocationUtils"

  fun createTempCameraUri(context: Context, prefix: String): Uri {
    val dir = File(context.cacheDir, "captured_photos").apply { mkdirs() }
    val file = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
      context,
      "${context.packageName}.fileprovider",
      file,
    )
  }

  suspend fun compressUriToBase64(
    context: Context,
    uri: Uri,
    maxDimension: Int = 360,
    jpegQuality: Int = 72,
  ): String? = withContext(Dispatchers.IO) {
    try {
      val resolver = context.contentResolver
      val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOptions) }

      val srcW = boundsOptions.outWidth
      val srcH = boundsOptions.outHeight
      if (srcW <= 0 || srcH <= 0) return@withContext null

      var sampleSize = 1
      while ((srcW / sampleSize) > maxDimension * 2 || (srcH / sampleSize) > maxDimension * 2) {
        sampleSize *= 2
      }

      val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      val sampled = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOptions)
      } ?: return@withContext null

      val scale = minOf(
        maxDimension.toFloat() / sampled.width.toFloat(),
        maxDimension.toFloat() / sampled.height.toFloat(),
        1f,
      )
      val targetW = (sampled.width * scale).toInt().coerceAtLeast(1)
      val targetH = (sampled.height * scale).toInt().coerceAtLeast(1)
      val finalBitmap = if (targetW != sampled.width || targetH != sampled.height) {
        Bitmap.createScaledBitmap(sampled, targetW, targetH, true).also {
          if (it != sampled) sampled.recycle()
        }
      } else {
        sampled
      }

      val baos = ByteArrayOutputStream()
      finalBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
      finalBitmap.recycle()
      Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    } catch (e: Exception) {
      Log.e(TAG, "Failed to compress image to Base64", e)
      null
    }
  }

  fun decodeBase64ToBitmap(base64: String): Bitmap? {
    if (base64.isBlank()) return null
    return try {
      val clean = base64.substringAfter("base64,", base64)
      val bytes = Base64.decode(clean, Base64.DEFAULT)
      BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
      null
    }
  }

  data class GpsLocationResult(
    val lat: Double,
    val lng: Double,
    val villageOrTown: String,
  )

  @SuppressLint("MissingPermission")
  suspend fun fetchCurrentLocationAndVillage(context: Context): GpsLocationResult? {
    return withContext(Dispatchers.IO) {
      try {
        val fused = LocationServices.getFusedLocationProviderClient(context)
        val tokenSource = CancellationTokenSource()
        val loc = fused.getCurrentLocation(
          Priority.PRIORITY_BALANCED_POWER_ACCURACY,
          tokenSource.token,
        ).await() ?: fused.lastLocation.await()

        if (loc != null) {
          val area = reverseGeocodeName(context, loc.latitude, loc.longitude)
            ?: "Lat ${"%.4f".format(loc.latitude)}, Lng ${"%.4f".format(loc.longitude)}"
          GpsLocationResult(loc.latitude, loc.longitude, area)
        } else {
          null
        }
      } catch (e: Exception) {
        Log.w(TAG, "GPS fetch failed: ${e.message}")
        null
      }
    }
  }

  @Suppress("DEPRECATION")
  private fun reverseGeocodeName(context: Context, lat: Double, lng: Double): String? {
    return try {
      if (!Geocoder.isPresent()) return null
      val geocoder = Geocoder(context, Locale.getDefault())
      val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        geocoder.getFromLocation(lat, lng, 1)
      } else {
        geocoder.getFromLocation(lat, lng, 1)
      }
      val addr = addresses?.firstOrNull() ?: return null
      addr.subLocality
        ?: addr.locality
        ?: addr.featureName
        ?: addr.subAdminArea
    } catch (_: Exception) {
      null
    }
  }

  fun launchGoogleMapsNavigation(
    context: Context,
    pickupLat: Double,
    pickupLng: Double,
    pickupAddress: String,
  ): Boolean {
    val hasCoords = pickupLat != 0.0 || pickupLng != 0.0
    val navUri = if (hasCoords) {
      Uri.parse("google.navigation:q=$pickupLat,$pickupLng")
    } else {
      Uri.parse("google.navigation:q=${Uri.encode(pickupAddress.ifBlank { "Pickup" })}")
    }

    val mapsIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
      setPackage("com.google.android.apps.maps")
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
      context.startActivity(mapsIntent)
      return true
    } catch (_: ActivityNotFoundException) {
    } catch (_: Exception) {
    }

    val genericNavIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
      context.startActivity(genericNavIntent)
      return true
    } catch (_: Exception) {
    }

    val destinationQuery = if (hasCoords) {
      "$pickupLat,$pickupLng"
    } else {
      Uri.encode(pickupAddress.ifBlank { "Pickup" })
    }
    val webUri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$destinationQuery&travelmode=driving")
    return try {
      context.startActivity(Intent(Intent.ACTION_VIEW, webUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      })
      true
    } catch (e: Exception) {
      Log.w(TAG, "Failed to launch Google Maps navigation: ${e.message}")
      false
    }
  }

  fun launchDialer(context: Context, phone: String): Boolean {
    val clean = phone.trim()
    if (clean.isEmpty()) return false
    return try {
      val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    } catch (e: Exception) {
      Log.w(TAG, "Failed to open dialer: ${e.message}")
      false
    }
  }

  fun launchSms(context: Context, phone: String, body: String = ""): Boolean {
    val clean = phone.trim()
    if (clean.isEmpty()) return false
    return try {
      val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$clean")).apply {
        if (body.isNotBlank()) putExtra("sms_body", body)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    } catch (e: Exception) {
      Log.w(TAG, "Failed to open SMS app: ${e.message}")
      false
    }
  }
}

class RideRingtonePlayer(private val context: Context) {
  private var mediaPlayer: MediaPlayer? = null
  private var ringtone: Ringtone? = null
  private var vibrator: Vibrator? = null

  @Suppress("DEPRECATION")
  fun playAlert() {
    try {
      stop()
      val appCtx = context.applicationContext
      val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

      if (uri != null) {
        val startedMediaPlayer = try {
          MediaPlayer().apply {
            setAudioAttributes(
              AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            )
            setDataSource(appCtx, uri)
            isLooping = true
            prepare()
            start()
          }.also { mediaPlayer = it }
          true
        } catch (mpError: Exception) {
          Log.w("RideAlert", "MediaPlayer ringtone fallback: ${mpError.message}")
          false
        }

        if (!startedMediaPlayer) {
          ringtone = RingtoneManager.getRingtone(appCtx, uri)?.apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
              isLooping = true
            }
            play()
          }
        }
      }

      val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
      } else {
        appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
      }
      vibrator = vib
      if (vib?.hasVibrator() == true) {
        val pattern = longArrayOf(0L, 650L, 450L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
          vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
          vib.vibrate(pattern, 0)
        }
      }
    } catch (e: Exception) {
      Log.w("RideAlert", "Unable to play ringtone alert: ${e.message}")
    }
  }

  fun stop() {
    try {
      mediaPlayer?.apply {
        if (isPlaying) stop()
        release()
      }
      mediaPlayer = null
    } catch (_: Exception) {
      mediaPlayer = null
    }
    try {
      ringtone?.stop()
      ringtone = null
    } catch (_: Exception) {
      ringtone = null
    }
    try {
      vibrator?.cancel()
      vibrator = null
    } catch (_: Exception) {
      vibrator = null
    }
  }
}

class VoiceNotePlayer {
  private var mediaPlayer: MediaPlayer? = null
  private var currentKey: String? = null
  private var tempAudioFile: File? = null

  fun togglePlay(
    url: String = "",
    base64Audio: String = "",
    context: Context? = null,
    key: String = url.ifBlank { base64Audio.take(32) },
    onStateChanged: (Boolean) -> Unit,
    onError: () -> Unit = {},
  ) {
    if (url.isBlank() && base64Audio.isBlank()) {
      onError()
      return
    }
    if (currentKey == key && mediaPlayer?.isPlaying == true) {
      stop()
      onStateChanged(false)
      return
    }
    stop()
    try {
      currentKey = key
      val dataSourcePath: String = if (url.isNotBlank() && !url.startsWith("data:", ignoreCase = true)) {
        url
      } else {
        val rawB64 = base64Audio.ifBlank { url }.substringAfter("base64,", base64Audio.ifBlank { url })
        val audioBytes = Base64.decode(rawB64, Base64.DEFAULT)
        val dir = (context?.cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp"))
          .let { File(it, "voice_playback").apply { mkdirs() } }
        val file = File(dir, "play_${System.currentTimeMillis()}.m4a")
        file.writeBytes(audioBytes)
        tempAudioFile = file
        file.absolutePath
      }

      mediaPlayer = MediaPlayer().apply {
        setAudioAttributes(
          AudioAttributes.Builder()
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .build()
        )
        setDataSource(dataSourcePath)
        setOnPreparedListener {
          it.start()
          onStateChanged(true)
        }
        setOnCompletionListener {
          onStateChanged(false)
          stop()
        }
        setOnErrorListener { _, _, _ ->
          onStateChanged(false)
          stop()
          onError()
          true
        }
        prepareAsync()
      }
    } catch (e: Exception) {
      Log.w("VoiceNotePlayer", "Failed to play voice note: ${e.message}")
      onStateChanged(false)
      stop()
      onError()
    }
  }

  fun stop() {
    try {
      mediaPlayer?.release()
    } catch (_: Exception) {
    }
    mediaPlayer = null
    currentKey = null
    runCatching { tempAudioFile?.delete() }
    tempAudioFile = null
  }
}

class VoiceNoteRecorder(private val context: Context) {
  private var recorder: MediaRecorder? = null
  private var outputFile: File? = null
  private var startedAtMs: Long = 0L

  @Suppress("DEPRECATION")
  fun startRecording(): Boolean {
    return try {
      cancelRecording()
      val dir = File(context.cacheDir, "voice_notes").apply { mkdirs() }
      val file = File(dir, "driver_voice_${System.currentTimeMillis()}.m4a")
      outputFile = file
      val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        MediaRecorder(context.applicationContext)
      } else {
        MediaRecorder()
      }
      rec.apply {
        setAudioSource(MediaRecorder.AudioSource.MIC)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        setAudioEncodingBitRate(64000)
        setAudioSamplingRate(44100)
        setMaxDuration(30_000)
        setOutputFile(file.absolutePath)
        prepare()
        start()
      }
      recorder = rec
      startedAtMs = System.currentTimeMillis()
      true
    } catch (e: Exception) {
      Log.w("VoiceNoteRecorder", "Failed to start recording: ${e.message}")
      cancelRecording()
      false
    }
  }

  suspend fun stopAndEncodeBase64(): Pair<String, Int>? = withContext(Dispatchers.IO) {
    val rec = recorder
    val file = outputFile
    val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(1)
    recorder = null
    outputFile = null
    try {
      rec?.stop()
    } catch (_: Exception) {
    }
    try {
      rec?.release()
    } catch (_: Exception) {
    }
    if (file == null || !file.exists() || file.length() <= 0L) {
      return@withContext null
    }
    try {
      val bytes = file.readBytes()
      runCatching { file.delete() }
      if (bytes.size > 450_000) {
        Log.w("VoiceNoteRecorder", "Voice note too large (${bytes.size} bytes)")
        return@withContext null
      }
      val dataUri = "data:audio/mp4;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
      dataUri to elapsedSec
    } catch (e: Exception) {
      Log.w("VoiceNoteRecorder", "Failed to encode voice note: ${e.message}")
      runCatching { file.delete() }
      null
    }
  }

  fun cancelRecording() {
    try {
      recorder?.stop()
    } catch (_: Exception) {
    }
    try {
      recorder?.release()
    } catch (_: Exception) {
    }
    recorder = null
    runCatching { outputFile?.delete() }
    outputFile = null
  }
}
