package com.example.securewipe

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.util.Date

class CertificateSigner(private val context: Context) {
    private val alias = "wipe_sign_key"

    init {
        ensureKey()
    }

    private fun ensureKey() {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        if (!ks.containsAlias(alias)) {
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .setKeySize(2048)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()
        }
    }

    fun signJson(json: String): String {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        val privateEntry = ks.getEntry(alias, null) as KeyStore.PrivateKeyEntry
        val privateKey = privateEntry.privateKey

        val signature = Signature.getInstance("SHA256withRSA")
        signature.initSign(privateKey)
        signature.update(json.toByteArray(Charsets.UTF_8))
        val sigBytes = signature.sign()
        val sigB64 = Base64.encodeToString(sigBytes, Base64.NO_WRAP)

        // get public key (base64)
        val publicKey = ks.getCertificate(alias).publicKey
        val pubB64 = Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)

        // Build signed object
        val signedObj = JSONObject()
        signedObj.put("payload", JSONObject(json))
        signedObj.put("signature", sigB64)
        signedObj.put("publicKey", pubB64)
        signedObj.put("timestamp", Date().time)
        return signedObj.toString(4) // pretty-print
    }
}


