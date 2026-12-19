package org.lsposed.lsprivilege.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/** 内置 KernelSU 管理器 APK（assets/ksu_manager.apk）的安装引导。 */
object ManagerInstaller {
    const val ASSET_NAME = "ksu_manager.apk"
    const val ACTION_INSTALL_RESULT = "org.lsposed.lsprivilege.INSTALL_RESULT"

    fun hasManager(ctx: Context): Boolean {
        val pm = ctx.packageManager
        val builtin = ManagerScanner.BUILTIN.any { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }
        return builtin || DfRootRunner.findManager(ctx) != null
    }

    /** 把 assets 里的管理器交给系统安装器（用户确认后才装）。 */
    fun startInstall(ctx: Context) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        val session = installer.openSession(id)
        try {
            val bytes = ctx.assets.open(ASSET_NAME).use { it.readBytes() }
            val out = session.openWrite(ASSET_NAME, 0, bytes.size.toLong())
            try {
                out.write(bytes)
                session.fsync(out)
            } finally {
                out.close()
            }
            val intent = Intent(ACTION_INSTALL_RESULT).setPackage(ctx.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            val pending = PendingIntent.getBroadcast(ctx, id, intent, flags)
            session.commit(pending.intentSender)
        } finally {
            session.close()
        }
    }
}
