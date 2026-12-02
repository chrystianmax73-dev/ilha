package dev.ilha.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import dev.ilha.core.ActivityKind

/** One screen: grant the permissions, shape the island, try it. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private val refreshers = mutableListOf<() -> Unit>()
    private val d get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(32))
        }

        column.addView(header())
        column.addView(card("1. Permissões") { c ->
            permission(c, "Aparecer sobre outros apps", { Settings.canDrawOverlays(this) }) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
            permission(c, "Acesso às notificações", { NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName) }) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            note(c, "Se o botão estiver bloqueado: Configurações → Apps → Ilha → ⋮ → Permitir configurações restritas. O Android faz isso com apps instalados fora da loja.")
            permission(c, "Atender chamadas (plano B do botão Atender)", { checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(arrayOf(Manifest.permission.ANSWER_PHONE_CALLS), 1)
            }
            permission(c, "Bluetooth: escutar o estojo dos AirPods",
                { Build.VERSION.SDK_INT < Build.VERSION_CODES.S || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT), 3)
            }
            permission(c, "Dispositivos próximos (nome dos fones e do carro, bateria)",
                { Build.VERSION.SDK_INT < Build.VERSION_CODES.S || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }) {
                requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 2)
            }
            permission(c, "Sem economia de bateria (mantém a ilha lendo as notificações)",
                { getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }) {
                runCatching {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                }.onFailure { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
            note(c, "Em aparelhos Samsung, vale também: Configurações → Bateria → Limites de uso em segundo plano → Apps que nunca entram em repouso → Ilha.")
            permission(c, "Acesso ao uso (esconde a ilha sobre bancos)", { ForegroundApp.hasUsageAccess(this) }) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        })

        column.addView(card("2. Geral") { c ->
            toggle(c, "Ilha ativa", prefs.enabled) { prefs.enabled = it }
            toggle(c, "Esconder com a tela na horizontal", prefs.hideInLandscape) { prefs.hideInLandscape = it }
            toggle(c, "Esconder sobre apps de banco", prefs.hideOverBanks) { prefs.hideOverBanks = it }
            toggle(c, "Vibração leve", prefs.haptics) { prefs.haptics = it; refresh() }
            toggle(c, "Música na ilha", prefs.showMusic) { prefs.showMusic = it }
            toggle(c, "Mensagens na ilha", prefs.showMessages) { prefs.showMessages = it }
            toggle(c, "Atividades dos apps (timer, downloads, navegação, pedidos)", prefs.showLive) { prefs.showLive = it }
            note(c, "Mostra o que está em andamento: o relógio de um timer, a barra de um download, as direções do mapa, o tempo de um pedido ou corrida. Usa os botões Pausar e Parar do próprio app.")
            toggle(c, "Outras notificações (e-mail, redes sociais, apps sem categoria)", prefs.showOthers) { prefs.showOthers = it }
            note(c, "Desligado, só as mensagens passam pela ilha. Ligado, quase toda notificação nova aparece, com o ícone do app.")
            toggle(c, "Aviso ao ligar o carregador", prefs.showCharging) { prefs.showCharging = it }
            toggle(c, "Aviso de fones e carro conectando", prefs.showAudio) { prefs.showAudio = it }
            toggle(c, "Estojo dos AirPods abrindo (usa Bluetooth com a tela ligada)", prefs.detectCase) {
                prefs.detectCase = it
                CallListenerService.instance?.updateCaseListening()
            }
            note(c, "Escuta o sinal que os AirPods emitem ao abrir o estojo e mostra a bateria dos fones e do estojo. Só com a tela ligada, e só procura esse sinal.")
            toggle(c, "Mostrar o texto da mensagem (privacidade: desligado)", prefs.showMessageText) { prefs.showMessageText = it }
            note(c, "Desligado, a ilha mostra só o ícone do app e o nome de quem escreveu. Segure a ilha para expandir.")
            toggle(c, "Ocultar a notificação original da mensagem", prefs.hideOriginalMessage) { prefs.hideOriginalMessage = it }
            note(c, "Ocultar a original tira o banner do app. A mensagem some da bandeja depois de mostrada na ilha.")
            note(c, "Apps cujas notificações a ilha ignora (nomes de pacote, separados por vírgula):")
            c.addView(EditText(this).apply {
                setText(prefs.ignoredNotifRaw)
                hint = "com.exemplo.app"
                setTextColor(Color.WHITE); setHintTextColor(0xFF666670.toInt())
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { prefs.ignoredNotifRaw = s?.toString().orEmpty() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                })
            })
            note(c, "Apps para esconder a ilha por cima e nunca ler (nomes de pacote, separados por vírgula):")
            c.addView(EditText(this).apply {
                setText(prefs.extraHiddenRaw)
                hint = "com.exemplo.app, com.outro.app"
                setTextColor(Color.WHITE); setHintTextColor(0xFF666670.toInt())
                addTextChangedListener(object : TextWatcher {
                    override fun afterTextChanged(s: Editable?) { prefs.extraHiddenRaw = s?.toString().orEmpty() }
                    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                })
            })
        })

        column.addView(card("Música") { c ->
            toggle(c, "Botão para retomar ao pausar", prefs.resumeButton) { prefs.resumeButton = it }
            slider(c, "O botão fica por", 1, 10, { prefs.resumeButtonMinutes }, { prefs.resumeButtonMinutes = it }, " min")
            note(c, "Toque rápido na ilha pausa e retoma. Segure para expandir e ver a barra da faixa. Ao pausar, a ilha fica um instante e vira um botão redondo ao lado, para retomar com um toque. Segurar o botão o remove.")
        })

        column.addView(card("Responder pela ilha") { c ->
            toggle(c, "Responder pela ilha (quando o app permitir)", prefs.replyFromIsland) { prefs.replyFromIsland = it }
            note(c, "Segure uma mensagem para expandir: aparecem as respostas prontas e uma caixinha para digitar. Funciona nos apps que oferecem responder pela notificação, e nunca em apps de banco. Com \"ocultar a notificação original\" ligado, a resposta fica desligada.")
            note(c, "Respostas prontas (deixe em branco para não usar):")
            listOf(
                Triple(prefs.reply1, "Resposta 1") { v: String -> prefs.reply1 = v },
                Triple(prefs.reply2, "Resposta 2") { v: String -> prefs.reply2 = v },
                Triple(prefs.reply3, "Resposta 3") { v: String -> prefs.reply3 = v },
            ).forEach { (value, hintText, save) ->
                c.addView(EditText(this).apply {
                    setText(value)
                    hint = hintText
                    maxLines = 1
                    setTextColor(Color.WHITE); setHintTextColor(0xFF666670.toInt())
                    addTextChangedListener(object : TextWatcher {
                        override fun afterTextChanged(s: Editable?) { save(s?.toString().orEmpty()) }
                        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, x: Int) = Unit
                    })
                })
            }
        })

        column.addView(card("3. Aparência") { c ->
            toggle(c, "Desfoque real do fundo (experimental)", prefs.realBlur) { prefs.realBlur = it; refresh() }
            note(c, "Só no Android 12 ou mais novo. Pode deixar os cantos quadrados; desligue se ficar estranho.")
            slider(c, "Opacidade do vidro", 30, 100, { prefs.opacity }, { prefs.opacity = it }, "%")
            slider(c, "Tempo na tela", 3, 20, { prefs.screenTime }, { prefs.screenTime = it }, " s")
            slider(c, "Tamanho do texto", 80, 140, { prefs.textScale }, { prefs.textScale = it }, "%")
            slider(c, "Largura da ilha expandida", 220, 380, { prefs.expandedWidth }, { prefs.expandedWidth = it }, " dp")
            slider(c, "Largura máxima do compacto (nomes longos são cortados)", 100, 220, { prefs.compactMax }, { prefs.compactMax = it }, " dp")
            slider(c, "Margem lateral do compacto", 20, 70, { prefs.sideMargin }, { prefs.sideMargin = it }, " dp")
            slider(c, "Queixo (alvo de toque abaixo da barra de status)", 0, 60, { prefs.chin }, { prefs.chin = it }, " dp")
            note(c, "A barra de status do sistema fica por cima da ilha e não deixa o toque passar ali. O queixo estende a pílula compacta um pouco abaixo dela, para o dedo ter onde tocar de verdade.")
        })

        column.addView(card("4. Calibrar com a câmera") { c ->
            note(c, "Ligue o guia: uma pílula cinza aparece sobre a câmera. Ajuste até o furo ficar centralizado dentro dela.")
            toggle(c, "Mostrar guia", prefs.showGuide) { prefs.showGuide = it; guide(it) }
            toggle(c, "Alinhar automaticamente ao recorte da câmera", prefs.autoAlign) { prefs.autoAlign = it; refresh() }
            note(c, "O alinhamento automático usa o recorte informado pelo Android. Desligue para ajustar à mão.")
            slider(c, "Largura", 40, 160, { prefs.camWidth }, { prefs.camWidth = it }, " dp")
            slider(c, "Altura", 10, 60, { prefs.camHeight }, { prefs.camHeight = it }, " dp")
            slider(c, "Distância do topo", 0, 40, { prefs.camTop }, { prefs.camTop = it }, " dp")
            slider(c, "Deslocamento horizontal", -40, 40, { prefs.camOffsetX }, { prefs.camOffsetX = it }, " dp")
        })

        column.addView(card("Diagnóstico") { c ->
            note(c, "Mostra as últimas notificações que a ilha viu e por que cada uma passou ou não. Só guarda o nome do app e a categoria, nunca o texto. Também mostra os toques que a pílula recebeu. Se algo não funcionar, abra isto e me mande a cópia.")
            c.addView(Button(this).apply {
                text = "Ver registro das notificações"
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF0A84FF.toInt()) }
                layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) }
                setOnClickListener { showLog() }
            })
        })

        column.addView(card("5. Testar") { c ->
            testButton(c, "Testar ligação", ActivityKind.CALL)
            testButton(c, "Testar mensagem", ActivityKind.MESSAGE)
            testButton(c, "Testar música", ActivityKind.MUSIC)
            testButton(c, "Testar carregamento", ActivityKind.CHARGING)
            testButton(c, "Testar timer", ActivityKind.TIMER)
            testButton(c, "Testar download", ActivityKind.TRANSFER)
            testButton(c, "Testar navegação", ActivityKind.NAV)
            testButton(c, "Testar pedido", ActivityKind.LIVE)
            audioTestButton(c, "Testar fones conectando", AudioType.BUDS)
            audioTestButton(c, "Testar fones desconectando", AudioType.BUDS_OFF)
            audioTestButton(c, "Testar carro conectando", AudioType.CAR)
        })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(column)
        })
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Start listening for the case right away if Bluetooth was just allowed.
        CallListenerService.instance?.updateCaseListening()
        refreshers.forEach { it() }
    }

    override fun onResume() {
        super.onResume()
        refreshers.forEach { it() }
    }

    private fun refresh() { IslandController.instance?.refresh() }

    private fun guide(on: Boolean) {
        val c = IslandController.instance
        if (c == null) toast("Ative o acesso às notificações primeiro.") else c.setGuide(on)
    }

    // ---- building blocks

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, 0, dp(16))
        addView(ImageView(context).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(14) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Ilha", 30f, Color.WHITE, bold = true).apply {
                var taps = 0
                setOnClickListener {
                    if (prefs.developerMode) return@setOnClickListener
                    taps++
                    if (taps >= 7) { prefs.developerMode = true; toast("Modo desenvolvedor ativado"); recreate() }
                }
            })
            addView(label("Notificações com a pegada da Dynamic Island", 13f, GREY))
        })
    }

    private fun card(title: String, fill: (LinearLayout) -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xFF16161B.toInt()) }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
        addView(label(title.uppercase(), 12f, GREY, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        fill(this)
    }

    private fun label(s: String, size: Float, colour: Int, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size; setTextColor(colour)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun note(parent: LinearLayout, s: String) {
        parent.addView(label(s, 12f, GREY).apply { setPadding(0, dp(4), 0, dp(8)) })
    }

    private fun toggle(parent: LinearLayout, text: String, initial: Boolean, onChange: (Boolean) -> Unit) {
        parent.addView(Switch(this).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = 15f
            isChecked = initial
            setPadding(0, dp(8), 0, dp(8))
            setOnCheckedChangeListener { _, v -> onChange(v) }
        })
    }

    private fun slider(parent: LinearLayout, title: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit, unit: String) {
        val value = label("", 13f, GREY)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(label(title, 14f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
            addView(value)
        }
        val bar = SeekBar(this).apply {
            this.max = max - min
            progress = get() - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    value.text = "${p + min}$unit"
                    if (fromUser) { set(p + min); refresh() }
                }
                override fun onStartTrackingTouch(s: SeekBar?) = Unit
                override fun onStopTrackingTouch(s: SeekBar?) = Unit
            })
        }
        value.text = "${get()}$unit"
        parent.addView(row.apply { setPadding(0, dp(8), 0, 0) })
        parent.addView(bar)
    }

    private fun permission(parent: LinearLayout, name: String, granted: () -> Boolean, grant: () -> Unit) {
        val status = label("", 15f, Color.WHITE)
        val button = Button(this).apply {
            setOnClickListener { grant() }
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF0A84FF.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(4); bottomMargin = dp(10) }
        }
        val refreshRow = {
            val ok = granted()
            status.text = "$name — ${if (ok) "ativo" else "falta conceder"}"
            status.setTextColor(if (ok) 0xFF30D158.toInt() else Color.WHITE)
            button.text = if (ok) "Rever" else "Conceder"
        }
        refreshRow()
        refreshers += refreshRow
        parent.addView(status.apply { setPadding(0, dp(6), 0, 0) })
        parent.addView(button)
    }

    private fun testButton(parent: LinearLayout, text: String, kind: ActivityKind) {
        parent.addView(Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF0A84FF.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) }
            setOnClickListener {
                val c = IslandController.instance
                if (c == null) toast("Ative o acesso às notificações primeiro.") else c.simulate(kind)
            }
        })
    }

    private fun showLog() {
        val view = TextView(this).apply {
            text = NotificationLog.dump()
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(Color.WHITE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Registro das notificações")
            .setView(ScrollView(this).apply { addView(view) })
            .setPositiveButton("Copiar") { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("registro", NotificationLog.dump()))
                toast("Copiado")
            }
            .setNeutralButton("Limpar") { _, _ -> NotificationLog.clear() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun audioTestButton(parent: LinearLayout, text: String, type: AudioType) {
        parent.addView(Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF0A84FF.toInt()) }
            layoutParams = LinearLayout.LayoutParams(-1, dp(44)).apply { bottomMargin = dp(8) }
            setOnClickListener {
                val c = IslandController.instance
                if (c == null) toast("Ative o acesso às notificações primeiro.") else c.simulateAudio(type)
            }
        })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        val GREY = 0xFF8E8E98.toInt()
    }
}
