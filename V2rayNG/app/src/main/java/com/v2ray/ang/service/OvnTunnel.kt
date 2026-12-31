/*
 * PattNG: the OpenVPN tunnel of an imported .ovpn profile. The classic OpenVPN binary, together with the
 * libopenvpn.so it links, runs as a separate process; the app opens the tun (VpnService) and protects the
 * sockets it asks for through the management interface, exactly the protocol ics-openvpn uses with the same
 * binary. Only the pieces this tunnel needs are implemented; the protocol it speaks is OpenVPN's management
 * interface (version 6).
 */
package com.v2ray.ang.service

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import android.util.Log
import com.v2ray.ang.util.LogUtil
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.lang.reflect.Method
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/** What the tunnel needs back from its owner, the [CoreOvnService]. */
internal interface OvnTunnelCallbacks {
    /** Ask the VpnService to protect socket [fd]; true when it did, so the tunnel may continue. */
    fun protectSocket(fd: Int): Boolean

    /** A tun for the pushed configuration, or null when the VpnService refused one. */
    fun openTun(
        local: String?,
        prefix: Int,
        dns: List<String>,
        routes: List<String>,
        local6: String?,
        prefix6: Int,
        dns6: List<String>,
        routes6: List<String>,
    ): ParcelFileDescriptor?

    /** The tunnel reached a connection state; the message is for the connecting/connected status. */
    fun onTunnelState(connected: Boolean, message: String)

    /** The server asked for an account the owner could not answer from a stored pair; [retry] when a pair was sent
     *  and the server rejected it. The owner answers through [OvnTunnel.supplyCredentials]. */
    fun onAuthRequired(retry: Boolean)

    /** A line of the tunnel log, for the app logcat. */
    fun onTunnelLog(line: String)

    /** The tunnel [id] finished running: its process and streams ended, so its owner may forget it. */
    fun onTunnelEnded(id: Long)
}

/**
 * Runs the OpenVPN process of one imported profile and speaks the management interface it uses, looking after a
 * single tunnel at a time. [binDir] holds `openvpn` and `libopenvpn.so`, [configFile] the configuration, and,
 * when [credFile] is non-null, the username/password the server asks for.
 */
