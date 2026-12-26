package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/**
 * Desktop entrypoint ABI, mirroring the Android host bridge in :app so the
 * same .cs3 plugin class loads on both platforms. Registration itself is
 * supplied by the upstream library's BasePlugin.
 */
abstract class Plugin : BasePlugin() {
    var resources: Resources? = null
    var openSettings: ((Context) -> Unit)? = null
    open fun load(context: Context) { load() }
}
