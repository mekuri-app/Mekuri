package eu.kanade.tachiyomi.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import eu.kanade.domain.ui.model.AppIcon

/** Switches launcher aliases without stopping the running app. */
object AppIconManager {
    private data class Alias(
        val className: String,
        val enabledByDefault: Boolean,
    )

    private val aliases = linkedMapOf(
        AppIcon.DEFAULT to Alias("eu.kanade.tachiyomi.ui.main.MainActivityDefaultIcon", enabledByDefault = true),
        AppIcon.INK to Alias("eu.kanade.tachiyomi.ui.main.MainActivityInkIcon", enabledByDefault = false),
        AppIcon.PAPER to Alias("eu.kanade.tachiyomi.ui.main.MainActivityPaperIcon", enabledByDefault = false),
    )

    fun apply(context: Context, icon: AppIcon) {
        val packageManager = context.packageManager
        val enabledStatesMatch = aliases.all { (aliasIcon, alias) ->
            val component = ComponentName(context.packageName, alias.className)
            val state = packageManager.getComponentEnabledSetting(component)
            val currentlyEnabled = when (state) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> alias.enabledByDefault
            }
            currentlyEnabled == (aliasIcon == icon)
        }
        if (enabledStatesMatch) return

        val target = aliases.getValue(icon).className
        val targetComponent = ComponentName(context.packageName, target)

        // Enable first to avoid a launcher state with no enabled entry if the process is interrupted.
        packageManager.setComponentEnabledSetting(
            targetComponent,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        aliases.values.asSequence()
            .map(Alias::className)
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