internal class OvnTunnel(
    private val sockPath: File,
    private val binDir: File,
    private val configFile: File,
    private val credFile: File?,
    private val callbacks: OvnTunnelCallbacks,
    /** PattNG: extra command-line options of the OpenVPN settings page, after `--config`, so they win over the file. */
    private val extraArgs: List<String> = emptyList(),
) : Runnable {
    /**
     * PattNG: a stable token for this tunnel, so its owner can tell which one ended, see
     * [OvnTunnelCallbacks.onTunnelEnded].
     */
    val id: Long = idSequence.getAndIncrement()

    private val started = AtomicBoolean(false)
    private val fdList = ArrayDeque<FileDescriptor>()
    private var serverSocket: LocalServerSocket? = null
    private var clientSocket: LocalSocket? = null
    private var process: Process? = null

    /** The tun handed to OpenVPN: the process owns it, but this keeps the reference so stop() can close it. */
    private var tunKept: ParcelFileDescriptor? = null

    private var ifConfigLocal: String? = null
    private var ifConfigPrefix = 30
    private val dnsList = ArrayList<String>()
    private val routeCidrs = ArrayList<String>()
    /** PattNG: the configuration's pushed IPv6, applied to the tun like its IPv4 when the global IPv6 setting is on. */
    private var ifConfigLocal6: String? = null
    private var ifConfigPrefix6 = 64
    private val dns6List = ArrayList<String>()
    private val route6Cidrs = ArrayList<String>()

    /** The status line of the last "Initialization Sequence Completed". */
    @Volatile
    private var completed = false

    /** The management stream the server's credential ask is pending on, awaiting [supplyCredentials]. */
    @Volatile
    private var pendingAuthOut: java.io.OutputStream? = null
    private val authAttempted = java.util.concurrent.atomic.AtomicBoolean(false)

    companion object {
        private val idSequence = java.util.concurrent.atomic.AtomicLong(1L)
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        sockPath.delete()
        Thread(this, "ovn-management").start()
    }

    fun stop() {
        started.set(false)
        try {
            tunKept?.close()
        } catch (ignored: IOException) {
        }
        tunKept = null
        try {
            clientSocket?.close()
        } catch (ignored: IOException) {
        }
        try {
            serverSocket?.close()
        } catch (ignored: IOException) {
        }
        try {
            process?.destroy()
        } catch (ignored: Exception) {
        }
    }

    override fun run() {
        try {
            val bound = LocalSocket().apply {
                bind(LocalSocketAddress(sockPath.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
            }
            serverSocket = LocalServerSocket(bound.fileDescriptor)
            callbacks.onTunnelLog("ovn: management listening")
            // Accept runs on its own thread: the OpenVPN process is built on this one, and only
            // connects to the management socket once started, so accepting here before starting
            // would deadlock (the openvpn process is never created).
            val acceptThread = Thread {
                try {
                    val accepted = serverSocket?.accept()
                    callbacks.onTunnelLog("ovn: openvpn connected to management")
                    clientSocket = accepted
                } catch (e: IOException) {
                    callbacks.onTunnelLog("ovn: accept failed: ${e.message}")
                }
            }
            acceptThread.isDaemon = true
            acceptThread.start()

            val builder = ProcessBuilder(
                File(binDir, "openvpn").absolutePath,
                "--config", configFile.absolutePath,
            ).apply {
                command().addAll(extraArgs)
                // PattNG: the saved pair is tried by the management answer below, never by --auth-user-pass <file>.
                // With a file on the command line OpenVPN kept re-using the rejected pair (a wrong pair stored in the
                // profile) even after the prompt supplied a corrected one; answering through the management interface
                // keeps one path for both: first the saved pair, then whatever the prompt supplies.
                command().add("--management-client")
                command().add("--management")
                command().add(sockPath.absolutePath)
                command().add("unix")
                // The server's own "Need Auth" must reach the management interface, not stdin: without this an
                // unattached auth-user-pass makes openvpn block reading the terminal and never connect to the socket.
                command().add("--management-query-passwords")
                command().add("--auth-retry")
                command().add("interact")
                command().add("--tmp-dir")
                command().add(binDir.absolutePath)
                environment()["LD_LIBRARY_PATH"] = binDir.absolutePath
                environment()["TMPDIR"] = binDir.absolutePath
                redirectErrorStream(true)
            }
            process = builder.start()
            callbacks.onTunnelLog("ovn: process started")

            // Wait for the management connection before writing commands to it.
            val deadline = System.currentTimeMillis() + 15_000
            while (clientSocket == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(50)
            }
            val out = clientSocket?.getOutputStream()
            val inp = process?.getInputStream()
            if (out == null || inp == null) {
                callbacks.onTunnelLog("ovn: missing streams")
                return
            }
            out.write("version 3\n".toByteArray(StandardCharsets.UTF_8))
            out.flush()

            // stdout carries the process log; the management socket carries the events the protocol
            // answers (`>NEED-OK:`, `>PUSH_REQUEST:`, `>STATE:`, `>PASSWORD:`). Read both, or the
            // process waits forever for a PROTECTFD/OPENTUN answer and dies. Both readers share the
            // same line handler; management lines start with ">".
            val reader = Thread {
                val buf = ByteArray(8192)
                while (started.get()) {
                    val n = try {
                        inp.read(buf)
                    } catch (e: IOException) {
                        -1
                    }
                    if (n < 0) break
                    for (line in String(buf, 0, n, StandardCharsets.UTF_8).lineSequence()) {
                        try {
                            handleProcessLine(line)
                        } catch (t: Throwable) {
                            callbacks.onTunnelLog("ovn: process line failed: ${t.message}")
                        }
                    }
                }
                callbacks.onTunnelLog("ovn: process stdout closed")
            }
            reader.isDaemon = true
            reader.start()

            val mgmtReader = Thread {
                val buf = ByteArray(8192)
                while (started.get()) {
                    val n = try {
                        clientSocket?.getInputStream()?.read(buf) ?: -1
                    } catch (e: IOException) {
                        -1
                    }
                    if (n < 0) break
                    // A NEED-OK:PROTECTFD handshake arrives with the server socket descriptor
                    // over SCM_RIGHTS on this same management socket; collect it for protect().
                    collectReceivedDescriptors()
                    for (line in String(buf, 0, n, StandardCharsets.UTF_8).lineSequence()) {
                        try {
                            handleProcessLine(line)
                        } catch (t: Throwable) {
                            callbacks.onTunnelLog("ovn: management line failed: ${t.message}")
                        }
                    }
                }
                callbacks.onTunnelLog("ovn: management socket closed")
            }
            mgmtReader.isDaemon = true
            mgmtReader.start()

            reader.join()
            mgmtReader.join()
        } catch (e: IOException) {
            LogUtil.e("OVN", "ovn tunnel failed", e)
        } finally {
            callbacks.onTunnelLog("ovn: tunnel stopped")
            stop()
            callbacks.onTunnelEnded(id)
        }
    }

    private fun handleProcessLine(line: String) {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return
        when {
            trimmed.contains("Initialization Sequence Completed") -> {
                completed = true
                callbacks.onTunnelState(true, trimmed)
            }
            trimmed.startsWith(">") && trimmed.contains(":") -> handleManagement(trimmed)
            trimmed.startsWith("PUSH_REPLY") -> callbacks.onTunnelLog("ovn: $trimmed")
            else -> callbacks.onTunnelLog("ovn: $trimmed")
        }
    }

    private fun handleManagement(cmd: String) {
        val body = cmd.substring(1)
        val out = managementOutput() ?: return
        when {
            body.startsWith("NEED-OK:") -> handleNeedOk(body.substring("NEED-OK:".length), out)
            body.startsWith("PASSWORD:") -> handlePassword(body.substring("PASSWORD:".length), out)
            body.startsWith("STATE:") -> handleState(body.substring("STATE:".length))
            else -> callbacks.onTunnelLog("ovn-mgmt: $cmd")
        }
    }

    /**
     * The management state line, `epoch,state,…`. The connected signal is taken from here, not from the log line:
     * the management interface reports it whatever `verb` the configuration sets, while a configuration with
     * `verb 0` prints no `Initialization Sequence Completed` at all and the screen would wait for ever.
     */
    private fun handleState(body: String) {
        val state = body.split(",").getOrNull(1)?.trim().orEmpty()
        when {
            state.equals("CONNECTED", ignoreCase = true) -> callbacks.onTunnelState(true, "CONNECTED")
            state.equals("RECONNECTING", ignoreCase = true) || state.equals("EXITING", ignoreCase = true) ->
                callbacks.onTunnelState(false, state)
            else -> callbacks.onTunnelLog("ovn-state: $body")
        }
    }

    /** The management output, when the socket still serves one; stopping the tunnel closes it under a reader. */
    private fun managementOutput(): java.io.OutputStream? {
        return try {
            clientSocket?.getOutputStream()
        } catch (e: IOException) {
            callbacks.onTunnelLog("ovn: management socket closed while answering")
            null
        }
    }

    private fun handleNeedOk(arg: String, out: java.io.OutputStream) {
        val name = nameBetweenQuotes(arg)
        when (name) {
            "PROTECTFD" -> {
                val fd = fdList.removeFirstOrNull()
                if (fd != null) {
                    try {
                        val protected = callbacks.protectSocket(getInt(fd))
                        callbacks.onTunnelLog("ovn: protected fd ${getInt(fd)} -> $protected")
                    } catch (e: Exception) {
                        callbacks.onTunnelLog("ovn: protect failed ${e.message}")
                    } finally {
                        try {
                            android.system.Os.close(fd)
                        } catch (ignored: Exception) {
                        }
                    }
                } else {
                    callbacks.onTunnelLog("ovn: PROTECTFD request but no descriptor collected")
                }
                needOk(out, "PROTECTFD", "ok")
            }
            "OPENTUN" -> {
                val pfd = callbacks.openTun(
                    ifConfigLocal, ifConfigPrefix, dnsList, routeCidrs,
                    ifConfigLocal6, ifConfigPrefix6, dns6List, route6Cidrs,
                )
                if (pfd == null) {
                    needOk(out, "OPENTUN", "cancel")
                    return
                }
                // The tun file descriptor is handed to OpenVPN; after the transfer the process owns it
                // and keeps it for the life of the tunnel. Do not close it here, or the peer gets a
                // stale/closed descriptor and the tunnel can only push, never pull (RX stays 0).
                try {
                    val target = FileDescriptor()
                    setInt(target, pfd.fd)
                    clientSocket?.setFileDescriptorsForSend(arrayOf(target))
                    needOk(out, "OPENTUN", "ok")
                    clientSocket?.setFileDescriptorsForSend(null)
                } finally {
                    // Owned by the OpenVPN process now.
                    tunKept = pfd
                }
            }
            "PERSIST_TUN_ACTION" -> needOk(out, "PERSIST_TUN_ACTION", "NOACTION")
            "IFCONFIG" -> {
                val p = extraOf(arg).split(" ")
                if (p.isNotEmpty() && p[0].isNotBlank()) {
                    ifConfigLocal = p[0]
                    ifConfigPrefix = 30
                }
                needOk(out, "IFCONFIG", "ok")
            }
            "DNSSERVER" -> {
                extraOf(arg).split(" ").firstOrNull()
                    ?.takeIf { it.isNotBlank() && !dnsList.contains(it) }
                    ?.let { dnsList.add(it) }
                needOk(out, "DNSSERVER", "ok")
            }
            "ROUTE" -> {
                val p = extraOf(arg).split(" ")
                if (p.size >= 2) {
                    val cidr = "${p[0]}/${maskToPrefix(p[1])}"
                    if (!routeCidrs.contains(cidr)) routeCidrs.add(cidr)
                }
                needOk(out, "ROUTE", "ok")
            }
            "IFCONFIG6" -> {
                val p = extraOf(arg).split("/")
                if (p.isNotEmpty() && p[0].isNotBlank()) {
                    ifConfigLocal6 = p[0]
                    ifConfigPrefix6 = p.getOrNull(1)?.trim()?.toIntOrNull() ?: 64
                }
                needOk(out, "IFCONFIG6", "ok")
            }
            "ROUTE6" -> {
                val parts = extraOf(arg).split(" ")
                val cidr = when {
                    parts.isEmpty() -> null
                    parts[0].contains("/") -> parts[0]
                    parts.size >= 2 -> "${parts[0]}/${parts[1]}"
                    else -> null
                }
                cidr?.takeIf { it.isNotBlank() && !route6Cidrs.contains(it) }?.let { route6Cidrs.add(it) }
                needOk(out, "ROUTE6", "ok")
            }
            "DNS6SERVER" -> {
                extraOf(arg).split(" ").firstOrNull()
                    ?.takeIf { it.isNotBlank() && !dns6List.contains(it) }
                    ?.let { dns6List.add(it) }
                needOk(out, "DNS6SERVER", "ok")
            }
            "DNSDOMAIN", "HTTPPROXY" -> needOk(out, name, "ok")
            else -> callbacks.onTunnelLog("ovn-mgmt: unknown need-ok $arg")
        }
    }

    private fun handlePassword(arg: String, out: java.io.OutputStream) {
        val name = nameBetweenQuotes(arg)
        if (name != "Auth") return
        val retry = authAttempted.getAndSet(true)
        if (!retry) {
            // One silent attempt from a stored pair; the server's own "Need Auth" then wants the screen for the rest.
            val cred = credFile?.readText()?.trim()?.lines()
            if (cred != null && cred.size >= 2 && cred[0].isNotEmpty()) {
                send(out, "username 'Auth' ${cred[0]}")
                send(out, "password 'Auth' ${cred[1]}")
                return
            }
        }
        // No stored pair, or the server rejected it: the server asks, the owner lets the screen answer.
        pendingAuthOut = out
        callbacks.onAuthRequired(retry)
    }

    /** Answers the server's ask [onAuthRequired] made, so the tunnel may authenticate. */
    @Synchronized
    fun supplyCredentials(username: String, password: String) {
        LogUtil.w("OVN", "ovn: supplying auth credentials")
        val out = pendingAuthOut ?: return
        send(out, "username 'Auth' $username")
        send(out, "password 'Auth' $password")
    }

    private fun needOk(out: java.io.OutputStream, name: String, answer: String) {
        send(out, "needok '$name' $answer")
    }

    private fun send(out: java.io.OutputStream, line: String) {
        try {
            out.write("$line\n".toByteArray(StandardCharsets.UTF_8))
            out.flush()
        } catch (e: IOException) {
            // tunnel stopping
        }
    }

    private fun nameBetweenQuotes(arg: String): String {
        val p1 = arg.indexOf('\'')
        val p2 = arg.indexOf('\'', p1 + 1)
        return if (p1 >= 0 && p2 > p1) arg.substring(p1 + 1, p2) else ""
    }

    private fun extraOf(arg: String): String {
        val i = arg.indexOf("MSG:")
        return if (i >= 0) arg.substring(i + 4).trim() else ""
    }

    private fun maskToPrefix(mask: String): Int {
        return try {
            mask.split(".").sumOf { Integer.bitCount(it.toInt()) }
        } catch (e: Exception) {
            0
        }
    }

    /** Collects file descriptors that travelled with the last management read (SCM_RIGHTS). */
    private fun collectReceivedDescriptors() {
        try {
            val fds = clientSocket?.getAncillaryFileDescriptors() ?: return
            for (fd in fds) {
                if (!fdList.contains(fd)) fdList.add(fd)
            }
        } catch (e: Exception) {
            callbacks.onTunnelLog("ovn: collect descriptors failed ${e.message}")
        }
    }

    private fun getInt(fd: FileDescriptor): Int {
        return getIntMethod().invoke(fd) as Int
    }

    private fun setInt(fd: FileDescriptor, value: Int) {
        setIntMethod().invoke(fd, value)
    }

    private fun getIntMethod(): Method {
        return INT_GET ?: FileDescriptor::class.java.getDeclaredMethod("getInt\$").also {
            it.isAccessible = true
            INT_GET = it
        }
    }

    private fun setIntMethod(): Method {
        return INT_SET ?: FileDescriptor::class.java.getDeclaredMethod("setInt\$", Int::class.javaPrimitiveType).also {
            it.isAccessible = true
            INT_SET = it
        }
    }

    private var INT_GET: Method? = null
    private var INT_SET: Method? = null
}

/** Writes [content] to [file], replacing it. */
internal fun writeOvnFile(file: File, content: String) {
    FileOutputStream(file).use { it.write(content.toByteArray(StandardCharsets.UTF_8)) }
}

/** Copies the OpenVPN binary and its library of [abi] from [assets] into [binDir], making the binary executable. */
internal fun extractOvnBinaries(assets: android.content.res.AssetManager, abi: String, binDir: File): Boolean {
    binDir.mkdirs()
    val bin = File(binDir, "openvpn")
    val lib = File(binDir, "libopenvpn.so")
    val ok = copyAsset(assets, "ovpnlibs/$abi/openvpn", bin) && copyAsset(assets, "ovpnlibs/$abi/libopenvpn.so", lib)
    if (ok) bin.setExecutable(true, false)
    return ok
}

private fun copyAsset(assets: android.content.res.AssetManager, asset: String, out: File): Boolean {
    return try {
        assets.open(asset).use { input ->
            FileOutputStream(out).use { output ->
                input.copyTo(output)
            }
        }
        true
    } catch (e: IOException) {
        LogUtil.e("OVN", "missing asset $asset")
        false
    }
}
