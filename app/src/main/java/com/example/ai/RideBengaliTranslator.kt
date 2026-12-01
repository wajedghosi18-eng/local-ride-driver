package com.example.ai

import android.util.Log
import com.example.model.TotoRide
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class TranslatedRideFields(
  val passengerNameBn: String,
  val pickupBn: String,
  val destinationBn: String,
)

sealed interface RideTranslationState {
  data object Loading : RideTranslationState
  data class Success(val fields: TranslatedRideFields) : RideTranslationState
  data class Error(val message: String) : RideTranslationState
}

object RideBengaliTranslator {
  private const val TAG = "RideBengaliTranslator"
  private const val MODEL_NAME = "gemini-3.8-flash"
  private const val TIMEOUT_MS = 60_000L

  private val cache = ConcurrentHashMap<String, TranslatedRideFields>()

  private val translationSchema = Schema.obj(
    properties = mapOf(
      "passengerNameBn" to Schema.string(
        description = "Customer name transliterated naturally into Bengali script"
      ),
      "pickupBn" to Schema.string(
        description = "Pickup location translated or transliterated into clean Bengali script"
      ),
      "destinationBn" to Schema.string(
        description = "Destination location translated or transliterated into clean Bengali script"
      ),
    ),
  )

  private val model by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = translationSchema
      },
    )
  }

  fun cacheKeyFor(ride: TotoRide): String =
    "${ride.id}|${ride.passengerName.trim()}|${ride.pickupVillage.trim()}|${ride.destination.trim()}"

  fun getCached(ride: TotoRide): TranslatedRideFields? = cache[cacheKeyFor(ride)]

  private fun isAlreadyPureBengali(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    val hasLatin = trimmed.any { it in 'a'..'z' || it in 'A'..'Z' }
    val hasBengali = trimmed.any { it in '\u0980'..'\u09FF' }
    return hasBengali && !hasLatin
  }

  suspend fun translateRideToBengali(ride: TotoRide): Result<TranslatedRideFields> {
    val key = cacheKeyFor(ride)
    cache[key]?.let { return Result.success(it) }

    val rawName = ride.passengerName.ifBlank { "Passenger" }.trim()
    val rawPickup = ride.pickupVillage.ifBlank { "Nearby Pickup" }.trim()
    val rawDest = ride.destination.ifBlank { "Destination" }.trim()

    if (isAlreadyPureBengali(rawName) &&
      isAlreadyPureBengali(rawPickup) &&
      isAlreadyPureBengali(rawDest)
    ) {
      val direct = TranslatedRideFields(rawName, rawPickup, rawDest)
      cache[key] = direct
      return Result.success(direct)
    }

    return try {
      val prompt = buildString {
        appendLine("Translate and transliterate these West Bengal local ride booking details into natural, clean Bengali script (বাংলা লিপি).")
        appendLine("Keep proper nouns, village names, station names, and person names accurate and easy for a Toto/Auto driver in West Bengal to read.")
        appendLine("Customer Name: $rawName")
        appendLine("Pickup: $rawPickup")
        appendLine("Destination: $rawDest")
      }

      val response = withTimeout(TIMEOUT_MS) {
        model.generateContent(prompt)
      }
      val jsonText = response.text?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Gemini returned an empty translation response.")

      val json = JSONObject(jsonText)
      val translated = TranslatedRideFields(
        passengerNameBn = json.optString("passengerNameBn").trim().ifEmpty { rawName },
        pickupBn = json.optString("pickupBn").trim().ifEmpty { rawPickup },
        destinationBn = json.optString("destinationBn").trim().ifEmpty { rawDest },
      )
      cache[key] = translated
      Result.success(translated)
    } catch (e: TimeoutCancellationException) {
      Log.e(TAG, "Bengali translation timed out after 60s", e)
      Result.failure(IllegalStateException("Bengali translation timed out. Showing original details."))
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e(TAG, "Firebase AI Bengali translation failed", e)
      Result.failure(IllegalStateException(e.localizedMessage ?: "Bengali translation failed."))
    }
  }
}
