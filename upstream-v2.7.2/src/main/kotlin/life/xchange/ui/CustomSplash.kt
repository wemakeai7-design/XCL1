package life.xchange.ui

import life.xchange.AppProperties
import java.awt.*
import java.io.IOException
import javax.imageio.ImageIO
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.plaf.basic.BasicProgressBarUI
import kotlin.math.roundToInt

object CustomSplash {
  private var dialog: JDialog? = null
  private var earliestCloseAt: Long = 0L
  private var closeTimer: Timer? = null

  // UI refs (created in show())
  private var progressBar: JProgressBar? = null
  private var statusLabel: JLabel? = null

  // State (safe to update even before show())
  @Volatile private var desiredProgress: Int? = null
  @Volatile private var desiredStatus: String = "Loading…"

  // Wide splash image: allow a bit more size than before, while still safe on small displays
  private const val MAX_SPLASH_WIDTH = 1000
  private const val MAX_SPLASH_HEIGHT = 600
  private const val MAX_SCREEN_WIDTH_FRACTION = 0.45
  private const val MAX_SCREEN_HEIGHT_FRACTION = 0.55

  // Pleasant minimum display time
  private const val DEFAULT_MIN_DURATION_MS = 2500L

  // Blessing theme colors (hard-coded so splash looks correct even before LAF loads)
  private val BLESSING_BG = Color.decode("#4b3a63")
  private val BLESSING_BORDER = Color.decode("#5a4372")
  private val BLESSING_MINT = Color.decode("#f0f8e6")
  private val BLESSING_TEAL = Color.decode("#4a8b7f")
  private val BLESSING_LIME = Color.decode("#b6df88")
  private val SURFACE1 = Color(116, 86, 155, (0.17f * 255).roundToInt())
  private val MINT_MUTED = Color(240, 248, 230, (0.70f * 255).roundToInt())

  private val splashImage: Image? by lazy {
    try {
      javaClass.classLoader.getResourceAsStream("splash.png")?.use { ImageIO.read(it) }
    } catch (e: IOException) {
      println("Could not load splash image: ${e.message}")
      null
    } catch (t: Throwable) {
      println("Could not load splash image: ${t.message}")
      null
    }
  }

  /**
   * Parent component for any startup dialogs (file chooser, info dialogs, etc.)
   * so they appear OVER the splash instead of behind it.
   */
  val parentComponent: Component? get() = dialog

