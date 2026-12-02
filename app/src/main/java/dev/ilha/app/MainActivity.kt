package dev.ilha.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat

/** One screen: grant the permissions, flip the switches, try the island. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private val statusViews = mutableListOf<() -> Unit>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val d = resources.displayMetrics.density
        val pad = (20 * d).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        column.addView(text("Ilha", 28f, bold = true))
        column.addView(text("Mostra uma ilha no topo da tela quando uma ligação chega, com os botões de atender e recusar. Nada sai do aparelho: o app nem tem permissão de internet.", 14f))

        column.addView(section("Permissões"))
        permissionRow(column, "Aparecer sobre outros apps",
            { Settings.canDrawOverlays(this) }) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        permissionRow(column, "Acesso às notificações (lê a ligação e traz os botões dela)",
            { NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName) }) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        permissionRow(column, "Atender chamadas (plano B se o discador não tiver botão)",
            { checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED }) {
            requestPermissions(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS), 1)
        }
        permissionRow(column, "Acesso ao uso (esconde a ilha sobre apps de banco)",
            { ForegroundApp.hasUsageAccess(this) }) {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        column.addView(section("Comportamento"))
        column.addView(toggle("Ilha ativa", prefs.enabled) { prefs.enabled = it })
        column.addView(toggle("Esconder com a tela na horizontal (vídeos, jogos)", prefs.hideInLandscape) { prefs.hideInLandscape = it })
        column.addView(toggle("Esconder sobre apps de banco", prefs.hideOverBanks) { prefs.hideOverBanks = it })
        column.addView(text("Outros apps para esconder (nomes de pacote, separados por vírgula):", 13f))
        column.addView(EditText(this).apply {
            setText(prefs.extraHiddenRaw)
            hint = "com.exemplo.app, com.outro.app"
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { prefs.extraHiddenRaw = s?.toString().orEmpty() }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
        })

        column.addView(section("Testar"))
        column.addView(Button(this).apply {
            text = "Simular ligação"
            setOnClickListener {
                val c = IslandController.instance
                if (c == null) Toast.makeText(this@MainActivity, "Ative o acesso às notificações primeiro.", Toast.LENGTH_LONG).show()
                else c.simulate()
            }
        })

        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        statusViews.forEach { it() }
    }

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, 0, 0, (8 * resources.displayMetrics.density).toInt())
    }

    private fun section(s: String) = text(s, 18f, bold = true).apply {
        setPadding(0, (24 * resources.displayMetrics.density).toInt(), 0, (8 * resources.displayMetrics.density).toInt())
    }

    private fun toggle(label: String, initial: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        isChecked = initial
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }

    private fun permissionRow(parent: LinearLayout, label: String, granted: () -> Boolean, grant: () -> Unit) {
        val status = text("", 13f)
        val button = Button(this).apply { setOnClickListener { grant() } }
        val refresh = {
            val ok = granted()
            status.text = "${if (ok) "Concedida" else "Falta conceder"}: $label"
            button.text = if (ok) "Rever" else "Conceder"
        }
        refresh()
        statusViews += refresh
        parent.addView(status)
        parent.addView(button)
    }
}
