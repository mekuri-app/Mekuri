package app.mekuri.extension.source

import app.mekuri.extension.packageformat.SignedExtensionPackage
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// KMK -->
/**
 * Persistent sandbox source ownership. Bindings are retained after uninstall so library IDs
 * cannot silently be reassigned. Callers must supply all currently live non-sandbox IDs and
 * all historical stub IDs, and must not publish a source unless its entire package claims successfully.
 */
internal class SandboxSourceBindings(private val directory: File) {
    init {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create source binding directory" }
    }

    fun claim(packageId: String, localIds: List<Long>, reservedLive: Set<Long>, historical: Set<Long> = emptySet()): Boolean {
        require(SignedExtensionPackage.isValidId(packageId) && localIds.size <= 32 && localIds.distinct().size == localIds.size)
        val identities = localIds.map { local -> SandboxSourceIdentity.id(packageId, local) to local }
        require(identities.map { it.first }.distinct().size == identities.size) { "Package has colliding source IDs" }
        return locked {
            val existing = directory.listFiles().orEmpty().count { it.name.endsWith(".binding") }
            require(existing <= MAX_BINDINGS) { "Too many source bindings" }
            val absent = mutableListOf<Pair<Long, Long>>()
            identities.forEach { (id, local) ->
                if (id in reservedLive) return@locked false
                val file = file(id)
                if (file.exists()) {
                    if (read(file) != "$packageId\n$local") return@locked false
                } else {
                    if (id in historical) return@locked false
                    absent += id to local
                }
            }
            require(existing + absent.size <= MAX_BINDINGS) { "Too many source bindings" }
            absent.forEach { (id, local) -> write(file(id), "$packageId\n$local") }
            true
        }
    }

    private fun file(id: Long) = File(directory, "$id.binding")

    private fun read(file: File): String {
        require(file.isFile && file.length() <= MAX_RECORD_BYTES) { "Corrupt source binding" }
        val bytes = file.inputStream().use { input ->
            val bytes = ByteArray(MAX_RECORD_BYTES + 1)
            var count = 0
            while (count < bytes.size) {
                val amount = input.read(bytes, count, bytes.size - count)
                if (amount < 0) break
                count += amount
            }
            require(count <= MAX_RECORD_BYTES) { "Source binding too large" }
            bytes.copyOf(count)
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun write(destination: File, value: String) {
        val temporary = Files.createTempFile(directory.toPath(), ".binding-", ".tmp").toFile()
        try {
            FileOutputStream(temporary).use { output ->
                output.write(value.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temporary.delete()
        }
    }

    private fun <T> locked(block: () -> T): T = synchronized(processLock) {
        FileOutputStream(File(directory, ".bindings.lock"), true).channel.use { channel ->
            channel.lock().use { block() }
        }
    }

    private companion object {
        const val MAX_RECORD_BYTES = 256
        const val MAX_BINDINGS = 16_000
        val processLock = Any()
    }
}
// KMK <--
