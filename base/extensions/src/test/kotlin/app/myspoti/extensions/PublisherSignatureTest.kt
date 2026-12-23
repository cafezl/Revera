package app.myspoti.extensions

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PublisherSignatureTest {
    private val publisher = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val publicKey = Base64.getEncoder().encodeToString(publisher.public.encoded)
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> files.forEach { (name, bytes) -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
    }.toByteArray()
    private fun payload(id: String = "app.revera.builtin.lyrics.lrclib", code: Int = 2) = zip(
        "manifest.json" to """{"id":"$id","name":"LRCLIB","version":"1.0.$code","versionCode":$code,"author":"Revera","actions":[{"name":"lyrics.provide","why":"Provide lyrics"}]}""".toByteArray(),
        "main.js" to "myspoti.provide('lyrics', function() { return null; });".toByteArray(),
    )
    private fun sign(bytes: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initSign(publisher.private); update(bytes); sign() }
    private fun envelope(bytes: ByteArray, signature: ByteArray = sign(bytes)) = zip("payload.zip" to bytes, "publisher.sig" to signature)

    @Test fun signedPackagePreservesIdentityAndAuthenticatesEveryPayloadByte() {
        val raw = payload()
        val pkg = ExtensionPackage.read(envelope(raw))
        assertEquals("app.revera.builtin.lyrics.lrclib", pkg.manifest.id)
        assertEquals(2, pkg.manifest.versionCode)
        PublisherSignature.verify(pkg, publicKey)
        PublisherSignature.verify(pkg.localized("ru"), publicKey)
        assertThrows(ExtensionException::class.java) { PublisherSignature.verify(ExtensionPackage.read(envelope(payload(code = 3), sign(raw))), publicKey) }
        assertThrows(ExtensionException::class.java) { PublisherSignature.verify(ExtensionPackage.read(envelope(payload(id = "app.revera.builtin.lyrics.spotify"), sign(raw))), publicKey) }
    }

    @Test fun unsignedAndOtherPublishersPackagesAreRefused() {
        assertThrows(ExtensionException::class.java) { PublisherSignature.verify(ExtensionPackage.read(payload()), publicKey) }
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        assertThrows(ExtensionException::class.java) { PublisherSignature.verify(ExtensionPackage.read(envelope(payload())), Base64.getEncoder().encodeToString(other.public.encoded)) }
    }

    @Test fun nestedOrAmbiguousEnvelopesAreNotPackages() {
        assertThrows(ExtensionException::class.java) { ExtensionPackage.read(envelope(envelope(payload()))) }
        assertThrows(ExtensionException::class.java) { ExtensionPackage.read(zip("payload.zip" to payload(), "publisher.sig" to sign(payload()), "main.js" to byteArrayOf(1))) }
    }
}
