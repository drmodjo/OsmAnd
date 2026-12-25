package net.osmand.plus.plugins.doornotes

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.myplaces.MyPlacesActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.settings.backend.OsmAndAppCustomization
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.preferences.SwitchPreferenceEx
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DoorNotesSettingsFragment : BaseSettingsFragment() {

	private var plugin: DoorNotesPlugin? = null

	private val exportJsonLauncher = registerForActivityResult(
		ActivityResultContracts.CreateDocument("application/json")
	) { uri ->
		if (uri != null) {
			performExport(uri, isGpx = false)
		}
	}

	private val exportGpxLauncher = registerForActivityResult(
		ActivityResultContracts.CreateDocument("application/gpx+xml")
	) { uri ->
		if (uri != null) {
			performExport(uri, isGpx = true)
		}
	}

	private val importLauncher = registerForActivityResult(
		ActivityResultContracts.OpenDocument()
	) { uri ->
		if (uri != null) {
			performImport(uri)
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)
	}

	override fun setupPreferences() {
		val p = plugin ?: return

		findPreference<SwitchPreferenceEx>(p.INSTANT_TAP_MODE.id)?.apply {
			icon = getContentIcon(R.drawable.ic_action_note_dark)
			description = getString(R.string.door_notes_tap_mode_descr)
		}
		findPreference<SwitchPreferenceEx>(p.SHOW_ON_MAP.id)?.apply {
			icon = getContentIcon(R.drawable.ic_action_marker_dark)
		}
		findPreference<SwitchPreferenceEx>(p.SHOW_LABELS.id)?.apply {
			icon = getContentIcon(R.drawable.ic_action_info_dark)
		}

		findPreference<Preference>(KEY_OPEN_NOTES_LIST)?.apply {
			icon = getActiveIcon(R.drawable.ic_action_folder)
			val count = p.repository.getAllNotes().size
			summary = getString(R.string.door_notes_count_format, count)
		}
		findPreference<Preference>(KEY_EXPORT_JSON)?.icon = getContentIcon(R.drawable.ic_action_gshare_dark)
		findPreference<Preference>(KEY_EXPORT_GPX)?.icon = getContentIcon(R.drawable.ic_action_gshare_dark)
		findPreference<Preference>(KEY_IMPORT_FILE)?.icon = getContentIcon(R.drawable.ic_action_folder)
	}

	override fun onPreferenceChanged(prefId: String) {
		val p = plugin ?: return
		if (p.SHOW_ON_MAP.id == prefId) {
			val mapActivity = mapActivity
			p.updateLayers(requireContext(), mapActivity)
			p.refreshMap()
		} else if (p.SHOW_LABELS.id == prefId) {
			p.refreshMap()
		}
		updateAllSettings()
	}

	override fun onPreferenceClick(preference: Preference): Boolean {
		when (preference.key) {
			KEY_OPEN_NOTES_LIST -> {
				val bundle = Bundle().apply {
					putInt(MyPlacesActivity.TAB_ID, DoorNotesPlugin.DOOR_NOTES_TAB)
				}
				val customization: OsmAndAppCustomization = app.appCustomization
				val intent = Intent(preference.context, customization.myPlacesActivity).apply {
					flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
					putExtra(MapActivity.INTENT_PARAMS, bundle)
				}
				startActivity(intent)
				return true
			}
			KEY_EXPORT_JSON -> {
				val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
				exportJsonLauncher.launch("door_notes_$stamp.json")
				return true
			}
			KEY_EXPORT_GPX -> {
				val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
				exportGpxLauncher.launch("door_notes_$stamp.gpx")
				return true
			}
			KEY_IMPORT_FILE -> {
				importLauncher.launch(arrayOf("*/*"))
				return true
			}
		}
		return super.onPreferenceClick(preference)
	}

	private fun performExport(uri: Uri, isGpx: Boolean) {
		val repo = plugin?.repository ?: return
		try {
			requireContext().contentResolver.openOutputStream(uri)?.use { out ->
				if (isGpx) {
					repo.exportGpx(out)
				} else {
					repo.exportJson(out)
				}
			}
			app.showShortToastMessage(R.string.door_notes_export_success)
		} catch (e: Exception) {
			app.showShortToastMessage(R.string.door_notes_export_error)
		}
	}

	private fun performImport(uri: Uri) {
		val repo = plugin?.repository ?: return
		try {
			val result = requireContext().contentResolver.openInputStream(uri)?.use { input ->
				repo.importFromStream(input)
			}
			if (result != null) {
				plugin?.refreshMap()
				app.showShortToastMessage(
					getString(R.string.door_notes_import_success, result.added, result.updated)
				)
				updateAllSettings()
			}
		} catch (e: Exception) {
			app.showShortToastMessage(R.string.door_notes_import_error)
		}
	}

	override fun getAnalyticsScreen(): String = "door_notes_settings"

	companion object {
		private const val KEY_OPEN_NOTES_LIST = "door_notes_open_list"
		private const val KEY_EXPORT_JSON = "door_notes_export_json"
		private const val KEY_EXPORT_GPX = "door_notes_export_gpx"
		private const val KEY_IMPORT_FILE = "door_notes_import_file"
	}
}
