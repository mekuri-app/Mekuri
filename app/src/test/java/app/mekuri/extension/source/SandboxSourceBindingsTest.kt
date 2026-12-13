package app.mekuri.extension.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class SandboxSourceBindingsTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun `historical collisions are rejected and owned ids survive restart`() {
        val store = SandboxSourceBindings(directory.toFile())
        val packageId = "example.package"
        val id = SandboxSourceIdentity.id(packageId, 7)
        store.claim(packageId, listOf(7), setOf(id)) shouldBe false
        store.claim(packageId, listOf(7), emptySet()) shouldBe true
        val reopened = SandboxSourceBindings(directory.toFile())
        reopened.claim(packageId, listOf(7), emptySet(), setOf(id)) shouldBe true
        reopened.claim(packageId, listOf(7), setOf(id)) shouldBe false
        directory.resolve("$id.binding").toFile().writeText("other.package\n7")
        reopened.claim(packageId, listOf(7), emptySet()) shouldBe false
    }

    @Test
    fun `package collisions do not partially claim other source ids`() {
        val store = SandboxSourceBindings(directory.toFile())
        val first = SandboxSourceIdentity.id("example.package", 1)
        val second = SandboxSourceIdentity.id("example.package", 2)
        store.claim("example.package", listOf(1, 2), setOf(second)) shouldBe false
        store.claim("example.package", listOf(1), setOf(first)) shouldBe false
        assertThrows(IllegalArgumentException::class.java) { store.claim("example.package", listOf(1, 1), emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { store.claim("../bad", listOf(1), emptySet()) }
        assertThrows(IllegalArgumentException::class.java) { store.claim("example.package", listOf(0), emptySet()) }
    }
}
