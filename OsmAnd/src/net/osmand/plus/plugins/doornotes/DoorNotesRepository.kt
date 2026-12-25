package net.osmand.plus.plugins.doornotes

import android.util.AtomicFile
import android.util.Xml
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

/**
 * Local offline storage and JSON/GPX import-export repository for DoorNotes.
 */
class DoorNotesRepository(private val app: OsmandApplication) {

	interface NotesChangeListener {
		fun onDoorNotesChanged()
	}

	data class ImportResult(val added: Int, val updated: Int)

	private val lock = Any()
	private val notes = mutableListOf<DoorNote>()
	private val listeners = CopyOnWriteArrayList<NotesChangeListener>()
	private var loaded = false

	private fun getStorageFile(): File {
		return File(app.getAppPath(null), STORAGE_FILE_NAME)
	}

	fun addListener(listener: NotesChangeListener) {
		listeners.addIfAbsent(listener)
	}

	fun removeListener(listener: NotesChangeListener) {
		listeners.remove(listener)
	}

	private fun notifyListeners() {
		app.runInUIThread {
			for (listener in listeners) {
				listener.onDoorNotesChanged()
			}
		}
	}

	fun ensureLoaded() {
		synchronized(lock) {
			if (loaded) return
			notes.clear()
			val file = getStorageFile()
			if (file.exists()) {
				try {
					FileInputStream(file).use { input ->
						val parsed = parseJson(input.readBytes().toString(StandardCharsets.UTF_8))
						notes.addAll(parsed)
					}
				} catch (e: Exception) {
					LOG.error("Failed to load door notes", e)
				}
			}
			loaded = true
		}
	}

	fun getAllNotes(): List<DoorNote> {
		ensureLoaded()
		synchronized(lock) {
			return notes.sortedByDescending { it.updatedAt }.map { it.copy() }
		}
	}

	fun getNoteById(id: String?): DoorNote? {
		if (id.isNullOrBlank()) return null
		ensureLoaded()
		synchronized(lock) {
			return notes.firstOrNull { it.id == id }?.copy()
		}
	}

	fun upsert(note: DoorNote): DoorNote {
		ensureLoaded()
		val now = System.currentTimeMillis()
		val saved = note.copy(
			id = note.id.ifBlank { UUID.randomUUID().toString() },
			createdAt = if (note.createdAt > 0) note.createdAt else now,
			updatedAt = now,
			elevatorCode = if (note.sameElevatorCode) note.doorCode else note.elevatorCode
		)
		synchronized(lock) {
			val idx = notes.indexOfFirst { it.id == saved.id }
			if (idx >= 0) {
				notes[idx] = saved
			} else {
				notes.add(saved)
			}
			saveLocked()
		}
		notifyListeners()
		return saved.copy()
	}

	fun updatePosition(id: String, latitude: Double, longitude: Double): DoorNote? {
		ensureLoaded()
		var updated: DoorNote? = null
		synchronized(lock) {
			val idx = notes.indexOfFirst { it.id == id }
			if (idx >= 0) {
				val current = notes[idx]
				updated = current.copy(
					latitude = latitude,
					longitude = longitude,
					updatedAt = System.currentTimeMillis()
				)
				notes[idx] = updated!!
				saveLocked()
			}
		}
		if (updated != null) {
			notifyListeners()
		}
		return updated?.copy()
	}

	fun delete(id: String): Boolean {
		ensureLoaded()
		var removed: Boolean
		synchronized(lock) {
			removed = notes.removeAll { it.id == id }
			if (removed) {
				saveLocked()
			}
		}
		if (removed) {
			notifyListeners()
		}
		return removed
	}

	private fun saveLocked() {
		val file = getStorageFile()
		file.parentFile?.mkdirs()
		val atomicFile = AtomicFile(file)
		var fos = atomicFile.startWrite()
		try {
			val json = buildJsonStringLocked()
			fos.write(json.toByteArray(StandardCharsets.UTF_8))
			atomicFile.finishWrite(fos)
		} catch (e: Exception) {
			atomicFile.failWrite(fos)
			LOG.error("Failed to save door notes", e)
		}
	}

