package com.mobiledevpro.analytics

import android.app.Activity
import android.util.Log

class ImplAnalytics : Analytics {
    override fun trackAction(actionName: String) {
        Log.d("FolioAnalytics", "action: $actionName")
    }

    override fun trackScreen(screenName: String, activity: Activity?) {
        val activityName = activity?.let { it::class.simpleName } ?: "Unknown"
        Log.d("FolioAnalytics", "screen: $screenName ($activityName)")
    }
}
