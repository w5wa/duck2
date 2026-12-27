package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.net.Inet4Address
import java.net.NetworkInterface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow

object NetworkUtils {

  data class NetworkSnapshot(
    val localIps: List<String>,
    val broadcastAddresses: List<String>,
  )

  fun inspectLocalNetworks(): NetworkSnapshot {
    val ips = linkedSetOf<String>()
    val broadcasts = linkedSetOf<String>()
    broadcasts.add("255.255.255.255")

    runCatching {
      val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
      while (interfaces.hasMoreElements()) {
        val ni = interfaces.nextElement()
        if (!ni.isUp || ni.isLoopback) continue
        for (addr in ni.interfaceAddresses) {
          val inet = addr.address
          if (inet is Inet4Address && !inet.isLoopbackAddress) {
            inet.hostAddress?.let { ips.add(it) }
          }
          val bcast = addr.broadcast
          if (bcast is Inet4Address) {
            bcast.hostAddress?.let { broadcasts.add(it) }
          }
        }
      }
    }

    return NetworkSnapshot(
      localIps = ips.toList().sorted(),
      broadcastAddresses = broadcasts.toList(),
    )
  }

  fun isValidIpv4(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed == "localhost") return true
    val parts = trimmed.split('.')
    if (parts.size != 4) return false
    return parts.all { part ->
      if (part.isEmpty() || part.length > 3) return@all false
      val num = part.toIntOrNull() ?: return@all false
      num in 0..255
    }
  }

  /** Strips path traversal tokens and illegal filesystem characters from incoming Dukto filenames. */
  fun sanitizeFilename(rawName: String): String {
    val normalized = rawName.replace('\\', '/').trim('\u0000', ' ', '\t', '\r', '\n')
    val leaf = normalized.substringAfterLast('/')
      .replace(Regex("[<>:\"|?*\\u0000-\\u001F]"), "_")
      .trim('.')
      .trim()
    return when {
      leaf.isBlank() || leaf == "." || leaf == ".." -> "dukto_file_${System.currentTimeMillis()}"
      leaf.length > 180 -> {
        val ext = leaf.substringAfterLast('.', "")
        if (ext.isNotEmpty() && ext.length <= 12) {
          leaf.take(165) + "." + ext
        } else {
          leaf.take(180)
        }
      }
      else -> leaf
    }
  }

  fun parseDuktoSignature(signature: String): Pair<String, String> {
    // Classic format: "user at hostname (OS)"
    val clean = signature.trim().trim('\u0000')
    if (clean.isEmpty()) return "UNKNOWN" to "LAN"
    val osStart = clean.lastIndexOf('(')
    val osEnd = clean.lastIndexOf(')')
    val os =
      if (osStart >= 0 && osEnd > osStart) clean.substring(osStart + 1, osEnd).trim()
      else "LAN"
    val withoutOs = if (osStart >= 0 && osEnd > osStart) clean.substring(0, osStart).trim() else clean
    val parts = withoutOs.split(" at ", limit = 2)
    return if (parts.size == 2) {
      parts[0].trim().ifEmpty { "NODE" } to "${parts[1].trim()} · $os"
    } else {
      withoutOs.ifEmpty { "NODE" } to os
    }
  }

  fun resolvePickedFile(context: Context, uri: Uri): PickedFileItem? {
    val cr = context.contentResolver
    var displayName = "file_${System.currentTimeMillis()}"
    var sizeBytes = -1L
    runCatching {
      cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
        ?.use { cursor ->
          if (cursor.moveToFirst()) {
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
              displayName = cursor.getString(nameIdx)
            }
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
              sizeBytes = cursor.getLong(sizeIdx)
            }
          }
        }
    }
    if (sizeBytes < 0L) {
      runCatching {
        cr.openAssetFileDescriptor(uri, "r")?.use { afd ->
          sizeBytes = afd.length
        }
      }
    }
    if (sizeBytes < 0L) {
      // Fallback: count bytes once
      runCatching {
        cr.openInputStream(uri)?.use { input ->
          val buf = ByteArray(8192)
          var total = 0L
          while (true) {
            val r = input.read(buf)
            if (r <= 0) break
            total += r
          }
          sizeBytes = total
        }
      }
    }
    val mime = cr.getType(uri) ?: "application/octet-stream"
    return if (sizeBytes >= 0L) {
      PickedFileItem(
        uri = uri,
        displayName = sanitizeFilename(displayName),
        sizeBytes = sizeBytes,
        mimeType = mime,
      )
    } else {
      null
    }
  }

  fun formatBytes(bytes: Long): String {
    if (bytes < 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val exp = (ln(bytes.toDouble()) / ln(1024.0)).toInt().coerceAtMost(4)
    val unit = "KMGT"[exp - 1]
    val value = bytes / 1024.0.pow(exp.toDouble())
    return if (value >= 100) String.format(Locale.US, "%.0f %sB", value, unit)
    else String.format(Locale.US, "%.1f %sB", value, unit)
  }

  fun formatSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "0 B/s"
    return "${formatBytes(bytesPerSec)}/s"
  }

  fun formatTimestamp(ms: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
    return sdf.format(Date(ms))
  }

  fun formatDateTime(ms: Long): String {
    val sdf = SimpleDateFormat("MMM dd · HH:mm", Locale.US)
    return sdf.format(Date(ms))
  }
}
