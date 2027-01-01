package com.vigiamovil.shizuku

import android.system.Os
import android.system.OsConstants
import com.vigiamovil.core.control.Command
import com.vigiamovil.core.control.IsolatedHosts
import com.vigiamovil.core.control.ProcessKey
import com.vigiamovil.core.control.SocketFilter
import com.vigiamovil.core.control.TRUNCATED_REPORT
import com.vigiamovil.core.control.argv
import com.vigiamovil.core.control.cleanProcessName
import com.vigiamovil.core.control.isIsolatedUid
import com.vigiamovil.core.control.processReportArgv
import com.vigiamovil.core.model.Reading
import com.vigiamovil.core.parse.parseProcesses
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private const val TIME_LIMIT_SECONDS = 10L
private const val MAX_ANSWER = 500

/** Con margen dentro de lo que cabe en una respuesta entre procesos (cada letra ocupa dos bytes). */
private const val MAX_REPORT = 200_000

private val SOCKET_FILES = listOf("tcp", "tcp6", "udp", "udp6")

/**
 * Corre en un proceso aparte que arranca Shizuku con los permisos de la consola (`shell`), no en el de Vigía.
 * Solo ejecuta las órdenes de [Command] y [processReportArgv], y lee `/proc`. No abre conexiones ni escribe
 * archivos.
 */
class ControlService : IControlService.Stub() {
    private val hosts = IsolatedHosts(::hostUids)

    override fun destroy() {
        exitProcess(0)
    }

    override fun forceStop(packageName: String): String? = run(Command.ForceStop(packageName))

    override fun revoke(packageName: String, permission: String): String? =
        run(Command.Revoke(packageName, permission))

    override fun restrict(packageName: String, restricted: Boolean): String? =
        run(Command.Restrict(packageName, restricted))

    /** Aquí la respuesta es el resultado: la salida de la orden, o `null` si no se pudo. */
    override fun readRestriction(packageName: String): String? {
        val (code, output) = execute(Command.ReadRestriction(packageName)) ?: return null
        return output.takeIf { code == 0 }
    }

    override fun grantSelf(packageName: String, permission: String): String? =
        run(Command.GrantSelf(packageName, permission))

    override fun sockets(): String = buildString {
        val filter = SocketFilter()
        for (name in SOCKET_FILES) {
            append("== ").append(name).append('\n')
            // Un archivo que no se puede leer queda sin cabecera, y el lector lo nota si no hay ninguna.
            runCatching {
                File("/proc/net/$name").useLines { lines ->
                    for (line in lines) {
                        if (length > MAX_REPORT) break
                        if (filter.keeps(name, line)) append(line).append('\n')
                    }
                }
            }
        }
        if (length > MAX_REPORT) append(TRUNCATED_REPORT)
    }

    override fun cpuSample(): String = buildString {
        // "cpu  user nice system idle iowait irq softirq steal ..."
        val total = File("/proc/stat").useLines { it.first() }.split(' ').filter(String::isNotEmpty)
            .drop(1).take(8).map(String::toLong)
        append("cpu ").append(total.sum()).append(' ').append(total[3] + total[4]).append('\n')

        val pageSize = Os.sysconf(OsConstants._SC_PAGESIZE)
        val isolated = ArrayList<ProcessKey>()
        for (directory in File("/proc").list().orEmpty()) {
            val pid = directory.toIntOrNull() ?: continue
            if (length > MAX_REPORT) {
                append(TRUNCATED_REPORT).append('\n')
                break
            }
            // Un proceso puede terminar mientras se lee: se salta.
            runCatching {
                val stat = File("/proc/$pid/stat").readText()
                // El nombre va entre paréntesis y puede llevar espacios: se cuenta desde el último ")".
                val fields = stat.substring(stat.lastIndexOf(')') + 2).split(' ')
                val ticks = fields[11].toLong() + fields[12].toLong()
                val start = fields[19].toLong()
                val rss = fields[21].toLong() * pageSize
                val command = File("/proc/$pid/cmdline").readText().substringBefore('\u0000')
                val name = command.ifEmpty { stat.substring(stat.indexOf('(') + 1, stat.lastIndexOf(')')) }
                val uid = Os.stat("/proc/$pid").st_uid
                if (isIsolatedUid(uid)) isolated += ProcessKey(pid, start)
                append("p ").append(pid).append(' ').append(uid).append(' ')
                    .append(start).append(' ').append(ticks).append(' ').append(rss).append(' ')
                    .append(cleanProcessName(name)).append('\n')
            }
        }
        appendHosts(isolated)
    }

    private fun StringBuilder.appendHosts(isolated: List<ProcessKey>) {
        for ((pid, host) in hosts.hostsOf(isolated)) append("h ").append(pid).append(' ').append(host).append('\n')
    }

    /** UID de cada proceso según Android, que en uno aislado es el de la app que lo pidió. */
    private fun hostUids(): Map<Int, Int>? = runCatching {
        val process = ProcessBuilder(processReportArgv).redirectErrorStream(true).start()
        // Es largo: se lee mientras la orden escribe. `dumpsys -t` la corta si no termina.
        val reading = process.inputStream.bufferedReader().useLines { parseProcesses(it) }
        process.destroy()
        (reading as? Reading.Available)?.value?.associate { it.pid to it.uid }
    }.getOrNull()

    private fun run(command: Command): String? {
        val (code, output) = execute(command) ?: return "La orden no se pudo ejecutar."
        return if (code == 0) null else output.trim().take(MAX_ANSWER).ifEmpty { "Código $code." }
    }

    /** Código de salida y lo que escribió; `null` si la orden no es válida, no arranca o no termina. */
    private fun execute(command: Command): Pair<Int, String>? {
        val argv = command.argv() ?: return null
        return runCatching {
            val process = ProcessBuilder(argv).redirectErrorStream(true).start()
            // Son órdenes de respuesta corta: cabe entera en la tubería mientras se espera.
            if (!process.waitFor(TIME_LIMIT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            process.exitValue() to process.inputStream.bufferedReader().use { it.readText() }
        }.getOrNull()
    }
}
