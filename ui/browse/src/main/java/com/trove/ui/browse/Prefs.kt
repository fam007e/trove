package com.trove.ui.browse

import com.trove.core.crypto.keystore.RawKeystoreVault
import android.content.Context
import android.content.SharedPreferences

/**
 * App-wide UI preferences, persisted to SharedPreferences. Read once per
 * process; writes update both memory and disk.
 */
object Prefs {

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.getSharedPreferences("trove_ui", Context.MODE_PRIVATE)
        }
    }

    var sortBy: String
        get() = prefs.getString("sort_by", "name") ?: "name"
        set(v) = prefs.edit().putString("sort_by", v).apply()

    var showHidden: Boolean
        get() = prefs.getBoolean("show_hidden", false)
        set(v) = prefs.edit().putBoolean("show_hidden", v).apply()

    var sortAscending: Boolean
        get() = prefs.getBoolean("sort_asc", true)
        set(v) = prefs.edit().putBoolean("sort_asc", v).apply()

    /** "list" or "grid" */
    var viewType: String
        get() = prefs.getString("view_type", "list") ?: "list"
        set(v) = prefs.edit().putString("view_type", v).apply()

    var dualPane: Boolean
        get() = prefs.getBoolean("dual_pane", false)
        set(v) = prefs.edit().putBoolean("dual_pane", v).apply()

    /** Bookmarks as "name|path" pairs. */
    fun bookmarks(): Set<String> = prefs.getStringSet("bookmarks", emptySet()) ?: emptySet()

    fun addBookmark(name: String, path: String) {
        val set = bookmarks().toMutableSet()
        set += "$name|$path"
        prefs.edit().putStringSet("bookmarks", set).apply()
    }

    fun removeBookmark(name: String, path: String) {
        val set = bookmarks().toMutableSet()
        set -= "$name|$path"
        prefs.edit().putStringSet("bookmarks", set).apply()
    }

    /** Saved network connections as "PROTOCOL|host|port|user|password|path". */
    private val connectionCodec = SavedConnections(
        seal = { RawKeystoreVault.encryptBase64(it.toByteArray(Charsets.UTF_8)) },
        open = { RawKeystoreVault.decryptBase64(it)?.toString(Charsets.UTF_8) }
    )

    fun savedConnections(): List<SavedConnections.Entry> {
        val lines = prefs.getStringSet("saved_connections", emptySet()) ?: emptySet()
        // Rewrite plaintext passwords left by earlier versions as soon as they are seen.
        if (lines.any { it.split("|").getOrElse(4) { "" }.let { p -> p.isNotEmpty() && !p.startsWith("enc:") } }) {
            prefs.edit().putStringSet("saved_connections", connectionCodec.upsert(lines, null)).apply()
        }
        return lines.mapNotNull(connectionCodec::decode)
    }

    fun addSavedConnection(spec: com.trove.core.net.NetworkConnectionFactory.ConnectionSpec) {
        val lines = prefs.getStringSet("saved_connections", emptySet()) ?: emptySet()
        val entry = SavedConnections.Entry(
            spec.protocol.name, spec.host, spec.port.toString(), spec.user, spec.password, spec.path
        )
        prefs.edit().putStringSet("saved_connections", connectionCodec.upsert(lines, entry)).apply()
    }
}
