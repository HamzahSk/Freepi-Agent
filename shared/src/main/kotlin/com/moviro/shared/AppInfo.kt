package com.moviro.shared

/**
 * Identity constants shared by the Android app and the desktop app.
 * Values must stay identical to the Android resources (app_name) so both
 * platforms present the same product.
 */
object AppInfo {
    const val APP_NAME = "MoviRo"
    const val DESKTOP_NAME = "MoviRo Desktop"

    /** Bumped when the shared data schema (favorites/history) changes shape. */
    const val SHARED_SCHEMA_VERSION = 1
}
