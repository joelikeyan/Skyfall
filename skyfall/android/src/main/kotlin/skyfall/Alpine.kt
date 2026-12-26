package skyfall

import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Only the pinned, bundled Alpine minirootfs. Never unpack user or network input. */
internal object Alpine {
    const val asset = "linux/alpine-minirootfs-3.24.2-aarch64.tgz"
    private const val sha256 = "9bf70a7f18ea44094cbb5f70c58f9af129c8214745743db0e68e5502cc2ce773"

    fun unpack(bytes: ByteArray, target: File) {
        val digest =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
                "%02x".format(it)
            }
        if (digest != sha256) throw Notice("Linux image damaged. Reinstall Skyfall.")
        Files.createDirectory(target.toPath())
        DataInputStream(GZIPInputStream(bytes.inputStream()).buffered()).use { tar ->
            val header = ByteArray(512)
            fun field(offset: Int, size: Int) =
                String(header, offset, size, Charsets.US_ASCII).substringBefore('\u0000')
            // Absolute guest links such as /bin/sh -> /bin/busybox must never be
            // followed by Android during extraction. Create all links last.
            val links = mutableListOf<Pair<Path, Path>>()
            while (true) {
                tar.readFully(header)
                if (header.all { it == 0.toByte() }) break
                val name = field(0, 100).removePrefix("./").trimEnd('/')
                if (name.isEmpty()) continue
                check(!name.startsWith("/") && ".." !in name.split('/'))
                val path = target.toPath().resolve(name)
                val length = field(124, 12).trim().toInt(8)
                when (header[156].toInt().toChar()) {
                    '5' -> Files.createDirectories(path)
                    '2' -> links.add(path to Paths.get(field(157, 100)))
                    '0' -> {
                        Files.createDirectories(path.parent)
                        Files.write(path, ByteArray(length).also { tar.readFully(it) })
                        if (field(100, 8).trim().toInt(8) and 0b001001001 != 0)
                            check(path.toFile().setExecutable(true, true))
                        tar.readFully(header, 0, (512 - length % 512) % 512)
                    }
                    else -> error("Unexpected Alpine entry")
                }
            }
            links.forEach { (path, destination) -> Files.createSymbolicLink(path, destination) }
        }
    }

    // Guest symlinks may be absolute or dangling. Never walk their targets.
    fun discard(root: File) {
        val path = root.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { tree ->
            tree.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
        }
    }
}
