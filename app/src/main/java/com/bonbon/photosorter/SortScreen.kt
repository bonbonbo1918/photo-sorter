package com.bonbon.photosorter

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import java.util.Locale
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs

private val Red = Color(0xFFE53935)
private val Green = Color(0xFF43A047)

@Composable
fun SortScreen(s: AppState, day: LocalDate?) {
    val ctx = LocalContext.current
    // 화면에 들어온 순간의 '정리할 목록'을 고정해 둠 (정리하는 동안 목록이 바뀌지 않게)
    var queue by remember(day) { mutableStateOf<List<Photo>?>(null) }
    var index by remember(day) { mutableIntStateOf(0) }
    var showNewAlbum by remember { mutableStateOf(false) }
    // 되돌리기용: 마지막 동작 직전 상태
    var last by remember(day) { mutableStateOf<LastAction?>(null) }

    fun buildQueue(includeReviewed: Boolean): List<Photo> {
        val base = if (day == null) s.photos else s.byDay[day].orEmpty().sortedBy { it.taken }
        return if (includeReviewed) base else base.filter { it.id !in s.reviewed }
    }

    LaunchedEffect(day, s.loaded) {
        if (queue == null && s.loaded) queue = buildQueue(false)
    }

    val title = day?.pretty() ?: "전체 추억"

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val q = queue
            when {
                q == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                index >= q.size -> DoneView(
                    s = s,
                    title = title,
                    wasEmpty = q.isEmpty(),
                    onAgain = {
                        queue = buildQueue(true)
                        index = 0
                    },
                )
                else -> SortContent(
                    s = s,
                    title = title,
                    queue = q,
                    index = index,
                    onIndex = { index = it },
                    onNewAlbum = { showNewAlbum = true },
                    canUndo = last != null,
                    onRecord = { photo, album ->
                        last = LastAction(
                            photo = photo,
                            position = index,
                            wasInTrash = photo.id in s.trash,
                            wasReviewed = photo.id in s.reviewed,
                            addedAlbum = album?.takeIf { photo.id !in s.albums[it].orEmpty() },
                        )
                    },
                    onUndo = {
                        last?.let { a ->
                            a.addedAlbum?.let { s.removeFromAlbum(it, a.photo.id) }
                            s.restore(a.photo.id)
                            if (a.wasInTrash) s.toTrash(a.photo.id) else if (a.wasReviewed) s.keep(a.photo.id)
                            index = a.position
                        }
                        last = null
                    },
                )
            }
        }
    }

    // 다음 사진 미리 불러오기
    LaunchedEffect(index, queue) {
        queue?.getOrNull(index + 1)?.let {
            ctx.imageLoader.enqueue(ImageRequest.Builder(ctx).data(it.uri).build())
        }
    }

    if (showNewAlbum) {
        NewAlbumDialog(onDismiss = { showNewAlbum = false }) { name ->
            val q = queue
            if (q != null && index < q.size) {
                last = LastAction(q[index], index, q[index].id in s.trash, q[index].id in s.reviewed, name)
                s.createAlbum(name)
                s.addToAlbum(name, q[index].id)
                index += 1
            } else {
                s.createAlbum(name)
            }
            showNewAlbum = false
        }
    }
}

private class LastAction(
    val photo: Photo,
    val position: Int,
    val wasInTrash: Boolean,
    val wasReviewed: Boolean,
    val addedAlbum: String?,
)

private enum class Act { TRASH, KEEP, ALBUM, PREV, UNDO }

