package com.example.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.annotation.Keep
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

enum class OperationType { CREATE, UPDATE, DELETE, LIST, GET, WRITE }

internal const val DEFAULT_CLOUD_SEAT = "31F"
internal const val MAX_FIRESTORE_BATCH_OPS = 500
private const val MAX_TOMBSTONE_IDS = 2000
private const val TOMBSTONE_PREFS_NAME = "cloud_sync_tombstones"
private const val KEY_TOMBSTONES_JSON = "tombstones_json"
private val USER_PATH_UID_REGEX = Regex("""(^|/)users/[^/]+""")

internal fun redactFirestorePath(path: String?): String {
    if (path.isNullOrBlank()) return ""
    return USER_PATH_UID_REGEX.replace(path, "$1users/<redacted>")
}

internal fun formatFirestoreErrorPayload(
    exception: Exception,
    operationType: OperationType,
    path: String?,
    isDebug: Boolean = BuildConfig.DEBUG,
    userId: String? = null,
    email: String? = null,
    emailVerified: Boolean = false,
    isAnonymous: Boolean = false
): String {
    if (!isDebug) {
        return JSONObject().apply {
            put("errorType", exception.javaClass.simpleName.ifBlank { "Exception" })
            put("operationType", operationType.name.lowercase())
            put("path", redactFirestorePath(path))
        }.toString()
    }
    return JSONObject().apply {
        put("error", exception.message ?: exception.toString())
        put("operationType", operationType.name.lowercase())
        put("path", path ?: "")
        put(
            "authInfo",
            JSONObject().apply {
                put("userId", userId ?: "")
                put("email", email ?: "")
                put("emailVerified", emailVerified)
                put("isAnonymous", isAnonymous)
            }
        )
    }.toString()
}

fun handleFirestoreError(
    exception: Exception,
    operationType: OperationType,
    path: String?
): Nothing {
    val user = if (BuildConfig.DEBUG) runCatching { Firebase.auth.currentUser }.getOrNull() else null
    val payload = formatFirestoreErrorPayload(
        exception = exception,
        operationType = operationType,
        path = path,
        isDebug = BuildConfig.DEBUG,
        userId = user?.uid,
        email = user?.email,
        emailVerified = user?.isEmailVerified ?: false,
        isAnonymous = user?.isAnonymous ?: false
    )
    if (BuildConfig.DEBUG) {
        Log.e("FirestoreError", "Firestore Error: $payload", exception)
    } else {
        Log.e("FirestoreError", "Firestore Error: $payload")
    }
    throw RuntimeException("Firestore Error: $payload", exception)
}

internal fun sanitizeCloudFlightId(raw: String): String =
    raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120).ifBlank { "fl_${System.currentTimeMillis()}" }

