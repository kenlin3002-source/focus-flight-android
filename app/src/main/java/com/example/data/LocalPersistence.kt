package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant

@Entity(tableName = "flight_logs")
data class FlightLogEntity(
    @PrimaryKey val id: String,
    val completedAtIso: String,
    val originIata: String,
    val originCity: String,
    val originCountry: String,
    val originLat: Double,
    val originLon: Double,
    val destIata: String,
    val destCity: String,
    val destCountry: String,
    val destLat: Double,
    val destLon: Double,
    val airlineIata: String,
    val airlineName: String,
    val airlineZh: String,
    val airlineColor: String,
    val flightNumber: String,
    val aircraftCode: String,
    val aircraftName: String,
    val seat: String,
    val blockDurationMin: Int,
    val actualWallSec: Int,
    val distanceKm: Int,
    val distanceNm: Int,
    val speedMode: String,
    val focusGoal: String,
    val tagId: String,
    val tagLabel: String,
    val tagColor: String,
    val tagIcon: String,
    val focusScore: Int?,
    val status: String,
    val operationMode: String = OperationMode.COMMERCIAL.id
)

fun FlightLogEntity.toModel(): FlightLogRecord = FlightLogRecord(
    id = id,
    completedAtIso = completedAtIso,
    originIata = originIata,
    originCity = originCity,
    originCountry = originCountry,
    originLat = originLat,
    originLon = originLon,
    destIata = destIata,
    destCity = destCity,
    destCountry = destCountry,
    destLat = destLat,
    destLon = destLon,
    airlineIata = airlineIata,
    airlineName = airlineName,
    airlineZh = airlineZh,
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
    focusGoal = focusGoal,
    tagId = tagId,
    tagLabel = tagLabel,
    tagColor = tagColor,
    tagIcon = tagIcon,
    focusScore = focusScore,
    status = status,
    operationMode = OperationMode.fromId(operationMode).id
)

fun FlightLogRecord.toEntity(): FlightLogEntity = FlightLogEntity(
    id = id,
    completedAtIso = completedAtIso,
    originIata = originIata,
    originCity = originCity,
    originCountry = originCountry,
    originLat = originLat,
    originLon = originLon,
    destIata = destIata,
    destCity = destCity,
    destCountry = destCountry,
    destLat = destLat,
    destLon = destLon,
    airlineIata = airlineIata,
    airlineName = airlineName,
    airlineZh = airlineZh,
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
    focusGoal = focusGoal,
    tagId = tagId,
    tagLabel = tagLabel,
    tagColor = tagColor,
    tagIcon = tagIcon,
    focusScore = focusScore,
    status = status,
    operationMode = OperationMode.fromId(operationMode).id
)

@Dao
interface FlightLogDao {
    @Query("SELECT * FROM flight_logs ORDER BY completedAtIso DESC")
    fun observeAll(): Flow<List<FlightLogEntity>>

    @Query("SELECT * FROM flight_logs ORDER BY completedAtIso DESC")
    suspend fun getAll(): List<FlightLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FlightLogEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<FlightLogEntity>)

    @Query("DELETE FROM flight_logs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM flight_logs")
    suspend fun clearAll()
}

@Database(entities = [FlightLogEntity::class], version = 2, exportSchema = false)
abstract class FocusFlightDatabase : RoomDatabase() {
    abstract fun flightLogDao(): FlightLogDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE flight_logs ADD COLUMN operationMode TEXT NOT NULL DEFAULT 'commercial'"
                )
            }
        }

        @Volatile
        private var INSTANCE: FocusFlightDatabase? = null

        fun getInstance(context: Context): FocusFlightDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    FocusFlightDatabase::class.java,
                    "focus_flight_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build().also { INSTANCE = it }
            }
    }
}

private val Context.pilotDataStore: DataStore<Preferences> by preferencesDataStore(name = "focus_flight_profile_v2")

