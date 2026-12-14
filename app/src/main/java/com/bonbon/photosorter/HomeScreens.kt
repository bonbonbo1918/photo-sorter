package com.bonbon.photosorter

import android.app.Activity
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.time.LocalDate

@Composable
fun Thumb(photo: Photo?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (photo != null) {
            AsyncImage(
                model = photo.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
fun TopRow(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack) { Text("← 뒤로") }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        action()
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(s: AppState) {
    val ctx = LocalContext.current
    val unreviewed = s.photos.count { it.id !in s.reviewed }
    var askAd by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Text(
                "추억정리",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            // 항목 하나가 중간에서 잘리지 않게, 자리가 모자라면 항목 통째로 다음 줄로 넘김
            val parts = listOf(
                "추억 ${s.photos.size}장",
                "정리 ${s.photos.size - unreviewed}장",
                "정리된 무게 ${s.freedBytes.toMb()}",
            )
            FlowRow {
                parts.forEachIndexed { i, part ->
                    Text(
                        if (i < parts.lastIndex) "$part · " else part,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "오늘의 추억",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    onClick = { if (s.rerollNeedsAd()) askAd = true else s.reroll() },
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        when {
                            Monetize.premium -> "🎲 다시 뽑기"
                            s.freeRerollsLeft > 0 -> "🎲 다시 뽑기 · 무료"
                            else -> "🎬 광고 보고 뽑기"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        if (!s.loaded) {
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        } else if (s.picks.isEmpty()) {
            item { Text("정리할 추억이 없어요 🎉", Modifier.padding(vertical = 12.dp)) }
        }
        items(s.picks) { day -> DayCard(s, day) }

        // 전체 정리 (가장 자주 쓰는 버튼이라 강조)
        item {
            Spacer(Modifier.height(6.dp))
            Surface(
                onClick = { s.screen = Screen.Sort(null) },
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "전체 추억 정리하기",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Text(
                            "아직 안 본 추억 ${unreviewed}장 · 최신순",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f),
                        )
                    }
                    Text("›", fontSize = 28.sp, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallTile(
                    icon = "🗑",
                    title = "휴지통",
                    sub = "${s.trash.size}장 · ${s.photos.filter { it.id in s.trash }.sumOf { it.size }.toMb()}",
                    onClick = { s.screen = Screen.Trash },
                    modifier = Modifier.weight(1f),
                )
                SmallTile(
                    icon = "📁",
                    title = "앨범",
                    sub = "${s.albums.size}개",
                    onClick = { s.screen = Screen.Albums },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // 매일 알림 시간
        item {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "매일 알림",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "${timeLabel(s.notifyHour, s.notifyMinute)} · 무작위 날짜 3개",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Surface(
                        onClick = { showTime = true },
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f),
                    ) {
                        Text(
                            "변경",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (askAd) {
        RerollAdDialog(
            onDismiss = { askAd = false },
            onWatchAd = {
                askAd = false
                val act = ctx.findActivity()
                if (act == null) {
                    s.reroll()
                } else {
                    Monetize.showAd(
                        act,
                        onReward = { s.reroll() },
                        onUnavailable = {
                            // 광고를 못 불러오면(인터넷 문제 등) 사용자를 막지 않고 그냥 뽑아줌
                            Toast.makeText(ctx, "지금은 광고를 불러올 수 없어서 그냥 뽑아드렸어요.", Toast.LENGTH_SHORT).show()
                            s.reroll()
                        },
                    )
                }
            },
            onBuy = {
                askAd = false
                ctx.findActivity()?.let { Monetize.buy(it) }
            },
        )
    }

    if (showTime) {
        NotifyTimeDialog(
            hour = s.notifyHour,
            minute = s.notifyMinute,
            onDismiss = { showTime = false },
            onSave = { h, m ->
                showTime = false
                s.setNotifyTime(h, m)
                val msg = if (PhotoRepo.canNotify(ctx)) {
                    "매일 ${timeLabel(h, m)}쯤 알려드릴게요."
                } else {
                    "시간을 저장했어요. 알림 권한이 꺼져 있으니 설정에서 켜 주세요."
                }
                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
            },
        )
    }
}

/** 다시 뽑기 시트 색 (아이콘과 같은 따뜻한 갈색·크림 톤) */
private object SheetColors {
    val darkBg = Color(0xFF2A221F)
    val lightBg = Color(0xFFFBF7F0)
    val brown = Color(0xFF5B4636)
    val cream = Color(0xFFEDE7DA)
    val gold = Color(0xFFE0B872)
}

/** 무료 다시 뽑기를 다 썼을 때: 광고 보기(기본) 또는 무제한 구매. 아래에서 올라오는 시트 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RerollAdDialog(onDismiss: () -> Unit, onWatchAd: () -> Unit, onBuy: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val bg = if (dark) SheetColors.darkBg else SheetColors.lightBg
    val text = if (dark) SheetColors.cream else SheetColors.brown
    val sub = text.copy(alpha = 0.65f)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = bg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 동그란 주사위 배지
            Box(
                Modifier.size(64.dp).clip(CircleShape)
                    .background(if (dark) SheetColors.brown else SheetColors.cream),
                contentAlignment = Alignment.Center,
            ) { Text("🎲", fontSize = 30.sp) }

            Spacer(Modifier.height(16.dp))
            Text(
                "오늘의 무료 뽑기를 다 썼어요",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = text,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "다른 날의 추억이 궁금하다면 한 번 더 뽑아볼까요?",
                style = MaterialTheme.typography.bodyMedium,
                color = sub,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(24.dp))

            // ① 광고 보기 (메인)
            Surface(
                onClick = onWatchAd,
                shape = RoundedCornerShape(20.dp),
                color = if (dark) SheetColors.cream else SheetColors.brown,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("🎬", fontSize = 24.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "광고 보고 한 번 더",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = if (dark) SheetColors.brown else SheetColors.cream,
                        )
                        Text(
                            "짧은 광고 1편 · 무료",
                            fontSize = 13.sp,
                            color = (if (dark) SheetColors.brown else SheetColors.cream).copy(alpha = 0.75f),
                        )
                    }
                    Text("›", fontSize = 26.sp, color = if (dark) SheetColors.brown else SheetColors.cream)
                }
            }

            Spacer(Modifier.height(12.dp))

            // ② 무제한 구매 (보조)
            Surface(
                onClick = onBuy,
                shape = RoundedCornerShape(20.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, text.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("✨", fontSize = 22.sp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("무제한 뽑기", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = text)
                        Text("광고 없이 평생 · 한 번만 결제", fontSize = 13.sp, color = sub)
                    }
                    Box(
                        Modifier.clip(RoundedCornerShape(50))
                            .background(SheetColors.gold.copy(alpha = if (dark) 0.25f else 0.35f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            Monetize.price ?: "2,000원",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = text,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onDismiss) { Text("다음에 할게요", color = sub) }
        }
    }
}

/** 매일 알림 시간 고르기 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotifyTimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onSave: (Int, Int) -> Unit) {
    val state = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("알림 받을 시간") },
        text = { TimePicker(state = state) },
        confirmButton = { TextButton(onClick = { onSave(state.hour, state.minute) }) { Text("저장") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayCard(s: AppState, day: LocalDate) {
    val list = s.byDay[day].orEmpty()
    val left = s.remainingOn(day)
    Surface(
        onClick = { s.screen = Screen.Sort(day) },
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(list.firstOrNull { it.id !in s.reviewed } ?: list.firstOrNull(), Modifier.size(72.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    memoryLabel(day),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(day.pretty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (left == 0) "정리 완료 ✓" else "추억 ${list.size}장 · 남은 ${left}장",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 메인의 작은 카드 (휴지통, 앨범) */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmallTile(icon: String, title: String, sub: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(32.dp).clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Text(icon, fontSize = 16.sp) }
                Spacer(Modifier.width(10.dp))
                Text(
                    sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun TrashScreen(s: AppState) {
    val ctx = LocalContext.current
    val trashed = s.photos.filter { it.id in s.trash }
    var pending by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val bytes = s.photos.filter { it.id in pending }.sumOf { it.size }
            s.onDeleted(pending)
            Toast.makeText(ctx, "${pending.size}장 삭제 · ${bytes.toMb()} 줄였어요", Toast.LENGTH_SHORT).show()
        }
        pending = emptySet()
    }

    Column(Modifier.fillMaxSize()) {
        TopRow("휴지통 ${trashed.size}장 · ${trashed.sumOf { it.size }.toMb()}", onBack = { s.screen = Screen.Home })
        Text(
            "추억을 누르면 휴지통에서 꺼내져요. 아래 버튼을 누르기 전까지는 실제로 지워지지 않아요.",
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(trashed, key = { it.id }) { p ->
                Thumb(p, Modifier.aspectRatio(1f).clickable { s.restore(p.id) })
            }
        }
        Button(
            onClick = {
                runCatching {
                    val req = MediaStore.createDeleteRequest(ctx.contentResolver, trashed.map { it.uri })
                    pending = trashed.mapTo(HashSet()) { it.id }
                    launcher.launch(IntentSenderRequest.Builder(req.intentSender).build())
                }.onFailure {
                    Toast.makeText(ctx, "삭제 요청 실패: ${it.message}", Toast.LENGTH_LONG).show()
                }
            },
            enabled = trashed.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F), contentColor = Color.White),
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp),
        ) { Text("${trashed.size}장 모두 삭제하기 (${trashed.sumOf { it.size }.toMb()})") }
    }
}

@Composable
fun AlbumsScreen(s: AppState) {
    var showNew by remember { mutableStateOf(false) }
    val byId = remember(s.photos) { s.photos.associateBy { it.id } }

    Column(Modifier.fillMaxSize()) {
        TopRow("앨범", onBack = { s.screen = Screen.Home }) {
            TextButton(onClick = { showNew = true }) { Text("+ 새 앨범") }
        }
        Text(
            "앨범은 이 앱 안에서만 쓰는 분류예요. 갤럭시 갤러리의 추억 위치는 바뀌지 않아요.",
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (s.albums.isEmpty()) {
            Text("아직 앨범이 없어요. 정리 화면에서 바로 만들 수도 있어요.", Modifier.padding(16.dp))
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(s.albums.keys.toList()) { name ->
                val photos = s.albums[name].orEmpty().mapNotNull { byId[it] }
                Card(onClick = { s.screen = Screen.AlbumDetail(name) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Thumb(photos.maxByOrNull { it.taken }, Modifier.size(64.dp))
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(name, style = MaterialTheme.typography.titleMedium)
                            Text("${photos.size}장")
                        }
                    }
                }
            }
        }
    }
    if (showNew) {
        NewAlbumDialog(onDismiss = { showNew = false }) {
            s.createAlbum(it)
            showNew = false
        }
    }
}

@Composable
fun AlbumDetailScreen(s: AppState, name: String) {
    val photos = remember(s.photos, s.albums) {
        val ids = s.albums[name].orEmpty()
        s.photos.filter { it.id in ids }
    }
    var toRemove by remember { mutableStateOf<Photo?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopRow("$name (${photos.size})", onBack = { s.screen = Screen.Albums }) {
            TextButton(onClick = { confirmDelete = true }) { Text("앨범 삭제") }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(photos, key = { it.id }) { p ->
                Thumb(p, Modifier.aspectRatio(1f).clickable { toRemove = p })
            }
        }
    }
    toRemove?.let { p ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("앨범에서 뺄까요?") },
            text = { Text("추억 자체는 지워지지 않아요.") },
            confirmButton = {
                TextButton(onClick = { s.removeFromAlbum(name, p.id); toRemove = null }) { Text("빼기") }
            },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text("취소") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("'$name' 앨범을 삭제할까요?") },
            text = { Text("앨범만 사라지고 추억은 그대로 남아요.") },
            confirmButton = {
                TextButton(onClick = {
                    s.deleteAlbum(name)
                    confirmDelete = false
                    s.screen = Screen.Albums
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("취소") } },
        )
    }
}

@Composable
fun NewAlbumDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 앨범") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("앨범 이름") },
            )
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onCreate(name.trim()) }) { Text("만들기") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } },
    )
}

@Composable
fun WhiteOutlinedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
    ) { Text(text, maxLines = 1) }
}