internal fun parseIsoToEpochMsOrNull(iso: String): Long? {
    val trimmed = iso.trim()
    if (trimmed.isEmpty()) return null
    return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { ZonedDateTime.parse(trimmed).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
}

data class DeletionTombstones(
    val deletedFlightIds: Map<String, Long> = emptyMap(),
    val clearedBeforeEpochMs: Long = 0L
) {
    fun isDeleted(record: FlightLogRecord): Boolean {
        val rawId = record.id
        val sanitizedId = sanitizeCloudFlightId(rawId)
        if (rawId in deletedFlightIds || sanitizedId in deletedFlightIds) {
            return true
        }
        if (clearedBeforeEpochMs > 0L) {
            val completedMs = parseIsoToEpochMsOrNull(record.completedAtIso)
            if (completedMs != null && completedMs <= clearedBeforeEpochMs) {
                return true
            }
        }
        return false
    }

    fun filterSurviving(records: List<FlightLogRecord>): List<FlightLogRecord> =
        records.filterNot { isDeleted(it) }
}

internal class DeletionTombstoneStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        TOMBSTONE_PREFS_NAME,
        Context.MODE_PRIVATE
    )

    @Synchronized
    fun load(): DeletionTombstones {
        val raw = prefs.getString(KEY_TOMBSTONES_JSON, null) ?: return DeletionTombstones()
        return runCatching {
            val root = JSONObject(raw)
            val clearedBefore = root.optLong("clearedBeforeEpochMs", 0L)
            val idsObj = root.optJSONObject("deletedIds")
            val map = LinkedHashMap<String, Long>()
            if (idsObj != null) {
                val keys = idsObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    map[key] = idsObj.optLong(key, 0L)
                }
            }
            DeletionTombstones(deletedFlightIds = map, clearedBeforeEpochMs = clearedBefore)
        }.getOrDefault(DeletionTombstones())
    }

    @Synchronized
    fun recordDeletion(flightId: String, deletedAtEpochMs: Long = System.currentTimeMillis()): DeletionTombstones {
        val cur = load()
        val updatedIds = LinkedHashMap(cur.deletedFlightIds)
        val cleanId = sanitizeCloudFlightId(flightId)
        updatedIds[flightId] = deletedAtEpochMs
        updatedIds[cleanId] = deletedAtEpochMs
        val trimmed = trimIds(updatedIds)
        val next = cur.copy(deletedFlightIds = trimmed)
        save(next)
        return next
    }

    @Synchronized
    fun recordBulkClear(
        flightIds: Collection<String>,
        clearedAtEpochMs: Long = System.currentTimeMillis()
    ): DeletionTombstones {
        val cur = load()
        val updatedIds = LinkedHashMap(cur.deletedFlightIds)
        for (id in flightIds) {
            if (id.isNotBlank()) {
                updatedIds[id] = clearedAtEpochMs
                updatedIds[sanitizeCloudFlightId(id)] = clearedAtEpochMs
            }
        }
        val next = DeletionTombstones(
            deletedFlightIds = trimIds(updatedIds),
            clearedBeforeEpochMs = maxOf(cur.clearedBeforeEpochMs, clearedAtEpochMs)
        )
        save(next)
        return next
    }

    @Synchronized
    fun clearAllForTests() {
        prefs.edit().clear().commit()
    }

    private fun trimIds(ids: Map<String, Long>): Map<String, Long> {
        if (ids.size <= MAX_TOMBSTONE_IDS) return ids
        return ids.entries
            .sortedByDescending { it.value }
            .take(MAX_TOMBSTONE_IDS)
            .associate { it.key to it.value }
    }

    private fun save(tombstones: DeletionTombstones) {
        val root = JSONObject().apply {
            put("clearedBeforeEpochMs", tombstones.clearedBeforeEpochMs)
            val idsObj = JSONObject()
            tombstones.deletedFlightIds.forEach { (id, ts) -> idsObj.put(id, ts) }
            put("deletedIds", idsObj)
        }
        prefs.edit().putString(KEY_TOMBSTONES_JSON, root.toString()).apply()
    }
}

internal data class FlightSyncPlan(
    val mergedFlights: List<FlightLogRecord>,
    val toUpload: List<FlightLogRecord>,
    val toDeleteFromCloudIds: List<String>
)

internal object CloudSyncPlanner {
    fun planFlightSync(
        localFlights: List<FlightLogRecord>,
        cloudFlights: List<FlightLogRecord>,
        tombstones: DeletionTombstones
    ): FlightSyncPlan {
        val survivingCloud = mutableListOf<FlightLogRecord>()
        val toDeleteFromCloudIds = mutableListOf<String>()

        for (cloudRec in cloudFlights) {
            if (tombstones.isDeleted(cloudRec)) {
                toDeleteFromCloudIds.add(sanitizeCloudFlightId(cloudRec.id))
            } else {
                survivingCloud.add(cloudRec)
            }
        }

        val cloudIds = cloudFlights.map { sanitizeCloudFlightId(it.id) }.toSet()
        val (mergedFlights, _) = BackupManager.mergeDedupe(localFlights, survivingCloud)
        val toUpload = localFlights.filter { sanitizeCloudFlightId(it.id) !in cloudIds }

        return FlightSyncPlan(
            mergedFlights = mergedFlights,
            toUpload = toUpload,
            toDeleteFromCloudIds = toDeleteFromCloudIds.distinct()
        )
    }

    fun <T> chunkBatchOperations(
        ops: List<T>,
        maxOpsPerBatch: Int = MAX_FIRESTORE_BATCH_OPS
    ): List<List<T>> {
        val safeChunkSize = maxOpsPerBatch.coerceIn(1, MAX_FIRESTORE_BATCH_OPS)
        return ops.chunked(safeChunkSize)
    }
}

