package eu.kanade.tachiyomi.ui.main

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import eu.kanade.domain.ui.model.AppIcon

// KMK -->
internal fun applyAppIcon(context: Context, icon: AppIcon): Boolean {
    val packageManager = context.packageManager
    val target = ComponentName(context.packageName, icon.componentAlias)

    return runCatching {
        packageManager.setComponentEnabledSetting(
            target,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP,
        )
        AppIcon.entries
            .filterNot { it == icon }
            .forEach { disabledIcon ->
                packageManager.setComponentEnabledSetting(
                    ComponentName(context.packageName, disabledIcon.componentAlias),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
    }.onFailure { error ->
        Log.e("MekuriAppIcon", "Unable to apply the selected launcher icon", error)
    }.isSuccess
}
// KMK <--
