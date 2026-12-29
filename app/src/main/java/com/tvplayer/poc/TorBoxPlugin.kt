package com.tvplayer.poc

import android.content.Context
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking

/**
 * The TorBox plugin follows the TorBox key on this device (see [torboxPluginDesired]), with or without a Cineo account:
 * a key present = installed and on, unless the signed-in account explicitly switched it off; no key = off.
 * An account that simply does not mention it changes nothing. Switching edits providers_config.json directly; a missing
 * plugin file is fetched (this plugin only) from the public Cineo repository. Network trouble is silent and retried the
 * next time this runs (app start, key saved, after a sync).
 */
object TorBoxPlugin {
    const val ID = "ext:$TORBOX_PLUGIN_ID"
    const val PUBLIC_REPO = "https://cineo-tv.pages.dev/repo.json"
    /** The shared helper library of the plugins (language rules of the TorBox plugin). */
    const val RESOLVER_LIB = "cineresolvers"
    private val busy = AtomicBoolean(false)
    private val again = AtomicBoolean(false)

    /** Runs the rule; a call that arrives while it is running makes it run once more (the state may have changed meanwhile). */
    fun apply(context: Context) {
        if (!busy.compareAndSet(false, true)) { again.set(true); return }
        try {
            do { again.set(false); applyOnce(context) } while (again.get())
        } finally { busy.set(false) }
    }

    private fun applyOnce(context: Context) {
        run {
            val paths = ProviderPaths(context.applicationContext.filesDir)
            val hasKey = TorBox.apiKey.isNotBlank()
            val accountOff = AccountState.load(paths.accountFile).torboxDisabled
            val want = torboxPluginDesired(CineoAccount.signedIn, hasKey, accountOff)
            val file = File(paths.externalDir, "$TORBOX_PLUGIN_ID.py")
            if (want && !file.isFile) {
                runCatching { runBlocking { ProviderManager.installOne(paths, PUBLIC_REPO, TORBOX_PLUGIN_ID) } }
                    .onFailure { Log.d(PythonBridge.TAG, "TorBoxPlugin: instalacja wtyczki nieudana (${it.javaClass.simpleName}), ponowię później") }
                    .onSuccess { Log.d(PythonBridge.TAG, "TorBoxPlugin: zainstalowano wtyczkę TorBox") }
            }
            // the plugin's language rules live in the cineresolvers library (without it: the old, rougher rules)
            if (want && file.isFile && !File(paths.externalDir, "$RESOLVER_LIB.py").isFile) {
                runCatching { runBlocking { ProviderManager.installOne(paths, PUBLIC_REPO, RESOLVER_LIB) } }
                    .onFailure { Log.d(PythonBridge.TAG, "TorBoxPlugin: biblioteka $RESOLVER_LIB nieudana (${it.javaClass.simpleName}), ponowię później") }
            }
            if (!file.isFile) return@run // still not there: nothing to switch
            runCatching {
                val text = paths.configFile.takeIf { it.isFile }?.readText()
                withProviderEnabled(text, ID, want)?.let { paths.configFile.writeTextAtomic(it) }
            }
        }
    }
}
