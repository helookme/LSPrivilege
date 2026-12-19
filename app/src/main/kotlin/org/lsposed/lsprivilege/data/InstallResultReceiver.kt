package org.lsposed.lsprivilege.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log

/** PackageInstaller 会话的结果广播（系统安装界面的确认结果）。 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, Int.MIN_VALUE)
        Log.i("LSPrivilege", "manager install result status=$status")
    }
}