@Keep
@IgnoreExtraProperties
data class FirestoreUserAccount(
    val userId: String = "",
    val displayName: String = "CAPT. PILOT",
    val passengerName: String = "PILOT/FOCUS",
    val homeBase: String = "TPE",
    val avatarIcon: String = "✈",
    val avatarColor: String = "#0A84FF",
    val currentAirport: String = "TPE",
    val locationLocked: Boolean = false,
    val defaultSeat: String = DEFAULT_CLOUD_SEAT,
    val defaultCabin: String = "ECONOMY",
    val autoCabinAudio: Boolean = true,
    val chimeEnabled: Boolean = true,
    val language: String = "zh-Hant",
    val tags: List<Map<String, String>> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreFlightLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val completedAtIso: String = "",
    val originIata: String = "TPE",
    val originCity: String = "",
    val originCountry: String? = null,
    val originLat: Double = 0.0,
    val originLon: Double = 0.0,
    val destIata: String = "NRT",
    val destCity: String = "",
    val destCountry: String? = null,
    val destLat: Double = 0.0,
    val destLon: Double = 0.0,
    val airlineIata: String = "BR",
    val airlineName: String = "",
    val airlineZh: String? = null,
    val airlineColor: String = "#0A84FF",
    val flightNumber: String = "",
    val aircraftCode: String = "A320",
    val aircraftName: String = "",
    val seat: String = DEFAULT_CLOUD_SEAT,
    val blockDurationMin: Int = 60,
    val actualWallSec: Int = 0,
    val distanceKm: Int = 0,
    val distanceNm: Int = 0,
    val speedMode: String = "1:1",
    val focusGoal: String? = null,
    val tagId: String = "focus",
    val tagLabel: String = "專注",
    val tagColor: String = "#0A84FF",
    val tagIcon: String = "✦",
    val focusScore: Int? = null,
    val status: String = "arrived",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

private fun FirestoreFlightLog.toRecord(): FlightLogRecord = FlightLogRecord(
    id = id,
    completedAtIso = completedAtIso,
    originIata = originIata,
    originCity = originCity,
    originCountry = originCountry.orEmpty(),
    originLat = originLat,
    originLon = originLon,
    destIata = destIata,
    destCity = destCity,
    destCountry = destCountry.orEmpty(),
    destLat = destLat,
    destLon = destLon,
    airlineIata = airlineIata,
    airlineName = airlineName,
    airlineZh = airlineZh.orEmpty(),
    airlineColor = airlineColor,
    flightNumber = flightNumber,
    aircraftCode = aircraftCode,
    aircraftName = aircraftName,
    seat = seat,
    blockDurationMin = blockDurationMin,
    actualWallSec = actualWallSec,
    distanceKm = distanceKm,
    distanceNm = distanceNm,
    speedMode = speedMode,
    focusGoal = focusGoal.orEmpty(),
    tagId = tagId,
    tagLabel = tagLabel,
    tagColor = tagColor,
    tagIcon = tagIcon,
    focusScore = focusScore,
    status = status
)

private fun FirestoreUserAccount.toPilotAccount(): PilotAccount {
    val parsedTags = tags.mapNotNull { m ->
        val id = m["id"] ?: return@mapNotNull null
        FocusTag(
            id = id,
            name = m["name"] ?: id,
            color = m["color"] ?: "#0A84FF",
            icon = m["icon"] ?: "✦"
        )
    }.ifEmpty { PilotAccount.DefaultTags }

    return PilotAccount(
        userId = userId,
        displayName = displayName,
        passengerName = passengerName,
        homeBase = homeBase,
        avatarIcon = avatarIcon,
        avatarColor = avatarColor,
        currentAirport = currentAirport,
        locationLocked = locationLocked,
        defaultSeat = defaultSeat,
        defaultCabin = defaultCabin,
        autoCabinAudio = autoCabinAudio,
        chimeEnabled = chimeEnabled,
        language = if (language == "en") "en" else "zh-Hant",
        tags = parsedTags
    )
}

/**
 * Optional Google Sign-In via Jetpack Credential Manager.
 * NEVER uses anonymous auth or hardcoded client IDs.
 */
object GoogleAuthHelper {
    private const val TAG = "GoogleAuthHelper"

    fun Context?.findActivity(): Activity? {
        var ctx = this
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    suspend fun signInInteractive(context: Context): Result<FirebaseUser> {
        if (FirebaseApp.getApps(context.applicationContext).isEmpty()) {
            return Result.failure(IllegalStateException("Firebase not configured in local offline build"))
        }
        val activity = context.findActivity()
            ?: return Result.failure(IllegalStateException("Activity context required for Google Sign-In"))
        val webClientId = context.getString(R.string.default_web_client_id)
        if (webClientId.isBlank()) {
            return Result.failure(IllegalStateException("Missing default_web_client_id"))
        }
        val credentialManager = CredentialManager.create(activity)
        val option = GetSignInWithGoogleOption.Builder(webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        return try {
            val response = credentialManager.getCredential(activity, request)
            handleCredentialResponse(response.credential)
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "User cancelled Google Sign-In", e)
            Result.failure(e)
        } catch (e: NoCredentialException) {
            Log.w(TAG, "No Google credentials available", e)
            Result.failure(e)
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager error: ${e.message}", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected sign-in error", e)
            Result.failure(e)
        }
    }

    suspend fun trySilentRestore(context: Context): FirebaseUser? {
        if (FirebaseApp.getApps(context.applicationContext).isEmpty()) return null
        Firebase.auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val webClientId = runCatching { context.getString(R.string.default_web_client_id) }.getOrNull()
        if (webClientId.isNullOrBlank()) return null

        val credentialManager = CredentialManager.create(activity)
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()

        return try {
            val response = credentialManager.getCredential(activity, request)
            handleCredentialResponse(response.credential).getOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "Silent Google restore skipped: ${e.message}")
            null
        }
    }

    private suspend fun handleCredentialResponse(credential: androidx.credentials.Credential): Result<FirebaseUser> {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
            val firebaseCred = GoogleAuthProvider.getCredential(googleIdToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase Auth returned null user"))
            return Result.success(user)
        }
        return Result.failure(IllegalStateException("Unsupported credential type"))
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            runCatching {
                if (FirebaseApp.getApps(context.applicationContext).isNotEmpty()) {
                    Firebase.auth.signOut()
                }
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            }.onFailure { e ->
                Log.w(TAG, "Error clearing credentials during sign-out", e)
            }
        }
    }
}

