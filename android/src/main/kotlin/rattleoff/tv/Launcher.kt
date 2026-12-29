package rattleoff.tv

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log

// Keep the running game independent of the launcher entry being switched.
abstract class Launcher : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private val entries = mapOf(
            "standard" to StandardLauncher::class.java,
            "full-volume" to FullVolumeLauncher::class.java,
            "split-flap" to SplitFlapLauncher::class.java,
            "marbles" to MarblesLauncher::class.java,
        )

        fun select(activity: Activity, theme: String) {
            val target = entries[theme] ?: return
            val pm = activity.packageManager
            val changes = entries.values.sortedBy { it != target }.mapNotNull { entry ->
                val component = ComponentName(activity, entry)
                val enabled = when (val state = pm.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> entry == StandardLauncher::class.java
                    else -> state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                }
                if (enabled == (entry == target)) null else component to
                    if (enabled) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            if (changes.isEmpty()) return
            val flags = PackageManager.DONT_KILL_APP
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    pm.setComponentEnabledSettings(changes.map { (component, state) ->
                        PackageManager.ComponentEnabledSetting(component, state, flags)
                    })
                } else {
                    // Enable the replacement first so an interrupted switch always leaves a way in.
                    for ((component, state) in changes) pm.setComponentEnabledSetting(component, state, flags)
                }
            } catch (error: RuntimeException) {
                Log.w("RattleOff", "Could not switch launcher artwork", error)
            }
        }
    }
}

class StandardLauncher : Launcher()
class FullVolumeLauncher : Launcher()
class SplitFlapLauncher : Launcher()
class MarblesLauncher : Launcher()
