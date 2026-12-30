package kr.sangil.hike

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max

class Photos(private val c: Context) {
    val dir = File(c.filesDir, "photos").apply { mkdirs() }
    val thumbs = File(c.filesDir, "thumbs").apply { mkdirs() }

    fun newFile() = File(dir, "${UUID.randomUUID()}.jpg")

    /** 회전 정보를 반영해 줄인 비트맵. */
    private fun decode(f: File, size: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0) return null
        o.inJustDecodeBounds = false
        o.inSampleSize = 1
        while (max(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= size) o.inSampleSize *= 2
        val b = BitmapFactory.decodeFile(f.path, o) ?: return null
        val s = minOf(1f, size.toFloat() / max(b.width, b.height))
        val m = Matrix().apply { postScale(s, s); postRotate(ExifInterface(f).rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    fun thumb(name: String): File? {
        val f = File(dir, name); val t = File(thumbs, name)
        if (t.exists()) return t
        val b = decode(f, 480) ?: return null
        t.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        return t
    }

    fun delete(name: String) { File(dir, name).delete(); File(thumbs, name).delete() }

    /** 앱을 지워도 사진은 남도록 갤러리에도 넣는다. */
    fun toGallery(f: File) {
        if (Build.VERSION.SDK_INT < 29) return
        val r = c.contentResolver
        val u = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "운동수첩_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/운동수첩")
        }) ?: return
        r.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    /** 갤러리 사진을 가져와 촬영 시각(없으면 사진 속 위치)으로 산길 위 자리를 찾는다. */
    fun import(track: Long, u: Uri): Boolean {
        val db = Db.get(c)
        val tmp = File.createTempFile("imp", null, c.cacheDir)
        try {
            c.contentResolver.openInputStream(u)?.use { i -> tmp.outputStream().use { i.copyTo(it) } } ?: return false
            val x = runCatching { ExifInterface(tmp) }.getOrNull()
            val t = x?.let { shotAt(it) }
            val b = decode(tmp, 3000) ?: return false
            val f = newFile()
            f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val live = Recorder.trackId == track
            val e = if (live) Recorder.engine else db.engine(db.track(track)!!)
            val g = Db.geoid(db.track(track)!!, e) ?: 0.0
            val near = t?.let { at -> e.out.toList().minByOrNull { abs(it.t - at) }?.takeIf { abs(it.t - at) < 10 * 60_000 } }
            val ll = x?.latLong
            db.addPhoto(track, f.name, t ?: e.out.lastOrNull()?.t ?: System.currentTimeMillis(),
                near?.lat ?: ll?.get(0), near?.lon ?: ll?.get(1), near?.ele?.let { it - g })
            return true
        } finally { tmp.delete() }
    }

    private fun shotAt(x: ExifInterface): Long? {
        val s = x.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null
        return runCatching {
            val l = java.time.LocalDateTime.parse(s.trim(), java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
            val z = x.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)?.trim()?.let { runCatching { java.time.ZoneOffset.of(it) }.getOrNull() }
            l.atZone(z ?: java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }
}
