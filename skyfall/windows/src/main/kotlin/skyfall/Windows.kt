package skyfall

import java.awt.*
import java.awt.event.*
import java.awt.image.BaseMultiResolutionImage
import java.util.prefs.Preferences
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder
import kotlin.math.*
import kotlin.system.exitProcess
import kotlinx.coroutines.*

private val night = Color(0x090E23)
private val panel = Color(0x151D39)
private val slot = Color(0x29345A)
private val periwinkle = Color(0xB7C6FF)
private val gold = Color(0xFFD767)
private val snow = Color(0xF5F8FE)
private val coral = Color(0xFF9A97)

private fun uiFont(size: Int, bold: Boolean = false) =
    Font("Segoe UI", if (bold) Font.BOLD else Font.PLAIN, size)

private val clear = Color(0, 0, 0, 0)

private fun Graphics.smooth() =
    (create() as Graphics2D).apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING,
            RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
        )
    }

internal class CanvasInk : JComponent() {
    var marks: List<Mark> = emptyList()
        set(value) {
            field = value
            repaint()
        }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        g.font = uiFont(16, true)
        for (mark in marks) {
            val a = mark.x * width / 1000
            val b = mark.y * height / 1000
            val c = mark.x2 * width / 1000
            val d = mark.y2 * height / 1000
            if (mark.kind == "label") {
                val w = g.fontMetrics.stringWidth(mark.text) + 28
                val l = min(a, width - w).coerceAtLeast(0)
                val t = min(b, height - 38).coerceAtLeast(0)
                g.color = gold
                g.fillRoundRect(l, t, w, 38, 18, 18)
                g.color = night
                g.drawString(mark.text, l + 14, t + 25)
            } else {
                for (border in listOf(true, false)) {
                    g.stroke =
                        BasicStroke(
                            if (border) 7f else 4f,
                            BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND,
                        )
                    g.color = if (border) Color(8, 17, 33, 140) else gold
                    when (mark.kind) {
                        "box" -> g.drawRoundRect(a, b, c - a, d - b, 27, 27)
                        "underline" -> g.drawLine(a, b, c, d)
                        "arrow" -> {
                            g.drawLine(a, b, c, d)
                            val angle = atan2((d - b).toDouble(), (c - a).toDouble())
                            for (s in listOf(-.51, .51)) g.drawLine(
                                c,
                                d,
                                c - (22 * cos(angle + s)).roundToInt(),
                                d - (22 * sin(angle + s)).roundToInt(),
                            )
                        }
                    }
                }
            }
        }
        g.dispose()
    }
}

internal val skyfallLogo by lazy {
    // The stacked lettering is drawn on a 16px grid. Only larger sizes scale the full artwork.
    val small = ImageIO.read(checkNotNull(Controls::class.java.getResource("/skyfall-16.png")))
    val original = ImageIO.read(checkNotNull(Controls::class.java.getResource("/skyfall.png")))
    val sizes = listOf(20, 24, 32, 40, 48, 60, 64, 80, 96, 128, 256)
    val icons =
        sizes.map { size ->
            // ImageIcon waits for the scaled image to load before the first paint.
            ImageIcon(original.getScaledInstance(size, size, Image.SCALE_SMOOTH)).image
        }
    BaseMultiResolutionImage(small, *(icons + original).toTypedArray())
}

private enum class Symbol {
    METEOR,
    VOICE,
    CLOSE,
}

