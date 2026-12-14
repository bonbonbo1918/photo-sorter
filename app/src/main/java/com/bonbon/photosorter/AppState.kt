package com.bonbon.photosorter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

sealed interface Screen {
    data object Home : Screen
    /** day == null 이면 날짜 상관없이 아직 안 본 사진 전체 */
    data class Sort(val day: LocalDate?) : Screen
    data object Trash : Screen
    data object Albums : Screen
    data class AlbumDetail(val name: String) : Screen
}

class AppState(private val ctx: Context) {
    private val store = Store(ctx)

    var hasAccess by mutableStateOf(PhotoRepo.hasAccess(ctx))
    var loaded by mutableStateOf(false)
    var photos by mutableStateOf<List<Photo>>(emptyList())
        private set
    var byDay by mutableStateOf<Map<LocalDate, List<Photo>>>(emptyMap())
        private set
    var trash by mutableStateOf(store.trash)
        private set
    var reviewed by mutableStateOf(store.reviewed)
        private set
    var albums by mutableStateOf(store.albums)
        private set
    var freedBytes by mutableStateOf(store.freedBytes)
        private set
    var picks by mutableStateOf<List<LocalDate>>(emptyList())
        private set
    var screen by mutableStateOf<Screen>(Screen.Home)
    var rerollsToday by mutableStateOf(store.rerollsToday())
        private set
    var notifyHour by mutableStateOf(store.notifyHour)
        private set
    var notifyMinute by mutableStateOf(store.notifyMinute)
        private set

    fun refresh(scope: CoroutineScope) {
        rerollsToday = store.rerollsToday()
        hasAccess = PhotoRepo.hasAccess(ctx)
        if (!hasAccess) {
            loaded = true
            return
        }
        scope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { PhotoRepo.load(ctx) }.getOrDefault(emptyList()) }
            applyPhotos(list)
            picks = PhotoRepo.todayPicks(store, list, reviewed)
            loaded = true
        }
    }

    private fun applyPhotos(list: List<Photo>) {
        photos = list
        byDay = list.groupBy { it.day }
        val ids = list.mapTo(HashSet()) { it.id }
        if (trash.any { it !in ids }) {
            trash = trash.filterTo(HashSet()) { it in ids }
            store.trash = trash
        }
    }

    fun remainingOn(day: LocalDate): Int = byDay[day].orEmpty().count { it.id !in reviewed }

    /** 남은 무료 다시 뽑기 횟수 (무제한 구매했으면 의미 없음) */
    val freeRerollsLeft: Int get() = (Monetize.FREE_REROLLS - rerollsToday).coerceAtLeast(0)

    /** 이번 다시 뽑기에 광고가 필요한지 */
    fun rerollNeedsAd(): Boolean = !Monetize.premium && freeRerollsLeft == 0

    fun reroll() {
        picks = PhotoRepo.todayPicks(store, photos, reviewed, force = true)
        store.countReroll()
        rerollsToday = store.rerollsToday()
    }

    /** 매일 알림 시간 바꾸기 */
    fun setNotifyTime(hour: Int, minute: Int) {
        store.notifyHour = hour
        store.notifyMinute = minute
        notifyHour = hour
        notifyMinute = minute
        DailyWorker.schedule(ctx, replace = true)
    }

    private fun markReviewed(id: Long) {
        reviewed = reviewed + id
        store.reviewed = reviewed
    }

    private fun removeFromTrash(id: Long) {
        if (id in trash) {
            trash = trash - id
            store.trash = trash
        }
    }

    fun toTrash(id: Long) {
        trash = trash + id
        store.trash = trash
        markReviewed(id)
    }

    fun keep(id: Long) {
        removeFromTrash(id)
        markReviewed(id)
    }

    fun addToAlbum(name: String, id: Long) {
        val m = LinkedHashMap(albums)
        m[name] = m[name].orEmpty() + id
        albums = m
        store.albums = m
        removeFromTrash(id)
        markReviewed(id)
    }

    fun createAlbum(name: String) {
        if (name in albums) return
        val m = LinkedHashMap(albums)
        m[name] = emptySet()
        albums = m
        store.albums = m
    }

    fun deleteAlbum(name: String) {
        val m = LinkedHashMap(albums)
        m.remove(name)
        albums = m
        store.albums = m
    }

    fun removeFromAlbum(name: String, id: Long) {
        val m = LinkedHashMap(albums)
        m[name] = m[name].orEmpty() - id
        albums = m
        store.albums = m
    }

    /** 휴지통에서 꺼내면 다시 '안 본 사진'으로 돌아감 */
    fun restore(id: Long) {
        removeFromTrash(id)
        reviewed = reviewed - id
        store.reviewed = reviewed
    }

    fun onDeleted(ids: Set<Long>) {
        freedBytes += photos.filter { it.id in ids }.sumOf { it.size }
        store.freedBytes = freedBytes
        trash = trash - ids
        store.trash = trash
        reviewed = reviewed - ids
        store.reviewed = reviewed
        applyPhotos(photos.filter { it.id !in ids })
    }
}
