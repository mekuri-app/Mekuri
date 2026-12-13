package app.mekuri.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.mekuri.extension.network.RestrictedExtensionNetwork
import app.mekuri.extension.network.ScopedExtensionNetwork
import app.mekuri.extension.packageformat.PrivatePackageStore
import app.mekuri.extension.packageformat.TestPackageFactory
import app.mekuri.extension.protocol.SandboxRequest
import app.mekuri.extension.protocol.SandboxResponse
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class ExtensionProcessAndroidTest {
    @Test
    fun supervisorRejectsInvalidResultsAndRecoversAfterTimeout() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("sandbox-supervisor-${System.nanoTime()}")
        check(directory.mkdirs())
        try {
            val testApk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
            val dex = ZipFile(testApk).use { zip ->
                val marker = "Lapp/mekuri/extension/EntryPoint;"
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                    .first { it.toString(Charsets.ISO_8859_1).contains(marker) }
            }
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.supervisor"
            val store = PrivatePackageStore(directory.resolve("private"))
            store.install(TestPackageFactory.create(directory, id, 1, dex, keys), id, keys.public)
            val supervisor = ExtensionProcessSupervisor(context, store)
            fun invoke(request: String, timeout: Long = 15_000) = supervisor.invoke(
                id,
                keys.public,
                SandboxRequest.Pages(1, request),
                setOf("example.com"),
                timeout,
            ) as SandboxResponse.Pages

            assertEquals(listOf("ok"), invoke("supervisor-ok").pages)
            assertEquals(listOf("denied"), invoke("supervisor-denied").pages)
            assertEquals(listOf("stream-denied"), invoke("supervisor-stream-denied").pages)
            assertThrows(Exception::class.java) { invoke("supervisor-invalid") }
            assertThrows(TimeoutException::class.java) { invoke("supervisor-hang", 3_000) }
            assertEquals(listOf("ok"), invoke("supervisor-ok").pages)
            val cache = context.cacheDir.resolve("sandbox-media")
            val before = cache.list()?.toSet().orEmpty()
            val media = supervisor.fetchMedia(id, keys.public, SandboxRequest.Media(1, "media-ok"), setOf("example.com"))
            try {
                assertEquals(600L * 1024, media.length())
                assertEquals(42, media.inputStream().use { it.read() })
            } finally {
                media.delete()
            }
            assertThrows(IOException::class.java) {
                supervisor.fetchMedia(id, keys.public, SandboxRequest.Media(1, "media-fail"), setOf("example.com"))
            }
            assertThrows(IOException::class.java) {
                supervisor.fetchMedia(id, keys.public, SandboxRequest.Media(1, "media-overflow"), setOf("example.com"))
            }
            assertThrows(TimeoutException::class.java) {
                supervisor.fetchMedia(id, keys.public, SandboxRequest.Media(1, "media-hang"), setOf("example.com"), 3_000)
            }
            assertEquals(before, cache.list()?.toSet().orEmpty())
            assertEquals(listOf("ok"), invoke("supervisor-ok").pages)
            val wrong = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            assertThrows(Exception::class.java) {
                supervisor.invoke(id, wrong.public, SandboxRequest.Pages(1, "supervisor-ok"), setOf("example.com"))
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun isolatedSdkCanReadALargeBrokeredStream() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("sandbox-stream-${System.nanoTime()}")
        check(directory.mkdirs())
        val connected = CountDownLatch(1)
        val died = CountDownLatch(1)
        var remote: IExtensionProcess? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                remote = IExtensionProcess.Stub.asInterface(binder)
                binder?.linkToDeath({ died.countDown() }, 0)
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val bound = context.bindService(Intent(context, ExtensionProcessService::class.java), connection, Context.BIND_AUTO_CREATE)
        try {
            assertTrue(bound)
            assertTrue(connected.await(30, TimeUnit.SECONDS))
            val service = requireNotNull(remote)
            val uid = service.processUid
            val apk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
            val dex = ZipFile(apk).use { zip ->
                val marker = "Lapp/mekuri/extension/EntryPoint;"
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                    .first { it.toString(Charsets.ISO_8859_1).contains(marker) }
            }
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.stream"
            val store = PrivatePackageStore(directory.resolve("private"))
            store.install(TestPackageFactory.create(directory, id, 1, dex, keys), id, keys.public)
            val verified = requireNotNull(store.load(id, keys.public)).payload
            var streamWriter: FutureTask<Unit>? = null
            val broker = object : IExtensionNetwork.Stub() {
                override fun get(url: String): ByteArray = throw SecurityException("Not used")

                override fun open(url: String): ParcelFileDescriptor {
                    check(Binder.getCallingUid() == uid && url == "https://authorized.example/")
                    val (read, write) = ParcelFileDescriptor.createReliablePipe()
                    val writer = FutureTask {
                        ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(ByteArray(600 * 1024) { 42 }) }
                    }
                    streamWriter = writer
                    thread(name = "sandbox-test-stream") { writer.run() }
                    return read
                }
            }
            val (read, write) = ParcelFileDescriptor.createPipe()
            val dexWriter = FutureTask { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(verified) } }
            thread(name = "sandbox-test-dex") { dexWriter.run() }
            val request = SandboxRequest.encode(SandboxRequest.Pages(1, "supervisor-stream-ok")).payload
            val response = read.use { service.invoke(it, request, broker) }
            dexWriter.get(10, TimeUnit.SECONDS)
            requireNotNull(streamWriter).get(10, TimeUnit.SECONDS)
            val pages = SandboxResponse.decode(response, SandboxResponse.Kind.PAGES) as SandboxResponse.Pages
            assertEquals(listOf("stream:614400"), pages.pages)
        } finally {
            if (bound) context.unbindService(connection)
            directory.deleteRecursively()
        }
        assertTrue("Stream process did not exit", died.await(15, TimeUnit.SECONDS))
    }

    @Test
    fun signedFixtureRunsOnceInAnIsolatedProcess() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = context.cacheDir.resolve("sandbox-process-${System.nanoTime()}")
        check(directory.mkdirs())
        val secret = directory.resolve("secret.txt").apply { writeText("host-only") }
        val connected = CountDownLatch(1)
        val died = CountDownLatch(1)
        var remote: IExtensionProcess? = null
        var remoteBinder: IBinder? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                remoteBinder = binder
                remote = IExtensionProcess.Stub.asInterface(binder)
                binder?.linkToDeath({ died.countDown() }, 0)
                connected.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val bound = context.bindService(Intent(context, ExtensionProcessService::class.java), connection, Context.BIND_AUTO_CREATE)
        try {
            assertTrue("Could not bind sandbox service", bound)
            assertTrue("Sandbox service did not connect", connected.await(30, TimeUnit.SECONDS))
            val service = requireNotNull(remote)
            val uid = service.processUid
            assertNotEquals(Process.myUid(), uid)

            val testApk = InstrumentationRegistry.getInstrumentation().context.applicationInfo.sourceDir
            val dex = ZipFile(testApk).use { zip ->
                val marker = "Lapp/mekuri/extension/EntryPoint;"
                zip.entries().asSequence().filter { it.name.matches(Regex("classes[0-9]*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { it.readBytes() } }
                    .first { it.toString(Charsets.ISO_8859_1).contains(marker) }
            }
            val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val id = "test.example.fixture"
            val store = PrivatePackageStore(directory.resolve("private"))
            store.install(TestPackageFactory.create(directory, id, 1, dex, keys), id, keys.public)
            val verifiedDex = requireNotNull(store.load(id, keys.public)).payload
            val requests = AtomicInteger()
            val network = RestrictedExtensionNetwork(
                setOf("example.com"),
                Dns { listOf(InetAddress.getByName("127.0.0.1")) },
            )
            val session = ScopedExtensionNetwork(uid, network, maxRequests = 2)
            val broker = object : IExtensionNetwork.Stub() {
                override fun open(url: String): ParcelFileDescriptor = throw SecurityException("Streaming not used")

                override fun get(url: String): ByteArray {
                    check(Binder.getCallingUid() == uid)
                    requests.incrementAndGet()
                    val answer = try {
                        session.get(url)
                        "allowed"
                    } catch (_: IllegalArgumentException) {
                        "denied"
                    } catch (_: IOException) {
                        "denied"
                    }
                    return answer.toByteArray()
                }
            }
            try {
                ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { socket ->
                    val (read, write) = ParcelFileDescriptor.createPipe()
                    val writer = FutureTask { ParcelFileDescriptor.AutoCloseOutputStream(write).use { it.write(verifiedDex) } }
                    thread(name = "sandbox-test-dex-writer") { writer.run() }
                    val response = read.use { service.invoke(it, "${secret.absolutePath}\n${socket.localPort}", broker) }
                    writer.get(10, TimeUnit.SECONDS)
                    val pages = SandboxResponse.decode(response, SandboxResponse.Kind.PAGES) as SandboxResponse.Pages
                    assertEquals(listOf("fixture:$uid:false:false:denied:denied"), pages.pages)
                    assertEquals(2, requests.get())
                }
                val (readAgain, writeAgain) = ParcelFileDescriptor.createPipe()
                writeAgain.close()
                readAgain.use {
                    assertThrows(IllegalStateException::class.java) { service.invoke(it, "", broker) }
                }
            } finally {
                session.revoke()
            }
        } finally {
            if (bound) context.unbindService(connection)
            directory.deleteRecursively()
        }
        assertTrue("Used sandbox process did not exit", died.await(15, TimeUnit.SECONDS))
        assertTrue("Sandbox binder remained alive", remoteBinder?.isBinderAlive == false)
    }
}
