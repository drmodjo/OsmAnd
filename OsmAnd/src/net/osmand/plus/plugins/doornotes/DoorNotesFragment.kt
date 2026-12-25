package net.osmand.plus.plugins.doornotes

import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.BaseNestedFragment
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.UiUtilities
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DoorNotesFragment : BaseNestedFragment(), DoorNotesRepository.NotesChangeListener {

	private var plugin: DoorNotesPlugin? = null
	private var searchInput: TextInputEditText? = null
	private var countView: TextView? = null
	private var emptyView: View? = null
	private var recyclerView: RecyclerView? = null
	private var adapter: NotesAdapter? = null
	private var allNotes: List<DoorNote> = emptyList()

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

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		updateNightMode()
		val view = inflate(R.layout.fragment_door_notes_tab, container, false)
		plugin = PluginsHelper.getPlugin(DoorNotesPlugin::class.java)

		searchInput = view.findViewById(R.id.door_notes_search_input)
		countView = view.findViewById(R.id.door_notes_count)
		emptyView = view.findViewById(R.id.door_notes_empty)
		recyclerView = view.findViewById(R.id.door_notes_recycler)

		adapter = NotesAdapter(
			onEdit = { note ->
				DoorNoteBottomSheetDialogFragment.showEdit(requireActivity(), note)
			},
			onShowOnMap = { note ->
				showNoteOnMap(note)
			},
			onDelete = { note ->
				confirmDelete(note)
			}
		)
		recyclerView?.layoutManager = LinearLayoutManager(requireContext())
		recyclerView?.adapter = adapter

		view.findViewById<MaterialButton>(R.id.btn_export_json).setOnClickListener {
			val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
			exportJsonLauncher.launch("door_notes_$stamp.json")
		}
		view.findViewById<MaterialButton>(R.id.btn_export_gpx).setOnClickListener {
			val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
			exportGpxLauncher.launch("door_notes_$stamp.gpx")
		}
		view.findViewById<MaterialButton>(R.id.btn_import_notes).setOnClickListener {
			importLauncher.launch(arrayOf("*/*"))
		}

		searchInput?.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
			override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
			override fun afterTextChanged(s: Editable?) {
				applyFilter()
			}
		})

		reloadNotes()
		return view
	}

	override fun onResume() {
		super.onResume()
		plugin?.repository?.addListener(this)
		reloadNotes()
	}

	override fun onPause() {
		plugin?.repository?.removeListener(this)
		super.onPause()
	}

	override fun onDoorNotesChanged() {
		if (isAdded) {
			reloadNotes()
		}
	}

	private fun reloadNotes() {
		allNotes = plugin?.repository?.getAllNotes().orEmpty()
		applyFilter()
	}

	private fun applyFilter() {
		val query = searchInput?.text?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
		val filtered = if (query.isEmpty()) {
			allNotes
		} else {
			allNotes.filter { it.matchesQuery(query) }
		}
		adapter?.submitList(filtered)
		countView?.text = getString(R.string.door_notes_count_format, filtered.size)
		val isEmpty = filtered.isEmpty()
		emptyView?.visibility = if (isEmpty) View.VISIBLE else View.GONE
		recyclerView?.visibility = if (isEmpty) View.GONE else View.VISIBLE
	}

	private fun showNoteOnMap(note: DoorNote) {
		val act = activity ?: return
		val desc = PointDescription(DoorNotesLayer.POINT_TYPE_DOOR_NOTE, note.getDisplayTitle(act))
		val zoom = maxOf(settings.lastKnownMapZoom, 17)
		settings.setMapLocationToShow(note.latitude, note.longitude, zoom, desc, false, note)
		MapActivity.launchMapActivityMoveToTop(act)
	}

	private fun confirmDelete(note: DoorNote) {
		val act = activity ?: return
		val themedCtx = UiUtilities.getThemedContext(act, nightMode)
		AlertDialog.Builder(themedCtx)
			.setTitle(R.string.door_notes_delete_title)
			.setMessage(getString(R.string.door_notes_delete_confirm, note.getDisplayTitle(act)))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_delete) { _, _ ->
				plugin?.repository?.delete(note.id)
				plugin?.refreshMap()
				app.showShortToastMessage(R.string.door_notes_deleted_toast)
			}
			.show()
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
			}
		} catch (e: Exception) {
			app.showShortToastMessage(R.string.door_notes_import_error)
		}
	}

	private inner class NotesAdapter(
		private val onEdit: (DoorNote) -> Unit,
		private val onShowOnMap: (DoorNote) -> Unit,
		private val onDelete: (DoorNote) -> Unit
	) : RecyclerView.Adapter<NotesAdapter.NoteViewHolder>() {

		private var items: List<DoorNote> = emptyList()

		fun submitList(newItems: List<DoorNote>) {
			items = newItems
			notifyDataSetChanged()
		}

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteViewHolder {
			val itemView = inflate(R.layout.item_door_note, parent, false)
			return NoteViewHolder(itemView)
		}

		override fun onBindViewHolder(holder: NoteViewHolder, position: Int) {
			holder.bind(items[position])
		}

		override fun getItemCount(): Int = items.size

		inner class NoteViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
			private val titleView: TextView = itemView.findViewById(R.id.item_door_note_title)
			private val addressView: TextView = itemView.findViewById(R.id.item_door_note_address)
			private val summaryView: TextView = itemView.findViewById(R.id.item_door_note_summary)
			private val mapBtn: ImageButton = itemView.findViewById(R.id.item_door_note_map_btn)
			private val deleteBtn: ImageButton = itemView.findViewById(R.id.item_door_note_delete_btn)

			fun bind(note: DoorNote) {
				val ctx = itemView.context
				titleView.text = note.getDisplayTitle(ctx)

				if (note.address.isNotBlank()) {
					addressView.visibility = View.VISIBLE
					addressView.text = note.address
				} else {
					addressView.visibility = View.GONE
				}

				val summary = note.getSummaryLine(ctx)
				if (summary.isNotBlank()) {
					summaryView.visibility = View.VISIBLE
					summaryView.text = summary
				} else {
					summaryView.visibility = View.GONE
				}

				itemView.setOnClickListener { onEdit(note) }
				mapBtn.setOnClickListener { onShowOnMap(note) }
				deleteBtn.setOnClickListener { onDelete(note) }
			}
		}
	}
}
