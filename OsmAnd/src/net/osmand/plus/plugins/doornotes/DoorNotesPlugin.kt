package net.osmand.plus.plugins.doornotes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import androidx.annotation.NonNull
import androidx.annotation.Nullable
import net.osmand.NativeLibrary.RenderedObject
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.MapObject
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.activities.TabActivity.TabItem
import net.osmand.plus.myplaces.MyPlacesActivity
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.layers.PlaceDetailsObject
import net.osmand.plus.widgets.ctxmenu.ContextMenuAdapter
import net.osmand.plus.widgets.ctxmenu.data.ContextMenuItem

class DoorNotesPlugin(app: OsmandApplication) : OsmandPlugin(app) {

	val repository = DoorNotesRepository(app)

	val INSTANT_TAP_MODE: CommonPreference<Boolean> =
		registerBooleanPreference("door_notes_instant_tap_mode", true).makeGlobal().makeShared()
	val SHOW_ON_MAP: CommonPreference<Boolean> =
		registerBooleanPreference("door_notes_show_on_map", true).makeProfile().cache()
	val SHOW_LABELS: CommonPreference<Boolean> =
		registerBooleanPreference("door_notes_show_labels", true).makeProfile().cache()

	private var layer: DoorNotesLayer? = null

	override fun getId(): String = PLUGIN_ID

	override fun getName(): String = app.getString(R.string.door_notes_plugin_name)

	override fun getDescription(linksEnabled: Boolean): CharSequence {
		return app.getString(R.string.door_notes_plugin_description)
	}

	override fun getLogoResourceId(): Int = R.drawable.ic_action_note_dark

	override fun isEnableByDefault(): Boolean = true

	override fun getSettingsScreenType(): SettingsScreenType = SettingsScreenType.DOOR_NOTES_SETTINGS

	override fun getPrefsDescription(): String = app.getString(R.string.door_notes_prefs_descr)

	override fun init(app: OsmandApplication, activity: Activity?): Boolean {
		repository.ensureLoaded()
		return super.init(app, activity)
	}

	@Nullable
	fun getLayer(): DoorNotesLayer? = layer

	override fun registerLayers(context: Context, mapActivity: MapActivity?) {
		val mapView = mapActivity?.mapView ?: app.osmandMap.mapView
		layer?.let { mapView.removeLayer(it) }
		val newLayer = DoorNotesLayer(context, this)
		layer = newLayer
		mapView.addLayer(newLayer, 3.6f)
	}

	override fun updateLayers(context: Context, mapActivity: MapActivity?) {
		val mapView: OsmandMapTileView = mapActivity?.mapView ?: app.osmandMap.mapView
		if (isActive && SHOW_ON_MAP.get()) {
			if (layer == null) {
				registerLayers(context, mapActivity)
			}
		} else {
			layer?.let {
				mapView.removeLayer(it)
				layer = null
			}
		}
	}

	override fun registerMapContextMenuActions(
		@NonNull mapActivity: MapActivity,
		latitude: Double,
		longitude: Double,
		@NonNull adapter: ContextMenuAdapter,
		selectedObj: Any?,
		configureMenu: Boolean
	) {
		if (!isActive) return

		if (selectedObj is DoorNote) {
			adapter.addItem(
				ContextMenuItem(MAP_CONTEXT_MENU_DOOR_NOTE_ID)
					.setTitleId(R.string.shared_string_edit, mapActivity)
					.setIcon(R.drawable.ic_action_edit_dark)
					.setOrder(CONTEXT_MENU_ITEM_ORDER)
					.setListener { _, _, _, _ ->
						DoorNoteBottomSheetDialogFragment.showEdit(mapActivity, selectedObj)
						true
					}
			)
		} else {
			adapter.addItem(
				ContextMenuItem(MAP_CONTEXT_MENU_DOOR_NOTE_ID)
					.setTitleId(R.string.door_notes_context_action, mapActivity)
					.setIcon(R.drawable.ic_action_note_dark)
					.setOrder(CONTEXT_MENU_ITEM_ORDER)
					.setListener { _, _, _, _ ->
						val latLon = LatLon(latitude, longitude)
						val address = resolveObjectAddress(mapActivity, selectedObj)
						mapActivity.contextMenu.close()
						openNewNoteDialog(mapActivity, latLon, address, showMapMenuFallback = false)
						true
					}
			)
		}
	}

	override fun addMyPlacesTab(
		myPlacesActivity: MyPlacesActivity,
		mTabs: MutableList<TabItem>,
		intent: Intent?
	) {
		mTabs.add(myPlacesActivity.getTabIndicator(DOOR_NOTES_TAB, DoorNotesFragment::class.java))
		if (intent != null && TAB_EXTRA_KEY == intent.getStringExtra("TAB")) {
			app.settings.FAVORITES_TAB.set(DOOR_NOTES_TAB)
		}
	}

	override fun getQuickActionTypes(): List<QuickActionType> {
		return listOf(ToggleDoorNotesTapModeAction.TYPE)
	}

	fun openNewNoteDialog(
		mapActivity: MapActivity,
		latLon: LatLon,
		prefilledAddress: String = "",
		showMapMenuFallback: Boolean = true
	) {
		DoorNoteBottomSheetDialogFragment.showNew(mapActivity, latLon, prefilledAddress, showMapMenuFallback)
	}

	fun resolveObjectAddress(mapActivity: MapActivity, selectedObj: Any?): String {
		val streetStr = mapActivity.contextMenu.streetStr
		if (!streetStr.isNullOrBlank() && streetStr != PointDescription.getAddressNotFoundStr(mapActivity)) {
			return streetStr
		}
		return extractAddressFromObject(selectedObj)
	}

	fun extractAddressFromObject(selectedObj: Any?): String {
		return when (selectedObj) {
			is DoorNote -> selectedObj.address
			is Amenity -> selectedObj.name ?: ""
			is PlaceDetailsObject -> selectedObj.syntheticAmenity?.name ?: ""
			is MapObject -> selectedObj.name ?: ""
			is RenderedObject -> selectedObj.name ?: ""
			is PointDescription -> selectedObj.name ?: ""
			else -> ""
		}
	}

	fun refreshMap() {
		layer?.invalidateData()
		app.osmandMap.mapView.refreshMap()
	}

	companion object {
		const val PLUGIN_ID = "osmand.door.notes"
		const val MAP_CONTEXT_MENU_DOOR_NOTE_ID = "point.actions.door_note"
		const val TAB_EXTRA_KEY = "DOOR_NOTES"
		val DOOR_NOTES_TAB = R.string.door_notes_tab_title
		private const val CONTEXT_MENU_ITEM_ORDER = 5
	}
}