  /**
   * Display splash. Defaults to ~2.5 seconds minimum.
   */
  fun show(minDuration: Long = DEFAULT_MIN_DURATION_MS) {
    if (splashImage == null) return

    earliestCloseAt = System.currentTimeMillis() + maxOf(0L, minDuration)

    onEDT {
      if (dialog != null) {
        applyStateOnEDT()
        return@onEDT
      }

      val imgW = splashImage!!.getWidth(null).coerceAtLeast(1)
      val imgH = splashImage!!.getHeight(null).coerceAtLeast(1)

      val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
      val gd = ge.defaultScreenDevice
      val gc = gd.defaultConfiguration
      val bounds = gc.bounds
      val insets = Toolkit.getDefaultToolkit().getScreenInsets(gc)

      val availW = bounds.width - insets.left - insets.right
      val availH = bounds.height - insets.top - insets.bottom

      val maxAllowedWidth = minOf(
        MAX_SPLASH_WIDTH,
        (availW * MAX_SCREEN_WIDTH_FRACTION).toInt().coerceAtLeast(320)
      )
      val maxAllowedHeight = minOf(
        MAX_SPLASH_HEIGHT,
        (availH * MAX_SCREEN_HEIGHT_FRACTION).toInt().coerceAtLeast(200)
      )

      val scale = minOf(
        maxAllowedWidth.toDouble() / imgW.toDouble(),
        maxAllowedHeight.toDouble() / imgH.toDouble(),
        1.0
      )

      val drawW = (imgW * scale).toInt().coerceAtLeast(1)
      val drawH = (imgH * scale).toInt().coerceAtLeast(1)

      val imagePanel = object : JComponent() {
        override fun getPreferredSize(): Dimension = Dimension(drawW, drawH)
        override fun paintComponent(g: Graphics) {
          super.paintComponent(g)
          val g2 = g as Graphics2D
          g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
          g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
          g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
          g2.drawImage(splashImage, 0, 0, width, height, this)
        }
      }

      val bar = JProgressBar(0, 100).apply {
        isOpaque = false
        isBorderPainted = false

        // Start indeterminate until we get real progress updates.
        isIndeterminate = desiredProgress == null
        value = desiredProgress?.coerceIn(0, 100) ?: 0

        ui = BlessingProgressBarUI(
          track = SURFACE1,
          border = BLESSING_BORDER,
          start = BLESSING_TEAL,
          end = BLESSING_LIME
        )

        preferredSize = Dimension(drawW, 14)
        maximumSize = Dimension(Int.MAX_VALUE, 14)
      }
      progressBar = bar

      val version = JLabel("v${AppProperties.appVersion}").apply {
        foreground = MINT_MUTED
      }

      val status = JLabel(desiredStatus).apply {
        foreground = BLESSING_MINT
        horizontalAlignment = SwingConstants.RIGHT
      }
      statusLabel = status

      val bottomRow = JPanel(BorderLayout(12, 0)).apply {
        isOpaque = false
        add(version, BorderLayout.WEST)
        add(status, BorderLayout.EAST)
      }

      val bottom = JPanel().apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = EmptyBorder(10, 14, 12, 14)
        background = BLESSING_BG
        isOpaque = true

        add(bar)
        add(Box.createVerticalStrut(8))
        add(bottomRow)
      }

      val root = JPanel(BorderLayout()).apply {
        background = BLESSING_BG
        border = BorderFactory.createLineBorder(BLESSING_BORDER, 1)
        add(imagePanel, BorderLayout.CENTER)
        add(bottom, BorderLayout.SOUTH)
      }

      dialog = JDialog(null as Frame?).apply {
        title = "X-Change Life Mod Loader"
        modalityType = Dialog.ModalityType.MODELESS
        isModal = false
        isUndecorated = true
        isResizable = false

        contentPane = root
        pack()

        // Center on screen
        setLocation(
          bounds.x + insets.left + (availW - width) / 2,
          bounds.y + insets.top + (availH - height) / 2
        )

        // Behave like a normal splash: don't steal focus
        focusableWindowState = false

        isVisible = true
      }

      applyStateOnEDT()
    }
  }

  /**
   * Update splash progress (0–100) + optionally the status line.
   * Calling this switches the bar to determinate.
   */
  fun setProgress(percent: Int, status: String? = null) {
    desiredProgress = percent.coerceIn(0, 100)
    if (!status.isNullOrBlank()) desiredStatus = status
    laterEDT { applyStateOnEDT() }
  }

  /**
   * Update the status text.
   */
  fun setStatus(status: String) {
    if (status.isBlank()) return
    desiredStatus = status
    laterEDT { applyStateOnEDT() }
  }

  /**
   * Close splash. If force=true, closes immediately (use for crash dialogs).
   */
  fun close(force: Boolean = false) {
    val d = dialog ?: return
    val delay = if (force) 0L else (earliestCloseAt - System.currentTimeMillis()).coerceAtLeast(0L)

    laterEDT {
      closeTimer?.stop()
      closeTimer = null

      val current = dialog ?: return@laterEDT

      if (delay <= 0L) {
        current.isVisible = false
        current.dispose()
        dialog = null
        progressBar = null
        statusLabel = null
        return@laterEDT
      }

      val delayMs = delay.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        closeTimer = Timer(delayMs, null).apply {
        isRepeats = false
        addActionListener {
            dialog?.let {
            it.isVisible = false
            it.dispose()
            }
            dialog = null
            progressBar = null
            statusLabel = null
        }
        start()
        }

    }
  }

  private fun applyStateOnEDT() {
    val bar = progressBar
    val label = statusLabel

    if (bar != null) {
      val p = desiredProgress
      if (p == null) {
        if (!bar.isIndeterminate) bar.isIndeterminate = true
      } else {
        if (bar.isIndeterminate) bar.isIndeterminate = false
        bar.value = p
      }
    }

    if (label != null) {
      label.text = desiredStatus
    }
  }

  private fun onEDT(block: () -> Unit) {
    if (SwingUtilities.isEventDispatchThread()) {
      block()
    } else {
      try {
        SwingUtilities.invokeAndWait(block)
      } catch (_: Throwable) {
        // Splash is best-effort; ignore failures
      }
    }
  }

  private fun laterEDT(block: () -> Unit) {
    if (SwingUtilities.isEventDispatchThread()) {
      block()
    } else {
      SwingUtilities.invokeLater(block)
    }
  }

  private class BlessingProgressBarUI(
    private val track: Color,
    private val border: Color,
    private val start: Color,
    private val end: Color,
  ) : BasicProgressBarUI() {

    override fun paintDeterminate(g: Graphics, c: JComponent) {
      val g2 = g.create() as Graphics2D
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        val w = c.width
        val h = c.height
        if (w <= 0 || h <= 0) return

        val pad = 1

        // Track
        g2.color = track
        g2.fillRoundRect(0, 0, w, h, h, h)

        // Border
        g2.color = border
        g2.drawRoundRect(0, 0, w - 1, h - 1, h, h)

        val range = (progressBar.maximum - progressBar.minimum).coerceAtLeast(1)
        val frac = ((progressBar.value - progressBar.minimum).toDouble() / range.toDouble()).coerceIn(0.0, 1.0)

        val innerW = (w - pad * 2).coerceAtLeast(0)
        val innerH = (h - pad * 2).coerceAtLeast(0)
        val fillW = (innerW * frac).toInt().coerceIn(0, innerW)

        if (fillW <= 0) return

        // Fill gradient
        g2.paint = GradientPaint(
          pad.toFloat(), 0f, start,
          (pad + fillW).toFloat(), 0f, end
        )
        g2.fillRoundRect(pad, pad, fillW, innerH, h, h)

        // Subtle shine
        g2.paint = GradientPaint(
          0f, 0f, Color(255, 255, 255, 45),
          0f, innerH.toFloat(), Color(255, 255, 255, 0)
        )
        g2.fillRoundRect(pad, pad, fillW, innerH, h, h)
      } finally {
        g2.dispose()
      }
    }

    override fun paintIndeterminate(g: Graphics, c: JComponent) {
      val g2 = g.create() as Graphics2D
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

        val w = c.width
        val h = c.height
        if (w <= 0 || h <= 0) return

        val pad = 1

        // Track
        g2.color = track
        g2.fillRoundRect(0, 0, w, h, h, h)

        // Border
        g2.color = border
        g2.drawRoundRect(0, 0, w - 1, h - 1, h, h)

        val box = (getBox(Rectangle()) ?: return)
        val innerH = (h - pad * 2).coerceAtLeast(0)

        // Fill moving chunk gradient
        g2.paint = GradientPaint(
          box.x.toFloat(), 0f, start,
          (box.x + box.width).toFloat(), 0f, end
        )
        g2.fillRoundRect(box.x, pad, box.width, innerH, h, h)

        // Shine
        g2.paint = GradientPaint(
          0f, 0f, Color(255, 255, 255, 45),
          0f, innerH.toFloat(), Color(255, 255, 255, 0)
        )
        g2.fillRoundRect(box.x, pad, box.width, innerH, h, h)
      } finally {
        g2.dispose()
      }
    }
  }
}