	private fun buildJsonStringLocked(): String {
		val root = JSONObject()
		root.put("version", 1)
		root.put("exportedAt", System.currentTimeMillis())
		val array = JSONArray()
		for (n in notes) {
			array.put(n.toJson())
		}
		root.put("notes", array)
		return root.toString(2)
	}

	fun exportJson(outputStream: OutputStream) {
		ensureLoaded()
		val json = synchronized(lock) { buildJsonStringLocked() }
		OutputStreamWriter(outputStream, StandardCharsets.UTF_8).use { writer ->
			writer.write(json)
			writer.flush()
		}
	}

	fun exportGpx(outputStream: OutputStream) {
		val snapshot = getAllNotes()
		val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
			timeZone = TimeZone.getTimeZone("UTC")
		}
		OutputStreamWriter(outputStream, StandardCharsets.UTF_8).use { w ->
			w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
			w.write("<gpx version=\"1.1\" creator=\"OsmAnd DoorNotes\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:osmand=\"https://osmand.net\">\n")
			for (n in snapshot) {
				val title = n.getDisplayTitle(app)
				val desc = n.getFormattedDescription(app)
				w.write("  <wpt lat=\"${n.latitude}\" lon=\"${n.longitude}\">\n")
				w.write("    <time>${escapeXml(isoFormat.format(Date(n.updatedAt)))}</time>\n")
				w.write("    <name>${escapeXml(title)}</name>\n")
				if (desc.isNotBlank()) {
					w.write("    <desc>${escapeXml(desc)}</desc>\n")
				}
				w.write("    <extensions>\n")
				w.write("      <osmand:door_note_id>${escapeXml(n.id)}</osmand:door_note_id>\n")
				if (n.address.isNotBlank()) {
					w.write("      <osmand:address>${escapeXml(n.address)}</osmand:address>\n")
				}
				if (n.entrance.isNotBlank()) {
					w.write("      <osmand:entrance>${escapeXml(n.entrance)}</osmand:entrance>\n")
				}
				if (n.doorCode.isNotBlank()) {
					w.write("      <osmand:door_code>${escapeXml(n.doorCode)}</osmand:door_code>\n")
				}
				if (n.intercom.isNotBlank()) {
					w.write("      <osmand:intercom>${escapeXml(n.intercom)}</osmand:intercom>\n")
				}
				if (n.elevatorCode.isNotBlank()) {
					w.write("      <osmand:elevator_code>${escapeXml(n.elevatorCode)}</osmand:elevator_code>\n")
				}
				w.write("      <osmand:same_elevator_code>${n.sameElevatorCode}</osmand:same_elevator_code>\n")
				if (n.note.isNotBlank()) {
					w.write("      <osmand:note>${escapeXml(n.note)}</osmand:note>\n")
				}
				w.write("      <osmand:created_at>${n.createdAt}</osmand:created_at>\n")
				w.write("      <osmand:updated_at>${n.updatedAt}</osmand:updated_at>\n")
				w.write("    </extensions>\n")
				w.write("  </wpt>\n")
			}
			w.write("</gpx>\n")
			w.flush()
		}
	}

	fun importFromStream(inputStream: InputStream): ImportResult {
		val content = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8)).use { it.readText() }
		val trimmed = content.trimStart()
		val importedNotes = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
			parseJson(content)
		} else {
			parseGpx(content)
		}

		ensureLoaded()
		var added = 0
		var updated = 0
		synchronized(lock) {
			for (incoming in importedNotes) {
				val existingIdx = notes.indexOfFirst {
					it.id == incoming.id || (
						abs(it.latitude - incoming.latitude) < 1e-6 &&
							abs(it.longitude - incoming.longitude) < 1e-6 &&
							it.entrance == incoming.entrance &&
							it.doorCode == incoming.doorCode
						)
				}
				if (existingIdx >= 0) {
					val existing = notes[existingIdx]
					if (incoming.updatedAt >= existing.updatedAt) {
						notes[existingIdx] = incoming.copy(id = existing.id)
						updated++
					}
				} else {
					notes.add(incoming)
					added++
				}
			}
			if (added > 0 || updated > 0) {
				saveLocked()
			}
		}
		if (added > 0 || updated > 0) {
			notifyListeners()
		}
		return ImportResult(added, updated)
	}

	private fun parseJson(text: String): List<DoorNote> {
		val result = mutableListOf<DoorNote>()
		val trimmed = text.trim()
		if (trimmed.isEmpty()) return result
		val array = if (trimmed.startsWith("[")) {
			JSONArray(trimmed)
		} else {
			val root = JSONObject(trimmed)
			root.optJSONArray("notes") ?: JSONArray()
		}
		for (i in 0 until array.length()) {
			val obj = array.optJSONObject(i) ?: continue
			result.add(DoorNote.fromJson(obj))
		}
		return result
	}

	private fun parseGpx(xml: String): List<DoorNote> {
		val result = mutableListOf<DoorNote>()
		val parser = Xml.newPullParser()
		parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
		parser.setInput(xml.reader())

		var current: DoorNote? = null
		var currentTag = ""
		var wptName = ""
		var wptDesc = ""
		var eventType = parser.eventType
		while (eventType != XmlPullParser.END_DOCUMENT) {
			when (eventType) {
				XmlPullParser.START_TAG -> {
					currentTag = parser.name ?: ""
					if (currentTag == "wpt") {
						val lat = parser.getAttributeValue(null, "lat")?.toDoubleOrNull() ?: 0.0
						val lon = parser.getAttributeValue(null, "lon")?.toDoubleOrNull() ?: 0.0
						current = DoorNote(latitude = lat, longitude = lon)
						wptName = ""
						wptDesc = ""
					}
				}
				XmlPullParser.TEXT -> {
					val value = parser.text ?: ""
					val item = current
					if (item != null && value.isNotEmpty()) {
						when (currentTag) {
							"name" -> wptName += value
							"desc" -> wptDesc += value
							"osmand:door_note_id", "door_note_id" -> item.id = value.trim()
							"osmand:address", "address" -> item.address += value
							"osmand:entrance", "entrance" -> item.entrance += value
							"osmand:door_code", "door_code" -> item.doorCode += value
							"osmand:intercom", "intercom" -> item.intercom += value
							"osmand:elevator_code", "elevator_code" -> item.elevatorCode += value
							"osmand:same_elevator_code", "same_elevator_code" -> item.sameElevatorCode = value.trim().toBoolean()
							"osmand:note", "note" -> item.note += value
							"osmand:created_at", "created_at" -> item.createdAt = value.trim().toLongOrNull() ?: item.createdAt
							"osmand:updated_at", "updated_at" -> item.updatedAt = value.trim().toLongOrNull() ?: item.updatedAt
						}
					}
				}
				XmlPullParser.END_TAG -> {
					if (parser.name == "wpt" && current != null) {
						val item = current
						if (!item.hasAnyContent()) {
							if (wptDesc.isNotBlank()) {
								item.note = wptDesc.trim()
							} else if (wptName.isNotBlank()) {
								item.note = wptName.trim()
							}
						}
						if (item.sameElevatorCode && item.elevatorCode.isBlank()) {
							item.elevatorCode = item.doorCode
						}
						result.add(item)
						current = null
					}
					currentTag = ""
				}
			}
			eventType = parser.next()
		}
		return result
	}

	private fun escapeXml(value: String): String {
		return value
			.replace("&", "&amp;")
			.replace("<", "&lt;")
			.replace(">", "&gt;")
			.replace("\"", "&quot;")
			.replace("'", "&apos;")
	}

	companion object {
		private val LOG = PlatformUtil.getLog(DoorNotesRepository::class.java)
		private const val STORAGE_FILE_NAME = "door_notes.json"
	}
}
