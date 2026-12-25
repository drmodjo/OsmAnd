package net.osmand.plus.plugins.doornotes

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.TOGGLE_DOOR_NOTES_TAP_MODE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.UiUtilities

class ToggleDoorNotesTapModeAction : QuickAction {

	constructor() : super(TYPE)
	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java) ?: return
		val newState = !plugin.INSTANT_TAP_MODE.get()
		plugin.INSTANT_TAP_MODE.set(newState)
		val msgRes = if (newState) {
			R.string.door_notes_tap_mode_enabled_toast
		} else {
			R.string.door_notes_tap_mode_disabled_toast
		}
		mapActivity.app.showShortToastMessage(msgRes)
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val view = UiUtilities.inflate(parent.context, nightMode, R.layout.quick_action_with_text, parent, false)
		(view.findViewById<TextView>(R.id.text)).setText(R.string.door_notes_tap_mode_quick_action_descr)
		parent.addView(view)
	}

	override fun getActionText(app: OsmandApplication): String {
		val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)
		val enabled = plugin != null && plugin.INSTANT_TAP_MODE.get()
		val state = app.getString(if (enabled) R.string.shared_string_on else R.string.shared_string_off)
		return "${app.getString(R.string.door_notes_tap_mode_title)}: $state"
	}

	override fun isActionWithSlash(app: OsmandApplication): Boolean {
		val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)
		return plugin != null && plugin.INSTANT_TAP_MODE.get()
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(
			TOGGLE_DOOR_NOTES_TAP_MODE_ACTION_ID,
			"door_notes.tap_mode",
			ToggleDoorNotesTapModeAction::class.java
		)
			.nameRes(R.string.door_notes_tap_mode_title)
			.iconRes(R.drawable.ic_action_note_dark)
			.nonEditable()
			.category(QuickActionType.MY_PLACES)
	}
}
