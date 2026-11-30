package com.lagradost.cloudstream3.plugins

import android.content.Context
import android.content.res.Resources

/** Android entrypoint ABI; provider/extractor registration is supplied by the upstream library. */
abstract class Plugin : BasePlugin() {
    var resources: Resources? = null
    var openSettings: ((Context) -> Unit)? = null
    open fun load(context: Context) { load() }
}
