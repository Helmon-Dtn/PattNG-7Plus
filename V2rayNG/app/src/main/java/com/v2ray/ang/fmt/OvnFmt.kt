package com.v2ray.ang.fmt

/**
 * PattNG: read of an imported OpenVPN configuration, for the profile the import stores and for the editor. Only the
 * directives the list and the editor show are read here — the endpoint and the name of the first active `remote` line,
 * the `proto`, whether the file asks for an account, and a rough runnable check — and the configuration itself is run
 * whole by the OpenVPN core; nothing of it is parsed or rewritten.
 */
object OvnFmt {

    private const val DEFAULT_REMARKS = "OpenVPN"
    private const val FRIENDLY_NAME_HEAD = "# OVPN_FRIENDLY_PROFILE_NAME"

    /**
     * The name of the profile the configuration [config] makes: the friendly name it declares, the importer's file
     * [name], the host of its first `remote` line, or "OpenVPN".
     */
    fun remarks(config: String, name: String? = null): String =
        friendlyName(config)
            ?: name?.takeIf { it.isNotBlank() }
            ?: endpoint(config)?.first
            ?: DEFAULT_REMARKS

    /**
     * The friendly name the configuration declares, the value of its `# OVPN_FRIENDLY_PROFILE_NAME` line, or null when it
     * has none. The generators that name a config this way write the marker as its first line, but any un-commented place
     * counts.
     */
    fun friendlyName(config: String): String? {
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith(FRIENDLY_NAME_HEAD, ignoreCase = true)) continue
            val value = trimmed.substring(FRIENDLY_NAME_HEAD.length).substringAfter('=').trim()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    /**
     * The endpoint the first active `remote` directive of the configuration [config] names, host to port, or null when
     * it has none. A commented line, or a directive that merely starts with `remote` (such as `remote-random`), is not
     * one.
     */
    fun endpoint(config: String): Pair<String, String>? {
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            val tokens = trimmed.split(WHITESPACE)
            if (tokens.size >= 3 && tokens[0].equals("remote", ignoreCase = true)) {
                return tokens[1] to tokens[2]
            }
        }
        return null
    }

    /**
     * The port the first active `remote` line of the configuration [config] names, or null when it has none.
     */
    fun port(config: String): String? = endpoint(config)?.second

    /**
     * The transport the first active `proto` directive of the configuration [config] names, "TCP" or "UDP", or null
     * when the file names none (the OpenVPN default is UDP).
     */
    fun protocol(config: String): String? {
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            val tokens = trimmed.split(WHITESPACE)
            if (tokens.size >= 2 && tokens[0].equals("proto", ignoreCase = true)) {
                val proto = tokens[1].lowercase()
                if (proto.startsWith("tcp")) return "TCP"
                if (proto.startsWith("udp")) return "UDP"
            }
        }
        return null
    }

    /**
     * Whether the configuration [config] asks the client for an account — it carries an active `auth-user-pass`
     * directive, with or without a file argument.
     */
    fun authUserPass(config: String): Boolean {
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith('#')) continue
            if (trimmed.equals("auth-user-pass", ignoreCase = true) ||
                trimmed.startsWith("auth-user-pass ", ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }

    /**
     * Whether the configuration [config] is plausibly runnable: it names an active `remote host port`, and every inline
     * `<ca>`, `<cert>` and `<key>` block it opens is closed before the file ends. Nothing of the file is validated with
     * the OpenVPN process.
     */
    fun validate(config: String): Boolean {
        if (endpoint(config) == null) return false
        var ca = false
        var cert = false
        var key = false
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("<ca>") -> if (ca) return false else ca = true
                trimmed.startsWith("</ca>") -> if (!ca) return false else ca = false
                trimmed.startsWith("<cert>") -> if (cert) return false else cert = true
                trimmed.startsWith("</cert>") -> if (!cert) return false else cert = false
                trimmed.startsWith("<key>") -> if (key) return false else key = true
                trimmed.startsWith("</key>") -> if (!key) return false else key = false
            }
        }
        return !ca && !cert && !key
    }

    /**
     * PattNG: the configuration [config] without credential material, for export. Proxy lines keep only their
     * transport part (`http-proxy host port`, `socks-proxy host port`) and the login directives keep no argument, so
     * no username, password or credential-file path is ever written into a shared `.ovpn`; everything else is kept
     * verbatim.
     */
    fun withoutCredentials(config: String): String = buildString {
        for (line in config.lineSequence()) {
            val trimmed = line.trim()
            val tokens = trimmed.split(WHITESPACE)
            val directive = tokens.firstOrNull()?.lowercase()
            val replacement = when (directive) {
                "http-proxy", "socks-proxy" -> tokens.take(3).joinToString(" ")
                "auth-user-pass", "http-proxy-user-pass" -> tokens.take(1).joinToString(" ")
                else -> null
            }
            appendLine(replacement ?: line)
        }
    }.trimEnd('\n')

    private val WHITESPACE = Regex("\\s+")
}