private fun button(value: String, fill: Color = slot, symbol: Symbol? = null) =
    object : JButton(value) {
        init {
            background = fill
            foreground = if (fill == slot) snow else night
            isContentAreaFilled = false
            isBorderPainted = false
            isFocusPainted = false
            isRolloverEnabled = true
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            font = uiFont(13, true)
            border = EmptyBorder(0, 0, 0, 0)
        }

        override fun paintComponent(graphics: Graphics) {
            val g = graphics.smooth()
            g.color =
                when {
                    model.isPressed -> background.darker()
                    model.isRollover -> background.brighter()
                    else -> background
                }
            g.fillRoundRect(0, 0, width, height, height, height)
            val x = width / 2
            val y = height / 2
            g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            when (symbol) {
                Symbol.METEOR -> {
                    g.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC,
                    )
                    g.drawImage(skyfallLogo, 0, 0, width, height, null)
                }
                Symbol.VOICE -> {
                    for ((i, half) in listOf(2, 6, 9, 5, 2).withIndex()) {
                        val lineX = x + 4 * (i - 2)
                        g.color =
                            if (background == coral) night else if (i % 2 == 0) periwinkle else snow
                        g.drawLine(lineX, y - half, lineX, y + half)
                    }
                }
                Symbol.CLOSE -> {
                    g.color = snow
                    g.drawLine(x - 5, y - 5, x + 5, y + 5)
                    g.drawLine(x - 5, y + 5, x + 5, y - 5)
                }
                null -> super.paintComponent(g)
            }
            if (hasFocus()) {
                g.color = snow
                val arc = if (symbol == Symbol.METEOR) 15 else height - 5
                g.drawRoundRect(2, 2, width - 5, height - 5, arc, arc)
            }
            g.dispose()
        }
    }

private fun lightText(text: String, size: Int = 13) =
    JLabel(text).apply {
        foreground = snow
        font = uiFont(size)
    }

private fun <T : javax.swing.text.JTextComponent> T.styled() = apply {
    foreground = snow
    caretColor = periwinkle
    background = night
    font = uiFont(15)
    border = EmptyBorder(5, 10, 5, 10)
}

private fun textArea() =
    JTextArea().styled().apply {
        lineWrap = true
        wrapStyleWord = true
    }

private fun scroll(area: JTextArea) =
    JScrollPane(area).apply {
        border = null
        horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
    }

internal class Controls(initial: Options) : JPanel(null) {
    val handle = button("Fold or move Skyfall", panel, Symbol.METEOR)
    val input =
        object : JTextField() {
                override fun paintComponent(graphics: Graphics) {
                    super.paintComponent(graphics)
                    if (text.isEmpty()) {
                        val g = graphics.smooth()
                        g.color = Color(0xBCC7E3)
                        g.drawString("Ask Skyfall", 12, 25)
                        g.dispose()
                    }
                }
            }
            .styled()
    val mic = button("Speak on device", slot, Symbol.VOICE)
    val send = button("Send", periwinkle)
    val connect = button("Connect", periwinkle)
    val stop = button("Stop", coral)
    val mode = button("Text")
    val ink = button("Ink")
    val settings = button("Settings")
    val close = button("Close", slot, Symbol.CLOSE)
    val approve = button("Approve one step", gold)
    val save = button("Save", periwinkle)
    val model = JTextField(initial.model).styled()
    val rules = textArea().apply { text = initial.rules }
    val pace = JComboBox(Pace.entries.toTypedArray()).apply { selectedItem = initial.pace }
    val speak =
        JCheckBox("Read replies aloud", initial.speak).apply {
            isOpaque = false
            foreground = snow
            font = uiFont(13)
        }
    private val reply =
        textArea().apply {
            isEditable = false
            background = panel
            font = uiFont(14)
        }
    private val replyBox = scroll(reply)
    private val effects =
        textArea().apply {
            isEditable = false
            foreground = gold
            font = uiFont(14, true)
        }
    private val detail = scroll(effects)
    private val optionsPanel = JPanel(null).apply { isOpaque = false }
    var folded = false
    var editing = false

