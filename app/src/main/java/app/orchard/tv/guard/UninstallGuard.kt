package app.orchard.tv.guard

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.orchard.tv.R

/**
 * Fork addition: a device administrator with no extra powers. While it is active Android refuses to
 * uninstall the app from Settings until the administrator is turned off first (which needs this app's
 * PIN-protected parent page or ADB). It does not stop `pm uninstall` from ADB with root, nor a factory
 * reset: it only closes the easy path a child has with the remote.
 */
class UninstallGuardReceiver : DeviceAdminReceiver()

object UninstallGuard {
    fun component(context: Context): ComponentName = ComponentName(context, UninstallGuardReceiver::class.java)

    fun isActive(context: Context): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        dpm?.isAdminActive(component(context)) == true
    }.getOrDefault(false)

    /** The system's "activate device administrator" confirmation page. */
    fun requestIntent(context: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(context))
        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, context.getString(R.string.study_guard_admin_explain))

    fun remove(context: Context): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        if (dpm != null && dpm.isAdminActive(component(context))) dpm.removeActiveAdmin(component(context))
        true
    }.getOrDefault(false)
}
