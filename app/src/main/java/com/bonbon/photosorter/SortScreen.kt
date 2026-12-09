package com.bonbon.photosorter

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

@Composable
private fun SortContent(
    s: AppState,
    title: String,
    queue: List<Photo>,
    index: Int,
    onIndex: (Int) -> Unit,
    onNewAlbum: () -> Unit,
) {
    val photo = queue[index]
    val scope = rememberCoroutineScope()
    val ox = remember { Animatable(0f) }
    val oy = remember { Animatable(0f) }
    var busy by remember { mutableStateOf(false) }

    fun fling(toX: Float, toY: Float, action: () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val a = launch { ox.animateTo(toX, tween(170)) }
            oy.animateTo(toY, tween(170))
            a.join()
            action()
            onIndex(index + 1)
            ox.snapTo(0f)
            oy.snapTo(0f)
            busy = false
        }
    }

    fun reset() {
        scope.launch {
            val a = launch { ox.animateTo(0f) }
            oy.animateTo(0f)
            a.join()
        }
    }

    val doTrash = { fling(0f, -2500f) { s.toTrash(photo.id) } }
    val doKeep = { fling(-2000f, 0f) { s.keep(photo.id) } }
    val doAlbum = { name: String -> fling(0f, 2500f) { s.addToAlbum(name, photo.id) } }
    val doPrev = {
        if (!busy && index > 0) {
            onIndex(index - 1)
            scope.launch { ox.snapTo(0f); oy.snapTo(0f) }
        }
    }

    val inTrash = photo.id in s.trash
    val inAlbums = s.albums.filter { photo.id in it.value }.keys

    val photoArea: @Composable (Modifier) -> Unit = { mod ->
        Box(
            mod
                .fillMaxWidth()
                .pointerInput(photo.id) {
                    val thX = size.width * 0.25f
                    val thY = size.height * 0.15f
                    detectDragGestures(
                        onDrag = { change, d ->
                            change.consume()
                            scope.launch {
                                ox.snapTo(ox.value + d.x)
                                oy.snapTo(oy.value + d.y)
                            }
                        },
                        onDragEnd = {
                            val x = ox.value
                            val y = oy.value
                            when {
                                y < -thY && abs(y) > abs(x) -> doTrash()
                                x < -thX -> doKeep()
                                x > thX && index > 0 -> doPrev()
                                else -> reset()
                            }
                        },
                        onDragCancel = { reset() },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = photo.uri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp)
                    .graphicsLayer {
                        translationX = ox.value
                        translationY = oy.value
                        rotationZ = ox.value / 40f
                        alpha = (1f - abs(oy.value) / 2500f).coerceIn(0.2f, 1f)
                    },
            )
            // 스와이프 방향 안내 라벨
            val upA = (-oy.value / 250f).coerceIn(0f, 1f)
            val leftA = (-ox.value / 250f).coerceIn(0f, 1f)
            val rightA = if (index > 0) (ox.value / 250f).coerceIn(0f, 1f) else 0f
            if (upA > 0f) Badge("🗑 휴지통", Red, Modifier.align(Alignment.TopCenter).alpha(upA))
            if (leftA > 0f) Badge("✓ 보관", Green, Modifier.align(Alignment.CenterEnd).alpha(leftA))
            if (rightA > 0f) Badge("↩ 이전", Color.DarkGray, Modifier.align(Alignment.CenterStart).alpha(rightA))

            if (inTrash || inAlbums.isNotEmpty()) {
                val label = if (inTrash) "휴지통에 있음" else "앨범: " + inAlbums.joinToString(", ")
                Badge(label, Color(0x99000000), Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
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