class ProfilePreferencesStore(
    private val context: Context,
    private val dataStoreOverride: DataStore<Preferences>? = null
) {
    private val dataStore: DataStore<Preferences>
        get() = dataStoreOverride ?: context.pilotDataStore

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val accountKey = stringPreferencesKey("pilot_account_json")
    private val onboardingCompletedKey = booleanPreferencesKey("onboarding_completed")

    val accountFlow: Flow<PilotAccount> = dataStore.data.map { prefs ->
        val raw = prefs[accountKey]
        if (raw.isNullOrBlank()) {
            PilotAccount()
        } else {
            runCatching { json.decodeFromString<PilotAccount>(raw) }.getOrDefault(PilotAccount())
        }
    }

    val onboardingCompletedFlow: Flow<Boolean> = dataStore.data.map { prefs ->
        prefs[onboardingCompletedKey] ?: false
    }

    suspend fun getAccount(): PilotAccount = accountFlow.first()

    suspend fun hasSavedAccount(): Boolean = dataStore.data.map { prefs ->
        !prefs[accountKey].isNullOrBlank()
    }.first()

    suspend fun isOnboardingCompleted(): Boolean = onboardingCompletedFlow.first()

    suspend fun getOnboardingCompletedOrNull(): Boolean? = dataStore.data.map { prefs ->
        prefs[onboardingCompletedKey]
    }.first()

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[onboardingCompletedKey] = completed
        }
    }

    suspend fun saveAccount(account: PilotAccount) {
        dataStore.edit { prefs ->
            prefs[accountKey] = json.encodeToString(account)
        }
    }

    suspend fun updateAccount(transform: (PilotAccount) -> PilotAccount): PilotAccount {
        var updated = PilotAccount()
        dataStore.edit { prefs ->
            val current = prefs[accountKey]?.let {
                runCatching { json.decodeFromString<PilotAccount>(it) }.getOrNull()
            } ?: PilotAccount()
            updated = transform(current)
            prefs[accountKey] = json.encodeToString(updated)
        }
        return updated
    }
}

@Serializable
data class FocusFlightBackupV2(
    val app: String = "FocusFlight",
    val schemaVersion: Int = 2,
    val exportedAt: String = Instant.now().toString(),
    val account: PilotAccount,
    val logbook: List<FlightLogRecord>
)

data class BackupImportResult(
    val importedCount: Int,
    val totalAfterCount: Int,
    val accountUpdated: Boolean
)

/**
 * Full bidirectional compatibility with both Web Schema v2 (nested profile/pilotState/preferences)
 * and native Android flat PilotAccount exports.
 */
object BackupManager {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun exportJson(account: PilotAccount, logbook: List<FlightLogRecord>): String {
        val payload = FocusFlightBackupV2(
            app = "FocusFlight",
            schemaVersion = 2,
            exportedAt = Instant.now().toString(),
            account = account,
            logbook = logbook
        )
        return json.encodeToString(payload)
    }

    fun parseBackupJson(raw: String): Pair<PilotAccount?, List<FlightLogRecord>> {
        val el = json.parseToJsonElement(raw)
        if (el is JsonArray) {
            return null to el.mapNotNull { parseLooseRecord(it as? JsonObject) }
        }
        val obj = el.jsonObject
        val accObj = obj["account"] as? JsonObject
        val isNestedWeb = accObj != null && (accObj["profile"] is JsonObject || accObj["pilotState"] is JsonObject)
        if (!isNestedWeb) {
            val strict = runCatching { json.decodeFromString<FocusFlightBackupV2>(raw) }.getOrNull()
            if (strict != null && (strict.logbook.isNotEmpty() || accObj != null)) {
                return strict.account to strict.logbook
            }
        }
        val parsedAccount = accObj?.let { parseLooseAccount(it) }
        val logArr = obj["logbook"]?.jsonArray ?: JsonArray(emptyList())
        val parsedLogs = logArr.mapNotNull { parseLooseRecord(it as? JsonObject) }
        return parsedAccount to parsedLogs
    }

    fun mergeDedupe(
        existing: List<FlightLogRecord>,
        incoming: List<FlightLogRecord>
    ): Pair<List<FlightLogRecord>, Int> {
        val byId = LinkedHashMap<String, FlightLogRecord>()
        val seenSig = HashSet<String>()
        fun signature(r: FlightLogRecord) = "${r.completedAtIso}|${r.flightNumber}|${r.originIata}|${r.destIata}"

        for (r in existing) {
            byId[r.id] = r
            seenSig.add(signature(r))
        }
        var added = 0
        for (r in incoming) {
            val sig = signature(r)
            if (r.id !in byId && sig !in seenSig) {
                byId[r.id] = r
                seenSig.add(sig)
                added++
            }
        }
        val merged = byId.values.sortedByDescending { it.completedAtIso }
        return merged to added
    }

