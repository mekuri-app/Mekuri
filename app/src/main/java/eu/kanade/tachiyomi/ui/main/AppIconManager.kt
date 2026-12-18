package eu.kanade.tachiyomi.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import eu.kanade.domain.ui.model.AppIcon

/** Switches launcher aliases without stopping the running app. */
object AppIconManager {
    private val aliases = mapOf(
        AppIcon.DEFAULT to "eu.kanade.tachiyomi.ui.main.MainActivityDefaultIcon",
        AppIcon.INK to "eu.kanade.tachiyomi.ui.main.MainActivityInkIcon",
        AppIcon.PAPER to "eu.kanade.tachiyomi.ui.main.MainActivityPaperIcon",
    )

    fun apply(context: Context, icon: AppIcon) {
        val packageManager = context.packageManager
        val target = aliases.getValue(icon)
        val targetComponent = ComponentName(context.packageName, target)

        // Enable first to avoid a launcher state with no enabled entry if the process is interrupted.
        packageManager.setComponentEnabledSetting(
            targetComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        aliases.values.asSequence()
            .filterNot { it == target }
            .forEach { className ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(context.packageName, className),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
    }
}
