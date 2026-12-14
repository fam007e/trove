package com.trove.ui.browse

import android.app.AlertDialog
import android.view.View
import android.content.Context
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.trove.core.fs.FileItem
import com.trove.core.net.NetworkConnectionFactory
import kotlinx.coroutines.launch

/**
 * "Add network place" dialog (MiX-style): protocol spinner, host, port,
 * user, password, path. Connects through NetworkConnectionFactory and hands
 * the resulting root to [onConnected]. Remembers connections in Prefs so a
 * host can be re-opened without retyping. Passwords live in app-private
 * SharedPreferences (same trade-off MiX makes) — encrypt at rest is a
 * follow-up with the vault.
 */
class NetworkDialog(
    private val context: Context,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val onConnected: (NetworkConnectionFactory.ConnectionSpec, FileItem) -> Unit
) {

    fun show() {
        val protocols = NetworkConnectionFactory.Protocol.entries
        val density = context.resources.displayMetrics.density

        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        fun label(text: String): TextView = TextView(context).apply { this.text = text }
        fun field(hint: String, value: String = "", password: Boolean = false): EditText =
            EditText(context).apply {
                this.hint = hint
                setText(value)
                setSingleLine(true)
                if (password) {
                    transformationMethod = android.text.method.PasswordTransformationMethod.getInstance()
                }
            }

        box.addView(label("Protocol"))
        val typeSpinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context, android.R.layout.simple_spinner_dropdown_item,
                protocols.map { it.label }
            )
        }
        box.addView(typeSpinner)

        val hostField = field("host")
        val portField = field("port", protocols[0].defaultPort.toString())
        val userField = field("user", "anonymous")
        val passField = field("password", "", password = true)
        val pathField = field("path / share (optional)")

        typeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val proto = protocols[position]
                when (proto) {
                    NetworkConnectionFactory.Protocol.TERABOX -> {
                        hostField.visibility = View.GONE
                        portField.visibility = View.GONE
                        userField.visibility = View.VISIBLE
                        userField.hint = "Account name (optional)"
                        passField.visibility = View.VISIBLE
                        passField.hint = "ndus cookie token"
                        pathField.visibility = View.GONE
                    }
                    NetworkConnectionFactory.Protocol.MEDIAFIRE -> {
                        hostField.visibility = View.GONE
                        portField.visibility = View.GONE
                        userField.visibility = View.VISIBLE
                        userField.hint = "Email"
                        passField.visibility = View.VISIBLE
                        passField.hint = "Password"
                        pathField.visibility = View.GONE
                    }
                    NetworkConnectionFactory.Protocol.GOOGLE_DRIVE,
                    NetworkConnectionFactory.Protocol.DROPBOX,
                    NetworkConnectionFactory.Protocol.ONEDRIVE -> {
                        hostField.visibility = View.GONE
                        portField.visibility = View.GONE
                        userField.visibility = View.VISIBLE
                        userField.hint = "OAuth client ID (register your own)"
                        passField.visibility = View.GONE
                        pathField.visibility = View.GONE
                    }
                    else -> {
                        hostField.visibility = View.VISIBLE
                        hostField.hint = "host"
                        portField.visibility = View.VISIBLE
                        portField.setText(proto.defaultPort.toString())
                        userField.visibility = View.VISIBLE
                        userField.hint = "user"
                        passField.visibility = View.VISIBLE
                        passField.hint = "password"
                        pathField.visibility = View.VISIBLE
                    }
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        box.addView(hostField)
        box.addView(portField)
        box.addView(userField)
        box.addView(passField)
        box.addView(label("Path / share"))
        box.addView(pathField)

        val saved = Prefs.savedConnections()
        if (saved.isNotEmpty()) {
            box.addView(label("Saved connections"))
            val savedList = ListView(context)
            savedList.adapter = object : BaseAdapter() {
                override fun getCount(): Int = saved.size
                override fun getItem(position: Int): Any = saved[position]
                override fun getItemId(position: Int): Long = position.toLong()
                override fun getView(position: Int, convertView: android.view.View?, parent: ViewGroup): View {
                    val tv = (convertView as? TextView) ?: TextView(context)
                    tv.text = with(saved[position]) { listOf(protocol, host, port, user).joinToString("  ·  ") }
                    tv.setPadding(8, 16, 8, 16)
                    return tv
                }
            }
            savedList.setOnItemClickListener { _, _, p, _ ->
                val entry = saved[p]
                val protoIdx = protocols.indexOfFirst { it.name == entry.protocol }.coerceAtLeast(0)
                typeSpinner.setSelection(protoIdx)
                hostField.setText(entry.host)
                portField.setText(entry.port)
                userField.setText(entry.user)
                passField.setText(entry.password)
                pathField.setText(entry.path)
            }
            box.addView(savedList, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (40 * density).toInt() * saved.size.coerceAtMost(3)
            ))
        }

        AlertDialog.Builder(context)
            .setTitle("Add network place")
            .setView(box)
            .setPositiveButton("Connect") { _, _ ->
                val protocol = protocols[typeSpinner.selectedItemPosition]
                val host = hostField.text.toString().trim().ifEmpty {
                    when (protocol) {
                        NetworkConnectionFactory.Protocol.MEDIAFIRE -> "mediafire.com"
                        NetworkConnectionFactory.Protocol.TERABOX -> "terabox.com"
                        NetworkConnectionFactory.Protocol.GOOGLE_DRIVE -> "drive.google.com"
                        NetworkConnectionFactory.Protocol.DROPBOX -> "dropbox.com"
                        NetworkConnectionFactory.Protocol.ONEDRIVE -> "onedrive.live.com"
                        else -> ""
                    }
                }
                val port = portField.text.toString().trim().toIntOrNull() ?: protocol.defaultPort
                if (host.isEmpty()) {
                    Toast.makeText(context, "Host required", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val spec = NetworkConnectionFactory.ConnectionSpec(
                    protocol = protocol,
                    host = host,
                    port = port,
                    user = userField.text.toString().trim(),
                    password = passField.text.toString(),
                    path = pathField.text.toString().trim()
                )
                val oauth = if (!CloudSignIn.isOAuth(protocol)) null else {
                    if (spec.user.isEmpty()) {
                        Toast.makeText(context, "A client ID is required", Toast.LENGTH_LONG).show()
                        return@setPositiveButton
                    }
                    Prefs.addSavedConnection(spec)
                    // null: the browser is open; the user connects again afterwards.
                    CloudSignIn.engineOrSignIn(context, protocol, spec.user) ?: return@setPositiveButton
                }
                Toast.makeText(context, "Connecting to ${spec.host}:${spec.port}…", Toast.LENGTH_SHORT).show()
                val pins = com.trove.core.net.HostKeyPins(java.io.File(context.filesDir, "sftp_known_hosts"))
                NetworkConnectionFactory.hostKeyPins = pins
                scope.launch {
                    // A revoked or unrefreshable token: forget it and sign in again.
                    if (oauth != null && oauth.getValidAccessToken() == null) {
                        CloudSignIn.signOut(context, protocol, spec.user)
                        CloudSignIn.engineOrSignIn(context, protocol, spec.user)
                        return@launch
                    }
                    when (val res = NetworkConnectionFactory.connect(spec, oauth)) {
                        is com.trove.core.fs.Result.Success -> {
                            Prefs.addSavedConnection(spec)
                            onConnected(spec, res.value)
                        }
                        is com.trove.core.fs.Result.Failure -> {
                            val error = res.exception
                            if (error is com.trove.core.net.HostKeyChangedException) {
                                AlertDialog.Builder(context)
                                    .setTitle("Host key changed")
                                    .setMessage("${error.message}\n\nSomeone may be intercepting the " +
                                        "connection. Continue only if you know the server was reinstalled.")
                                    .setPositiveButton("Forget old key") { _, _ -> pins.forget(error.host, error.port) }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            } else {
                                Toast.makeText(context, "Connect failed: ${error.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
