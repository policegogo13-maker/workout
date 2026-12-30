package kr.sangil.hike

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 저장소 download 브랜치의 version.json을 보고 새 버전을 받아 둔다.
 * 해시와 패키지·버전을 확인하고, 서명이 다르면 안드로이드가 설치를 거부한다.
 */
class Updater(private val c: Context) {
    class New(val code: Long, val name: String, val notes: String, val file: File)

    /** 새 버전이 있으면 내려받아 돌려준다. 최신이면 null, 실패하면 예외. */
    fun fetch(): New? {
        val j = JSONObject(String(Net.bytes(BuildConfig.UPDATE_URL + "version.json")))
        val code = j.getLong("versionCode")
        val dir = File(c.cacheDir, "update")
        if (code <= BuildConfig.VERSION_CODE) { dir.deleteRecursively(); return null }
        val sha = j.getString("sha256")
        val f = File(dir.apply { mkdirs() }, "$code.apk")
        if (!f.exists() || hash(f) != sha) {
            dir.listFiles()?.forEach { it.delete() }
            Net.open(BuildConfig.UPDATE_URL + j.getString("file")) { h -> h.inputStream.use { i -> f.outputStream().use { i.copyTo(it) } } }
        }
        val p = c.packageManager.getPackageArchiveInfo(f.path, 0)
        @Suppress("DEPRECATION")
        if (hash(f) != sha || p?.packageName != c.packageName || p.versionCode.toLong() != code) { f.delete(); error("bad file") }
        return New(code, j.getString("versionName"), j.optString("notes"), f)
    }

    private fun hash(f: File): String {
        val d = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    fun install(f: File) {
        val pi = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(c.packageName)
        // 안드로이드 12부터는 앱이 스스로 한 번 업데이트한 뒤로 확인 창이 생략될 수 있다.
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("app", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            s.commit(PendingIntent.getBroadcast(c, id, Intent(c, InstallReceiver::class.java), flags).intentSender)
        }
    }

    companion object {
        /** 화면이 떠 있을 때 결과를 보여줄 곳 */
        @Volatile var onResult: ((Intent?, String?) -> Unit)? = null
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> @Suppress("DEPRECATION") Updater.onResult?.invoke(i.getParcelableExtra(Intent.EXTRA_INTENT), null)
            PackageInstaller.STATUS_SUCCESS -> {}
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.onResult?.invoke(null, "업데이트를 취소했어요")
            PackageInstaller.STATUS_FAILURE_STORAGE -> Updater.onResult?.invoke(null, "저장 공간이 부족해 업데이트하지 못했어요")
            else -> Updater.onResult?.invoke(null, "업데이트를 설치하지 못했어요")
        }
    }
}
