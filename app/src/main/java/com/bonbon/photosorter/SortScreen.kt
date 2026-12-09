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

private class Stamp(val act: Act, val text: String, val color: Color, val serial: Long)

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
    val enter = remember { Animatable(1f) }      // 다음 사진이 천천히 나타나는 정도
    var busy by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf<Act?>(null) }   // 기준선을 넘은 방향
    var stamp by remember { mutableStateOf<Stamp?>(null) }  // 가운데 큰 글씨
    var undoVisible by remember { mutableStateOf(false) }
    var stampSerial by remember { mutableLongStateOf(0L) }
    var thX by remember { mutableFloatStateOf(300f) }
    var thY by remember { mutableFloatStateOf(300f) }

    LaunchedEffect(stampSerial) {
        if (stampSerial != 0L) {
            undoVisible = true
            delay(900)
            stamp = null
            delay(2600)
            undoVisible = false
        }
    }

    fun showStamp(act: Act, text: String, color: Color) {
        stampSerial = System.nanoTime()
        stamp = Stamp(act, text, color, stampSerial)
    }

    // 사진을 천천히 밀어내고 → 잠깐 멈췄다가 → 다음 사진을 부드럽게 보여줌
    fun fling(act: Act, toX: Float, toY: Float, label: String, color: Color, action: () -> Unit) {
        if (busy) return
        busy = true
        armed = null
        view.buzz(act)
        onRecord(photo, if (act == Act.ALBUM) label.removePrefix("📁 ") else null)
        showStamp(act, label, color)
        scope.launch {
            val a = launch { ox.animateTo(toX, tween(380, easing = FastOutLinearInEasing)) }
            oy.animateTo(toY, tween(380, easing = FastOutLinearInEasing))
            a.join()
            action()
            enter.snapTo(0f)
            ox.snapTo(0f)
            oy.snapTo(0f)
            onIndex(index + 1)
            delay(120)
            enter.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
            busy = false
        }
    }

    // 기준선을 못 넘으면 고무줄처럼 통 튕겨서 제자리로
    fun reset() {
        armed = null
        scope.launch {
            val spring = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
            val a = launch { ox.animateTo(0f, spring) }
            oy.animateTo(0f, spring)
            a.join()
        }
    }

    val doTrash = { fling(Act.TRASH, 0f, -2600f, "🗑 휴지통으로", Red) { s.toTrash(photo.id) } }
    val doKeep = { fling(Act.KEEP, -2200f, 0f, "✓ 보관", Green) { s.keep(photo.id) } }
    val doAlbum = { name: String ->
        fling(Act.ALBUM, 0f, 2600f, "📁 $name", Color(0xFF5E35B1)) { s.addToAlbum(name, photo.id) }
    }
    val doPrev = {
        if (!busy && index > 0) {
            busy = true
            armed = null
            view.buzz(Act.PREV)
            showStamp(Act.PREV, "↩ 이전 추억", Color.DarkGray)
            scope.launch {
                ox.animateTo(900f, tween(220, easing = FastOutLinearInEasing))
                onIndex(index - 1)
                ox.snapTo(-700f)
                oy.snapTo(0f)
                ox.animateTo(0f, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow))
                busy = false
            }
        }
    }
    val doUndo = {
        if (!busy && canUndo) {
            view.buzz(Act.UNDO)
            onUndo()
            showStamp(Act.UNDO, "↶ 되돌렸어요", Color.DarkGray)
            undoVisible = false
            scope.launch {
                enter.snapTo(0f)
                ox.snapTo(0f); oy.snapTo(0f)
                enter.animateTo(1f, tween(320, easing = LinearOutSlowInEasing))
            }
        }
    }

    val inTrash = photo.id in s.trash
    val inAlbums = s.albums.filter { photo.id in it.value }.keys

    val photoArea: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod
                .fillMaxWidth()
                .pointerInput(photo.id) {
                    thX = size.width * 0.22f
                    thY = size.height * 0.14f
                    detectDragGestures(
                        onDrag = { change, d ->
                            change.consume()
                            if (busy) return@detectDragGestures
                            scope.launch {
                                // 손가락보다 살짝 덜 따라와서 '무게감'이 느껴지게
                                ox.snapTo(ox.value + d.x * 0.8f)
                                oy.snapTo(oy.value + d.y * 0.8f)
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
                        },
                        onDragEnd = {
                            when (armed) {
                                Act.TRASH -> doTrash()
                                Act.KEEP -> doKeep()
                                Act.PREV -> doPrev()
                                else -> reset()
                            }
                        },
                        onDragCancel = { reset() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            val upP = (-oy.value / thY).coerceIn(0f, 1f)
            val leftP = (-ox.value / thX).coerceIn(0f, 1f)
            val rightP = if (index > 0) (ox.value / thX).coerceIn(0f, 1f) else 0f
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
                        rotationZ = ox.value / 70f
                        val sc = (1f - 0.07f * pull) * (0.9f + 0.1f * enter.value)
                        scaleX = sc
                        scaleY = sc
                        alpha = enter.value
                    },
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = photo.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                // 끄는 방향 색으로 사진이 물듦 (빨강=삭제, 초록=보관)
                if (pull > 0.05f) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(tint.copy(alpha = 0.28f * pull), RoundedCornerShape(16.dp))
                            .border(
                                width = (2 + 4 * pull).dp,
                                color = tint.copy(alpha = 0.4f + 0.6f * pull),
                                shape = RoundedCornerShape(16.dp),
                            ),
                    )
                }
            }

            // 방향 안내 라벨: 기준선을 넘으면 커지고 진하게
            val pop = { a: Act -> if (armed == a) 1.15f else 0.85f }
            if (upP > 0.05f) Badge("🗑 놓으면 휴지통", Red, Modifier.align(Alignment.TopCenter).alpha(upP).scale(pop(Act.TRASH)))
            if (leftP > 0.05f) Badge("✓ 놓으면 보관", Green, Modifier.align(Alignment.CenterEnd).alpha(leftP).scale(pop(Act.KEEP)))
            if (rightP > 0.05f) Badge("↩ 놓으면 이전", Color.DarkGray, Modifier.align(Alignment.CenterStart).alpha(rightP).scale(pop(Act.PREV)))

            if (inTrash || inAlbums.isNotEmpty()) {
                val label = if (inTrash) "휴지통에 있음" else "앨범: " + inAlbums.joinToString(", ")
                Badge(label, Color(0x99000000), Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
            }

            // 동작 후 가운데에 크게 뜨는 확인 글씨
            AnimatedVisibility(
                visible = stamp != null,
                enter = fadeIn(tween(120)) + scaleIn(tween(220), initialScale = 0.6f),
                exit = fadeOut(tween(300)),
                modifier = Modifier.align(Alignment.Center),
            ) {
                val st = stamp
                if (st != null) {
                    Text(
                        st.text,
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(st.color.copy(alpha = 0.92f), RoundedCornerShape(20.dp))
                            .padding(horizontal = 28.dp, vertical = 16.dp),
                    )
                }
            }

            // 되돌리기 버튼 (동작 후 몇 초간)
            AnimatedVisibility(
                visible = undoVisible && canUndo,
                enter = fadeIn() + slideInVertically { -it },
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            ) {
                Button(
                    onClick = { doUndo() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xEE333333), contentColor = Color.White),
                ) { Text("↶ 방금 동작 되돌리기") }
            }
        }
    }

    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { s.screen = Screen.Home }) { Text("← 홈", color = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text("${index + 1} / ${queue.size}", style = MaterialTheme.typography.bodySmall)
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
            ) { Text("🗑 삭제") }
            Button(
                onClick = { doKeep() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.White),
            ) { Text("✓ 보관") }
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
