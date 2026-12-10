package com.lagradost.cloudstream3

import android.content.Context
import com.lagradost.api.getContext as bridgeContext
import com.lagradost.cloudstream3.utils.AppUtils.toJsonLiteral
import com.lagradost.cloudstream3.utils.DataStore.getSharedPrefs

class CloudStreamApp private constructor() {
    companion object {
        val context: Context? get() = bridgeContext() as? Context

        @OptIn(InternalAPI::class)
        fun <T> setKey(path: String, value: T) {
            val preferences = context?.getSharedPrefs() ?: return
            preferences.edit().putString(path, value?.toJsonLiteral()).apply()
        }
    }
}
