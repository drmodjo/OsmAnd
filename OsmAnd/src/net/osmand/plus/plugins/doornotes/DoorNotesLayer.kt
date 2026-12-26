package net.osmand.plus.plugins.doornotes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import androidx.core.content.ContextCompat
import net.osmand.core.android.MapRendererView
import net.osmand.core.jni.MapMarker
import net.osmand.core.jni.MapMarkerBuilder
import net.osmand.core.jni.MapMarkersCollection
import net.osmand.core.jni.PointI
import net.osmand.core.jni.TextRasterizer
import net.osmand.data.BackgroundType
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.data.QuadRect
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.PointImageDrawable
import net.osmand.plus.views.PointImageUtils
import net.osmand.plus.views.layers.ContextMenuLayer
import net.osmand.plus.views.layers.ContextMenuLayer.ApplyMovedObjectCallback
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider
import net.osmand.plus.views.layers.ContextMenuLayer.IMoveObjectProvider
import net.osmand.plus.views.layers.MapSelectionResult
import net.osmand.plus.views.layers.MapSelectionRules
import net.osmand.plus.views.layers.MapTextLayer
import net.osmand.plus.views.layers.MapTextLayer.MapTextProvider
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.util.MapUtils

class DoorNotesLayer(
	private val ctx: Context,
	private val plugin: DoorNotesPlugin
) : OsmandMapLayer(ctx),
	IContextMenuProvider,
	IMoveObjectProvider,
	MapTextProvider<DoorNote>,
	DoorNotesRepository.NotesChangeListener {

	private var contextMenuLayer: ContextMenuLayer? = null
	private var mapTextLayer: MapTextLayer? = null
	private val drawnNotes = mutableListOf<DoorNote>()
	private var nightMode = false
	private var storedTextScale = 1.0f
	@Volatile
	private var dataDirty = true

	override fun initLayer(view: OsmandMapTileView) {
		super.initLayer(view)
		contextMenuLayer = view.getLayerByClass(ContextMenuLayer::class.java)
		mapTextLayer = view.getLayerByClass(MapTextLayer::class.java)
		plugin.repository.addListener(this)
	}

	override fun destroyLayer() {
		super.destroyLayer()
		plugin.repository.removeListener(this)
	}

	override fun onDoorNotesChanged() {
		invalidateData()
		view?.refreshMap()
	}

	fun invalidateData() {
		dataDirty = true
		view?.let {
			application.runInUIThread { clearMapMarkersCollections() }
		}
	}

	override fun drawInScreenPixels(): Boolean = true

	override fun onDraw(canvas: Canvas?, tileBox: RotatedTileBox, settings: DrawSettings) {
		val cmLayer = contextMenuLayer ?: return
		val movable = cmLayer.moveableObject
		if (movable is DoorNote) {
			setMovableObject(movable.latitude, movable.longitude)
		}
		if (movableObject != null && !cmLayer.isInChangeMarkerPositionMode) {
			cancelMovableObject()
		}
	}

	override fun onPrepareBufferImage(canvas: Canvas?, tileBox: RotatedTileBox, settings: DrawSettings) {
		super.onPrepareBufferImage(canvas, tileBox, settings)
		val notes = plugin.repository.getAllNotes()
		val renderer = mapView.mapRenderer
		if (renderer != null) {
			if (tileBox.zoom < START_ZOOM) {
				clearMapMarkersCollections()
				return
			}
			val textScaleChanged = storedTextScale != textScale
			val nightChanged = nightMode != settings.isNightMode
			val existingCollection = mapMarkersCollection
			if (dataDirty || textScaleChanged || nightChanged ||
				(existingCollection != null && existingCollection.markers.size().toInt() != notes.size)
			) {
				clearMapMarkersCollections()
			}
			nightMode = settings.isNightMode
			storedTextScale = textScale
			if (notes.isNotEmpty() && mapMarkersCollection == null) {
				val collection = MapMarkersCollection()
				val fullLatLons = mutableListOf<LatLon>()
				for (note in notes) {
					drawOpenGlMarker(collection, note)
					fullLatLons.add(note.getLocation())
				}
				if (fullLatLons.isNotEmpty()) {
					mapMarkersCollection = collection
					renderer.addSymbolsProvider(collection)
					this.fullObjectsLatLon = fullLatLons
				}
				dataDirty = false
			}
			return
		}

		drawnNotes.clear()
		if (canvas != null && tileBox.zoom >= START_ZOOM) {
			val iconSize = getIconSize(application)
			val fullLatLons = mutableListOf<LatLon>()
			val cmLayer = contextMenuLayer
			for (note in notes) {
				if (cmLayer?.moveableObject == note) continue
				val x = tileBox.getPixXFromLatLon(note.latitude, note.longitude)
				val y = tileBox.getPixYFromLatLon(note.latitude, note.longitude)
				if (tileBox.containsPoint(x, y, iconSize)) {
					val drawable = createNoteIcon()
					val offsetY = drawable.backgroundType.getOffsetY(ctx, textScale)
					drawable.drawPoint(canvas, x, y - offsetY, textScale, false)
					drawnNotes.add(note)
					fullLatLons.add(note.getLocation())
				}
			}
			this.fullObjectsLatLon = fullLatLons
		}
		dataDirty = false
		mapTextLayer?.let { textLayer ->
			if (isTextVisible) {
				textLayer.putData(this, drawnNotes)
			}
		}
	}

	private fun createNoteIcon(): PointImageDrawable {
		val color = ContextCompat.getColor(ctx, R.color.osmand_orange)
		return PointImageUtils.getOrCreate(
			ctx,
			color,
			true,
			false,
			R.drawable.ic_action_note_dark,
			BackgroundType.CIRCLE
		).apply {
			setAlpha(0.92f)
		}
	}

	private fun drawOpenGlMarker(collection: MapMarkersCollection, note: DoorNote) {
		val scale = textScale
		val x = MapUtils.get31TileNumberX(note.longitude)
		val y = MapUtils.get31TileNumberY(note.latitude)
		val position = PointI(x, y)

		val drawable = createNoteIcon()
		val bitmap: Bitmap = drawable.getBigMergedBitmap(scale, false) ?: return

		val builder = MapMarkerBuilder()
			.setPosition(position)
			.setIsHidden(false)
			.setBaseOrder(pointsOrder)
			.setPinIcon(NativeUtilities.createSkImageFromBitmap(bitmap))
			.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.CenterHorizontal)
			.setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.CenterVertical)
			.setPinIconOffset(PointI(0, -drawable.backgroundType.getOffsetY(ctx, scale)))

		if (isTextVisible) {
			builder.setCaptionStyle(getTextStyle())
				.setCaptionTopSpace(0.0)
				.setCaption(note.getMapLabel())
		}
		builder.buildAndAddToCollection(collection)
	}

	private fun getTextStyle(): TextRasterizer.Style {
		return MapTextLayer.getTextStyle(context, nightMode, textScale, view.density)
	}

	override fun collectObjectsFromPoint(result: MapSelectionResult, rules: MapSelectionRules) {
		val tileBox = result.tileBox
		if (tileBox.zoom < START_ZOOM) return
		val notes = plugin.repository.getAllNotes()
		if (notes.isEmpty()) return

		val point: PointF = result.point
		val radius = getScaledTouchRadius(application, getRadiusPoi(tileBox)) * TOUCH_RADIUS_MULTIPLIER
		val screenArea = QuadRect(
			(point.x - radius).toDouble(),
			(point.y - radius).toDouble(),
			(point.x + radius).toDouble(),
			(point.y + radius).toDouble()
		)
		val renderer: MapRendererView? = mapRenderer
		val touchPolygon31: List<PointI>? = if (renderer != null) {
			NativeUtilities.getPolygon31FromScreenArea(renderer, screenArea) ?: return
		} else {
			null
		}

		for (note in notes) {
			val latLon = note.getLocation()
			val hit = if (touchPolygon31 != null) {
				NativeUtilities.isPointInsidePolygon(latLon, touchPolygon31)
			} else {
				tileBox.isLatLonInsidePixelArea(latLon, screenArea)
			}
			if (hit) {
				result.collect(note, this)
			}
		}
	}

	private fun getRadiusPoi(tb: RotatedTileBox): Int {
		val r = if (tb.zoom < START_ZOOM) 0 else 15
		return (r * tb.density).toInt()
	}

	override fun getObjectLocation(o: Any?): LatLon? {
		return (o as? DoorNote)?.getLocation()
	}

	override fun getObjectName(o: Any?): PointDescription? {
		return (o as? DoorNote)?.let { note ->
			PointDescription(POINT_TYPE_DOOR_NOTE, note.getDisplayTitle(ctx))
		}
	}

	override fun isObjectMovable(o: Any?): Boolean = o is DoorNote

	override fun getMoveableObjectIcon(o: Any): Any? {
		return if (o is DoorNote) createNoteIcon() else null
	}

	override fun applyNewObjectPosition(
		o: Any,
		position: LatLon,
		callback: ApplyMovedObjectCallback?
	) {
		if (o is DoorNote) {
			val updated = plugin.repository.updatePosition(o.id, position.latitude, position.longitude)
			applyMovableObject(position)
			callback?.onApplyMovedObject(updated != null, updated ?: o)
		}
	}

	override fun getTextLocation(o: DoorNote?): LatLon? = o?.getLocation()

	override fun getTextShift(o: DoorNote?, rb: RotatedTileBox): Int {
		return (16 * rb.density * textScale).toInt()
	}

	override fun getText(o: DoorNote?): String = o?.getMapLabel() ?: ""

	override fun isTextVisible(): Boolean = plugin.SHOW_LABELS.get()

	override fun isFakeBoldText(): Boolean = false

	companion object {
		private const val START_ZOOM = 10
		const val POINT_TYPE_DOOR_NOTE = "door_note"
	}
}