/**
 * Optional Cloud Sync repository backed by the provisioned named Firestore database.
 * Strictly gated behind authenticated Firebase UID; never invoked in offline mode.
 */
open class CloudSyncRepository(context: Context) {
    private val appContext = context.applicationContext
    private val tombstoneStore = DeletionTombstoneStore(appContext)
    open val isFirebaseAvailable: Boolean
        get() = FirebaseApp.getApps(appContext).isNotEmpty()
    private val db: FirebaseFirestore? by lazy {
        if (!isFirebaseAvailable) null
        else runCatching {
            FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
        }.getOrNull()
    }

    private fun userDocRef(uid: String) = db?.collection("users")?.document(uid)
    private fun flightsColRef(uid: String) = userDocRef(uid)?.collection("flights")

    open fun recordFlightDeletion(flightId: String, deletedAtEpochMs: Long = System.currentTimeMillis()) {
        tombstoneStore.recordDeletion(flightId, deletedAtEpochMs)
    }

    open fun recordLogbookCleared(
        flightIds: Collection<String>,
        clearedAtEpochMs: Long = System.currentTimeMillis()
    ) {
        tombstoneStore.recordBulkClear(flightIds, clearedAtEpochMs)
    }

    open fun filterSurvivingFlights(records: List<FlightLogRecord>): List<FlightLogRecord> =
        tombstoneStore.load().filterSurviving(records)

    internal fun getDeletionTombstones(): DeletionTombstones = tombstoneStore.load()

    open fun observeCloudFlights(uid: String): Flow<List<FlightLogRecord>> = callbackFlow {
        val col = flightsColRef(uid)
        if (uid.isBlank() || col == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val path = "users/$uid/flights"
        val registration = col
            .orderBy("completedAtIso", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    val safePath = if (BuildConfig.DEBUG) path else redactFirestorePath(path)
                    if (BuildConfig.DEBUG) {
                        Log.e("FirestoreError", "Snapshot listener error at $safePath", error)
                    } else {
                        Log.e("FirestoreError", "Snapshot listener error at $safePath (${error.javaClass.simpleName})")
                    }
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(FirestoreFlightLog::class.java, ServerTimestampBehavior.ESTIMATE)
                        ?.toRecord()
                } ?: emptyList()
                trySend(tombstoneStore.load().filterSurviving(list))
            }
        awaitClose { registration.remove() }
    }

