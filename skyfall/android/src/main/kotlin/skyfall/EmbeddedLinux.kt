package skyfall

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The four CLIs are independent Linux installations under Android's private no-backup storage. */
internal class EmbeddedLinux(context: Context) : PhoneRunner {
    private val app = context.applicationContext
    private val base = app.noBackupFilesDir
    private val libs by lazy {
        File(
            app.applicationInfo.nativeLibraryDir
                ?: throw Notice("No ARM64 Linux runtime available.")
        )
    }

    private fun root(engine: Engine) = File(base, "linux-${requireNotNull(engine.cli)}")

    private fun ready(engine: Engine) = File(base, "connected-${requireNotNull(engine.cli)}")

    fun installed(engine: Engine) = root(engine).isDirectory

    fun connected(engine: Engine) = installed(engine) && ready(engine).isFile

    companion object {
        private val exclusive = Mutex()
        private val dependencies =
            listOf(
                "bash",
                "curl",
                "jq",
                "libgcc",
                "libstdc++",
                "ripgrep",
                "git",
                "ca-certificates",
                "procps",
                "coreutils",
                "findutils",
                "tar",
            )
    }

    private suspend fun <T> locked(block: suspend () -> T): T =
        withContext(Dispatchers.IO) {
            exclusive.withLock {
                try {
                    block()
                } catch (_: IOException) {
                    throw Notice(
                        "Linux could not start or write files. Check available storage and reinstall the agent."
                    )
                }
            }
        }

