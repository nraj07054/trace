package com.homeboundlabs.trace.ui.permissions

import android.content.Context
import android.os.Build
import com.homeboundlabs.trace.quickadd.QuickAdd

/** Which permissions are worth asking about on this phone right now. */
object Permissions {
    /** Android 13 and newer ask before an app may post; older phones grant it at install. */
    fun notificationsNeeded(context: Context) =
        Build.VERSION.SDK_INT >= 33 && !QuickAdd.canPost(context)
}
