package com.example.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class SecurityMode(val label: String, val shortBadge: String, val description: String) {
  COMPAT(
    label = "OPEN LAN (R6)",
    shortBadge = "OPEN",
    description = "Compatible with classic unencrypted Dukto R6 clients. Still shares Machine ID.",
  ),
  PASSWORD_ENC(
    label = "PASSWORD + AES-256",
    shortBadge = "AES-GCM",
    description = "Encrypts & authenticates TCP files, text, and VoIP audio with your shared passphrase.",
  ),
  TRUSTED_ONLY(
    label = "STRICT TRUST LIST",
    shortBadge = "STRICT",
    description = "Requires valid AES-256 passphrase AND peer Machine Auth ID on your trusted list.",
  ),
}

enum class PeerAuthStatus(val label: String) {
  UNVERIFIED("OPEN"),
  ID_ONLY("ID SEEN"),
  AUTHENTICATED("KEY OK"),
  TRUSTED("TRUSTED"),
  MISMATCH("KEY FAIL"),
  BLOCKED("UNTRUSTED"),
}

data class TrustedMachine(
  val machineId: String,
  val label: String,
  val lastIp: String = "",
  val trustedAtMs: Long = System.currentTimeMillis(),
)

data class SecurityState(
  val mode: SecurityMode = SecurityMode.COMPAT,
  val machineId: String = "",
  val machineFingerprint: String = "",
  val passwordConfigured: Boolean = false,
  val passwordFingerprint: String = "",
  val trustedMachines: List<TrustedMachine> = emptyList(),
)

/**
 * Cryptographic layer providing:
 * - Unique per-device Machine Auth IDs (DKT-XXXX-XXXX-XXXX-XXXX) + SHA-256 fingerprints
 * - Hardware/Keystore-wrapped storage for the user's shared passphrase (never stored plaintext)
 * - PBKDF2-HMAC-SHA256 key derivation + AES-256-GCM encryption for TCP transfers & UDP VoIP
 * - HMAC-SHA256 discovery identity verification tags (backward compatible with Dukto R6)
 */
object SecurityCrypto {

  const val TCP_MAGIC = "DUKSEC01"
  const val UDP_ENCRYPTED_OPCODE: Byte = 0x20
  const val SIGNATURE_AUTH_PREFIX = "\u0001DKT:"
  private const val KEYSTORE_ALIAS = "dukto_cyber_vault_key_v1"
  private const val PBKDF2_ITERATIONS = 80_000
  private const val KEY_BITS = 256
  private const val GCM_TAG_BITS = 128
  private const val IV_LEN = 12
  private const val SALT_LEN = 16
  private const val MAX_DECRYPT_UDP_LEN = 4096

  private val secureRandom = SecureRandom()

  /** Generates a new unique cryptographic Machine Auth ID and SHA-256 fingerprint. */
  fun generateMachineIdentity(): Pair<String, String> {
    val seed = ByteArray(32)
    secureRandom.nextBytes(seed)
    val digest = MessageDigest.getInstance("SHA-256").digest(seed)
    val hex = digest.joinToString("") { "%02X".format(it) }
    val id = "DKT-${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}"
    val fp = hex.substring(0, 24).chunked(4).joinToString(":")
    return id to fp
  }

  /** Computes a short non-reversible fingerprint of a passphrase for UI display only. */
  fun computePasswordFingerprint(passphrase: String): String {
    val salt = "dukto_cyber_fp_v1".toByteArray(StandardCharsets.UTF_8)
    val derived = deriveKeyBytes(passphrase, salt, iterations = 10_000)
    val digest = MessageDigest.getInstance("SHA-256").digest(derived)
    return digest.take(4).joinToString("") { "%02X".format(it) }
  }

  fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): SecretKeySpec {
    val bytes = deriveKeyBytes(passphrase, salt, iterations)
    return SecretKeySpec(bytes, "AES")
  }

  fun deriveSessionKey(passphrase: String): SecretKeySpec {
    val fixedDomainSalt = "DUKTO_CYBER_UDP_SESSION_V1".toByteArray(StandardCharsets.UTF_8)
    return deriveAesKey(passphrase, fixedDomainSalt, iterations = 40_000)
  }

  private fun deriveKeyBytes(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
    return factory.generateSecret(spec).encoded
  }

  fun randomBytes(length: Int): ByteArray = ByteArray(length).also { secureRandom.nextBytes(it) }

  /**
   * Builds the discovery auth tag appended to Dukto HELLO signatures:
   * Format: "\u0001DKT:<machineId>:<tagHexOrOPEN>"
   */
  fun buildDiscoveryAuthSuffix(machineId: String, sessionKey: SecretKeySpec?): String {
    if (machineId.isBlank()) return ""
    val tag =
      if (sessionKey != null) {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(sessionKey)
        val raw = mac.doFinal(machineId.toByteArray(StandardCharsets.UTF_8))
        raw.take(6).joinToString("") { "%02X".format(it) }
      } else {
        "OPEN"
      }
    return "$SIGNATURE_AUTH_PREFIX$machineId:$tag"
  }

  /**
   * Splits a raw Dukto signature into (cleanLegacySignature, machineId?, authTag?).
   */
  fun parseDiscoverySignature(rawSignature: String): Triple<String, String?, String?> {
    val markerIdx = rawSignature.indexOf(SIGNATURE_AUTH_PREFIX)
    if (markerIdx < 0) {
      return Triple(rawSignature, null, null)
    }
    val legacyPart = rawSignature.substring(0, markerIdx).trim()
    val metaPart = rawSignature.substring(markerIdx + SIGNATURE_AUTH_PREFIX.length).trim('\u0000', ' ')
    val parts = metaPart.split(':', limit = 2)
    val machineId = parts.getOrNull(0)?.trim()?.takeIf { isValidMachineId(it) }
    val tag = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    return Triple(legacyPart, machineId, tag)
  }

  fun verifyDiscoveryTag(machineId: String, receivedTag: String, sessionKey: SecretKeySpec): Boolean {
    if (receivedTag == "OPEN") return false
    val expected =
      runCatching {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(sessionKey)
        mac.doFinal(machineId.toByteArray(StandardCharsets.UTF_8))
          .take(6)
          .joinToString("") { "%02X".format(it) }
      }.getOrNull() ?: return false
    return MessageDigest.isEqual(
      expected.uppercase().toByteArray(StandardCharsets.UTF_8),
      receivedTag.uppercase().toByteArray(StandardCharsets.UTF_8),
    )
  }

  fun isValidMachineId(value: String): Boolean {
    val regex = Regex("^DKT-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}$")
    return regex.matches(value.trim().uppercase())
  }

  /**
   * Encrypts a UDP VoIP packet with AES-256-GCM using a fresh 12-byte IV.
   * Format: [0x20] + [12B IV] + GCM([1B machineIdLen] + [machineId UTF-8] + [innerPacket])
   */
  fun encryptUdpPacket(
    innerPacket: ByteArray,
    machineId: String,
    sessionKey: SecretKeySpec,
  ): ByteArray {
    val idBytes = machineId.toByteArray(StandardCharsets.UTF_8)
    val plaintext =
      ByteBuffer.allocate(1 + idBytes.size + innerPacket.size)
        .put(idBytes.size.toByte())
        .put(idBytes)
        .put(innerPacket)
        .array()

    val iv = randomBytes(IV_LEN)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    val ciphertext = cipher.doFinal(plaintext)

    return ByteBuffer.allocate(1 + IV_LEN + ciphertext.size)
      .put(UDP_ENCRYPTED_OPCODE)
      .put(iv)
      .put(ciphertext)
      .array()
  }

  /**
   * Decrypts a UDP 0x20 packet and returns (senderMachineId, innerPacket) or null on failure.
   */
  fun decryptUdpPacket(
    packet: ByteArray,
    length: Int,
    sessionKey: SecretKeySpec,
  ): Pair<String, ByteArray>? {
    if (length < 1 + IV_LEN + 17 || length > MAX_DECRYPT_UDP_LEN) return null
    if (packet[0] != UDP_ENCRYPTED_OPCODE) return null
    return runCatching {
      val iv = packet.copyOfRange(1, 1 + IV_LEN)
      val ciphertext = packet.copyOfRange(1 + IV_LEN, length)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, sessionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
      val plain = cipher.doFinal(ciphertext)
      if (plain.isEmpty()) return@runCatching null
      val idLen = plain[0].toInt() and 0xFF
      if (1 + idLen > plain.size) return@runCatching null
      val senderId = String(plain, 1, idLen, StandardCharsets.UTF_8)
      val inner = plain.copyOfRange(1 + idLen, plain.size)
      senderId to inner
    }.getOrNull()
  }

  /**
   * Encrypts an entire Dukto TCP stream payload into an authenticated DUKSEC01 envelope.
   * Format: [8B "DUKSEC01"] + [16B salt] + [12B IV] + [4B LE cipherLen] + [AES-GCM ciphertext]
   * Plaintext inside GCM: [1B machineIdLen] + [machineId UTF-8] + [classic Dukto TCP payload]
   */
  fun buildEncryptedTcpEnvelope(
    classicPayload: ByteArray,
    machineId: String,
    passphrase: String,
  ): ByteArray {
    val salt = randomBytes(SALT_LEN)
    val iv = randomBytes(IV_LEN)
    val key = deriveAesKey(passphrase, salt)
    val idBytes = machineId.toByteArray(StandardCharsets.UTF_8)

    val plaintext =
      ByteBuffer.allocate(1 + idBytes.size + classicPayload.size)
        .put(idBytes.size.toByte())
        .put(idBytes)
        .put(classicPayload)
        .array()

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    cipher.updateAAD(TCP_MAGIC.toByteArray(StandardCharsets.UTF_8))
    val ciphertext = cipher.doFinal(plaintext)

    val out = ByteArrayOutputStream(8 + SALT_LEN + IV_LEN + 4 + ciphertext.size)
    out.write(TCP_MAGIC.toByteArray(StandardCharsets.UTF_8))
    out.write(salt)
    out.write(iv)
    out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(ciphertext.size).array())
    out.write(ciphertext)
    return out.toByteArray()
  }

  /** Decrypts a DUKSEC01 TCP payload envelope and returns (senderMachineId, classicDuktoBytes). */
  fun decryptTcpEnvelope(
    salt: ByteArray,
    iv: ByteArray,
    ciphertext: ByteArray,
    passphrase: String,
  ): Pair<String, ByteArray>? {
    return runCatching {
      val key = deriveAesKey(passphrase, salt)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      cipher.updateAAD(TCP_MAGIC.toByteArray(StandardCharsets.UTF_8))
      val plain = cipher.doFinal(ciphertext)
      if (plain.isEmpty()) return@runCatching null
      val idLen = plain[0].toInt() and 0xFF
      if (1 + idLen > plain.size) return@runCatching null
      val senderId = String(plain, 1, idLen, StandardCharsets.UTF_8)
      val classicBytes = plain.copyOfRange(1 + idLen, plain.size)
      senderId to classicBytes
    }.getOrNull()
  }

  // ── Android Keystore Envelope for storing user's shared passphrase securely ──

  private fun getOrCreateVaultKey(): SecretKey? {
    return runCatching {
      val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
      (ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey)
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
          init(
            KeyGenParameterSpec.Builder(
              KEYSTORE_ALIAS,
              KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
              .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
              .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
              .setKeySize(256)
              .build()
          )
          generateKey()
        }
    }.getOrNull()
  }

  fun sealSecret(plaintext: String): String? {
    if (plaintext.isEmpty()) return null
    return runCatching {
      val key = getOrCreateVaultKey() ?: return null
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.ENCRYPT_MODE, key)
      val iv = cipher.iv
      val enc = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
      val blob = ByteBuffer.allocate(1 + iv.size + enc.size)
        .put(iv.size.toByte())
        .put(iv)
        .put(enc)
        .array()
      Base64.encodeToString(blob, Base64.NO_WRAP)
    }.getOrNull()
  }

  fun unsealSecret(sealedBase64: String?): String? {
    if (sealedBase64.isNullOrBlank()) return null
    return runCatching {
      val key = getOrCreateVaultKey() ?: return null
      val blob = Base64.decode(sealedBase64, Base64.NO_WRAP)
      if (blob.size < 2) return null
      val ivLen = blob[0].toInt() and 0xFF
      if (1 + ivLen >= blob.size) return null
      val iv = blob.copyOfRange(1, 1 + ivLen)
      val enc = blob.copyOfRange(1 + ivLen, blob.size)
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(enc), StandardCharsets.UTF_8)
    }.getOrNull()
  }
}
