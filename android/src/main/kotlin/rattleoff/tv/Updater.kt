package rattleoff.tv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/** Finds newer versions on GitHub and hands them to Android to install. Its functions block, so call them off the main thread. */
class Updater(private val context: Context) {
    class Release(val version: String, val apk: String)

    val installed: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    /** The latest release, unless it's this one. Copies built outside a release never ask to update. */
    fun findNewer(): Release? {
        if (!RELEASED.containsMatchIn(installed)) return null
        val latest = JSONObject(open(LATEST).use { it.readBytes().decodeToString() })
        val version = latest.getString("tag_name")
        val assets = latest.getJSONArray("assets")
        // A release exists for a few minutes before its app has been built.
        val apk = (0 until assets.length()).map(assets::getJSONObject).find { it.getString("name") == APK } ?: return null
        return Release(version, apk.getString("browser_download_url")).takeIf { version != installed }
    }

    /** Android then asks the person to confirm, and only accepts an app signed with the same key. */
    fun install(release: Release) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite(APK, 0, -1).use { out ->
                    open(release.apk).use { it.copyTo(out) }
                    session.fsync(out)
                }
                session.commit(resultReceiver(id))
            }
        } catch (failure: Exception) {
            installer.abandonSession(id)
            throw failure
        }
    }

    /** Android fills in the result, so the intent has to be changeable. */
    private fun resultReceiver(id: Int) = PendingIntent.getBroadcast(
        context, id, Intent(context, UpdateResult::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0,
    ).intentSender

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).run {
        connectTimeout = TIMEOUT_MILLIS
        readTimeout = TIMEOUT_MILLIS
        inputStream
    }

    private companion object {
        const val LATEST = "https://api.github.com/repos/Jordiejam/Rattle-Off-TV/releases/latest"
        const val APK = "rattle-off.apk"
        const val TIMEOUT_MILLIS = 15_000
        val RELEASED = Regex("""^v\d""")
    }
}

/** Hears back from Android about an update: either it needs confirming, or it didn't work. */
class UpdateResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                Toast.makeText(context, "Rattle Off couldn't update. $reason", Toast.LENGTH_LONG).show()
            }
        }
    }
}
