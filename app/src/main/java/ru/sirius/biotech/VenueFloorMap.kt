package ru.sirius.biotech

import android.graphics.Paint
import android.graphics.Region
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private const val MaxZoom = 10f
private const val PlaceZoom = 2.4f
private const val RoomZoom = 5.5f
private const val RoomLabelsZoom = 1.6f
private val PlanBackground = Color(0xFFE9EFED)
private val BuildingOutline = Color(0xFF809897)
private val AreaOutline = Color(0xFFADBFBD)

private data class MapCamera(val zoom: Float = 1f, val pan: Offset = Offset.Zero)

private class MapLabel(val place: VenuePlace, val position: Offset, val minZoom: Float = 1f) {
    // Measured on first appearance, then reused for every pan and zoom frame.
    private var width = -1f
    fun width(paint: Paint): Float {
        if (width < 0f) width = paint.measureText(place.mapLabel)
        return width
    }
}

private class MapProjection(floor: VenueFloor, val viewport: IntSize, padding: Float) {
    private val mapWidth = floor.bounds.height
    private val mapHeight = floor.bounds.width
    private val availableWidth = (viewport.width - padding * 2).coerceAtLeast(1f)
    private val availableHeight = (viewport.height - padding * 2).coerceAtLeast(1f)
    private val fitScale = minOf(availableWidth / mapWidth, availableHeight / mapHeight)
    val center = Offset(viewport.width / 2f, viewport.height / 2f)
    private val mapCenter = Offset(mapWidth / 2f, mapHeight / 2f)

    fun scale(camera: MapCamera) = fitScale * camera.zoom
    fun toScreen(point: Offset, camera: MapCamera) = center + camera.pan + (point - mapCenter) * scale(camera)
    fun fromScreen(point: Offset, camera: MapCamera) = mapCenter + (point - center - camera.pan) / scale(camera)

    fun constrain(camera: MapCamera): MapCamera {
        val limitX = ((mapWidth * scale(camera) - availableWidth) / 2f).coerceAtLeast(0f)
        val limitY = ((mapHeight * scale(camera) - availableHeight) / 2f).coerceAtLeast(0f)
        return camera.copy(pan = Offset(
            camera.pan.x.coerceIn(-limitX, limitX),
            camera.pan.y.coerceIn(-limitY, limitY),
        ))
    }

    fun focus(point: Offset, zoom: Float): MapCamera =
        constrain(MapCamera(zoom, (mapCenter - point) * (fitScale * zoom)))

    fun fit(points: List<Offset>): MapCamera {
        val bounds = Rect(points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y })
        val zoom = minOf(
            availableWidth / ((bounds.width + 32f) * fitScale),
            availableHeight / ((bounds.height + 32f) * fitScale),
        ).coerceIn(1f, RoomZoom)
        return focus(bounds.center, zoom)
    }
}

