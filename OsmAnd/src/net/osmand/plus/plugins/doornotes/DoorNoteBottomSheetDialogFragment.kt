package net.osmand.plus.plugins.doornotes

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.GeocodingLookupService
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.MenuBottomSheetDialogFragment
import net.osmand.plus.base.bottomsheetmenu.SimpleBottomSheetItem
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.UiUtilities
import net.osmand.plus.widgets.dialogbutton.DialogButtonType
import java.util.Locale

class DoorNoteBottomSheetDialogFragment : MenuBottomSheetDialogFragment() {

	private var editingNote: DoorNote? = null
	private var targetLat: Double = 0.0
	private var targetLon: Double = 0.0
	private var resolvedAddress: String = ""
	private var showMapMenuFallback: Boolean = false

	private var addressView: TextView? = null
	private var entranceInput: TextInputEditText? = null
	private var doorCodeInput: TextInputEditText? = null
	private var intercomInput: TextInputEditText? = null
	private var elevatorCodeLayout: TextInputLayout? = null
	private var elevatorCodeInput: TextInputEditText? = null
	private var sameCodeCheckbox: CheckBox? = null
	private var noteInput: TextInputEditText? = null

	private var pendingAddressRequest: GeocodingLookupService.AddressLookupRequest? = null
	private var isSyncingElevator = false

	override fun createMenuItems(savedInstanceState: Bundle?) {
		val args = requireArguments()
		val existingId = args.getString(ARG_NOTE_ID)
		val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)
		editingNote = existingId?.let { plugin?.repository?.getNoteById(it) }
			?: AndroidUtils.getSerializable(args, ARG_NOTE_OBJ, DoorNote::class.java)

		val current = editingNote
		if (current != null) {
			targetLat = current.latitude
			targetLon = current.longitude
			resolvedAddress = current.address
		} else {
			targetLat = args.getDouble(ARG_LAT, 0.0)
			targetLon = args.getDouble(ARG_LON, 0.0)
			resolvedAddress = args.getString(ARG_ADDRESS, "") ?: ""
		}
		showMapMenuFallback = current == null && args.getBoolean(ARG_SHOW_MAP_MENU_FALLBACK, false)

		val titleRes = if (current != null) R.string.door_notes_edit_title else R.string.door_notes_new_title
		items.add(TitleItem(getString(titleRes)))

		val formView = inflate(R.layout.door_note_editor_dialog)
		formView.viewTreeObserver.addOnGlobalLayoutListener(getShadowLayoutListener())

		addressView = formView.findViewById(R.id.door_note_address)
		entranceInput = formView.findViewById(R.id.door_note_entrance)
		doorCodeInput = formView.findViewById(R.id.door_note_door_code)
		intercomInput = formView.findViewById(R.id.door_note_intercom)
		elevatorCodeLayout = formView.findViewById(R.id.door_note_elevator_code_layout)
		elevatorCodeInput = formView.findViewById(R.id.door_note_elevator_code)
		sameCodeCheckbox = formView.findViewById(R.id.door_note_same_code_checkbox)
		noteInput = formView.findViewById(R.id.door_note_text)

		updateAddressLabel()
		if (resolvedAddress.isBlank() && (targetLat != 0.0 || targetLon != 0.0)) {
			startAddressLookup()
		}

		if (current != null) {
			entranceInput?.setText(current.entrance)
			doorCodeInput?.setText(current.doorCode)
			intercomInput?.setText(current.intercom)
			sameCodeCheckbox?.isChecked = current.sameElevatorCode
			elevatorCodeInput?.setText(if (current.sameElevatorCode) current.doorCode else current.elevatorCode)
			noteInput?.setText(current.note)
		}

		syncElevatorState(sameCodeCheckbox?.isChecked == true)

		sameCodeCheckbox?.setOnCheckedChangeListener { _, isChecked ->
			syncElevatorState(isChecked)
		}

