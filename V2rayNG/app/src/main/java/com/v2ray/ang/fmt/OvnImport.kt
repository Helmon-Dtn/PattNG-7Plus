package com.v2ray.ang.fmt

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * PattNG: the rules of the OpenVPN import. Only `.ovpn` files are accepted; a single file is imported only when its
 * name ends in `.ovpn` and its content is a plausible configuration. A zip archive is imported only when every file
 * inside it is a valid `.ovpn` configuration; any other file rejects the whole archive, so a bad archive imports
 * nothing. Folder entries of the archive are not content and are skipped.
 */
object OvnImport {

    /** Limits that keep a hostile or corrupt archive from exhausting memory/CPU before anything is stored. */
    const val MAX_ZIP_FILES = 200
    const val MAX_ZIP_FILE_BYTES = 1_000_000
    const val MAX_ZIP_TOTAL_BYTES = 8_000_000

    data class Config(val name: String, val content: String)

    fun isOvnName(name: String?): Boolean =
        name?.trim()?.endsWith(".ovpn", ignoreCase = true) == true

    /**
     * The content of a single imported [name] when it is a valid `.ovpn` configuration, or null when the name is not
     * an `.ovpn` file or the content is blank/not plausibly runnable.
     */
    fun acceptOvn(name: String?, content: String?): String? {
        val text = content?.takeIf { it.isNotBlank() } ?: return null
        if (!isOvnName(name)) return null
        return text.takeIf { OvnFmt.validate(it) }
    }

    /**
     * Reads a zip archive. Returns all configurations only when every file entry is a valid `.ovpn` configuration;
     * a directory entry, a non-`.ovpn` file, an invalid configuration, an unreadable archive or a limit breach
     * rejects the whole archive (null), so nothing is imported from it.
     */
    fun readZip(input: InputStream): List<Config>? {
        val configs = ArrayList<Config>()
        var total = 0
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.replace('\\', '/')
                    if (entry.isDirectory || path.endsWith('/')) continue
                    if (!isOvnName(path) || path.split('/').any { it == ".." }) return null
                    if (configs.size >= MAX_ZIP_FILES) return null
                    val data = readLimited(zip, MAX_ZIP_FILE_BYTES) ?: return null
                    total += data.size
                    if (total > MAX_ZIP_TOTAL_BYTES) return null
                    val text = data.toString(Charsets.UTF_8)
                    if (text.isBlank() || !OvnFmt.validate(text)) return null
                    val file = path.substringAfterLast('/')
                    configs += Config(file.dropLast(5), text)
                }
            }
        } catch (e: Exception) {
            return null
        }
        return configs.takeIf { it.isNotEmpty() }
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
