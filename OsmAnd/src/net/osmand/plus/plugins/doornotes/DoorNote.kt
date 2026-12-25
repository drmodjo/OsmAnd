package net.osmand.plus.plugins.doornotes

import android.content.Context
import net.osmand.data.LatLon
import net.osmand.plus.R
import org.json.JSONObject
import java.io.Serializable
import java.util.UUID

/**
 * Local offline note attached to a building/entrance coordinate.
 */
data class DoorNote(
	var id: String = UUID.randomUUID().toString(),
	var latitude: Double = 0.0,
	var longitude: Double = 0.0,
	var address: String = "",
	var entrance: String = "",
	var doorCode: String = "",
	var intercom: String = "",
	var elevatorCode: String = "",
	var sameElevatorCode: Boolean = false,
	var note: String = "",
	var createdAt: Long = System.currentTimeMillis(),
	var updatedAt: Long = System.currentTimeMillis()
) : Serializable {

	fun getLocation(): LatLon = LatLon(latitude, longitude)

	fun effectiveElevatorCode(): String = if (sameElevatorCode) doorCode else elevatorCode

	fun hasAnyContent(): Boolean {
		return entrance.isNotBlank()
				|| doorCode.isNotBlank()
				|| intercom.isNotBlank()
				|| elevatorCode.isNotBlank()
				|| note.isNotBlank()
	}

	fun getDisplayTitle(context: Context): String {
		return when {
			entrance.isNotBlank() -> context.getString(R.string.door_notes_entrance_title, entrance.trim())
			address.isNotBlank() -> address.trim()
			note.isNotBlank() -> note.trim().lineSequence().firstOrNull()?.take(40) ?: context.getString(R.string.door_notes_default_title)
			else -> context.getString(R.string.door_notes_default_title)
		}
	}

	fun getMapLabel(): String {
		val parts = mutableListOf<String>()
		if (entrance.isNotBlank()) {
			parts.add("П${entrance.trim()}")
		}
		if (doorCode.isNotBlank()) {
			parts.add(doorCode.trim())
		} else if (intercom.isNotBlank()) {
			parts.add(intercom.trim())
		} else if (elevatorCode.isNotBlank() && !sameElevatorCode) {
			parts.add(elevatorCode.trim())
		}
		if (parts.isNotEmpty()) {
			return parts.joinToString(" · ")
		}
		return note.trim().lineSequence().firstOrNull()?.take(18) ?: "Заметка"
	}

	fun getFormattedDescription(context: Context): String {
		val lines = mutableListOf<String>()
		if (entrance.isNotBlank()) {
			lines.add("${context.getString(R.string.door_notes_field_entrance)}: ${entrance.trim()}")
		}
		if (sameElevatorCode && doorCode.isNotBlank()) {
			lines.add("${context.getString(R.string.door_notes_field_door_and_elevator)}: ${doorCode.trim()}")
		} else {
			if (doorCode.isNotBlank()) {
				lines.add("${context.getString(R.string.door_notes_field_door_code)}: ${doorCode.trim()}")
			}
			if (elevatorCode.isNotBlank()) {
				lines.add("${context.getString(R.string.door_notes_field_elevator_code)}: ${elevatorCode.trim()}")
			}
		}
		if (intercom.isNotBlank()) {
			lines.add("${context.getString(R.string.door_notes_field_intercom)}: ${intercom.trim()}")
		}
		if (note.isNotBlank()) {
			lines.add("${context.getString(R.string.door_notes_field_note)}: ${note.trim()}")
		}
		return lines.joinToString("\n")
	}

	fun getSummaryLine(context: Context): String {
		val parts = mutableListOf<String>()
		if (sameElevatorCode && doorCode.isNotBlank()) {
			parts.add("${context.getString(R.string.door_notes_short_door_elevator)}: ${doorCode.trim()}")
		} else {
			if (doorCode.isNotBlank()) {
				parts.add("${context.getString(R.string.door_notes_field_door_code)}: ${doorCode.trim()}")
			}
			if (elevatorCode.isNotBlank()) {
				parts.add("${context.getString(R.string.door_notes_field_elevator_code)}: ${elevatorCode.trim()}")
			}
		}
		if (intercom.isNotBlank()) {
			parts.add("${context.getString(R.string.door_notes_field_intercom)}: ${intercom.trim()}")
		}
		if (note.isNotBlank()) {
			parts.add(note.trim())
		}
		return parts.joinToString(" | ")
	}

	fun matchesQuery(queryLower: String): Boolean {
		if (queryLower.isEmpty()) return true
		return entrance.lowercase().contains(queryLower)
				|| doorCode.lowercase().contains(queryLower)
				|| intercom.lowercase().contains(queryLower)
				|| elevatorCode.lowercase().contains(queryLower)
				|| note.lowercase().contains(queryLower)
				|| address.lowercase().contains(queryLower)
	}

	fun toJson(): JSONObject {
		return JSONObject().apply {
			put("id", id)
			put("latitude", latitude)
			put("longitude", longitude)
			put("address", address)
			put("entrance", entrance)
			put("doorCode", doorCode)
			put("intercom", intercom)
			put("elevatorCode", elevatorCode)
			put("sameElevatorCode", sameElevatorCode)
			put("note", note)
			put("createdAt", createdAt)
			put("updatedAt", updatedAt)
		}
	}

	companion object {
		fun fromJson(obj: JSONObject): DoorNote {
			val doorCode = obj.optString("doorCode", "")
			val same = obj.optBoolean("sameElevatorCode", false)
			val elev = obj.optString("elevatorCode", "")
			return DoorNote(
				id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
				latitude = obj.optDouble("latitude", 0.0),
				longitude = obj.optDouble("longitude", 0.0),
				address = obj.optString("address", ""),
				entrance = obj.optString("entrance", ""),
				doorCode = doorCode,
				intercom = obj.optString("intercom", ""),
				elevatorCode = if (same && elev.isBlank()) doorCode else elev,
				sameElevatorCode = same,
				note = obj.optString("note", ""),
				createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
				updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
			)
		}
	}
}