    init {
        isOpaque = false
        handle.toolTipText = "Drag to move · Click to fold"
        mode.toolTipText = "Text → Guide (one image) → Act (review each input)"
        ink.toolTipText = "Try or clear offline ink"
        mic.toolTipText = "Speak once using local Windows speech"
        listOf(
                handle,
                input,
                mic,
                send,
                connect,
                mode,
                stop,
                ink,
                settings,
                close,
                replyBox,
                detail,
                approve,
                optionsPanel,
            )
            .forEach { add(it) }
        handle.setBounds(9, 9, 40, 40)
        input.setBounds(57, 9, 241, 40)
        mic.setBounds(305, 9, 40, 40)
        send.setBounds(352, 9, 76, 40)
        connect.setBounds(9, 57, 98, 34)
        mode.setBounds(113, 57, 66, 34)
        stop.setBounds(185, 57, 59, 34)
        ink.setBounds(250, 57, 48, 34)
        settings.setBounds(304, 57, 84, 34)
        close.setBounds(394, 57, 34, 34)
        close.toolTipText = "Close Skyfall"
        optionsPanel.apply {
            add(lightText("Ollama model on localhost")).setBounds(4, 0, 390, 23)
            add(model).setBounds(4, 27, 402, 34)
            add(lightText("Custom instructions")).setBounds(4, 67, 390, 23)
            add(scroll(rules)).setBounds(4, 94, 402, 70)
            add(lightText("Mouse speed")).setBounds(4, 173, 110, 29)
            add(pace).setBounds(111, 173, 112, 29)
            add(speak).setBounds(237, 173, 171, 29)
            add(save).setBounds(4, 215, 402, 36)
        }
        display(ViewState())
    }

    fun display(state: ViewState, message: String = state.message) {
        if (state.confirm != null) folded = false
        for (c in components) c.isVisible = !folded || c === handle
        if (folded) {
            preferredSize = Dimension(58, 58)
            return
        }
        connect.text = if (state.connected) "Disconnect" else "Connect"
        mode.text = state.mode.title
        mode.foreground =
            when (state.mode) {
                Mode.ACT -> gold
                Mode.GUIDE -> periwinkle
                else -> snow
            }
        val text =
            message.ifBlank {
                when (state.mode) {
                    Mode.CHAT ->
                        if (!state.connected) "Offline   ·   Try Ink or connect to local Ollama"
                        else ""
                    Mode.GUIDE -> "Guide   ·   Sends one image of the main screen"
                    Mode.ACT -> "Act   ·   Review each input on the main screen"
                }
            }
        reply.text = text
        reply.caretPosition = 0
        var y = 98
        replyBox.isVisible = text.isNotEmpty()
        if (replyBox.isVisible) {
            reply.setSize(410, Short.MAX_VALUE.toInt())
            val h = reply.preferredSize.height.coerceIn(38, 116)
            replyBox.setBounds(13, y, 410, h)
            y += h + 4
        }
        detail.isVisible = state.confirm != null
        approve.isVisible = detail.isVisible
        if (detail.isVisible) {
            effects.text = state.confirm!!.preview()
            effects.caretPosition = 0
            detail.setBounds(13, y, 410, 62)
            approve.setBounds(13, y + 68, 410, 38)
            y += 112
        }
        optionsPanel.isVisible = editing
        if (editing) {
            optionsPanel.setBounds(13, y, 410, 254)
            y += 262
        }
        preferredSize = Dimension(437, y + 5)
        repaint()
    }

    override fun paintComponent(graphics: Graphics) {
        val g = graphics.smooth()
        g.color = panel
        g.fillRoundRect(0, 0, width, height, 50, 50)
        g.color = slot
        g.drawRoundRect(0, 0, width - 1, height - 1, 50, 50)
        g.dispose()
    }
}