@Composable
internal fun VenueFloorMap(
    floor: VenueFloor,
    details: VenueDetails?,
    selection: VenuePlace?,
    focusRequest: Int,
    route: VenueRoute?,
    startWalkways: List<Pair<Offset, Offset>>,
    startMarker: Offset?,
    startFromGps: Boolean,
    pickStart: ((Offset) -> Unit)?,
    onSelect: (VenuePlace) -> Unit,
    modifier: Modifier,
) {
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var camera by remember { mutableStateOf(MapCamera()) }
    val density = LocalDensity.current
    val padding = with(density) { 20.dp.toPx() }
    val hitRadius = with(density) { 24.dp.toPx() }
    val projection = remember(floor, viewport, padding) { MapProjection(floor, viewport, padding) }
    val selectPlace by rememberUpdatedState(onSelect)
    val selectStart by rememberUpdatedState(pickStart)
    val plan = details?.plan
    val routeSegments = remember(floor, route) {
        route?.segments.orEmpty().filter { it.floor == floor.level }
    }
    val routePaths = remember(routeSegments) {
        routeSegments.map { segment ->
            Path().apply {
                segment.points.forEachIndexed { index, point ->
                    if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
                }
            }
        }
    }
    val walkways = remember(startWalkways) {
        Path().apply {
            for ((from, to) in startWalkways) {
                moveTo(from.x, from.y)
                lineTo(to.x, to.y)
            }
        }
    }
    val building = remember(floor) { PathParser().parsePathString(floor.outline).toPath() }
    val buildingHitArea = remember(building, floor) {
        val bounds = floor.bounds
        Region().apply { setPath(building.asAndroidPath(),
            Region(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())) }
    }
    val walls = remember(details) {
        Path().apply {
            details?.walls?.let { segments ->
                for (i in segments.indices step 4) {
                    moveTo(segments[i], segments[i + 1])
                    lineTo(segments[i + 2], segments[i + 3])
                }
            }
        }
    }
    val areas = remember(floor) {
        val bounds = floor.bounds
        val clip = Region(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
        floor.areas.map { area ->
            val path = PathParser().parsePathString(area.outline).toPath()
            val region = Region().apply { setPath(path.asAndroidPath(), clip) }
            Triple(area, path, region)
        }
    }

    LaunchedEffect(focusRequest, viewport, selection?.id, routeSegments) {
        if (viewport == IntSize.Zero) return@LaunchedEffect
        val position = selection?.position
        camera = when {
            routeSegments.isNotEmpty() -> projection.fit(routeSegments.flatMap { it.points }.map(floor::toMap))
            position != null -> projection.focus(
                floor.toMap(position), maxOf(if (selection.fromDrawing) RoomZoom else PlaceZoom, camera.zoom)
            )
            else -> projection.constrain(camera)
        }
    }
    LaunchedEffect(startMarker, startFromGps) {
        if (startMarker != null && startFromGps && viewport != IntSize.Zero) {
            camera = projection.focus(floor.toMap(startMarker), maxOf(camera.zoom, PlaceZoom))
        }
    }

    fun transform(zoom: Float, anchor: Offset = Offset.Zero, pan: Offset = Offset.Zero) {
        val nextZoom = zoom.coerceIn(1f, MaxZoom)
        val nextPan = anchor + (camera.pan - anchor) * (nextZoom / camera.zoom) + pan
        camera = projection.constrain(MapCamera(nextZoom, nextPan))
    }

    val labelSize = with(density) { 12.sp.toPx() }
    val roomTextSize = with(density) { 11.sp.toPx() }
    val labelPaint = remember(labelSize) { mapLabelPaint(labelSize) }
    val roomPaint = remember(roomTextSize) { mapLabelPaint(roomTextSize) }
    val labelPadding = with(density) { 4.dp.toPx() }
    val visibleBounds = Rect(0f, 0f, viewport.width.toFloat(), viewport.height.toFloat())
    val controls = with(density) {
        Rect(visibleBounds.right - 58.dp.toPx(), visibleBounds.bottom - 155.dp.toPx(),
            visibleBounds.right, visibleBounds.bottom)
    }
    val markers = remember(floor, selection, labelPaint) {
        val places = if (selection?.fromDrawing == true) listOf(selection) + floor.places else floor.places
        places.sortedWith(
            compareByDescending<VenuePlace> { it.id == selection?.id }.thenByDescending { it.overviewLabel }
        ).mapNotNull { place -> place.position?.let { MapLabel(place, floor.toMap(it)) } }
    }
    val rooms = remember(floor, details, roomPaint) {
        details?.places.orEmpty().mapNotNull { place ->
            val position = place.position ?: return@mapNotNull null
            val label = place.mapLabel
            val numeric = label.firstOrNull()?.isDigit() == true
            if (!numeric && label.length > 28) return@mapNotNull null
            val minZoom = when {
                label.getOrNull(3) == '-' -> RoomZoom
                numeric -> RoomLabelsZoom
                else -> PlaceZoom
            }
            MapLabel(place, floor.toMap(position), minZoom)
        }
    }

    // Only changes in marker membership require composition. Positions are read in layout and drawing.
    val visibleMarkers by remember(markers, projection, hitRadius) {
        derivedStateOf(structuralEqualityPolicy()) {
            val view = camera
            val distance = hitRadius * 2f / projection.scale(view)
            buildList<MapLabel> {
                for (marker in markers) {
                    if (!visibleBounds.contains(projection.toScreen(marker.position, view))) continue
                    if (none { (marker.position - it.position).getDistanceSquared() < distance * distance }) add(marker)
                }
            }
        }
    }
    val roomLabels = remember(rooms, markers, projection, controls, hitRadius, labelPadding) {
        derivedStateOf {
            val view = camera
            if (view.zoom < RoomLabelsZoom) return@derivedStateOf emptyList<Pair<VenuePlace, Rect>>()
            val taken = visibleMarkers.mapTo(mutableListOf()) {
                Rect(projection.toScreen(it.position, view), hitRadius + labelSize)
            }
            taken.add(controls)
            val labelHeight = roomPaint.descent() - roomPaint.ascent() + labelPadding
            val topLeft = projection.fromScreen(Offset.Zero, view)
            val bottomRight = projection.fromScreen(visibleBounds.bottomRight, view)
            val mapBounds = Rect(topLeft, bottomRight)
            buildList {
                for (room in rooms) {
                    if (view.zoom < room.minZoom || !mapBounds.contains(room.position) || room.place.id == selection?.id) continue
                    val point = projection.toScreen(room.position, view)
                    val width = room.width(roomPaint) + labelPadding * 2
                    val bounds = Rect(point.x - width / 2, point.y - labelHeight / 2,
                        point.x + width / 2, point.y + labelHeight / 2)
                    if (visibleBounds.contains(bounds.topLeft) && visibleBounds.contains(bounds.bottomRight) &&
                        taken.none { it.overlaps(bounds) }) {
                        add(room.place to bounds)
                        taken.add(bounds.inflate(labelPadding / 2))
                    }
                }
            }
        }
    }
    val canZoomIn by remember { derivedStateOf { camera.zoom < MaxZoom } }
    val canZoomOut by remember { derivedStateOf { camera.zoom > 1f } }

    Surface(
        modifier = modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = PlanBackground,
    ) {
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { viewport = it }
                .pointerInput(projection, plan, roomLabels) {
                    detectTapGestures(
                        onTap = { location ->
                            val point = floor.fromMap(projection.fromScreen(location, camera))
                            val onStart = selectStart
                            if (onStart != null) {
                                val inPlan = if (plan == null) buildingHitArea.contains(point.x.toInt(), point.y.toInt())
                                    else floor.bounds.contains(point)
                                if (inPlan) onStart(point)
                                return@detectTapGestures
                            }
                            val room = roomLabels.value.firstOrNull { (_, bounds) -> bounds.contains(location) }?.first
                            if (room != null) {
                                selectPlace(room)
                                return@detectTapGestures
                            }
                            val placeId = areas.lastOrNull { (area, _, region) ->
                                area.placeId != null && region.contains(point.x.toInt(), point.y.toInt())
                            }?.first?.placeId
                            floor.places.find { it.id == placeId }?.let(selectPlace)
                        },
                        onDoubleTap = { transform(camera.zoom * 1.5f, it - projection.center) },
                    )
                }
                .pointerInput(projection) {
                    detectTransformGestures { centroid, pan, zoomChange, _ ->
                        transform(camera.zoom * zoomChange, centroid - projection.center, pan)
                    }
                }
        ) {
            Canvas(Modifier.matchParentSize()) {
                if (viewport == IntSize.Zero) return@Canvas
                val scale = projection.scale(camera)
                val origin = projection.toScreen(floor.toMap(Offset.Zero), camera)
                withTransform({
                    translate(origin.x, origin.y)
                    scale(scale, scale, Offset.Zero)
                    rotate(90f, Offset.Zero)
                }) {
                    if (plan != null) {
                        val bounds = floor.bounds
                        drawImage(
                            plan,
                            dstOffset = IntOffset(bounds.left.toInt(), bounds.top.toInt()),
                            dstSize = IntSize(bounds.width.toInt(), bounds.height.toInt()),
                        )
                    } else {
                        drawPath(building, Color(0xFFFBFCFC))
                        for ((area, path) in areas) {
                            val active = selection != null && area.placeId == selection.id
                            drawPath(path, if (active) area.category.fill.copy(alpha = 0.75f) else area.category.fill)
                            drawPath(path, if (active) area.category.content else AreaOutline,
                                style = Stroke((if (active) 2.dp else 0.65.dp).toPx() / scale))
                        }
                        clipPath(building) {
                            drawPath(
                                walls,
                                color = AreaOutline.copy(alpha = if (camera.zoom >= RoomLabelsZoom) .88f else .50f),
                                style = Stroke((if (camera.zoom >= RoomLabelsZoom) .65.dp else .45.dp).toPx() / scale),
                            )
                        }
                        drawPath(building, BuildingOutline, style = Stroke(1.35.dp.toPx() / scale))
                    }
                    if (startWalkways.isNotEmpty()) {
                        drawPath(walkways, Teal.copy(alpha = .7f), style = Stroke(3.dp.toPx() / scale,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx() / scale, 4.dp.toPx() / scale))))
                    }
                    for (routePath in routePaths) {
                        drawPath(routePath, Color.White, style = Stroke(8.dp.toPx() / scale,
                            cap = StrokeCap.Round, join = StrokeJoin.Round))
                        drawPath(routePath, Teal, style = Stroke(5.dp.toPx() / scale,
                            cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                }

                val occupied = visibleMarkers.mapTo(mutableListOf()) {
                    Rect(projection.toScreen(it.position, camera), hitRadius - 5.dp.toPx())
                }
                occupied.add(controls)
                for ((room, bounds) in roomLabels.value) {
                    occupied.add(bounds)
                    drawRoundRect(Color.White.copy(alpha = .94f), bounds.topLeft, bounds.size,
                        CornerRadius(4.dp.toPx()))
                    drawIntoCanvas {
                        it.nativeCanvas.drawText(room.mapLabel, bounds.center.x,
                            bounds.center.y - (roomPaint.ascent() + roomPaint.descent()) / 2f, roomPaint)
                    }
                }
                for (marker in visibleMarkers) {
                    val place = marker.place
                    val point = projection.toScreen(marker.position, camera)
                    val active = place.id == selection?.id
                    if (!active && !place.overviewLabel && camera.zoom < 1.7f) continue
                    val width = marker.width(labelPaint) + 12.dp.toPx()
                    val height = labelPaint.descent() - labelPaint.ascent() + 5.dp.toPx()
                    val candidates = listOf(
                        point.y + hitRadius,
                        point.y - hitRadius - height,
                    )
                    val label = candidates.map { top ->
                        Rect(Offset(point.x - width / 2f, top), Size(width, height))
                    }.firstOrNull { rect ->
                        rect.left >= 2.dp.toPx() && rect.right <= size.width - 2.dp.toPx() &&
                            rect.top >= 2.dp.toPx() && rect.bottom <= size.height - 2.dp.toPx() &&
                            occupied.none { it.overlaps(rect) }
                    } ?: continue
                    occupied.add(label.inflate(2.dp.toPx()))
                    drawRoundRect(
                        color = if (active) place.category.fill else Color.White,
                        topLeft = label.topLeft,
                        size = label.size,
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                    drawIntoCanvas {
                        it.nativeCanvas.drawText(place.mapLabel, point.x,
                            label.center.y - (labelPaint.ascent() + labelPaint.descent()) / 2f, labelPaint)
                    }
                }
                for (segment in routeSegments) {
                    for (end in listOf(segment.points.first(), segment.points.last()).distinct()) {
                        val point = projection.toScreen(floor.toMap(end), camera)
                        drawCircle(Color.White, 7.dp.toPx(), point)
                        drawCircle(Teal, 5.dp.toPx(), point)
                    }
                }
                if (startMarker != null) {
                    val point = projection.toScreen(floor.toMap(startMarker), camera)
                    drawCircle(Color.White, 9.dp.toPx(), point)
                    drawCircle(Teal, 6.dp.toPx(), point)
                }
            }
            for (marker in visibleMarkers.asReversed()) key(marker.place.id) {
                val place = marker.place
                val active = place.id == selection?.id
                IconButton(
                    onClick = {
                        if (pickStart != null) place.position?.let(pickStart)
                        else selectPlace(place)
                    },
                    modifier = Modifier.offset {
                        val point = projection.toScreen(marker.position, camera)
                        IntOffset((point.x - hitRadius).roundToInt(), (point.y - hitRadius).roundToInt())
                    }.size(48.dp).semantics { selected = active },
                ) {
                    Surface(
                        Modifier.size(if (active) 38.dp else 32.dp),
                        shape = CircleShape,
                        color = if (active) place.category.content else Color.White,
                        border = androidx.compose.foundation.BorderStroke(1.dp, place.category.content),
                        shadowElevation = 2.dp,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(place.icon, place.title, Modifier.size(19.dp),
                                tint = if (active) Color.White else place.category.content)
                        }
                    }
                }
            }

            Column(
                Modifier.align(Alignment.BottomEnd).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MapControl(Icons.Default.Add, "Увеличить карту", canZoomIn) {
                    transform(camera.zoom * 1.5f)
                }
                MapControl(Icons.Default.Remove, "Уменьшить карту", canZoomOut) {
                    transform(camera.zoom / 1.5f)
                }
                MapControl(Icons.Default.FitScreen, "Показать этаж целиком", canZoomOut) {
                    camera = MapCamera()
                }
            }
        }
    }
}

private fun mapLabelPaint(size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = size
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    color = Ink.toArgb()
}

@Composable
private fun MapControl(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = Color.White, shadowElevation = 2.dp) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(icon, label, tint = if (enabled) Ink else Color(0xFF7E908F))
        }
    }
}
