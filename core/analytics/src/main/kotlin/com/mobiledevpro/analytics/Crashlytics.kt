package com.mobiledevpro.analytics

import android.util.Log

object Crashlytics {
    fun log(message: String) {
        Log.d("FolioLog", message)
    }

    fun log(logLevel: Int, logTag: String, message: String) {
        when (logLevel) {
            Log.ERROR -> Log.e(logTag, message)
            Log.INFO -> Log.i(logTag, message)
            else -> Log.d(logTag, message)
        }
    }

    fun logException(throwable: Throwable) {
        Log.e("FolioLog", throwable.localizedMessage ?: "Error", throwable)
    }

    fun setCustomKey(key: String, value: String) {
        Log.d("FolioLog", "$key=$value")
    }
}