private fun start() {
    javax.imageio.ImageIO.setUseCache(false)
    val prefs = Preferences.userRoot().node("io/github/joelikeyan/skyfall")
    val initial =
        Options(
            prefs.get("model", "gemma3:12b"),
            prefs.get("rules", ""),
            Pace.valueOf(prefs.get("pace", "NORMAL")),
            prefs.getBoolean("speak", false),
        )
    val scope = MainScope()
    val frame =
        JFrame("Skyfall").apply {
            iconImages = skyfallLogo.resolutionVariants
            isUndecorated = true
            background = clear
            isAlwaysOnTop = true
            isAutoRequestFocus = false
            defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        }
    val marks = CanvasInk()
    val ink =
        JWindow().apply {
            background = clear
            focusableWindowState = false
            isAlwaysOnTop = true
            contentPane = marks
            bounds =
                GraphicsEnvironment.getLocalGraphicsEnvironment()
                    .defaultScreenDevice
                    .defaultConfiguration
                    .bounds
            addNotify()
        }
    val ui = Controls(initial)
    frame.contentPane = ui
    frame.pack()
    frame.setLocation((ink.width - frame.width) / 2, 36)
    lateinit var session: Session
    fun update(state: ViewState, message: String = state.message) {
        ui.display(state, message)
        frame.pack()
        frame.setLocation(
            frame.x.coerceIn(0, max(0, ink.width - frame.width)),
            frame.y.coerceIn(0, max(0, ink.height - frame.height)),
        )
        marks.marks = state.marks
        ink.isVisible = marks.marks.isNotEmpty()
        if (ink.isVisible) frame.toFront()
    }
    val voice =
        Voice(scope, { update(session.state, it) }) { listening ->
            ui.mic.background = if (listening) coral else slot
            ui.mic.toolTipText =
                if (listening) "Stop listening" else "Speak once using local Windows speech"
        }
    val desktop = Desktop(frame, ink, voice)
    session = Session(scope, Ollama(), desktop, initial) { update(it) }
    val drag =
        object : MouseAdapter() {
            var pressed = Point()
            var origin = Point()

            override fun mousePressed(e: MouseEvent) {
                pressed = e.locationOnScreen
                origin = frame.location
            }

            override fun mouseDragged(e: MouseEvent) {
                frame.setLocation(
                    origin.x + e.xOnScreen - pressed.x,
                    origin.y + e.yOnScreen - pressed.y,
                )
            }

            override fun mouseReleased(e: MouseEvent) {
                if (pressed.distance(e.locationOnScreen) < 4) ui.folded = !ui.folded
                update(session.state)
            }
        }
    ui.handle.addMouseListener(drag)
    ui.handle.addMouseMotionListener(drag)
    fun submit() {
        ui.editing = false
        session.submit(ui.input.text)
        ui.input.text = ""
    }
    ui.send.addActionListener { submit() }
    ui.input.addActionListener { submit() }
    ui.connect.addActionListener { session.connect() }
    ui.stop.addActionListener { session.stop() }
    ui.mode.addActionListener { session.mode(Mode.entries[(session.state.mode.ordinal + 1) % 3]) }
    ui.ink.addActionListener {
        session.submit(if (session.state.marks.isEmpty()) "@ff demo" else "@ff clear")
    }
    ui.settings.addActionListener {
        ui.editing = !ui.editing
        session.stop("")
    }
    ui.save.addActionListener {
        val settings =
            Options(
                ui.model.text.trim(),
                ui.rules.text,
                ui.pace.selectedItem as Pace,
                ui.speak.isSelected,
            )
        try {
            settings.validate()
            prefs.put("model", settings.model)
            prefs.put("rules", settings.rules)
            prefs.put("pace", settings.pace.name)
            prefs.putBoolean("speak", settings.speak)
            ui.editing = false
            session.configure(settings)
        } catch (e: IllegalArgumentException) {
            update(session.state, e.message.orEmpty())
        }
    }
    ui.approve.addActionListener {
        desktop.arm()
        session.confirm()
    }
    ui.mic.addActionListener {
        if (voice.listening) {
            session.stop("Listening stopped")
            return@addActionListener
        }
        ui.editing = false
        session.stop("")
        voice.listen {
            if (it.trim().trimEnd('.', '!').equals("stop", true)) session.stop()
            else session.submit(it)
        }
    }
    ui.close.addActionListener {
        frame.dispatchEvent(WindowEvent(frame, WindowEvent.WINDOW_CLOSING))
    }
    frame.addWindowListener(
        object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) {
                session.stop()
                scope.cancel()
                ink.dispose()
            }
        }
    )
    Timer(32) { desktop.poll(session) }.start()
    frame.isVisible = true
}

fun main() {
    check(System.getProperty("os.name").startsWith("Windows"))
    SwingUtilities.invokeLater {
        try {
            start()
        } catch (e: Throwable) {
            JOptionPane.showMessageDialog(
                null,
                e.message ?: "Check your desktop permissions.",
                "Skyfall",
                JOptionPane.ERROR_MESSAGE,
            )
            exitProcess(1)
        }
    }
}