// 동작마다 다른 진동
private fun View.buzz(act: Act) {
    val type = when (act) {
        Act.TRASH -> HapticFeedbackConstants.REJECT
        Act.KEEP, Act.ALBUM -> HapticFeedbackConstants.CONFIRM
        Act.PREV, Act.UNDO -> HapticFeedbackConstants.VIRTUAL_KEY
    }
    if (!performHapticFeedback(type)) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

@Composable
private fun SortContent(
    s: AppState,
    title: String,
    queue: List<Photo>,
    index: Int,
    onIndex: (Int) -> Unit,
    onNewAlbum: () -> Unit,
    canUndo: Boolean,
    onRecord: (Photo, String?) -> Unit,
    onUndo: () -> Unit,
) {
    val photo = queue[index]
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val ox = remember { Animatable(0f) }
    val oy = remember { Animatable(0f) }
    val enter = remember { Animatable(1f) }          // 다음 카드가 나타나는 정도 (흐림 → 선명)
    var busy by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf<Act?>(null) } // 놓으면 실행될 동작
    var lastLabel by remember { mutableStateOf("") }
    var undoSerial by remember { mutableLongStateOf(0L) }
    var undoVisible by remember { mutableStateOf(false) }
    var boxW by remember { mutableFloatStateOf(1000f) }
    var boxH by remember { mutableFloatStateOf(1600f) }

    // 확대 상태 (추억이 바뀌면 원래 크기로)
    var zoom by remember(photo.id) { mutableFloatStateOf(1f) }
    var panX by remember(photo.id) { mutableFloatStateOf(0f) }
    var panY by remember(photo.id) { mutableFloatStateOf(0f) }

    LaunchedEffect(undoSerial) {
        if (undoSerial != 0L) {
            undoVisible = true
            delay(3000)
            undoVisible = false
        }
    }

    fun clampPan() {
        val maxX = (zoom - 1f) * boxW / 2f
        val maxY = (zoom - 1f) * boxH / 2f
        panX = panX.coerceIn(-maxX, maxX)
        panY = panY.coerceIn(-maxY, maxY)
    }

    fun animateZoomTo(target: Float, focus: Offset?) {
        val z0 = zoom
        val x0 = panX
        val y0 = panY
        val x1 = if (focus == null || target <= 1f) 0f else (focus.x - boxW / 2f) * (1f - target)
        val y1 = if (focus == null || target <= 1f) 0f else (focus.y - boxH / 2f) * (1f - target)
        scope.launch {
            animate(0f, 1f, animationSpec = tween(250, easing = FastOutSlowInEasing)) { t, _ ->
                zoom = z0 + (target - z0) * t
                panX = x0 + (x1 - x0) * t
                panY = y0 + (y1 - y0) * t
            }
            clampPan()
        }
    }

    // 카드를 출렁임 없이 부드럽게 밀어내고, 다음 카드는 조용히 나타나게
    fun fling(act: Act, toX: Float, toY: Float, label: String, album: String?, action: () -> Unit) {
        if (busy) return
        busy = true
        armed = null
        view.buzz(act)
        onRecord(photo, album)
        scope.launch {
            val spec = tween<Float>(300, easing = FastOutSlowInEasing)
            val a = launch { ox.animateTo(toX, spec) }
            oy.animateTo(toY, spec)
            a.join()
            action()
            enter.snapTo(0f)
            ox.snapTo(0f)
            oy.snapTo(0f)
            onIndex(index + 1)
            lastLabel = label
            undoSerial = System.nanoTime()
            enter.animateTo(1f, tween(220, easing = LinearEasing))
            busy = false
        }
    }

    // 덜 끌었으면 튕김 없이 제자리로
    fun reset() {
        armed = null
        scope.launch {
            val sp = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
            val a = launch { ox.animateTo(0f, sp) }
            oy.animateTo(0f, sp)
            a.join()
        }
    }

    val doTrash = { fling(Act.TRASH, ox.value * 0.5f, -boxH * 1.3f, "🗑 휴지통으로", null) { s.toTrash(photo.id) } }
    val doKeep = { fling(Act.KEEP, -boxW * 1.4f, oy.value, "✓ 보관", null) { s.keep(photo.id) } }
    val doAlbum = { name: String ->
        fling(Act.ALBUM, 0f, boxH * 1.3f, "📁 $name", name) { s.addToAlbum(name, photo.id) }
    }
    val doPrev = {
        if (!busy && index > 0) {
            busy = true
            armed = null
            view.buzz(Act.PREV)
            scope.launch {
                ox.animateTo(boxW * 1.4f, tween(240, easing = FastOutSlowInEasing))
                onIndex(index - 1)
                oy.snapTo(0f)
                ox.snapTo(-boxW * 0.5f)
                enter.snapTo(0f)
                val e = launch { enter.animateTo(1f, tween(260, easing = LinearEasing)) }
                ox.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
                e.join()
                busy = false
            }
        }
    }
    val doUndo = {
        if (!busy && canUndo) {
            view.buzz(Act.UNDO)
            onUndo()
            undoVisible = false
            scope.launch {
                enter.snapTo(0f)
                ox.snapTo(0f)
                oy.snapTo(0f)
                enter.animateTo(1f, tween(220, easing = LinearEasing))
            }
        }
    }

    // 왼쪽(보관)과 오른쪽(이전)은 같은 기준: 조금만 끌거나 한 번 '슥' 튕기면 넘어감
    fun updateArmed() {
        val thX = boxW * 0.18f
        val thY = boxH * 0.12f
        val x = ox.value
        val y = oy.value
        val now = when {
            y < -thY && abs(y) > abs(x) -> Act.TRASH
            x < -thX && abs(x) >= abs(y) -> Act.KEEP
            x > thX && abs(x) >= abs(y) && index > 0 -> Act.PREV
            else -> null
        }
        if (now != armed) {
            if (now != null) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            armed = now
        }
    }

    fun decide(vx: Float, vy: Float) {
        val x = ox.value
        val y = oy.value
        val flick = 900f // 이 속도(px/초)보다 빠르게 튕기면 거리와 상관없이 넘어감
        val horizontal = abs(x) >= abs(y)
        when {
            armed == Act.TRASH -> doTrash()
            armed == Act.KEEP -> doKeep()
            armed == Act.PREV -> doPrev()
            !horizontal && y < 0 && vy < -flick -> doTrash()
            horizontal && x < 0 && vx < -flick -> doKeep()
            horizontal && x > 0 && vx > flick && index > 0 -> doPrev()
            else -> reset()
        }
    }

    val inTrash = photo.id in s.trash
    val inAlbums = s.albums.filter { photo.id in it.value }.keys

    val photoArea: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod
                .fillMaxWidth()
                .clipToBounds()
                .onSizeChanged {
                    boxW = it.width.toFloat()
                    boxH = it.height.toFloat()
                }
                // 두 번 탭: 확대 ↔ 원래대로
                .pointerInput(photo.id) {
                    detectTapGestures(onDoubleTap = { pos ->
                        if (!busy) {
                            if (zoom > 1.05f) animateZoomTo(1f, null) else animateZoomTo(2.5f, pos)
                        }
                    })
                }
                // 한 손가락: 넘기기 (확대 중이면 사진 이동) / 두 손가락: 확대
                .pointerInput(photo.id) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        tracker.addPosition(down.uptimeMillis, down.position)
                        var mode = 0 // 0 = 아직 모름, 1 = 넘기기, 2 = 확대/이동
                        var total = Offset.Zero
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (busy) continue
                            if (pressed.size >= 2) {
                                if (mode == 1) reset()
                                mode = 2
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                                val p = event.calculatePan()
                                panX += p.x
                                panY += p.y
                                clampPan()
                                event.changes.forEach { it.consume() }
                            } else if (zoom > 1.01f && mode != 1) {
                                mode = 2
                                val d = pressed[0].positionChange()
                                panX += d.x
                                panY += d.y
                                clampPan()
                                pressed[0].consume()
                            } else if (mode != 2) {
                                val c = pressed[0]
                                val d = c.positionChange()
                                total += d
                                tracker.addPosition(c.uptimeMillis, c.position)
                                if (mode == 0 && total.getDistance() > slop) mode = 1
                                if (mode == 1) {
                                    c.consume()
                                    scope.launch {
                                        ox.snapTo(ox.value + d.x)
                                        oy.snapTo(oy.value + d.y)
                                        updateArmed()
                                    }
                                }
                            }
                        }
                        if (mode == 1) {
                            val v = tracker.calculateVelocity()
                            scope.launch { decide(v.x, v.y) }
                        }
                        if (mode == 2 && zoom < 1.05f) animateZoomTo(1f, null)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val upP = (-oy.value / (boxH * 0.12f)).coerceIn(0f, 1f)
            val leftP = (-ox.value / (boxW * 0.18f)).coerceIn(0f, 1f)
            val rightP = if (index > 0) (ox.value / (boxW * 0.18f)).coerceIn(0f, 1f) else 0f
            val pull = maxOf(upP, leftP, rightP)
            val tint = when {
                upP >= leftP && upP >= rightP -> Red
                leftP >= rightP -> Green
                else -> Color.Gray
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(8.dp)
                    .graphicsLayer {
                        translationX = ox.value
                        translationY = oy.value
                        rotationZ = ox.value / 60f
                        alpha = enter.value
                    },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = panX
                            translationY = panY
                        },
                )
                // 끄는 방향 색으로 카드가 물듦 (빨강=삭제, 초록=보관)
                if (pull > 0.05f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(tint.copy(alpha = 0.25f * pull), RoundedCornerShape(16.dp))
                            .border(
                                width = (2 + 3 * pull).dp,
                                color = tint.copy(alpha = 0.4f + 0.6f * pull),
                                shape = RoundedCornerShape(16.dp),
                            ),
                    )
                }
            }

            // 방향 안내 라벨 (크기 변화 없이 진하기만 바뀜)
            if (upP > 0.05f) Badge("🗑 놓으면 휴지통", Red, Modifier.align(Alignment.TopCenter).alpha(upP))
            if (leftP > 0.05f) Badge("✓ 놓으면 보관", Green, Modifier.align(Alignment.CenterEnd).alpha(leftP))
            if (rightP > 0.05f) Badge("↩ 놓으면 이전", Color.DarkGray, Modifier.align(Alignment.CenterStart).alpha(rightP))

            if (zoom > 1.05f) {
                Badge(
                    "🔍 ${String.format(Locale.US, "%.1f", zoom)}배 · 두 번 탭하면 원래대로",
                    Color(0xCC000000),
                    Modifier.align(Alignment.BottomCenter),
                )
            } else if (inTrash || inAlbums.isNotEmpty()) {
                val label = if (inTrash) "휴지통에 있음" else "앨범: " + inAlbums.joinToString(", ")
                Badge(label, Color(0x99000000), Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
            }

            // 방금 한 동작 + 되돌리기 (화면 위쪽에 조용히 3초)
            AnimatedVisibility(
                visible = undoVisible && canUndo,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(250)),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                Button(
                    onClick = { doUndo() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xEE333333), contentColor = Color.White),
                ) { Text("$lastLabel  ·  ↶ 되돌리기") }
            }
        }
    }

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { s.screen = Screen.Home }) { Text("← 홈", color = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text(
                    "${index + 1} / ${queue.size} · 두 번 탭하면 확대",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("🗑 ${s.trash.size}", modifier = Modifier.padding(end = 16.dp))
        }
    }

    val actions: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WhiteOutlinedButton("↩ 이전", onClick = { doPrev() }, modifier = Modifier.weight(1f))
            Button(
                onClick = { doTrash() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Red, contentColor = Color.White),
            ) { Text("🗑 삭제", maxLines = 1) }
            Button(
                onClick = { doKeep() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.White),
            ) { Text("✓ 보관", maxLines = 1) }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp) {
            // 폴드 펼친 화면: 왼쪽 사진, 오른쪽 앨범 패널
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    header()
                    photoArea(Modifier.weight(1f))
                    actions()
                }
                Column(
                    Modifier
                        .width(260.dp)
                        .fillMaxHeight()
                        .background(Color(0xFF1A1A1A))
                        .padding(12.dp),
                ) {
                    Text("앨범에 넣기", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(s.albums.keys.toList()) { name ->
                            WhiteOutlinedButton(name, onClick = { doAlbum(name) }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    WhiteOutlinedButton("+ 새 앨범", onClick = onNewAlbum, modifier = Modifier.fillMaxWidth())
                }
            }
        } else {
            // 접은 화면(일반 폰 화면)
            Column(Modifier.fillMaxSize()) {
                header()
                photoArea(Modifier.weight(1f))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { WhiteOutlinedButton("+ 새 앨범", onClick = onNewAlbum) }
                    items(s.albums.keys.toList()) { name ->
                        WhiteOutlinedButton(name, onClick = { doAlbum(name) })
                    }
                }
                actions()
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Color.White,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .padding(16.dp)
            .background(color, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun DoneView(s: AppState, title: String, wasEmpty: Boolean, onAgain: () -> Unit) {
    val others = s.picks.filter { s.remainingOn(it) > 0 }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🎉", style = MaterialTheme.typography.displayMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            if (wasEmpty) "$title\n이미 다 정리했어요" else "$title\n정리 끝!",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text("휴지통에 ${s.trash.size}장이 있어요", textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        others.forEach { d ->
            WhiteOutlinedButton("${d.pretty()} 정리하기", onClick = { s.screen = Screen.Sort(d) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        if (s.trash.isNotEmpty()) {
            WhiteOutlinedButton("휴지통 확인하기", onClick = { s.screen = Screen.Trash }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
        }
        WhiteOutlinedButton("이 날 추억 다시 보기", onClick = onAgain, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Button(onClick = { s.screen = Screen.Home }, modifier = Modifier.fillMaxWidth()) { Text("홈으로") }
    }
}
