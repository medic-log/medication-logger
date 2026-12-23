package com.mediclog.medicationlogger.data

import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Stores everything as one JSON file, written atomically so a crash can't leave half a file. */
class JsonFileMedicationStore(
    private val file: File,
    private val clock: Clock = Clock.systemUTC(),
) : MedicationStore {
    private val atomicFile = AtomicFile(file)

    override fun load(): MedicationData {
        // readFully() restores the backup a save interrupted by a crash leaves, so the file's absence isn't checked
        return try {
            atomicFile.readFully().decodeToString().let(::JSONObject).toMedicationData()
        } catch (_: FileNotFoundException) {
            MedicationData()
        } catch (_: IOException) {
            setAsideUnreadableFile()
        } catch (_: JSONException) {
            setAsideUnreadableFile()
        } catch (_: DateTimeException) {
            // Also a DateTimeParseException, and what ZoneOffset.of throws for a bad offset
            setAsideUnreadableFile()
        } catch (_: IllegalArgumentException) {
            setAsideUnreadableFile()
        }
    }

    override fun save(data: MedicationData) {
        val stream = atomicFile.startWrite()
        try {
            stream.write(data.toJson().toString().encodeToByteArray())
            atomicFile.finishWrite(stream)
        } catch (exception: IOException) {
            atomicFile.failWrite(stream)
            throw exception
        }
    }

    // Starting empty would overwrite the file on the next save, so it's kept for recovery, each under its own time
    private fun setAsideUnreadableFile(): MedicationData {
        file.renameTo(File(file.path + ".unreadable-" + SET_ASIDE_TIME.format(clock.instant())))
        return MedicationData()
    }
}

private fun MedicationData.toJson() = recordsToJson()
    .put("reminderSettings", reminderSettings.toJson())
    .put("isTutorialDone", isTutorialDone)
    .put("dateStyle", dateStyle.name)

private fun JSONObject.toMedicationData(): MedicationData {
    val reminderSettings = getJSONObject("reminderSettings").toReminderSettings()
    return toRecords(reminderSettings.refillTime).copy(
        reminderSettings = reminderSettings,
        // Files saved before the tutorial existed show it once too
        isTutorialDone = optBoolean("isTutorialDone", false),
        // Files saved before the date style could be chosen show year-month-day, as the app did then
        dateStyle = DateStyle.entries.find { it.name == optString("dateStyle") } ?: DateStyle.YEAR_MONTH_DAY,
    )
}

/** The prescriptions, boxes, refills and misses alone, as the file and exports hold them. */
internal fun MedicationData.recordsToJson(): JSONObject = JSONObject()
    .put("prescriptions", prescriptions.toJsonArray { it.toJson() })
    .put("boxes", boxes.toJsonArray { it.toJson() })
    .put("refills", refills.toJsonArray { it.toJson() })
    .put("misses", misses.toJsonArray { it.toJson() })

/**
 * Reads what [recordsToJson] writes, with everything else at its default. What follows from the boxes is worked out
 * again, as older files stored it and hand-edited ones can disagree. Refills saved before they had a time are given
 * [refillTime], the refill time in Settings, and keep it from the next save on.
 */
internal fun JSONObject.toRecords(refillTime: LocalTime) = MedicationData(
    prescriptions = getJSONArray("prescriptions").map { it.toPrescription() },
    boxes = getJSONArray("boxes").map { it.toBox() },
    refills = getJSONArray("refills").map { it.toRefill(refillTime) },
    misses = getJSONArray("misses").map { it.toMiss() },
).withPrescriptionTotals()

private const val YEAR_MONTH_LENGTH = 7

private val SET_ASIDE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

private fun Prescription.toJson() = JSONObject()
    .put("id", id)
    .put("medication", medication)
    .put("prescribedDate", prescribedDate.toString())
    .put("prescribedBy", prescribedBy)
    .put("pharmacy", pharmacy)
    .put("pillsPerBox", pillsPerBox)
    .put("boxesPerRepetition", boxesPerRepetition)
    .put("boxesTotal", boxesTotal)
    .put("orderedDate", orderedDate?.toString())
    .put("notes", notes)

private fun JSONObject.toPrescription(): Prescription {
    val boxesPerRepetition = getInt("boxesPerRepetition")
    return Prescription(
        id = getLong("id"),
        // Files and exports from before it was added don't have it
        medication = optString("medication"),
        prescribedDate = LocalDate.parse(getString("prescribedDate")),
        prescribedBy = getString("prescribedBy"),
        pharmacy = getString("pharmacy"),
        pillsPerBox = getInt("pillsPerBox"),
        boxesPerRepetition = boxesPerRepetition,
        // Files saved before boxes were counted have whole repetitions instead
        boxesTotal = if (has("boxesTotal")) getInt("boxesTotal") else getInt("repetitionsTotal") * boxesPerRepetition,
        orderedDate = dateOrNull("orderedDate"),
        // Files saved before notes existed don't have them
        notes = optString("notes", ""),
    )
}

