package io.github.abdurazaaqmohammed.medback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The catalog and the model file: pinned, checked, and never loaded before it is verified. */
class MedBackModelsTest {

    private fun dir(): File = File(System.getProperty("java.io.tmpdir"), "medback-models-" + System.nanoTime()).apply { mkdirs() }

    @Test
    fun `only the 0_8B is offered`() {
        assertEquals(listOf("qwen3.5-0.8b-q4km"), MedBackCatalog.offered().map { it.id })
        assertFalse(MedBackCatalog.QWEN_2B.offered)
        assertEquals(MedBackCatalog.QWEN_08B, MedBackCatalog.default())
    }

    @Test
    fun `the download url is pinned to the revision, not to a branch`() {
        val url = MedBackCatalog.QWEN_08B.downloadUrl()
        assertTrue(url.startsWith("https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/"))
        assertTrue(url.contains("6ab461498e2023f6e3c1baea90a8f0fe38ab64d0"))
        assertFalse("a branch name would let the file change under us", url.contains("/main/"))
    }

    @Test
    fun `the pinned facts are the ones the scope settled`() {
        assertEquals(532_517_120L, MedBackCatalog.QWEN_08B.bytes)
        assertEquals("bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517", MedBackCatalog.QWEN_08B.sha256)
        assertEquals(1_280_835_840L, MedBackCatalog.QWEN_2B.bytes)
        assertEquals("aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223", MedBackCatalog.QWEN_2B.sha256)
    }

    @Test
    fun `the size is shown in a unit a person reads`() {
        assertEquals("533 MB", MedBackCatalog.QWEN_08B.sizeLabel())
        assertEquals("1.28 GB", MedBackCatalog.QWEN_2B.sizeLabel())
    }

    @Test
    fun `no space means no download, and the message says how much`() {
        val model = MedBackCatalog.QWEN_08B
        val store = MedBackModelStore(dir()) { 100_000_000L }
        val refused = store.canDownload(model)
        assertNotNull(refused)
        assertTrue(refused!!.contains("not enough free space"))
        assertTrue(refused.contains("585"))
        assertNull(MedBackModelStore(dir()) { 2_000_000_000L }.canDownload(model))
    }

    @Test
    fun `a part file reads as downloading with a percentage`() {
        val model = MedBackCatalog.QWEN_08B
        val store = MedBackModelStore(dir())
        assertEquals(MedBackModelStore.State.NOT_DOWNLOADED, store.status(model).state)
        store.partFile(model).writeBytes(ByteArray(53_251_712))
        val status = store.status(model)
        assertEquals(MedBackModelStore.State.DOWNLOADING, status.state)
        assertEquals(10, status.percent())
        assertTrue(status.line().contains("downloading 10%"))
    }

    @Test
    fun `a finished file reads as ready`() {
        val model = MedBackCatalog.QWEN_08B
        val store = MedBackModelStore(dir())
        store.file(model).writeText("x")
        assertEquals(MedBackModelStore.State.READY, store.status(model).state)
        assertEquals("ready", store.status(model).line())
    }

    @Test
    fun `a wrong size is rejected before the hash is even computed`() {
        val model = MedBackCatalog.QWEN_08B
        val store = MedBackModelStore(dir())
        store.partFile(model).writeText("short")
        val refused = store.verifyAndInstall(model)
        assertNotNull(refused)
        assertTrue(refused!!.contains("wrong size"))
        assertFalse("a rejected download must not become the model", store.file(model).exists())
    }

    @Test
    fun `a matching hash installs the file and removes the part`() {
        val store = MedBackModelStore(dir())
        val payload = "not really a model, but the bytes are what the hash covers"
        val part = File(store.partFile(MedBackCatalog.QWEN_08B).parentFile, "payload.bin")
        part.writeText(payload)
        val hash = store.sha256(part)
        val model = MedBackCatalog.QWEN_08B.copy(bytes = part.length(), sha256 = hash)
        store.partFile(model).writeText(payload)
        assertNull(store.verifyAndInstall(model))
        assertTrue(store.file(model).isFile)
        assertFalse(store.partFile(model).exists())
        assertEquals(MedBackModelStore.State.READY, store.status(model).state)
    }

    @Test
    fun `a wrong hash is rejected and the bad file stays out of the way`() {
        val store = MedBackModelStore(dir())
        val model = MedBackCatalog.QWEN_08B.copy(bytes = 4, sha256 = "0".repeat(64))
        store.partFile(model).writeText("abcd")
        val refused = store.verifyAndInstall(model)
        assertNotNull(refused)
        assertTrue(refused!!.contains("checksum does not match"))
        assertFalse(store.file(model).exists())
    }

    @Test
    fun `delete removes both the model and a half download`() {
        val store = MedBackModelStore(dir())
        val model = MedBackCatalog.QWEN_08B
        store.file(model).writeText("x")
        store.partFile(model).writeText("y")
        assertTrue(store.delete(model))
        assertFalse(store.file(model).exists())
        assertFalse(store.partFile(model).exists())
    }

    @Test
    fun `the hash is the plain sha256 of the bytes`() {
        val store = MedBackModelStore(dir())
        val file = File(store.file(MedBackCatalog.QWEN_08B).parentFile, "abc.txt")
        file.writeText("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", store.sha256(file))
    }
}