    private fun builder(dir: File, args: List<String>, work: String = "/root"): ProcessBuilder {
        val temp = File(app.cacheDir, "proot").apply { mkdirs() }
        val command =
            listOf(
                File(libs, "libproot.so").path,
                "--kill-on-exit",
                "--link2symlink",
                "-0",
                "-r",
                dir.path,
                "-b",
                "/dev",
                "-b",
                "/proc",
                "-b",
                "/sys",
                "-w",
                work,
                "/usr/bin/env",
                "-i",
                "HOME=/root",
                "LANG=C.UTF-8",
                "TERM=xterm-256color",
                "TMPDIR=/tmp",
                "PATH=/root/.local/bin:/root/.grok/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            ) + args
        return ProcessBuilder(command).directory(dir).apply {
            environment()["PROOT_LOADER"] = File(libs, "libproot-loader.so").path
            environment()["PROOT_TMP_DIR"] = temp.path
            environment()["LD_LIBRARY_PATH"] = libs.path
        }
    }

    private fun network(dir: File) {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val servers =
            manager
                .getLinkProperties(manager.activeNetwork)
                ?.dnsServers
                .orEmpty()
                .mapNotNull { it.hostAddress }
                .distinct()
                .take(3)
        if (servers.isEmpty()) throw Notice("Connect to the internet and try again.")
        Files.write(
            File(dir, "etc/resolv.conf").toPath(),
            servers.map { "nameserver $it" },
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
            LinkOption.NOFOLLOW_LINKS,
        )
    }

    suspend fun install(engine: Engine, update: (String) -> Unit) = locked {
        if (installed(engine)) return@locked
        if (!File(libs, "libproot.so").canExecute())
            throw Notice("The built-in Linux runtime needs an ARM64 Android installation.")
        val dir = File(base, "linux-installing")
        Alpine.discard(dir)
        val storage = app.getSystemService(android.os.storage.StorageManager::class.java)
        if (storage.getAllocatableBytes(storage.getUuidForPath(base)) < 1_073_741_824L)
            throw Notice("Free at least 1 GB before installing.")
        try {
            update("Unpacking Alpine Linux…")
            app.assets.open(Alpine.asset).use { Alpine.unpack(it.readBytes(), dir) }
            File(dir, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
            network(dir)
            suspend fun step(
                args: List<String>,
                message: String,
                timeout: Int = 900,
                work: String = "/root",
            ) {
                currentCoroutineContext().ensureActive()
                val result = GuestProcess.run(builder(dir, args, work), timeout)
                if (result.status != 0) throw Notice(message)
            }
            step(listOf("/bin/true"), "Android couldn’t start the built-in Linux environment.", 30)
            update("Installing Linux packages…")
            val packages =
                when (engine) {
                    Engine.ANTIGRAVITY -> listOf("binutils", "zstd")
                    else -> emptyList()
                }
            step(
                listOf("apk", "--wait", "120", "add", "--no-cache") + dependencies + packages,
                "Alpine package setup failed. Check network, DNS and free storage.",
            )
            update("Installing ${engine.title}…")
            val cli = requireNotNull(engine.cli)
            app.assets.open("linux/install-cli.sh").use { script ->
                File(dir, "tmp/install-cli.sh").outputStream().use { script.copyTo(it) }
            }
            step(
                listOf("bash", "/tmp/install-cli.sh", cli),
                "Couldn’t download or verify ${engine.title}. Check your network and storage.",
                1800,
                "/",
            )
            Alpine.discard(File(dir, "tmp/skyfall-install"))
            update("Checking ${engine.title}…")
            step(listOf(cli, "--version"), "The installed CLI couldn’t run on this phone.", 90)
            currentCoroutineContext().ensureActive()
            ready(engine).delete()
            Files.move(
                dir.toPath(),
                root(engine).toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } finally {
            Alpine.discard(dir)
        }
    }

    private suspend fun authenticated(engine: Engine): Boolean {
        // Only ask for signed-in status. Neither credentials nor account details go to the GUI.
        val args =
            when (engine) {
                Engine.CODEX -> listOf("codex", "login", "status")
                Engine.OPENCODE ->
                    listOf(
                        "/bin/sh",
                        "-c",
                        """opencode auth list --standalone --format json | jq -e 'any(.[] | select(.id=="opencode") | .connections[]; .type=="credential")' >/dev/null""",
                    )
                Engine.ANTIGRAVITY -> listOf("agy", "login", "--status")
                Engine.GROK -> listOf("test", "-s", "/root/.grok/auth.json")
                else -> return false
            }
        return GuestProcess.run(builder(root(engine), args), 90).status == 0
    }

    suspend fun login(engine: Engine, codes: ReceiveChannel<String>, onPage: (LoginPage) -> Unit) =
        locked {
            val dir = root(engine)
            network(dir)
            val google = engine == Engine.ANTIGRAVITY
            if (!authenticated(engine)) {
                ready(engine).delete()
                var pageShown = false
                val result =
                    GuestProcess.run(
                        builder(dir, AgentLogin.command(engine)),
                        600,
                        codes = if (google) codes else null,
                        progress = { output ->
                            if (!pageShown)
                                AgentLogin.page(engine, output)?.let {
                                    pageShown = true
                                    onPage(it)
                                }
                        },
                    )
                if (result.status != 0 || !authenticated(engine))
                    throw Notice(
                        "Sign-in wasn’t completed. Check device authorization for your account and try again."
                    )
            }
            ready(engine).createNewFile()
            Unit
        }

    suspend fun remove(engine: Engine) = locked {
        ready(engine).delete()
        val staging = File(base, "linux-removing")
        Alpine.discard(staging)
        if (installed(engine)) Files.move(root(engine).toPath(), staging.toPath())
        Alpine.discard(staging)
    }

    override suspend fun check(engine: Engine) = locked {
        if (!installed(engine)) throw Notice("Install ${engine.title} in Skyfall settings first.")
        network(root(engine))
        if (!authenticated(engine)) {
            ready(engine).delete()
            throw Notice("Sign in to ${engine.title} in Skyfall settings.")
        }
        ready(engine).createNewFile()
        Unit
    }

    override suspend fun plan(engine: Engine, prompt: String): String = locked {
        if (!connected(engine)) throw Notice("Connect ${engine.title} first.")
        val dir = root(engine)
        network(dir)
        val command = AgentCommand.plan(engine, prompt)
        val work = Files.createTempDirectory(File(dir, "tmp").toPath(), "task-").toFile()
        try {
            val result =
                GuestProcess.run(
                    builder(dir, command.args, "/tmp/${work.name}"),
                    110,
                    command.input,
                )
            if (result.status != 0)
                throw Notice(
                    "${engine.title} stopped. Check your connection, account and plan limits."
                )
            AgentCommand.reply(engine, result.output)
        } finally {
            Alpine.discard(work)
        }
    }
}
