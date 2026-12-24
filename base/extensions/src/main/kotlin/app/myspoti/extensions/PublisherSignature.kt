package app.myspoti.extensions

import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Publisher authentication for a signed envelope; trust comes from the app, never the download. */
object PublisherSignature {
    private val keyCache = ConcurrentHashMap<String, PublicKey>()

    private fun decodeKey(publicKey: String): PublicKey {
        keyCache[publicKey]?.let { return it }
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
        if (keyCache.size < 32) keyCache.putIfAbsent(publicKey, key)
        return key
    }

    fun verify(pkg: ExtensionPackage, publicKey: String) {
        val payload = pkg.signedPayload ?: throw ExtensionException("this built-in requires a publisher-signed package")
        val signature = pkg.publisherSignature ?: throw ExtensionException("missing publisher signature")
        val valid = runCatching {
            val key = decodeKey(publicKey)
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(payload)
                verify(signature)
            }
        }.getOrDefault(false)
        if (!valid) throw ExtensionException("the package is not signed by this built-in's publisher")
    }
}
