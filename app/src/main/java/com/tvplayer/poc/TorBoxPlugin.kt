package com.tvplayer.poc

import android.content.Context
import java.io.File

/**
 * The TorBox plugin follows the TorBox key while the Cineo account is not signed in (see [torboxPluginDesired]):
 * a key present switches it on, no key switches it off. Signed in, the account decides and this does nothing.
 * Edits providers_config.json directly (no Python), so it is cheap enough to run at every start.
 */
object TorBoxPlugin {
    const val ID = "ext:$TORBOX_PLUGIN_ID"

    fun apply(context: Context) {
        val want = torboxPluginDesired(CineoAccount.signedIn, TorBox.apiKey.isNotBlank()) ?: return
        val paths = ProviderPaths(context.applicationContext.filesDir)
        if (!File(paths.externalDir, "$TORBOX_PLUGIN_ID.py").isFile) return // plugin not installed: nothing to switch
        runCatching {
            val text = paths.configFile.takeIf { it.isFile }?.readText()
            withProviderEnabled(text, ID, want)?.let { paths.configFile.writeTextAtomic(it) }
        }
    }
}