    private fun parseLooseAccount(o: JsonObject): PilotAccount {
        val prof = o["profile"] as? JsonObject
        val pilotState = o["pilotState"] as? JsonObject
        val prefs = o["preferences"] as? JsonObject
        val loc = o["location"] as? JsonObject
        val tagsArr = o["tags"] as? JsonArray

        val tags = tagsArr?.mapNotNull { tEl ->
            val t = tEl as? JsonObject ?: return@mapNotNull null
            val id = t["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val name = t["name"]?.jsonPrimitive?.content ?: id
            val color = t["color"]?.jsonPrimitive?.content ?: "#F2AD84"
            val icon = t["icon"]?.jsonPrimitive?.content ?: "target"
            FocusTag(id, name, color, icon)
        }?.takeIf { it.isNotEmpty() } ?: PilotAccount.DefaultTags

        val displayName = o["displayName"]?.jsonPrimitive?.content
            ?: prof?.get("displayName")?.jsonPrimitive?.content
            ?: "專注機長"
        val passengerName = o["passengerName"]?.jsonPrimitive?.content
            ?: prof?.get("passengerName")?.jsonPrimitive?.content
            ?: "PILOT/FOCUS"
        val homeBase = (o["homeBase"]?.jsonPrimitive?.content
            ?: prof?.get("homeBase")?.jsonPrimitive?.content
            ?: "TPE").uppercase().take(3)
        val currentAirport = (o["currentAirport"]?.jsonPrimitive?.content
            ?: pilotState?.get("currentAirport")?.jsonPrimitive?.content
            ?: loc?.get("iata")?.jsonPrimitive?.content
            ?: homeBase).uppercase().take(3)
        val locationLocked = o["locationLocked"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: pilotState?.get("locationLocked")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: pilotState?.get("locked")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: loc?.get("locked")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
            ?: false

        return PilotAccount(
            userId = o["userId"]?.jsonPrimitive?.content ?: "FF-LOCAL-001",
            displayName = displayName,
            passengerName = passengerName,
            homeBase = homeBase,
            avatarIcon = o["avatarIcon"]?.jsonPrimitive?.content
                ?: prof?.get("avatarIcon")?.jsonPrimitive?.content ?: "target",
            avatarColor = o["avatarColor"]?.jsonPrimitive?.content
                ?: prof?.get("avatarColor")?.jsonPrimitive?.content ?: "#F2AD84",
            currentAirport = currentAirport,
            locationLocked = locationLocked,
            defaultSeat = o["defaultSeat"]?.jsonPrimitive?.content
                ?: prefs?.get("defaultSeat")?.jsonPrimitive?.content ?: "31F",
            defaultCabin = o["defaultCabin"]?.jsonPrimitive?.content
                ?: prefs?.get("defaultCabin")?.jsonPrimitive?.content ?: "ECONOMY",
            autoCabinAudio = o["autoCabinAudio"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                ?: prefs?.get("autoCabinAudio")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                ?: prefs?.get("autoStartAudio")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                ?: prefs?.get("autoAudio")?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                ?: true,
            chimeEnabled = o["chimeEnabled"]?.jsonPrimitive?.content?.toBooleanStrictOrNull()
                ?: (prefs?.get("chimeEnabled")?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: true),
            language = (o["language"]?.jsonPrimitive?.content
                ?: prefs?.get("language")?.jsonPrimitive?.content ?: "zh-Hant").let {
                if (it == "en") "en" else "zh-Hant"
            },
            themeId = o["themeId"]?.jsonPrimitive?.content
                ?: prefs?.get("themeId")?.jsonPrimitive?.content ?: "noir",
            appearanceMode = o["appearanceMode"]?.jsonPrimitive?.content
                ?: prefs?.get("appearanceMode")?.jsonPrimitive?.content ?: "system",
            tags = tags
        )
    }

    private fun parseLooseRecord(o: JsonObject?): FlightLogRecord? {
        if (o == null) return null
        val id = o["id"]?.jsonPrimitive?.content?.replace(Regex("[^a-zA-Z0-9_\\-]"), "")
            ?.take(64)?.ifBlank { null } ?: "fl_${System.currentTimeMillis()}_${(1000..9999).random()}"
        val completed = o["completedAtIso"]?.jsonPrimitive?.content
            ?: o["completedAt"]?.jsonPrimitive?.content
            ?: Instant.now().toString()
        val origObj = o["origin"] as? JsonObject
        val destObj = o["dest"] as? JsonObject
        val alObj = o["airline"] as? JsonObject
        val acObj = o["aircraft"] as? JsonObject
        val tagObj = o["tag"] as? JsonObject

        val originIata = (o["originIata"]?.jsonPrimitive?.content ?: origObj?.get("iata")?.jsonPrimitive?.content ?: "TPE").uppercase().take(3)
        val destIata = (o["destIata"]?.jsonPrimitive?.content ?: destObj?.get("iata")?.jsonPrimitive?.content ?: "NRT").uppercase().take(3)

        return FlightLogRecord(
            id = id,
            completedAtIso = completed,
            originIata = originIata,
            originCity = o["originCity"]?.jsonPrimitive?.content ?: origObj?.get("city")?.jsonPrimitive?.content ?: originIata,
            originCountry = o["originCountry"]?.jsonPrimitive?.content ?: origObj?.get("country")?.jsonPrimitive?.content ?: "",
            originLat = o["originLat"]?.jsonPrimitive?.doubleOrNull ?: origObj?.get("lat")?.jsonPrimitive?.doubleOrNull ?: 0.0,
            originLon = o["originLon"]?.jsonPrimitive?.doubleOrNull ?: origObj?.get("lon")?.jsonPrimitive?.doubleOrNull ?: 0.0,
            destIata = destIata,
            destCity = o["destCity"]?.jsonPrimitive?.content ?: destObj?.get("city")?.jsonPrimitive?.content ?: destIata,
            destCountry = o["destCountry"]?.jsonPrimitive?.content ?: destObj?.get("country")?.jsonPrimitive?.content ?: "",
            destLat = o["destLat"]?.jsonPrimitive?.doubleOrNull ?: destObj?.get("lat")?.jsonPrimitive?.doubleOrNull ?: 0.0,
            destLon = o["destLon"]?.jsonPrimitive?.doubleOrNull ?: destObj?.get("lon")?.jsonPrimitive?.doubleOrNull ?: 0.0,
            airlineIata = (o["airlineIata"]?.jsonPrimitive?.content ?: alObj?.get("iata")?.jsonPrimitive?.content ?: "BR").take(4),
            airlineName = o["airlineName"]?.jsonPrimitive?.content ?: alObj?.get("name")?.jsonPrimitive?.content ?: "Carrier",
            airlineZh = o["airlineZh"]?.jsonPrimitive?.content ?: alObj?.get("zh")?.jsonPrimitive?.content ?: "",
            airlineColor = o["airlineColor"]?.jsonPrimitive?.content ?: alObj?.get("color")?.jsonPrimitive?.content ?: "#F2AD84",
            flightNumber = o["flightNumber"]?.jsonPrimitive?.content ?: "FF 101",
            aircraftCode = o["aircraftCode"]?.jsonPrimitive?.content ?: acObj?.get("code")?.jsonPrimitive?.content ?: "A320",
            aircraftName = o["aircraftName"]?.jsonPrimitive?.content ?: acObj?.get("name")?.jsonPrimitive?.content ?: "Airbus A320neo",
            seat = (o["seat"]?.jsonPrimitive?.content ?: "31F").take(6),
            blockDurationMin = (o["blockDurationMin"]?.jsonPrimitive?.intOrNull ?: 60).coerceIn(1, 3000),
            actualWallSec = (o["actualWallSec"]?.jsonPrimitive?.intOrNull ?: 3600).coerceIn(0, 200000),
            distanceKm = (o["distanceKm"]?.jsonPrimitive?.intOrNull ?: 500).coerceIn(0, 45000),
            distanceNm = (o["distanceNm"]?.jsonPrimitive?.intOrNull ?: 270).coerceIn(0, 25000),
            speedMode = o["speedMode"]?.jsonPrimitive?.content ?: "1:1",
            focusGoal = (o["focusGoal"]?.jsonPrimitive?.content ?: "").take(200),
            tagId = o["tagId"]?.jsonPrimitive?.content ?: tagObj?.get("id")?.jsonPrimitive?.content ?: "focus",
            tagLabel = o["tagLabel"]?.jsonPrimitive?.content ?: tagObj?.get("name")?.jsonPrimitive?.content ?: "專注",
            tagColor = o["tagColor"]?.jsonPrimitive?.content ?: tagObj?.get("color")?.jsonPrimitive?.content ?: "#F2AD84",
            tagIcon = o["tagIcon"]?.jsonPrimitive?.content ?: tagObj?.get("icon")?.jsonPrimitive?.content ?: "target",
            focusScore = o["focusScore"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 100),
            status = if (o["status"]?.jsonPrimitive?.content == "diverted") "diverted" else "arrived",
            operationMode = OperationMode.fromId(o["operationMode"]?.jsonPrimitive?.content).id
        )
    }
}
