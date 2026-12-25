package net.osmand.plus.plugins.doornotes

import android.graphics.drawable.Drawable
import androidx.appcompat.app.AlertDialog
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.MenuBuilder
import net.osmand.plus.mapcontextmenu.MenuController
import net.osmand.plus.mapcontextmenu.TitleButtonController
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.UiUtilities

class DoorNoteMenuController(
	mapActivity: MapActivity,
	pointDescription: PointDescription,
	private var note: DoorNote
) : MenuController(MenuBuilder(mapActivity), pointDescription, mapActivity) {

	private val plugin: DoorNotesPlugin? = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)

	init {
		leftTitleButtonController = object : TitleButtonController(this) {
			override fun buttonPressed() {
				val activity = mapActivity
				DoorNoteBottomSheetDialogFragment.showEdit(activity, note)
			}
		}.apply {
			caption = mapActivity.getString(R.string.shared_string_edit)
			startIconId = R.drawable.ic_action_edit_dark
		}

		rightTitleButtonController = object : TitleButtonController(this) {
			override fun buttonPressed() {
				confirmDelete(mapActivity)
			}
		}.apply {
			caption = mapActivity.getString(R.string.shared_string_delete)
			startIconId = R.drawable.ic_action_delete_dark
		}

		updateData()
	}

	private fun confirmDelete(activity: MapActivity) {
		val themedCtx = UiUtilities.getThemedContext(activity, !isLight)
		AlertDialog.Builder(themedCtx)
			.setTitle(R.string.door_notes_delete_title)
			.setMessage(activity.getString(R.string.door_notes_delete_confirm, note.getDisplayTitle(activity)))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_delete) { _, _ ->
				plugin?.repository?.delete(note.id)
				plugin?.refreshMap()
				activity.contextMenu.close()
			}
			.show()
	}

	override fun setObject(`object`: Any?) {
		if (`object` is DoorNote) {
			this.note = `object`
			updateData()
		}
	}

	override fun getObject(): Any = note

	override fun getRightIcon(): Drawable? {
		return getIcon(R.drawable.ic_action_note_dark, R.color.osmand_orange)
	}

	override fun getNameStr(): String {
		val activity = mapActivity ?: return super.getNameStr()
		return note.getDisplayTitle(activity)
	}

	override fun getTypeStr(): String {
		val activity = mapActivity ?: return ""
		return activity.getString(R.string.door_notes_plugin_name)
	}

	override fun getSubtypeStr(): CharSequence {
		return note.address
	}

	override fun needStreetName(): Boolean = false

	override fun displayDistanceDirection(): Boolean = true

	override fun isFavButtonEnabled(): Boolean = false

	override fun addPlainMenuItems(typeStr: String?, pointDescription: PointDescription?, latLon: LatLon?) {
		val activity = mapActivity ?: return
		if (note.entrance.isNotBlank()) {
			addPlainMenuItem(
				R.drawable.ic_action_sort_door_to_door,
				null,
				note.entrance.trim(),
				activity.getString(R.string.door_notes_field_entrance),
				false,
				false,
				null
			)
		}
		if (note.sameElevatorCode && note.doorCode.isNotBlank()) {
			addPlainMenuItem(
				R.drawable.ic_action_keyboard,
				null,
				note.doorCode.trim(),
				activity.getString(R.string.door_notes_field_door_and_elevator),
				false,
				false,
				null
			)
		} else {
			if (note.doorCode.isNotBlank()) {
				addPlainMenuItem(
					R.drawable.ic_action_keyboard,
					null,
					note.doorCode.trim(),
					activity.getString(R.string.door_notes_field_door_code),
					false,
					false,
					null
				)
			}
			if (note.elevatorCode.isNotBlank()) {
				addPlainMenuItem(
					R.drawable.ic_action_keyboard,
					null,
					note.elevatorCode.trim(),
					activity.getString(R.string.door_notes_field_elevator_code),
					false,
					false,
					null
				)
			}
		}
		if (note.intercom.isNotBlank()) {
			addPlainMenuItem(
				R.drawable.ic_action_info_dark,
				null,
				note.intercom.trim(),
				activity.getString(R.string.door_notes_field_intercom),
				false,
				false,
				null
			)
		}
		if (note.note.isNotBlank()) {
			addPlainMenuItem(
				R.drawable.ic_action_note_dark,
				null,
				note.note.trim(),
				activity.getString(R.string.door_notes_field_note),
				true,
				false,
				null
			)
		}
		if (note.address.isNotBlank()) {
			addPlainMenuItem(
				R.drawable.ic_action_marker_dark,
				null,
				note.address.trim(),
				activity.getString(R.string.shared_string_address),
				false,
				false,
				null
			)
		}
		super.addPlainMenuItems(typeStr, pointDescription, latLon)
	}
}
