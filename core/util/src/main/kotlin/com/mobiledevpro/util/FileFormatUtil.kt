package com.mobiledevpro.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileFormatUtil {

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.getDefault(), "%.2f MB", mb)
    }

    fun formatDate(epochMillis: Long): String {
        val formatter = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault())
        return formatter.format(Date(epochMillis))
    }

    fun defaultScanTitle(epochMillis: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.getDefault())
        return "Escaneo ${formatter.format(Date(epochMillis))}"
    }
}
