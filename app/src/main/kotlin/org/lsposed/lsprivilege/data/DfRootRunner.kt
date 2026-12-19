package org.lsposed.lsprivilege.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.IpSecAlgorithm
import android.net.IpSecManager
import android.net.IpSecTransform
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.SecureRandom

/**
 * DFRoot (CVE-2026-43284 / DirtyFrag) 作为第二条临时 root 路径。
 * 用法：内核不在 LSPrivilege 的 profile 里时，走这里——原生二进制 libdfroot.so 会
 * 把内核模块 late-load 到已安装的 KernelSU 类管理器里。逻辑逐行照搬 DFRoot 的 ExploitRunner。
 */
object DfRootRunner {
    private const val NATIVE_BIN = "libdfroot.so"
    private const val PREFS_NAME = "dfroot"

    /** 找一个 nativeLibraryDir 里带 libksud.so 的 KernelSU 类管理器。 */
    fun findManager(ctx: Context): String? {
        val pm = ctx.packageManager
        for (ai in pm.getInstalledApplications(0)) {
            if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
            val dir = ai.nativeLibraryDir ?: continue
            if (File(dir, "libksud.so").isFile) return ai.packageName
        }
        return null
    }

    fun run(ctx: Context, log: (String) -> Unit): Int {
        if (File("/dev/df").exists()) {
            log("dfroot: already hooked, skipping")
            return 0
        }

        val de = ctx.createDeviceProtectedStorageContext()

        val pkg = findManager(ctx)
        if (pkg == null) {
            log("dfroot: no KernelSU-style manager (libksud.so) installed")
            return 2
        }
        val app = try {
            ctx.packageManager.getApplicationInfo(pkg, 0)
        } catch (e: Exception) {
            log("dfroot: $pkg no longer installed")
            return 2
        }

        stage(de, File(app.nativeLibraryDir, "libksud.so"), "ksud")
        stage(de, File(ctx.applicationInfo.nativeLibraryDir, "libbootstrap.so"), "bootstrap")

        /* bootstrap.c 读这份 XML：su_manager / soft_reboot / disable_mods */
        de.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString("su_manager", pkg)
            .putBoolean("soft_reboot", false)
            .putBoolean("disable_mods", false)
            .commit()

        val ipsec = ctx.getSystemService(Context.IPSEC_SERVICE) as? IpSecManager
            ?: run { log("dfroot: IpSecManager unavailable"); return 2 }

        val encap = ipsec.openUdpEncapsulationSocket()
        val loop = InetAddress.getByName("127.0.0.1")
        val spi = ipsec.allocateSecurityParameterIndex(loop)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val senderPort = DatagramSocket().let { s -> val p = s.localPort; s.close(); p }

        val transform = IpSecTransform.Builder(ctx)
            .setEncryption(IpSecAlgorithm(IpSecAlgorithm.CRYPT_AES_CBC, key))
            .setIpv4Encapsulation(encap, senderPort)
            .buildTransportModeTransform(loop, spi)

        return try {
            val bin = File(ctx.applicationInfo.nativeLibraryDir, NATIVE_BIN)
            if (!bin.isFile) {
                log("dfroot: $NATIVE_BIN missing")
                2
            } else {
                val pb = ProcessBuilder(
                    bin.absolutePath,
                    "--encap-port", encap.port.toString(),
                    "--sender-port", senderPort.toString(),
                    "--spi", Integer.toUnsignedString(spi.spi),
                    "--aes-key", hex(key),
                )
                pb.redirectErrorStream(true)
                val proc = pb.start()
                proc.inputStream.bufferedReader().forEachLine { log("dfroot: $it") }
                proc.waitFor()
            }
        } finally {
            transform.close()
            spi.close()
            encap.close()
        }
    }

    private fun stage(ctx: Context, src: File, name: String) {
        val dst = File(ctx.filesDir.parentFile, name)
        src.inputStream().use { input -> dst.outputStream().use { input.copyTo(it) } }
        dst.setExecutable(true, false)
    }

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
}