    suspend fun upsertUserAccount(uid: String, account: PilotAccount): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Unauthenticated"))
        val docRef = userDocRef(uid) ?: return Result.failure(IllegalStateException("Offline build"))
        val path = "users/$uid"
        return try {
            val snap = docRef.get().await()
            val safeTags = account.tags.take(30).map { t ->
                mapOf("id" to t.id, "name" to t.name, "color" to t.color, "icon" to t.icon)
            }
            val safeCabin = if (account.defaultCabin in setOf("FIRST CLASS", "BUSINESS", "ECONOMY")) {
                account.defaultCabin
            } else "ECONOMY"
            val safeLang = if (account.language == "en") "en" else "zh-Hant"
            val safeHome = account.homeBase.uppercase().filter { it in 'A'..'Z' }.take(3).padEnd(3, 'A')
            val safeCurr = account.currentAirport.uppercase().filter { it in 'A'..'Z' }.take(3).padEnd(3, 'A')

            if (!snap.exists()) {
                val data = mapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to account.displayName.ifBlank { "CAPT. PILOT" }.take(40),
                    "passengerName" to account.passengerName.ifBlank { "PILOT/FOCUS" }.take(40),
                    "homeBase" to safeHome,
                    "avatarIcon" to account.avatarIcon.ifBlank { "✈" }.take(16),
                    "avatarColor" to account.avatarColor.ifBlank { "#0A84FF" }.take(16),
                    "currentAirport" to safeCurr,
                    "locationLocked" to account.locationLocked,
                    "defaultSeat" to account.defaultSeat.ifBlank { DEFAULT_CLOUD_SEAT }.take(6),
                    "defaultCabin" to safeCabin,
                    "autoCabinAudio" to account.autoCabinAudio,
                    "chimeEnabled" to account.chimeEnabled,
                    "language" to safeLang,
                    "tags" to safeTags,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(data).await()
            } else {
                val updates = mapOf<String, Any>(
                    "displayName" to account.displayName.ifBlank { "CAPT. PILOT" }.take(40),
                    "passengerName" to account.passengerName.ifBlank { "PILOT/FOCUS" }.take(40),
                    "homeBase" to safeHome,
                    "avatarIcon" to account.avatarIcon.ifBlank { "✈" }.take(16),
                    "avatarColor" to account.avatarColor.ifBlank { "#0A84FF" }.take(16),
                    "currentAirport" to safeCurr,
                    "locationLocked" to account.locationLocked,
                    "defaultSeat" to account.defaultSeat.ifBlank { DEFAULT_CLOUD_SEAT }.take(6),
                    "defaultCabin" to safeCabin,
                    "autoCabinAudio" to account.autoCabinAudio,
                    "chimeEnabled" to account.chimeEnabled,
                    "language" to safeLang,
                    "tags" to safeTags,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.WRITE, path) }
            Result.failure(e)
        }
    }

    suspend fun fetchUserAccount(uid: String): Result<PilotAccount?> {
        if (uid.isBlank()) return Result.success(null)
        val docRef = userDocRef(uid) ?: return Result.success(null)
        val path = "users/$uid"
        return try {
            val snap = docRef.get().await()
            if (!snap.exists()) return Result.success(null)
            val parsed = snap.toObject(FirestoreUserAccount::class.java, ServerTimestampBehavior.ESTIMATE)
            Result.success(parsed?.toPilotAccount())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.GET, path) }
            Result.failure(e)
        }
    }

    /**
     * Read-only probe used during Onboarding Step 1 to determine whether a signed-in Google
     * account already owns cloud profile data or flight logs (returning user -> skip Step 2 & 3).
     */
    suspend fun hasExistingCloudData(uid: String): Result<Boolean> {
        if (uid.isBlank()) return Result.success(false)
        val docRef = userDocRef(uid) ?: return Result.success(false)
        val colRef = flightsColRef(uid) ?: return Result.success(false)
        val path = "users/$uid"
        return try {
            if (docRef.get().await().exists()) {
                return Result.success(true)
            }
            val flightSnap = colRef.limit(1).get().await()
            Result.success(!flightSnap.isEmpty)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.GET, path) }
            Result.failure(e)
        }
    }

    private fun buildFlightCreateMap(uid: String, record: FlightLogRecord): Map<String, Any> =
        mapOf<String, Any?>(
            "userId" to uid,
            "completedAtIso" to record.completedAtIso.take(40),
            "originIata" to record.originIata.uppercase().filter { it in 'A'..'Z' }.take(3).padEnd(3, 'A'),
            "originCity" to record.originCity.ifBlank { record.originIata }.take(80),
            "originCountry" to record.originCountry.take(80).ifBlank { null },
            "originLat" to record.originLat.coerceIn(-90.0, 90.0),
            "originLon" to record.originLon.coerceIn(-180.0, 180.0),
            "destIata" to record.destIata.uppercase().filter { it in 'A'..'Z' }.take(3).padEnd(3, 'A'),
            "destCity" to record.destCity.ifBlank { record.destIata }.take(80),
            "destCountry" to record.destCountry.take(80).ifBlank { null },
            "destLat" to record.destLat.coerceIn(-90.0, 90.0),
            "destLon" to record.destLon.coerceIn(-180.0, 180.0),
            "airlineIata" to record.airlineIata.take(4),
            "airlineName" to record.airlineName.ifBlank { "Carrier" }.take(80),
            "airlineZh" to record.airlineZh.take(80).ifBlank { null },
            "airlineColor" to record.airlineColor.ifBlank { "#0A84FF" }.take(16),
            "flightNumber" to record.flightNumber.ifBlank { "FF 101" }.take(24),
            "aircraftCode" to record.aircraftCode.take(12),
            "aircraftName" to record.aircraftName.ifBlank { "Aircraft" }.take(80),
            "seat" to record.seat.ifBlank { DEFAULT_CLOUD_SEAT }.take(6),
            "blockDurationMin" to record.blockDurationMin.coerceIn(1, 3000),
            "actualWallSec" to record.actualWallSec.coerceIn(0, 200000),
            "distanceKm" to record.distanceKm.coerceIn(0, 45000),
            "distanceNm" to record.distanceNm.coerceIn(0, 25000),
            "speedMode" to record.speedMode.ifBlank { "1:1" }.take(24),
            "focusGoal" to record.focusGoal.take(200).ifBlank { null },
            "tagId" to record.tagId.ifBlank { "focus" }.take(40),
            "tagLabel" to record.tagLabel.ifBlank { "專注" }.take(30),
            "tagColor" to record.tagColor.ifBlank { "#0A84FF" }.take(16),
            "tagIcon" to record.tagIcon.ifBlank { "✦" }.take(12),
            "focusScore" to record.focusScore?.coerceIn(0, 100),
            "status" to if (record.status == "diverted") "diverted" else "arrived",
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }.mapValues { it.value!! }

    open suspend fun upsertFlightLog(uid: String, record: FlightLogRecord): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Unauthenticated"))
        val col = flightsColRef(uid) ?: return Result.failure(IllegalStateException("Offline build"))
        val safeDocId = sanitizeFlightId(record.id)
        val path = "users/$uid/flights/$safeDocId"
        return try {
            val docRef = col.document(safeDocId)
            val snap = docRef.get().await()
            if (!snap.exists()) {
                docRef.set(buildFlightCreateMap(uid, record)).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "tagId" to record.tagId.ifBlank { "focus" }.take(40),
                    "tagLabel" to record.tagLabel.ifBlank { "專注" }.take(30),
                    "tagColor" to record.tagColor.ifBlank { "#0A84FF" }.take(16),
                    "tagIcon" to record.tagIcon.ifBlank { "✦" }.take(12),
                    "focusGoal" to record.focusGoal.take(200),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (record.focusScore != null) {
                    updates["focusScore"] = record.focusScore.coerceIn(0, 100)
                }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.WRITE, path) }
            Result.failure(e)
        }
    }

    open suspend fun deleteFlightLog(uid: String, flightId: String): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Unauthenticated"))
        val col = flightsColRef(uid) ?: return Result.failure(IllegalStateException("Offline build"))
        val safeDocId = sanitizeFlightId(flightId)
        val path = "users/$uid/flights/$safeDocId"
        return try {
            col.document(safeDocId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.DELETE, path) }
            Result.failure(e)
        }
    }

    open suspend fun deleteFlightLogsBatch(uid: String, flightIds: Collection<String>): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Unauthenticated"))
        val firestore = db ?: return Result.failure(IllegalStateException("Offline build"))
        val col = flightsColRef(uid) ?: return Result.failure(IllegalStateException("Offline build"))
        val safeIds = flightIds.map { sanitizeFlightId(it) }.distinct()
        if (safeIds.isEmpty()) return Result.success(Unit)
        val path = "users/$uid/flights"
        return try {
            for (chunk in CloudSyncPlanner.chunkBatchOperations(safeIds, MAX_FIRESTORE_BATCH_OPS)) {
                val batch = firestore.batch()
                for (docId in chunk) {
                    batch.delete(col.document(docId))
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.DELETE, path) }
            Result.failure(e)
        }
    }

    private sealed interface FlightBatchOp {
        data class SetFlight(val docId: String, val data: Map<String, Any>) : FlightBatchOp
        data class DeleteFlight(val docId: String) : FlightBatchOp
    }

    open suspend fun syncBidirectional(
        uid: String,
        localAccount: PilotAccount,
        localFlights: List<FlightLogRecord>
    ): Result<Pair<PilotAccount, List<FlightLogRecord>>> {
        if (uid.isBlank()) return Result.failure(IllegalStateException("Unauthenticated"))
        val firestore = db ?: return Result.failure(IllegalStateException("Offline build"))
        val col = flightsColRef(uid) ?: return Result.failure(IllegalStateException("Offline build"))
        val flightsPath = "users/$uid/flights"
        return try {
            // 1. Fetch cloud flights, apply deletion tombstones, and compute batch diff
            val snap = col.get().await()
            val cloudFlights = snap.documents.mapNotNull { doc ->
                doc.toObject(FirestoreFlightLog::class.java, ServerTimestampBehavior.ESTIMATE)?.toRecord()
            }
            val tombstones = tombstoneStore.load()
            val plan = CloudSyncPlanner.planFlightSync(
                localFlights = localFlights,
                cloudFlights = cloudFlights,
                tombstones = tombstones
            )

            // Execute uploads and tombstone deletions via WriteBatch chunked safely at <= 500 ops
            val batchOps = buildList<FlightBatchOp> {
                for (localRec in plan.toUpload) {
                    val safeDocId = sanitizeFlightId(localRec.id)
                    add(FlightBatchOp.SetFlight(safeDocId, buildFlightCreateMap(uid, localRec)))
                }
                for (deleteId in plan.toDeleteFromCloudIds) {
                    add(FlightBatchOp.DeleteFlight(deleteId))
                }
            }
            for (chunk in CloudSyncPlanner.chunkBatchOperations(batchOps, MAX_FIRESTORE_BATCH_OPS)) {
                val batch = firestore.batch()
                for (op in chunk) {
                    when (op) {
                        is FlightBatchOp.SetFlight -> batch.set(col.document(op.docId), op.data)
                        is FlightBatchOp.DeleteFlight -> batch.delete(col.document(op.docId))
                    }
                }
                batch.commit().await()
            }

            // 2. Sync account (keep cloud account if local hasn't been locked yet, else upload local)
            // Always preserve local-only themeId and appearanceMode.
            val cloudAcc = fetchUserAccount(uid).getOrNull()
            val resolvedAccount = if (cloudAcc != null && !localAccount.locationLocked && localFlights.isEmpty()) {
                cloudAcc.copy(
                    userId = uid,
                    themeId = localAccount.themeId,
                    appearanceMode = localAccount.appearanceMode
                )
            } else {
                val mergedTags = (localAccount.tags + (cloudAcc?.tags ?: emptyList())).distinctBy { it.id }.take(30)
                val combined = localAccount.copy(userId = uid, tags = mergedTags)
                upsertUserAccount(uid, combined)
                combined
            }

            Result.success(resolvedAccount to plan.mergedFlights)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { handleFirestoreError(e, OperationType.LIST, flightsPath) }
            Result.failure(e)
        }
    }

    private fun sanitizeFlightId(raw: String): String = sanitizeCloudFlightId(raw)
}
