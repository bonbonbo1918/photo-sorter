package com.bonbon.photosorter

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Photo(val id: Long, val uri: Uri, val taken: Long, val day: LocalDate, val size: Long)

/** 바이트를 MB 문자열로 (소수점 없이, 예: 486 MB) */
fun Long.toMb(): String = "${this / (1024L * 1024L)} MB"

private val dayFormatter = DateTimeFormatter.ofPattern("yyyy년 M월 d일 (E)", Locale.KOREAN)
fun LocalDate.pretty(): String = format(dayFormatter)

/** 앱 안에 저장하는 정보: 휴지통, 정리한 사진, 앨범, 오늘 뽑힌 날짜 */
class Store(context: Context) {
    private val p = context.getSharedPreferences("store", Context.MODE_PRIVATE)

    private fun getIds(key: String): Set<Long> =
        p.getStringSet(key, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()

    private fun putIds(key: String, ids: Set<Long>) =
        p.edit().putStringSet(key, ids.map { it.toString() }.toSet()).apply()

    var trash: Set<Long>
        get() = getIds("trash")
        set(v) = putIds("trash", v)

    var reviewed: Set<Long>
        get() = getIds("reviewed")
        set(v) = putIds("reviewed", v)

    var albums: Map<String, Set<Long>>
        get() {
            val json = p.getString("albums", null) ?: return emptyMap()
            return runCatching {
                val obj = JSONObject(json)
                val order = obj.optJSONArray("_order") ?: JSONArray()
                val map = LinkedHashMap<String, Set<Long>>()
                for (i in 0 until order.length()) {
                    val name = order.getString(i)
                    val arr = obj.optJSONArray("a_$name") ?: JSONArray()
                    map[name] = (0 until arr.length()).map { arr.getLong(it) }.toSet()
                }
                map
            }.getOrDefault(emptyMap())
        }
        set(v) {
            val obj = JSONObject()
            obj.put("_order", JSONArray(v.keys.toList()))
            v.forEach { (name, ids) -> obj.put("a_$name", JSONArray(ids.toList())) }
            p.edit().putString("albums", obj.toString()).apply()
        }

    /** 지금까지 삭제해서 줄인 용량(바이트) */
    var freedBytes: Long
        get() = p.getLong("freed_bytes", 0L)
        set(v) = p.edit().putLong("freed_bytes", v).apply()

    val picksDate: String? get() = p.getString("picks_date", null)

    val picks: List<LocalDate>
        get() = (p.getString("picks", "") ?: "").split(",")
            .filter { it.isNotBlank() }
            .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }

    fun savePicks(date: String, days: List<LocalDate>) {
        p.edit().putString("picks_date", date).putString("picks", days.joinToString(",")).apply()
    }

    /** 오늘 다시 뽑기를 한 횟수 (날짜가 바뀌면 0부터) */
    fun rerollsToday(): Int =
        if (p.getString("reroll_date", null) == LocalDate.now().toString()) p.getInt("reroll_count", 0) else 0

    fun countReroll() {
        p.edit()
            .putString("reroll_date", LocalDate.now().toString())
            .putInt("reroll_count", rerollsToday() + 1)
            .apply()
    }

    /** 매일 알림 시간 (기본 오전 9시) */
    var notifyHour: Int
        get() = p.getInt("notify_hour", 9)
        set(v) = p.edit().putInt("notify_hour", v).apply()

    var notifyMinute: Int
        get() = p.getInt("notify_minute", 0)
        set(v) = p.edit().putInt("notify_minute", v).apply()
}

/** 날짜 카드 위 한 줄: 예) 7년 전 여름, 5년 전 크리스마스 이브 */
fun memoryLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String {
    val special = when (day.monthValue to day.dayOfMonth) {
        1 to 1 -> "새해 첫날"
        12 to 24 -> "크리스마스 이브"
        12 to 25 -> "크리스마스"
        12 to 31 -> "한 해의 마지막 날"
        else -> when (day.monthValue) {
            3, 4, 5 -> "봄"
            6, 7, 8 -> "여름"
            9, 10, 11 -> "가을"
            else -> "겨울"
        }
    }
    val period = java.time.Period.between(day, today)
    val ago = when {
        period.years > 0 -> "${period.years}년 전"
        period.months > 0 -> "${period.months}개월 전"
        else -> "최근"
    }
    return "$ago $special"
}

/** 예: 오전 9:00, 오후 10:30 */
fun timeLabel(hour: Int, minute: Int): String {
    val ampm = if (hour < 12) "오전" else "오후"
    val h = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return "$ampm $h:${minute.toString().padStart(2, '0')}"
}

object PhotoRepo {

    fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.POST_NOTIFICATIONS,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun granted(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    fun hasAccess(ctx: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 34 ->
            granted(ctx, Manifest.permission.READ_MEDIA_IMAGES) ||
                granted(ctx, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> granted(ctx, Manifest.permission.READ_MEDIA_IMAGES)
        else -> granted(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    fun canNotify(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS)

    /** 휴대폰의 모든 사진을 최신순으로 불러옴 */
    fun load(ctx: Context): List<Photo> {
        val result = ArrayList<Photo>()
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.SIZE,
        )
        val zone = ZoneId.systemDefault()
        ctx.contentResolver.query(
            collection, projection, null, null,
            "${MediaStore.MediaColumns.DATE_TAKEN} DESC"
        )?.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val iTaken = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            while (c.moveToNext()) {
                val id = c.getLong(iId)
                var t = if (c.isNull(iTaken)) 0L else c.getLong(iTaken)
                if (t <= 0L) t = c.getLong(iAdded) * 1000L
                val day = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
                val size = if (c.isNull(iSize)) 0L else c.getLong(iSize)
                result += Photo(id, ContentUris.withAppendedId(collection, id), t, day, size)
            }
        }
        return result
    }

    /**
     * 오늘의 무작위 날짜 3개.
     * 과거 전체 사진 중 아직 정리 안 한 사진이 있는 날짜들에서 무작위로 고름.
     * 하루에 한 번만 새로 뽑고, force=true면 다시 뽑음.
     */
    fun todayPicks(store: Store, photos: List<Photo>, reviewed: Set<Long>, force: Boolean = false): List<LocalDate> {
        val today = LocalDate.now().toString()
        if (!force && store.picksDate == today) {
            val saved = store.picks
            if (saved.isNotEmpty()) return saved
        }
        val days = photos.asSequence()
            .filter { it.id !in reviewed }
            .map { it.day }
            .distinct()
            .toList()
        val chosen = days.shuffled().take(3).sorted()
        store.savePicks(today, chosen)
        return chosen
    }
}