private fun Box.toJson() = JSONObject()
    .put("id", id)
    .put("prescriptionId", prescriptionId)
    .put("boxNumber", boxNumber)
    .put("boughtDate", boughtDate.toString())
    .put("pillsLeft", pillsLeft)
    .put("pillsTotal", pillsTotal)
    .put("isExtra", isExtra)
    .put("openDate", openDate?.toString())
    .put("expiryDate", expiryDate?.toString())
    .put("notes", notes)

private fun JSONObject.toBox() = Box(
    id = getLong("id"),
    prescriptionId = longOrNull("prescriptionId"),
    boxNumber = getInt("boxNumber"),
    boughtDate = LocalDate.parse(getString("boughtDate")),
    pillsLeft = getInt("pillsLeft"),
    pillsTotal = getInt("pillsTotal"),
    isExtra = getBoolean("isExtra"),
    openDate = dateOrNull("openDate"),
    expiryDate = yearMonthOrNull("expiryDate"),
    // Files saved before notes existed don't have them
    notes = optString("notes", ""),
)

private fun Refill.toJson() = JSONObject()
    .put("id", id)
    .put("boxId", boxId)
    .put("prescriptionId", prescriptionId)
    .put("date", date.toString())
    .put("time", time.toString())
    .put("amount", amount)
    .put("amountRemaining", amountRemaining)
    .put("notes", notes)

private fun JSONObject.toRefill(defaultTime: LocalTime) = Refill(
    id = getLong("id"),
    boxId = longOrNull("boxId"),
    prescriptionId = longOrNull("prescriptionId"),
    date = LocalDate.parse(getString("date")),
    time = if (has("time")) LocalTime.parse(getString("time")) else defaultTime,
    amount = getInt("amount"),
    amountRemaining = getInt("amountRemaining"),
    // Files saved before notes existed don't have them
    notes = optString("notes", ""),
)

private fun JSONObject.longOrNull(name: String) = if (isNull(name)) null else getLong(name)

private fun MedicationMiss.toJson() = JSONObject()
    .put("id", id)
    .put("date", date.toString())
    .put("kind", kind.name)
    .put("time", time?.toString() ?: JSONObject.NULL)

private fun JSONObject.toMiss() = MedicationMiss(
    id = getLong("id"),
    date = LocalDate.parse(getString("date")),
    kind = MedicationMiss.Kind.valueOf(getString("kind")),
    time = if (has("time") && !isNull("time")) LocalTime.parse(getString("time")) else null,
)

private fun ReminderSettings.toJson() = JSONObject()
    .put("isRefillEnabled", isRefillEnabled)
    .put("refillDay", refillDay.name)
    .put("refillTime", refillTime.toString())
    .put("isPickupEnabled", isPickupEnabled)
    .put("pickupDaysAfterOrder", pickupDaysAfterOrder)
    .put("isRunOutEnabled", isRunOutEnabled)
    .put("runOutDaysBefore", runOutDaysBefore)
    .put("isPillEnabled", isPillEnabled)
    .put("pillTime", pillTime.toString())
    .put("isExpiryEnabled", isExpiryEnabled)
    .put("expiryDaysBefore", expiryDaysBefore)
    .put("utcOffset", utcOffset?.id)

private fun JSONObject.toReminderSettings() = ReminderSettings(
    isRefillEnabled = getBoolean("isRefillEnabled"),
    refillDay = DayOfWeek.valueOf(getString("refillDay")),
    refillTime = LocalTime.parse(getString("refillTime")),
    isPickupEnabled = getBoolean("isPickupEnabled"),
    pickupDaysAfterOrder = getInt("pickupDaysAfterOrder"),
    isRunOutEnabled = getBoolean("isRunOutEnabled"),
    runOutDaysBefore = getInt("runOutDaysBefore"),
    // Files saved before the pill reminder existed don't have these
    isPillEnabled = optBoolean("isPillEnabled", ReminderSettings().isPillEnabled),
    pillTime = if (has("pillTime")) LocalTime.parse(getString("pillTime")) else ReminderSettings().pillTime,
    // And files saved before the expiry reminder existed don't have these
    isExpiryEnabled = optBoolean("isExpiryEnabled", ReminderSettings().isExpiryEnabled),
    expiryDaysBefore = optInt("expiryDaysBefore", ReminderSettings().expiryDaysBefore),
    // And files saved before the offset was kept don't have this
    utcOffset = optString("utcOffset").takeIf { it.isNotEmpty() }?.let(ZoneOffset::of),
)

private fun <T> List<T>.toJsonArray(toJson: (T) -> JSONObject) = JSONArray().also { array ->
    forEach { array.put(toJson(it)) }
}

private fun <T> JSONArray.map(transform: (JSONObject) -> T): List<T> =
    List(length()) { transform(getJSONObject(it)) }

// put() leaves null values out, so an absent key means null
private fun JSONObject.dateOrNull(key: String): LocalDate? =
    if (has(key)) LocalDate.parse(getString(key)) else null

// Taking only the year and month also reads the full dates that expiry dates were first saved as
private fun JSONObject.yearMonthOrNull(key: String): YearMonth? =
    if (has(key)) YearMonth.parse(getString(key).take(YEAR_MONTH_LENGTH)) else null