		doorCodeInput?.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
			override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
			override fun afterTextChanged(s: Editable?) {
				if (sameCodeCheckbox?.isChecked == true && !isSyncingElevator) {
					isSyncingElevator = true
					elevatorCodeInput?.setText(s?.toString() ?: "")
					isSyncingElevator = false
				}
			}
		})

		if (savedInstanceState == null && current == null) {
			entranceInput?.requestFocus()
		}

		items.add(SimpleBottomSheetItem.Builder().setCustomView(formView).create())
	}

	private fun syncElevatorState(sameAsDoor: Boolean) {
		val elevInput = elevatorCodeInput ?: return
		val elevLayout = elevatorCodeLayout ?: return
		if (sameAsDoor) {
			isSyncingElevator = true
			elevInput.setText(doorCodeInput?.text?.toString() ?: "")
			isSyncingElevator = false
			elevInput.isEnabled = false
			elevLayout.alpha = 0.65f
			elevLayout.hint = getString(R.string.door_notes_field_elevator_merged_hint)
		} else {
			elevInput.isEnabled = true
			elevLayout.alpha = 1.0f
			elevLayout.hint = getString(R.string.door_notes_field_elevator_code)
		}
	}

	private fun updateAddressLabel() {
		val label = if (resolvedAddress.isNotBlank()) {
			resolvedAddress
		} else {
			String.format(Locale.US, "%.5f, %.5f", targetLat, targetLon)
		}
		addressView?.text = label
	}

	private fun startAddressLookup() {
		val request = GeocodingLookupService.AddressLookupRequest(
			LatLon(targetLat, targetLon),
			{ address ->
				pendingAddressRequest = null
				if (!address.isNullOrBlank() && isAdded) {
					resolvedAddress = address
					updateAddressLabel()
				}
			},
			null
		)
		pendingAddressRequest = request
		app.geocodingLookupService.lookupAddress(request)
	}

	override fun onDestroyView() {
		pendingAddressRequest?.let {
			app.geocodingLookupService.cancel(it)
			pendingAddressRequest = null
		}
		super.onDestroyView()
	}

	override fun getDismissButtonTextId(): Int = R.string.shared_string_cancel

	override fun getRightBottomButtonTextId(): Int = R.string.shared_string_save

	override fun getRightBottomButtonType(): DialogButtonType = DialogButtonType.PRIMARY

	override fun onRightBottomButtonClick() {
		saveAndClose()
	}

	override fun getThirdBottomButtonTextId(): Int {
		return when {
			editingNote != null -> R.string.shared_string_delete
			showMapMenuFallback -> R.string.door_notes_open_standard_menu
			else -> DEFAULT_VALUE
		}
	}

	override fun getThirdBottomButtonType(): DialogButtonType {
		return if (editingNote != null) DialogButtonType.SECONDARY_HARMFUL else DialogButtonType.SECONDARY
	}

	override fun onThirdBottomButtonClick() {
		val existing = editingNote
		if (existing != null) {
			confirmDelete(existing)
		} else if (showMapMenuFallback) {
			val mapActivity = activity as? MapActivity
			dismiss()
			mapActivity?.contextMenu?.show(LatLon(targetLat, targetLon), null, null)
		}
	}

	private fun saveAndClose() {
		val entrance = entranceInput?.text?.toString()?.trim().orEmpty()
		val doorCode = doorCodeInput?.text?.toString()?.trim().orEmpty()
		val intercom = intercomInput?.text?.toString()?.trim().orEmpty()
		val sameCode = sameCodeCheckbox?.isChecked == true
		val elevatorCode = if (sameCode) doorCode else elevatorCodeInput?.text?.toString()?.trim().orEmpty()
		val noteText = noteInput?.text?.toString()?.trim().orEmpty()

		val draft = (editingNote?.copy() ?: DoorNote(
			latitude = targetLat,
			longitude = targetLon,
			address = resolvedAddress
		)).apply {
			this.address = resolvedAddress.ifBlank { this.address }
			this.entrance = entrance
			this.doorCode = doorCode
			this.intercom = intercom
			this.sameElevatorCode = sameCode
			this.elevatorCode = elevatorCode
			this.note = noteText
		}

		if (!draft.hasAnyContent()) {
			app.showShortToastMessage(R.string.door_notes_empty_error)
			return
		}

		val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java) ?: return
		val saved = plugin.repository.upsert(draft)
		plugin.refreshMap()

		val mapActivity = activity as? MapActivity
		if (mapActivity != null && mapActivity.contextMenu.isActive) {
			val desc = PointDescription(DoorNotesLayer.POINT_TYPE_DOOR_NOTE, saved.getDisplayTitle(mapActivity))
			mapActivity.contextMenu.show(saved.getLocation(), desc, saved)
		}
		app.showShortToastMessage(R.string.door_notes_saved_toast)
		dismiss()
	}

	private fun confirmDelete(note: DoorNote) {
		val act = activity ?: return
		val themedCtx = UiUtilities.getThemedContext(act, nightMode)
		AlertDialog.Builder(themedCtx)
			.setTitle(R.string.door_notes_delete_title)
			.setMessage(getString(R.string.door_notes_delete_confirm, note.getDisplayTitle(act)))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_delete) { _, _ ->
				val plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)
				plugin?.repository?.delete(note.id)
				plugin?.refreshMap()
				(act as? MapActivity)?.contextMenu?.close()
				app.showShortToastMessage(R.string.door_notes_deleted_toast)
				dismiss()
			}
			.show()
	}

	companion object {
		const val TAG = "DoorNoteBottomSheetDialogFragment"
		private const val ARG_NOTE_ID = "arg_note_id"
		private const val ARG_NOTE_OBJ = "arg_note_obj"
		private const val ARG_LAT = "arg_lat"
		private const val ARG_LON = "arg_lon"
		private const val ARG_ADDRESS = "arg_address"
		private const val ARG_SHOW_MAP_MENU_FALLBACK = "arg_show_map_menu_fallback"

		fun showNew(
			activity: FragmentActivity,
			latLon: LatLon,
			address: String = "",
			showMapMenuFallback: Boolean = false
		) {
			val fm = activity.supportFragmentManager
			if (fm.isStateSaved) return
			val fragment = DoorNoteBottomSheetDialogFragment().apply {
				arguments = Bundle().apply {
					putDouble(ARG_LAT, latLon.latitude)
					putDouble(ARG_LON, latLon.longitude)
					putString(ARG_ADDRESS, address)
					putBoolean(ARG_SHOW_MAP_MENU_FALLBACK, showMapMenuFallback)
				}
			}
			fragment.show(fm, TAG)
		}

		fun showEdit(activity: FragmentActivity, note: DoorNote) {
			val fm = activity.supportFragmentManager
			if (fm.isStateSaved) return
			val fragment = DoorNoteBottomSheetDialogFragment().apply {
				arguments = Bundle().apply {
					putString(ARG_NOTE_ID, note.id)
					putSerializable(ARG_NOTE_OBJ, note)
				}
			}
			fragment.show(fm, TAG)
		}
	}
}
