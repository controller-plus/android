package controller.plus

import android.Manifest
import android.app.ActivityManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.text.InputType
import android.view.Choreographer
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.min
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * The connection outlives the screen. Android builds a new screen for a change the controller does not
 * take in place (another language or display size), and that one goes on with the same game and seat.
 */
internal class LiveGame : ViewModel() { var session: ControllerSession? = null }

class MainActivity : ComponentActivity(), SensorEventListener {
  /** The gamepads connected to this phone that have been used, by Android's id for them. */
  private val physicalPads = mutableMapOf<Int, PhysicalAxes>()
  private val physicalListener = object : android.hardware.input.InputManager.InputDeviceListener {
    override fun onInputDeviceAdded(id: Int) {}
    override fun onInputDeviceChanged(id: Int) {}
    override fun onInputDeviceRemoved(id: Int) {
      if (physicalPads.remove(id) != null && ::session.isInitialized) { session.neutral(); pad.reset() }
    }
  }
  private lateinit var feedbackPlayer: FeedbackPlayer
  private lateinit var purchases: Purchases
  private lateinit var session: ControllerSession
  private lateinit var pad: ControllerPad
  /** The look's light follows the phone (LookTilt.kt), from the gravity sensor. */
  private val lookTilt by lazy { LookTiltDriver { pad.setShine(it) } }
  private var lookSensing = false
  private val lookGravity = object : SensorEventListener {
    override fun onSensorChanged(e: SensorEvent) { lookTilt.rotation = displayRotation(); lookTilt.feed(DeviceGravity.fromAndroid(e.values)) }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
  }
  private lateinit var bay: PairingBay
  private lateinit var root: Stage
  private lateinit var haptics: Haptics
  private lateinit var sensors: SensorManager
  private lateinit var remoteSensors: RemoteSensors
  private lateinit var remotePreferences: RemotePreferences
  private var usedRemote: RemoteMotion.Result? = null
  private var remoteBegan = 0L
  private var remoteProblem: AppStatus? = null
  private var remotePage=RemoteTelemetry.Page.POSE
  private val modeReporter=ControllerModeReporter()
  /** A game's choice of controller for its own play (Sky Slalom's Flight, a racket game's Remote).
   *  Never saved: when the game ends the player's own shape is back (Kaan, 18 Dec 2026). */
  private var gameMode: ControllerMode? = null
  private val currentMode: ControllerMode
    get() {
      if (bluetoothMode) return ControllerMode.GAMEPAD
      gameMode?.let { return it }
      if (ControllerMode.hasSaved(this)) return ControllerMode.saved(this)
      if (privateView.optString("kind") == "remote" || privateView.optString("motion") == "remote" ||
        privateView.optJSONArray("modes")?.optString(0) == "remote") return ControllerMode.REMOTE
      return ControllerMode.GAMEPAD
    }

  private var bluetooth: BluetoothGamepad? = null
  private var bluetoothMode = false
    set(value) { field = value; updateBack() }
  private var bluetoothHost: BluetoothDevice? = null
  private var started = false
  private var resumed = false
  private var focused = false
  /** True while this window is not in front and focused (the notification shade, a dialog, recents): input pauses. */
  private var inputPaused = true
  /** The phone's network (Wi-Fi or mobile data) and the once-a-launch mobile-data line. */
  private lateinit var networkWatch: NetworkWatch
  private var fakeCellular = false
  private var cellularHinted = false
  /** Connected to a game (for play time and the join event). */
  private var playing = false
  private val playReview = PlayReview()
  private var touchingController = false
  private fun liveGameControls(): Boolean {
    if (!playing || inputPaused || session.hostAvailable == false || session.surfaceSuspended || bluetoothMode || practice != null ||
        settingsMenu != null || bay.active || !focused || !resumed) return false
    return kind == "gamepad" || (kind == "surface" && !session.isComputer)
  }
  private fun played(input: Controls) {
    if (!liveGameControls()) return
    if (input.buttons.any { it > .5 }) VisitLog.shared.pressed()
    playReview.game.controls(input, SystemClock.elapsedRealtime())
  }
  /** Practice on the controller's own screen (no computer); its mode, controls and frame clock. */
  private var practice: PracticeGame? = null
    set(value) { field = value; updateBack() }
  private val practiceControls = Controls()
  private val practiceChanged: () -> Unit = { showPracticeControls() }
  /** Captures only (an emulator has no store price): the price the Pro screen shows. */
  private var capturePrice: String? = null
  /** The Pro screen while it is open (its rows refresh when a purchase lands). */
  private var proView: ProView? = null
  private var appGuide: AppGuide? = null
  /** The update prompt while it shows; another is never stacked on it. */
  private var updateDialog: android.app.Dialog? = null
  private var controllerPanel:ControllerPanel?=null

  private var kind = "entry"
    set(value) { field = value; refreshScanKey() }
  private var lastViewHint: String? = null
  private var viewKey = ""
  private var latest = JSONObject()
  private var privateView = JSONObject()
  private val gameModes = GameModeSelection()
  private var gameSurface: GameSurfaceView? = null
  private var legacyView: JSONObject? = null
  private var legacyChoicePage = 0
  private var selectedDial = 0
  /** A menu on the controller's LCD (settings, computers) while it is open. */
  private var savedThrottle = 0.0
  private var announcedMode = ""
  /** Smoothness and launch time of this window (app health); attached only while visible and Crash reports is on. */
  private var frameWatch: FrameWatch? = null
  private var settingsMenu: LCDMenu? = null
    set(value) { field = value; updateBack() }
  private var menuPrevious = Controls()
  private val lookStore get() = LookStore(prefs)
  private var previewingLook = false
  /** Where the next Pro page was opened from, for the paywall's own report: a mix or the finish list. */
  private var proSource: String? = null
  private val endLookPreview = Runnable { finishLookPreview() }
  /** A Pro look chosen in this menu without Pro: held, unsaved, until Back or Close asks once on the Get Pro page. */
  private val menuLooks = MenuLookHold<ControllerLook>()
  private var previewPixels = false
  private var previewSound: PressFeedback.Sound? = null
  private var tilt = false
  private var tiltReady = false
  private var tiltValue = 0.0
  /** The wheel or flight surface when that mode is chosen; the pad otherwise. */
  private var surface: DrawnSurface? = null
  private lateinit var motionSettings: MotionSettings
  private var fakeTiltWanted = false
  /** A gravity reading and its sensor time. */
  private class Reading(val g: DeviceGravity, val nanos: Long)
  /** The newest reading, replaced on the motion thread and taken once per display frame. */
  @Volatile private var newestGravity: Reading? = null
  private var usedGravity: Reading? = null
  private var motionThread: HandlerThread? = null
  private var motionOn = false
  private var fakeTiltBegan = 0L
  /** The LCD of the controller on screen: the pad's, or the wheel's or flight's. */
  private val lcd: LCDScreen get() = if (pad.console || pad.gameMenu != null) pad.screen else (if(::root.isInitialized)(root.getChildAt(0) as? ControllerLegacyPage)?.screen else null) ?: surface?.screen ?: pad.screen
  private var status = "Not connected"

  private val cream = Color.rgb(240, 231, 214)
  private val prefs get() = getPreferences(MODE_PRIVATE)
  /** Who may share typed names, words and drawings with other players (Google Play's Families rules). */
  private val sharing by lazy { Sharing.State(applicationContext.getSharedPreferences(localClassName, MODE_PRIVATE)) { today() } }
  private fun today() = java.util.Calendar.getInstance().let { it.get(java.util.Calendar.YEAR) to it.get(java.util.Calendar.MONTH) + 1 }
  private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

  // Screens that show the controller full screen: the home (with the pairing bay), the gamepad and "waiting".
  private val padScreen get() = kind in listOf("entry", "gamepad", "waiting", "bluetooth-pad", "surface")

  override fun onCreate(state: Bundle?) {
    super.onCreate(state)
    wideScreen = resources.configuration.smallestScreenWidthDp >= 600
    // Match the saved controller before loading catalogs, fonts or views.
    applyOrientation()
    // The language first: everything built below reads it. A language change in Android's
    // settings recreates this activity, which picks it up here again.
    L10n.configure(resources.configuration, applicationContext.assets, prefs.getString(LanguageOptions.KEY, null))
    DesktopWords.configure(applicationContext.assets)
    Fonts.init(assets)
    sharing.let { s -> Analytics.attributionAllowed = { s.age == Sharing.Age.OLDER } }
    Analytics.language = L10n.tag
    Analytics.start(this, captureRun(intent))
    frameWatch = FrameWatch(window)
    Analytics.onActiveChanged = healthListener
    onBackPressedDispatcher.addCallback(this, back)
    haptics = Haptics.get(this)
    feedbackPlayer = FeedbackPlayer(this)
    feedbackPlayer.notice = { root.welcome(it) }
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    window.decorView.setBackgroundColor(Color.BLACK)
    purchases = Purchases(this)
    purchases.onStatus = { message -> runOnUiThread { status = message; proView?.status(message); if (::bay.isInitialized && bay.active) bay.say(message) else if (::pad.isInitialized) lcd.say(message) } }
    val live = ViewModelProvider(this)[LiveGame::class.java]
    session = live.session ?: ControllerSession(applicationContext).also { live.session = it }
    session.volumeKeys = hasVolumeKeys
    purchases.onProofChanged = { session.submitEntitlement(it) }
    purchases.onChanged = {
      // Pro gained (bought or restored) while a held menu look waits: that exact look is kept, once.
      if (::pad.isInitialized && proAvailable) menuLooks.unlocked()?.let(::keepUnlockedLook)
      if (::pad.isInitialized) applySavedSkin()
      session.settingsChanged()
      pad.proActive = proAvailable
      proView?.refresh()
      refreshProRow()
    }
    purchases.onPurchased = { r -> Analytics.purchased(r.product, r.price, r.currency, r.order, r.token); proView?.celebrate() }
    purchases.accountId = { Analytics.storeAccount }
    pad = ControllerPad(this)
    pad.onShinyChange = { refreshLookTilt() }
    pad.onFacesChanged = { practice?.refresh(pad.labelSet, pad.theme) }
    bay = PairingBay(this, pad.screen)
    motionSettings = MotionSettings(this)
    sensors = getSystemService(SENSOR_SERVICE) as SensorManager
    remotePreferences = RemotePreferences(this)
    remoteSensors = RemoteSensors(sensors, Handler(mainLooper)) { event ->
      val remote = surface as? RemoteSurface
      if (remote != null && !inputPaused && settingsMenu == null) {
        val local = practice
        if (local == null) {
          session.event(event.name, JSONObject(event.payload))
          remote.gesture(event)
        } else if (event.name == "swing") {
          local.controls.swing((event.payload["power"] as Number).toDouble())
        }
      }
    }
    tilt = prefs.getBoolean("controller-tilt", false) && sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null
    root = Stage(this).apply {
      setBackgroundColor(Color.BLACK)
      followLanguage()
    }
    root.onContentDrawn = {
      pendingViewResult?.let { result ->
        if (settingsMenu == null && proView == null && appGuide == null) {
          pendingViewResult = null
          session.viewResult(result.first, result.second)
        }
      }
    }
    setContentView(root)
    pad.screen.onStatusTap = { showConnectionDetails() }
    session.journal.add("Controller+ Android opened. Waiting for a game or computer code.")

    bay.onScan = { scan() }
    bay.onPractice = { startPractice() }
    pad.onPractice = { startPractice() }
    pad.screen.practiceKeyDirection = { LCDPrompt.Toward.Up(.5f) }
    bay.onLeave = { leave(byPlayer = true) }
    pad.onMenu = { menuKey() }
    pad.onDisconnect = { leave(byPlayer = true) }
    pad.onGameRow = { row -> if (!inputPaused) { VisitLog.shared.pressed(); session.event("menu", JSONObject().put("row", row)) } }
    pad.onPro = { showPro() }
    pad.onWebsite = { showComputer() }
    pad.onLanguage = { showLanguage() }
    pad.onShare = { DesktopLink.share(this, "settings") }
    pad.onContact = { emailUs() }
    pad.proActive = proAvailable
    session.onComputers = { message ->
      refreshBayComputers()
      if (message != null) { if (bay.active) bay.say(message, 4.0) else { pad.hintFromGame = false; pad.hint = L10n.upper(message) } }
    }
    pad.onInput = { c ->
      val outbound = linkPresses.route(c, padLinkPaused())
      if (scanInput(c)) {
        // SELECT is the phone's own key before a game.
      } else if (inputPaused) {
        // Out of focus nothing is sent; the release went out when focus left.
      } else if (settingsMenu != null) {
        // The controller's own buttons drive its menus; in a game they go to the game.
        menuInput(c)
      } else if (bay.active && bay.mode == PairingBay.Mode.Pair) {
        homeInput(c)
      } else if (bluetoothMode) {
        bluetooth?.input(c.axes,c.buttons)
      } else if (practice != null) {
        practiceInput(c)
      } else if (outbound != null) {
        menuPrevious = c
        played(outbound)
        val next = if (pad.gameMenu != null) GameMenu.keys(outbound, FaceButtonLabels.acceptIndex(pad.labelSet)) else outbound.copy()
        if (tilt && tiltReady && pad.gameMenu == null) next.axes[0] = tiltValue
        session.controls = next
        session.sendInput()
      }
    }
    // Part buttons with no gamepad button of their own travel as one list (part-keys).
    pad.onParts = { held -> sendParts(held) }
    session.onDiagnostic = { VisitLog.shared.status(it?.code); refreshStatus(); closeLostGameMenu() }
    session.onIndicator = { if (!bluetoothMode && practice == null) pad.showConnection(it) }
    session.onConnection = { text -> if (!bluetoothMode) { pad.connectionText = text; status = text } }
    session.onStatus = { text ->
      if (!bluetoothMode) {
        status = text
        // The notice just given, by parts, so a computer's name in it follows the name rule.
        if (bay.active) session.statusShown?.takeIf { it.shownLine == text }?.let { bay.say(it.shownLineParts) } ?: bay.say(text)
        if (session.linkStatus?.code in listOf("N1","N2","N3","N5","L3")) feedbackPlayer.stop()
      }
    }
    feedbackPlayer.result = { session.event("feedback-result", it) }
    session.onReady = { ready ->
      playReview.pause()
      if (ready) firstGame.ready()
      logConnection(ready)
      if (!bluetoothMode) {
        if (ready) stopPractice(toHome = false)
        playing = ready
        dropGas()
        refreshScanKey()
        (surface as? RemoteSurface)?.screen?.remoteConnected=ready
        Analytics.playing(ready)
        if (ready && session.network == "cellular") remindCellular()
        if (ready) reportMotion()
        feedbackPlayer.setActive(ready)
        if (!ready) { modeReporter.joined();pendingViewResult = null; pauseInputDelivery(); pad.instruments = GamepadInstruments.NONE }
        closeLostGameMenu()
      }
    }
    session.onPlayer = { id -> if (!bluetoothMode) { showPlayer(GamepadInstruments.playerLabel(privateView)) { playerName(id) }; refreshRemoteLayout() } }
    session.onFrame = { type, frame -> receive(type, frame) }
    session.settingsRows = { ControllerSetting.reports(controllerSettings()) }
    session.onSettings = { applyControllerSettings(it) }
    // A game that is not trusted with settings may still ask for a shape: it lasts for this game only.
    session.onGameRequest = { set ->
      ControllerMode.entries.firstOrNull { it.id == set.optString("mode") }?.takeIf { it in gameModes.choices && it != currentMode }?.let {
        gameMode = it
        switchModeLive()
      }
    }
    // Once per new pairing; a reconnect or a return from the background is the same game.
    session.onJoined = {
      Analytics.track("join", VisitLog.shared.joined(session.joinRoute))
      Newcomer.here = false
    }
    session.onPing = { route, ms -> Perf.ping(route, ms) }
    session.onRetry = { Perf.reconnect() }
    session.onHost = { VisitLog.shared.host(it) }
    session.onResumed = { root.welcome(L10n.formatParts("Welcome back, {0}", arrayOf(L10n.playerPart(playerNameSetting())))) }
    networkWatch = NetworkWatch(this) { applyNetwork() }
    networkWatch.start()
    (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).registerInputDeviceListener(physicalListener, android.os.Handler(mainLooper))
    applySavedSkin()
    KeySounds.get(this).prepare()
    prepareBluetooth()
    applyPadStyle()
    applyLabels()
    firstGame.remembers(session.computers.all().size)
    showEntry()
    debugEntryPoints(intent)
    session.game?.let(feedbackPlayer::connect)
    openLink(intent, restored = state != null)
  }

  /** The dark theme, a fold or a keyboard that connects: the game goes on in this same screen. */
  override fun onConfigurationChanged(now: Configuration) {
    val wide = wideScreen
    super.onConfigurationChanged(now)
    wideScreen = now.smallestScreenWidthDp >= 600
    // A phone that unfolds becomes a tablet, whose orientation is a setting.
    if (wide != wideScreen && ::pad.isInitialized) applyOrientation()
  }
  private var wideScreen = false

  override fun onNewIntent(next: Intent) {
    super.onNewIntent(next)
    intent = next
    if (BuildConfig.DEBUG) next.getStringExtra("join")?.let { join(it) }
    openLink(next, restored = false)
  }

  /**
   * The computer's QR code as a link (https://controller.plus/j#…, QR-LINK-CONTRACT), scanned with the
   * phone's camera or tapped: Android opened the app with it (JoinLinkActivity), in every build. It
   * joins exactly as a scan in the app does. Only that link is taken from outside, and each one once:
   * a screen recreated with its state, or reopened from Recents, gets the same intent again.
   */
  private fun openLink(i: Intent, restored: Boolean) {
    if (i.action != Intent.ACTION_VIEW) return
    val link = i.dataString ?: return
    i.data = null
    if (restored || (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0 || !JoinLink.matches(link)) return
    // At once, before onStart: a controller coming back from the background then has a new game to
    // join instead of first reconnecting to the one it left (resumeConnection finds nothing suspended).
    val canonical = JoinLink.invitation(link)
    // A link cut off on its way says so, as a wrong QR code does.
    if (canonical == null || runCatching { Pairing.parse(canonical) }.isFailure) { session.showStatus(StatusCatalog.of("S2")); return }
    joinFromLink(canonical)
  }

  private fun joinFromLink(link: String) {
    playReview.reset()
    if (isFinishing || isDestroyed) return
    closeForLink()
    session.neutral()
    pad.reset()
    Analytics.track("qr_scan", mapOf("via" to "link"))
    join(link, "qr", way = VisitLog.Way.LINK)
  }

  /** What stands between a scan and the controller: the app's own scanner or ENTER CODE, a panel, the menu, Pro or the guide. */
  private fun closeForLink() {
    scanner?.takeIf { it.isShowing }?.dismiss()
    scanner = null
    codePanel?.takeIf { it.isShowing }?.leave()
    codePanel = null
    languagePicker?.dismiss()
    controllerPanel?.close()
    proView?.onClose?.invoke()
    appGuide?.onClose?.invoke()
    closeSettings()
    updateBack()
  }

  /** Screenshot and test entry points (debug builds only; people cannot pass these). */
  private fun debugEntryPoints(i: Intent) {
    if (!BuildConfig.DEBUG) return
    fakeTiltWanted = i.getBooleanExtra("fake-tilt", false)
    // Captures of the mobile-data mark and of the Pro screen (an emulator has no store price).
    if (i.getBooleanExtra("fake-cellular", false)) {
      fakeCellular = true
      applyNetwork()
    }
    i.getStringExtra("fake-price")?.let { capturePrice = it.take(48) }
    val game = i.getStringExtra("practice-game")
    val bot = i.getBooleanExtra("practice-bot", false)
    val result = i.getBooleanExtra("practice-result", false)
    if (i.getBooleanExtra("practice", false) || game != null || bot || result) {
      root.postDelayed({ if (!isDestroyed && !isFinishing) startPractice(game, bot, result) }, 800)
    }
    if (i.hasExtra("gas-springs")) motionSettings.gasStays = !i.getBooleanExtra("gas-springs", false)
    i.getStringExtra("mode")?.let {
      gameMode = null
      ControllerMode.save(this, ControllerMode.from(it))
      if (kind == "entry") showEntry()
    }
    i.getStringExtra("pose")?.let { raw ->
      val v = raw.split(",").mapNotNull { it.trim().toDoubleOrNull() }
      root.postDelayed({
        when (val s = surface) {
          is WheelSurface -> s.pose(v.getOrElse(0) { 0.0 }, v.getOrElse(1) { 0.0 }, v.getOrElse(2) { 0.0 }, v.drop(3).map { it.toInt() })
          is FlightSurface -> s.pose(v.getOrElse(0) { 0.0 }, v.getOrElse(1) { 0.0 }, v.getOrElse(2) { 0.0 }, v.drop(3).map { it.toInt() })
          else -> {}
        }
      }, 1200)
    }
    if(i.hasExtra("remote-hand"))remotePreferences.hand(i.getStringExtra("remote-hand") ?: "right")
    if(i.hasExtra("remote-stick"))remotePreferences.stick(i.getBooleanExtra("remote-stick",false))
    if(i.hasExtra("remote-buttons"))remotePreferences.buttons(i.getIntExtra("remote-buttons",2))
    refreshRemoteLayout()
    // Join-code lookups go to a stub on this phone or its computer (tests and captures only).
    JoinCode.testOrigin(i.getStringExtra("join-code-origin"))?.let { JoinCode.origin = it }
    i.getStringExtra("qa-status")?.let { code -> root.postDelayed({ session.showStatus(StatusCatalog.of(code)) },800) }
    i.getStringExtra("skin")?.let { pad.skinName = PadTheme.named(it).id }
    i.getStringExtra("pixel")?.let { pad.pixelFX = PixelFX.from(it) }
    i.getStringExtra("triggers")?.let { id ->
      PadLayout.Triggers.entries.firstOrNull { it.id == id }?.let { PadLayout.Triggers.save(this, it); pad.refreshLayout() }
    }
    i.getStringExtra("layout")?.let { id -> PadStyle.entries.firstOrNull { it.id == id }?.let { PadStyle.save(this, it); applyPadStyle() } }
    // A controller of the player's own, for checks and captures: {"left":..,"right":..,"shoulders":..}.
    i.getStringExtra("parts")?.let { raw -> runCatching { GamepadParts.normalize(JSONObject(raw)) }.getOrNull()?.let { p ->
      val named = GamepadParts.namedLayout(p); if (named == null) PadStyle.saveOwnParts(this, p)
      PadStyle.save(this, PadStyle.of(named) ?: PadStyle.PARTS); applyPadStyle()
    } }
    if (i.getBooleanExtra("complete", false)) pad.completeControls = true
    if (i.getBooleanExtra("two-buttons", false)) pad.twoButtons = true
    if (i.getBooleanExtra("analog", false)) pad.analog = true
    if (i.hasExtra("effects")) pad.animation = i.getBooleanExtra("effects", true)
    if (i.getBooleanExtra("show-controller", false) || i.getBooleanExtra("preview", false)) showPad()
    i.getStringExtra("press")?.let { raw ->
      val buttons = raw.split(",").mapNotNull { it.trim().toIntOrNull() }
      root.postDelayed({ pad.showPressed(buttons) }, 2200)
    }
    val cursor = i.getIntExtra("cursor", -1)
    if (cursor >= 0) root.postDelayed({ lcd.menu?.let { m -> m.cursor = cursor.coerceIn(0, m.rows.size - 1); lcd.invalidate() } }, 400)
    when (i.getStringExtra("screen")) {
      "surface" -> {
        val name = i.getStringExtra("demo") ?: "guess"
        captureDemo("surfaces", name)?.let {
          latest = it.optJSONObject("state") ?: JSONObject()
          render(it.getJSONObject("view"))
          gameSurface?.apply {
            captureInsets = !name.startsWith("{")
            language = "en"
            if (i.hasExtra("surface-time")) captureElapsed = i.getLongExtra("surface-time", 1100)
            requestApplyInsets()
          }
        }
      }
      "details" -> root.postDelayed({showConnectionDetails()},900)
      "report" -> root.postDelayed({reportProblem()},900)
      "contact" -> root.postDelayed({showContact()},900)
      "version" -> root.postDelayed({showVersion()},900)
      "computer" -> root.postDelayed({showComputer()},900)
      "worked" -> root.post { askIfItWorked() }
      "options" -> root.post { options(); i.getStringExtra("menu-group")?.let { id -> MenuGroup.entries.firstOrNull { it.name == id }?.let(::openGroup) } }
      "pro" -> root.post { showPro() }
      "waiting" -> { kind = "waiting"; pad.attract = true; showController(PairingBay.Mode.Waiting("Bumper Circuit", isName = true)) }
      "gamepad" -> { showPad(); captureSeat(i.getIntExtra("ping", 3)) }
      "computers" -> root.post { showComputers() }
      "scanner" -> root.post { openScanner() }
      "code" -> root.post { enterCode() }
      "guide" -> root.post { showGuide(); appGuide?.open(i.getIntExtra("guide-page",0)) }
    }
    if (i.getStringExtra("screen") != "surface") i.getStringExtra("demo")?.let { showDemo(it, i.getIntExtra("ping", 3)) }
    i.getStringExtra("join")?.let { join(it) }
  }

  /** Captures only: a game's view stands on the screen without a game. */
  private var captureGame = false
  /** Captures only: a view by its name in the debug assets, or as JSON of the same shape. */
  private fun captureDemo(folder: String, demo: String): JSONObject? =
    if (demo.startsWith("{")) JSONObject(demo) else JSONObject(assets.open("$folder/demos.json").bufferedReader().use { it.readText() }).optJSONObject(demo)
  /** Captures only: the controller of a player who is in a game, with this ping in milliseconds. */
  private fun captureSeat(ping: Int) {
    showPlayer(null) { "PLAYER 1" }
    pad.connectionText = "SAME WI-FI · $ping MS"
    pad.showConnection(ConnectionIndicator.of(ConnectionIndicator.State.CONNECTED, ping.toDouble()))
  }
  /** The Wheel and the Flight stick with a game's own buttons, and a game's open list, for pictures. */
  private fun showDemo(name: String, ping: Int) {
    val demo = captureDemo("cockpit", name) ?: return
    captureGame = true
    render(demo.getJSONObject("view"))
    captureSeat(ping)
    val held = demo.optJSONArray("held")?.let { list -> (0 until list.length()).map(list::getInt) } ?: return
    // After the window has its focus, which lets go of everything.
    root.postDelayed({ (surface as? WheelSurface)?.pose(0.0, 0.0, 0.0, held) }, 1200)
  }

  // Layout helpers for the screens that are not the controller (private game views, Bluetooth).

  private fun label(text: String, size: Float = 17f) = TextView(this).apply {
    this.text = text
    textSize = size
    setTextColor(Color.rgb(221, 216, 200))
    setPadding(0, dp(5), 0, dp(7))
    typeface = Fonts.rounded(if (size > 25) 900 else 600)
  }

  /** A chunky plastic key, the same family as the controller's buttons. */
  private fun button(text: String, style: String = "plastic", action: () -> Unit) = Button(this).apply {
    this.text = L10n.upper(text)
    isAllCaps = false
    typeface = Fonts.pixel(true)
    textSize = 14f
    val (top, bottom, ink) = when (style) {
      "red" -> Triple(Colors.hex("#ea5a50"), Colors.hex("#b72b2b"), Color.WHITE)
      "yellow" -> Triple(Colors.hex("#ffd35a"), Colors.hex("#e4a514"), Colors.hex("#3a2a05"))
      "dark" -> Triple(Colors.hex("#45444c"), Colors.hex("#2a2930"), cream)
      else -> Triple(Colors.hex("#efece4"), Colors.hex("#c9c5bb"), Colors.hex("#2c2b31"))
    }
    setTextColor(ink)
    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply { cornerRadius = dp(16).toFloat() }
    minHeight = dp(52)
    stateListAnimator = null
    setOnClickListener { PressFeedback.press(this@MainActivity, Haptics.Kind.SMALL); action() }
  }

  private fun field(hint: String) = EditText(this).apply {
    this.hint = L10n.upper(hint)
    setSingleLine(true)
    typeface = Fonts.pixel(false)
    setTextColor(Colors.hex("#c7e39b"))
    setHintTextColor(Colors.hex("#7f9a62"))
    background = GradientDrawable().apply { setColor(Colors.hex("#1f2b1d")); cornerRadius = dp(12).toFloat(); setStroke(dp(2), Colors.alpha(Color.BLACK, 0.6f)) }
    setPadding(dp(12), dp(10), dp(12), dp(10))
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
  }

  private fun column(title: String): LinearLayout {
    root.removeAllViews()
    val scroll = ScrollView(this).apply { setBackgroundColor(Color.BLACK) }
    val stack = LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(24), dp(20), dp(24), dp(30))
      showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
      dividerDrawable = GradientDrawable().apply { setSize(1, dp(12)) }
    }
    scroll.addView(stack)
    val page=ControllerLegacyPage(this).apply {
      onMenu={options()};onDisconnect={leave(byPlayer = true)}
      screen.player=title
      screen.onStatusTap={showConnectionDetails()}
      addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
      addView(hardware,LinearLayout.LayoutParams(-1,dp(128)))
    }
    root.addView(page, FrameLayout.LayoutParams(-1, -1))
    refreshStatus()
    scroll.setOnApplyWindowInsetsListener { v, insets ->
      if (Build.VERSION.SDK_INT >= 30) {
        val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        v.setPadding(b.left, b.top, b.right, b.bottom)
      }
      insets
    }
    if (title.isNotBlank()) stack.addView(label(title, 32f))
    return stack
  }

  private fun row(parent: LinearLayout) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    parent.addView(this, LinearLayout.LayoutParams(-1, -2))
  }

  private fun immersive(on: Boolean) {
    if (Build.VERSION.SDK_INT >= 30) {
      window.setDecorFitsSystemWindows(!on)
      window.insetsController?.let {
        it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (on) it.hide(WindowInsets.Type.systemBars()) else it.show(WindowInsets.Type.systemBars())
      }
    } else {
      @Suppress("DEPRECATION")
      window.decorView.systemUiVisibility = if (on) View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION else View.SYSTEM_UI_FLAG_VISIBLE
    }
    if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
  }

  // The controller screens

  private fun showEntry() {
    gameModes.clear()
    gameMode = null
    kind = "entry"
    pad.instruments = GamepadInstruments.NONE
    pad.cockpit = null
    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    showPlayer(null) { "CONTROLLER+" }
    pad.connectionText = tr("READY TO PAIR")
    pad.showConnection(ConnectionIndicator.of(ConnectionIndicator.State.OFF))
    refreshBayComputers()
    showController(PairingBay.Mode.Pair)
    pad.attract = true
  }

  /**
   * The controller full screen in the chosen mode (gamepad, wheel or flight), with the pairing bay
   * on its LCD when given. Every mode is the home screen's controller too, so a wheel can be tried
   * before any game is joined.
   */
  private fun showController(mode: PairingBay.Mode?) {
    applyOrientation()
    immersive(true)
    closeLostGameMenu()
    // An open menu keeps the console; the chosen controller comes back when it closes.
    val want = if(pad.console && settingsMenu!=null)ControllerMode.GAMEPAD else currentMode
    if (want == ControllerMode.GAMEPAD) {
      removeSurface()
      if (pad.parent !== root || root.childCount != 1) {
        root.removeAllViews()
        (pad.parent as? ViewGroup)?.removeView(pad)
        root.addView(pad, FrameLayout.LayoutParams(-1, -1))
      }
    } else if (surface?.mode != want) {
      installSurface(want)
    } else if (surface?.parent !== root || root.childCount != 1) {
      root.removeAllViews()
      surface?.let { (it.parent as? ViewGroup)?.removeView(it); it.visibility = View.VISIBLE; root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
    }
    bay.attach(lcd)
    if (mode != null) {
      if (!bay.active || bay.mode != mode) bay.show(mode)
      lcd.flash()
    } else if (bay.active) {
      bay.hide()
    }
    refreshStatus()
    refreshGameMenu()
  }

  // A game's own open list on the menu pad (GameMenu).

  /** The list the game has open. None on the Remote, which has no menu pad, nor for a game that cannot be
   *  reached: then the controller comes back and says what happened. */
  private fun gameList(): GameMenu? {
    if (kind != "gamepad" || bluetoothMode || practice != null || currentMode == ControllerMode.REMOTE) return null
    val reached = playing && session.hostAvailable != false && !session.surfaceSuspended
    return if (reached || BuildConfig.DEBUG && captureGame) GameMenu.from(privateView) else null
  }

  /**
   * While a game has a list open the menu pad stands in for the controller, and the controller comes back
   * when the list closes. No key is held from one to the other and no gas comes back on by itself; the
   * flight stick's lever stays where it was left.
   */
  private fun refreshGameMenu() {
    val list = gameList()
    // The app's own menu lies over both until it closes ([closeSettings]).
    if (pad.console) return showGameList(list)
    val turns = (list == null) != (pad.gameMenu == null)
    if (turns) {
      session.neutral(); pad.reset()
      physicalPads.values.forEach { it.turn() }
      root.crossFade { showGameList(list) }
    } else showGameList(list)
    // Also without a turn: a view can bring another controller under a list that stays open.
    coverSurface(list != null)
    if (!turns) return
    if (list == null) resendThrottle()
    refreshVolumeKeys()
  }

  /** Puts the game's list on the menu pad, or takes it away. Android's Back is the list's while it is there. */
  private fun showGameList(list: GameMenu?) { pad.gameMenu = list; updateBack() }

  /** A view opens a list; it closes with the game or the connection too. */
  private fun closeLostGameMenu() { if (gameList() == null) refreshGameMenu() }

  /** The pad stands over the wheel or the flight stick while a menu is open on it. The surface waits under it. */
  private fun coverSurface(covered: Boolean) {
    val under = surface ?: return
    if (covered == (under.visibility != View.VISIBLE)) return
    if (covered) {
      under.reset()
      // After the reset: a key that held the lever has given the player's own level back.
      savedThrottle = (under as? FlightSurface)?.throttle ?: 0.0
      under.visibility = View.INVISIBLE
      (pad.parent as? ViewGroup)?.removeView(pad)
      root.addView(pad, FrameLayout.LayoutParams(-1, -1))
      bay.attach(pad.screen)
    } else {
      under.visibility = View.VISIBLE
      root.removeView(pad)
      // The pad took the vibration with it: the keys that are back on the screen give it again.
      haptics.view = under
      bay.attach(under.screen)
    }
  }

  /** Wheel and flight take the pad's place; the pad keeps the state and mirrors it to them. */
  private fun installSurface(mode: ControllerMode) {
    removeSurface()
    root.removeAllViews()
    (pad.parent as? ViewGroup)?.removeView(pad)
    val next: DrawnSurface = when(mode) {
      ControllerMode.REMOTE -> RemoteSurface(this).apply {
        config=remotePreferences.resolve(privateView)
        selectPage(remotePage)
        onPageChanged={remotePage=it}
        motionEnabled=remotePreferences.motion
        onMotion={toggleRemoteMotion()}
        onClosePractice={closePractice()}
        onCenter = {
          val event = remoteSensors.center()
          if (practice != null) practice?.controls?.center()
          else session.event("remote-center",JSONObject(event.payload))
          remoteSensors.fresh()
        }
        disconnects = session.canDisconnect
      }
      ControllerMode.WHEEL -> WheelSurface(this)
      else -> FlightSurface(this)
    }
    next.screen.onStatusTap = { showConnectionDetails() }
    next.onMenu = { menuKey() }
    next.onPractice = { startPractice() }
    next.screen.practiceKeyDirection = {
      if (next is RemoteSurface) {
        val key = next.remoteLayout.motionKey
        val display = next.remoteLayout.lcd
        LCDPrompt.Toward.Down((key.centerX() - display.left) / display.width())
      } else LCDPrompt.Toward.Right
    }
    next.onDisconnect = { leave(byPlayer = true) }
    (next as? RemoteSurface)?.onScan = { scan() }
    // Input first: restoring the throttle sends it, so after the settings close the game has the
    // lever's position again instead of the neutral input the open settings sent.
    next.onInput = { surfaceInput(it) }
    if(next is FlightSurface)next.restoreThrottle(savedThrottle)
    pad.mirror = next
    root.addView(next, FrameLayout.LayoutParams(-1, -1))
    surface = next
    refreshLookTilt()
    refreshRemoteLayout()
    if(started) startSurfaceMotion()
  }

  private fun removeSurface() {
    val current = surface ?: return
    stopSurfaceMotion()
    current.reset()
    current.onInput = {}
    // The lever keeps its level, and no other controller goes on sending it.
    session.neutral()
    (current.parent as? ViewGroup)?.removeView(current)
    surface = null
    pad.mirror = null
    stopSurfaceMotion()
    refreshLookTilt()
  }

  /**
   * In menus the paddles (bumpers) move, A or START accepts a choice and moves on (or opens any
   * other row), B goes back; tilt, pedals and throttle never change a value. Otherwise input goes to the game.
   */
  private fun surfaceInput(c: Controls) {
    // Under a game's open list it only waits: the keys are the pad's.
    if (pad.gameMenu != null) return
    val outbound = linkPresses.route(c, padLinkPaused(), if (surface is FlightSurface) 7 else -1)
    if (scanInput(c)) return
    if (inputPaused) return
    if (settingsMenu == null && practice != null) return practiceInput(c)
    if (settingsMenu == null && bay.active && bay.mode == PairingBay.Mode.Pair) return homeInput(c)
    if (settingsMenu != null) {
      val m = Controls()
      c.buttons.copyInto(m.buttons)
      m.buttons[12] = maxOf(c.buttons[12], c.buttons[4])
      m.buttons[13] = maxOf(c.buttons[13], c.buttons[5])
      m.buttons[6] = 0.0
      m.buttons[7] = 0.0
      menuInput(m)
      return
    }
    if(bluetoothMode){bluetooth?.input(c.axes,c.buttons);return}
    if(outbound == null)return
    menuPrevious = c
    // Wheel and flight sensor callbacks have no touch stamp.
    if (touchingController || (c.at != null && (surface as? RemoteSurface)?.handlingTouch != false)) played(outbound)
    session.controls = outbound.copy()
    session.sendInput()
  }

  /** A new Mode while the settings are open: the menu stays on the big screen; the chosen controller appears when it closes. */
  private fun switchModeLive() {
    reportControlMode()
    if (!padScreen) return
    if (settingsMenu == null) {
      if (kind != "surface") {
        session.neutral(); pad.reset(); surface?.reset()
        showController(if (bay.active) bay.mode else null)
        practice?.let { startPractice() }
        refreshVolumeKeys()
      }
      return
    }
    val cursor = settingsMenu?.cursor ?: 0
    val menu = makeMenu()
    menu.cursor = minOf(cursor, menu.rows.size - 1)
    openMenu(menu)
  }

  /** Gravity for the wheel and flight, on the motion thread: each reading only replaces the newest. */
  private val gravityListener = object : SensorEventListener {
    override fun onSensorChanged(e: SensorEvent) { lastMotionSample = SystemClock.elapsedRealtime(); newestGravity = Reading(DeviceGravity.fromAndroid(e.values), e.timestamp) }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
  }

  /**
   * Tilt for the wheel and flight is pulled, not pushed: every display frame takes the newest
   * reading, turns it into the controller's state, turns the drawn wheel and sends, all in the
   * frame being drawn. Readings never queue behind a busy main thread, so the wheel can never
   * trail the hands or replay stale readings.
   */
  private val motionFrame = object : Choreographer.FrameCallback {
    override fun doFrame(frameTimeNanos: Long) {
      if (!motionOn) return
      Choreographer.getInstance().postFrameCallback(this)
      // Out of focus, or hidden behind a private screen, tilt sends nothing.
      val s = surface?.takeIf { it.isShown } ?: return
      if (inputPaused) return
      if (s is RemoteSurface) {
        val result=remoteSensors.fresh()
        if (practice != null) {
          practice?.controls?.gravity(result?.motion?.get("orientation"), s.display?.rotation ?: 0)
        } else if(result !== usedRemote) { usedRemote=result;s.sample(result) }
        return
      }
      if (BuildConfig.DEBUG && fakeTiltWanted) {
        // Captures and measurements: a steady sweep about level, through the sensor's path.
        val t = (frameTimeNanos - fakeTiltBegan) / 1e9
        val a = Math.toRadians(s.level) + sin(t * 0.9) * 0.45
        val up = 0.55 + sin(t * 0.6) * 0.2
        s.motion(DeviceGravity(cos(a) * 0.8, sin(a) * 0.8, -up), t)
        return
      }
      val reading = newestGravity ?: return
      if (SystemClock.elapsedRealtimeNanos()-reading.nanos >= 400_000_000L) { s.loseMotion(); return }
      if (reading === usedGravity) return
      usedGravity = reading
      s.motion(reading.g, reading.nanos / 1e9)
    }
  }

  private fun startSurfaceMotion() {
    stopSurfaceMotion()
    // The gamepad's tilt steering rests while the wheel or flight is out.
    sensors.unregisterListener(this)
    if(surface is RemoteSurface) {
      remoteSensors.detector.autoCentre=privateView.optString("kind")=="remote" && privateView.opt("autoCentre")==true
      remoteBegan=SystemClock.uptimeMillis()
      val thread=motionThread ?: HandlerThread("motion",Process.THREAD_PRIORITY_DISPLAY).also { it.start();motionThread=it }
      // Also behind an open menu: the Remote is back the moment it closes.
      if(remotePreferences.motion && !inputPaused) remoteSensors.start(Handler(thread.looper))
      remoteSensors.detector.setHand(remotePreferences.resolve(privateView).hand)
      motionOn=true
      Choreographer.getInstance().postFrameCallback(motionFrame)
      reportMotion()
      return
    }
    if (!(BuildConfig.DEBUG && fakeTiltWanted)) {
      val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
      val thread = motionThread ?: HandlerThread("motion", Process.THREAD_PRIORITY_DISPLAY).also { it.start(); motionThread = it }
      // 200 Hz, the most an app gets without a special permission: a fresh reading every frame,
      // even at 120 Hz.
      sensors.registerListener(gravityListener, sensor, 5_000, Handler(thread.looper))
    }
    fakeTiltBegan = System.nanoTime()
    motionOn = true
    Choreographer.getInstance().postFrameCallback(motionFrame)
  }

  private fun stopSurfaceMotion() {
    motionOn = false
    Choreographer.getInstance().removeFrameCallback(motionFrame)
    sensors.unregisterListener(gravityListener)
    if(::remoteSensors.isInitialized) remoteSensors.stop()
    (surface as? RemoteSurface)?.sample(null)
    usedRemote=null
    remoteProblem=null
    refreshStatus()
    newestGravity = null
    usedGravity = null
    if (tilt && surface == null && started && !bluetoothMode) startSensors()
  }

  private fun showPad(viaBluetooth: Boolean = false) {
    if (::root.isInitialized) root.post { refreshLookTilt() }
    kind = if (viaBluetooth) "bluetooth-pad" else "gamepad"
    pad.attract = false
    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    if (viaBluetooth) {
      pad.showConnection(ConnectionIndicator.bluetooth(bluetooth?.connected != null, bluetooth?.connecting == true))
      pad.cellular = false
      pad.instruments = GamepadInstruments.NONE
      pad.completeControls = true
      // Bluetooth is always the full controller, whatever a game asked for before.
      pad.compact = null
      pad.captions = emptyMap()
      // A Bluetooth gamepad is the standard one: A at the bottom, or the player's shapes.
      pad.labelSet = if (prefs.getString("controller-labels", "auto") == "playstation") FaceLabelSet.PLAYSTATION else FaceLabelSet.STANDARD
      pad.faceLabels = null
      showPlayer(null) { "BLUETOOTH" }
      pad.connectionText = bluetooth?.message ?: tr("Not connected.")
      pad.hintFromGame = false
      pad.hint = tr("MENU: BACK")
    } else {
      showPlayer(GamepadInstruments.playerLabel(privateView)) { if (session.displayPlayerId.isEmpty()) "CLASSIC" else playerName(session.displayPlayerId) }
    }
    showController(null)
  }

  private fun playerName(id: String): String {
    if (id.length > 1 && id[0] == 'p') id.drop(1).toIntOrNull()?.let { return tr("PLAYER {0}", it) }
    return id.uppercase()
  }
  /** The pad's player line: the game's [label] for this player (a name: capitals by the name
   *  rule), or the app's [words]. */
  private fun showPlayer(label: String?, words: () -> String) { pad.playerIsName = label != null; pad.player = label ?: words() }

  /**
   * D-pad (or stick) up and down pick a row, left and right change a choice, the green check key
   * or START accepts it and moves on (or opens a row that is not a choice), the red back key or
   * SELECT goes back.
   */
  private fun menuInput(c: Controls) {
    val was = menuPrevious
    menuPrevious = c
    fun pressed(i: Int) = c.buttons[i] > 0.5 && was.buttons[i] <= 0.5
    fun pushed(axis: Int, sign: Double) = c.axes[axis] * sign > 0.6 && was.axes[axis] * sign <= 0.6
    // The green check key accepts: the bottom button unless B is printed there; the red back key
    // is the other one.
    val confirm = FaceButtonLabels.acceptIndex(pad.labelSet)
    val cancel = 1 - confirm
    val screen = lcd
    if (pressed(12) || pushed(1, -1.0)) screen.move(-1)
    if (pressed(13) || pushed(1, 1.0)) screen.move(1)
    if (pressed(14) || pushed(0, -1.0)) { screen.adjust(-1, feedback = false); screen.hold(-1) }
    if (pressed(15) || pushed(0, 1.0)) { screen.adjust(1, feedback = false); screen.hold(1) }
    // Letting go of left or right ends a held bar's steps.
    if (c.buttons[14] <= 0.5 && c.buttons[15] <= 0.5 && kotlin.math.abs(c.axes[0]) <= 0.6 &&
      (was.buttons[14] > 0.5 || was.buttons[15] > 0.5 || kotlin.math.abs(was.axes[0]) > 0.6)) screen.hold(0)
    if (pressed(confirm) || pressed(9)) screen.confirm(feedback = false)
    if (pressed(cancel) || pressed(8)) screen.goBack(feedback = false)
  }

  /**
   * The home's keys (Kaan, 18 Dec 2026): SELECT is SCAN QR (handled in [disconnectInput], with the
   * other key that belongs to the phone), START is ENTER CODE, and the accept key plays on the
   * computer this phone used last, or scans when it remembers none: A, or Cross with shapes, the
   * key the LCD draws beside PLAY ON. On the Remote it is the main key, whose letter is A for both
   * letter choices. MENU opens everything else.
   */
  private fun homeInput(c: Controls) {
    val was = menuPrevious
    menuPrevious = c
    fun pressed(i: Int) = c.buttons[i] > 0.5 && was.buttons[i] <= 0.5
    val remote = (surface as? RemoteSurface)?.visibility == View.VISIBLE
    if (pressed(if (remote) 0 else FaceButtonLabels.acceptIndex(pad.labelSet))) {
      val last = session.computers.all().firstOrNull()
      if (last != null) connect(last) else scan()
    } else if (pressed(9)) enterCode()
  }

  private val firstGame by lazy {
    FirstGame(packageManager.getPackageInfo(packageName, 0).firstInstallTime, { prefs.getBoolean(Newcomer.KEY, false) }, { prefs.edit().putBoolean(Newcomer.KEY, true).apply() })
  }
  /** After somebody's first game, one question on the controller's own screen. */
  private fun askIfItWorked() {
    openMenu(LCDMenu(tr("Did it work?"), listOf(
      LCDMenu.Row(tr("Yes, it did"), tone = LCDMenu.Tone.PRIMARY, help = tr("Thank you. Have fun!"), key = "Yes, it did") { VisitLog.shared.worked(true); closeSettings() },
      LCDMenu.Row(tr("No"), help = tr("Tell us what went wrong. It takes a minute."), key = "No") { VisitLog.shared.worked(false); reportProblem() },
      LCDMenu.Row(tr("Skip"), help = tr("Back to the controller."), key = "Skip") { closeSettings() },
    ), footer = "A choose · B close", key = "Did it work?") { closeSettings() }.apply { asks = true })
  }

  /** MENU opens the menu; in the menu the same key is BACK: one step back, as B is. */
  private fun menuKey() {
    if (settingsMenu != null) lcd.goBack() else options()
  }

  /** What the home knows about remembered computers: how many, and the one played on last. */
  private fun refreshBayComputers() {
    val list = session.computers.all()
    val newcomer = list.isEmpty() && !prefs.getBoolean(Newcomer.KEY, false)
    if (newcomer != Newcomer.here) { Newcomer.here = newcomer; bay.refresh() }
    bay.computers = list.size
    bay.lastComputer = list.firstOrNull()?.name
  }

  /** Before a game SELECT is the lit SCAN QR key and START reads ENTER CODE, on every shape. */
  private fun refreshScanKey() {
    if (!::pad.isInitialized) return
    pad.scansOnSelect = joining && settingsMenu == null
    pad.offersPractice = canPractice && settingsMenu == null
    bay.offersPractice = pad.offersPractice
  }

  /** On the home before a game, with nothing being practised. */
  private val canPractice get() = joining && session.game == null && !session.canDisconnect
  private val joining get() = kind == "entry" && practice == null && !playing && !bluetoothMode

  /** The Remote's glass in the chosen look: its own green with the Classic screen, otherwise the chosen screen's colours. */
  private val remoteGlass get() = pad.theme.remotePalette.let { LCDScreen.Style(it.lcdBack, it.lcdInk, it.lcdGlow) }
  private fun openMenu(menu: LCDMenu) {
    settingsMenu = menu
    if (practice != null) {
      stopPracticeFrames()
      feedbackPlayer.stop()
      releasePracticeControls()
    }
    menuPrevious = Controls()
    session.neutral()
    pad.reset()
    refreshVolumeKeys()
    pad.attract = false
    enterConsole()
    val palette=pad.theme
    lcd.style=if(currentMode==ControllerMode.REMOTE)remoteGlass
      else LCDScreen.Style(palette.lcdBack,palette.lcdInk,palette.lcdGlow)
    lcd.clearMessage()
    lcd.menu = menu
    refreshStatus()
    lcd.flash()
  }

  /**
   * Menus get a big screen: the controller turns into the console shape (a wide handheld with a
   * big LCD, the D-pad, the green check key and the red back key); wheel and flight hand over to
   * it until the menu closes.
   */
  private fun enterConsole() {
    if (!padScreen || pad.console) return
    root.crossFade {
      coverSurface(true)
      pad.console = true
      applyOrientation()
    }
  }

  private fun closeSettings() {
    if (settingsMenu == null) return
    // A list that previews its highlight (the finishes) leaves nothing behind when it closes.
    if (settingsMenu?.onHighlight != null) showLook(shownLook)
    endMenu()
    lcd.menu = null
    if (kind == "surface") {
      pad.console = false
      mountGameSurface()
      refreshStatus()
      refreshVolumeKeys()
      return
    }
    physicalPads.values.forEach { it.turn() }
    // Back to the playing controller, in the Mode chosen while the menu was open.
    val modeChanged = padScreen && (surface?.mode ?: ControllerMode.GAMEPAD) != currentMode
    if (pad.console || modeChanged) root.crossFade {
      // With the list the game has open now: a Mode that was tried in between may have put it away.
      showGameList(gameList())
      pad.console = false
      if (modeChanged) showController(if (bay.active) bay.mode else null)
    }
    // Under a list the game has open the wheel or the flight stick stays covered.
    if (surface?.mode == currentMode && pad.gameMenu == null) {
      coverSurface(false)
      resendThrottle()
    }
    if (bay.active) bay.refresh()
    if (kind == "entry" && practice == null) pad.attract = true
    // Practice follows the controller: the game for the mode now showing, on its screen.
    practice?.let {
      if (it.mode != currentMode) startPractice()
      else {
        it.refresh(pad.labelSet, pad.theme)
        showPracticeControls()
        startPracticeFrames()
      }
    }
    refreshStatus()
    refreshVolumeKeys()
  }

  /** The throttle lever stays where the player left it while the menu, the notification shade or a
   *  dropped connection lets go of everything, so the game gets its position again afterwards. */
  /** In the older drawing view everybody but the artist watches: the game's picture is the whole one. */
  private fun watchesDrawing() = legacyView?.let { it.optString("kind") == "drawing" && !it.optBoolean("artist") } == true
  private fun resendThrottle() {
    if (settingsMenu != null) return
    (surface as? FlightSurface)?.resend()
    (surface as? WheelSurface)?.resend()
  }
  /** The wheel's gas goes to zero whenever a game, its connection or one of its rounds comes or goes: what
   *  stands on the screen is always what the game gets, and a car never drives off by itself. */
  private fun dropGas() { (surface as? WheelSurface)?.dropGas() }

  /** The menu pad is on the screen, with the app's own menu or with a game's open list. */
  private val menuOpen get() = settingsMenu != null || pad.gameMenu != null

  /** Clears the open menu (and a Pro finish that was only being previewed) from whichever LCD shows it. */
  private fun endMenu() {
    val menu = settingsMenu ?: return
    settingsMenu = null
    menuGroup = null
    // Left without Back or Close (a scan, a disconnect, a game taking over): a held Pro look goes, quietly.
    if (menuLooks.drop()) { previewingLook = false; showLook(keptLook) }
    if(previewPixels && !proAvailable) { pad.pixelFX=PixelFX.OFF;lcd.say(tr("Button sparks is part of Pro")) }
    previewPixels=false
    previewSound=null
    session.settingsChanged()
    for (screen in listOfNotNull(pad.screen, surface?.screen)) if (screen.menu === menu) screen.menu = null
  }

  /** A game screen or Bluetooth replaces the controller: drop any open menu without its close actions. */
  private fun dropMenu() {
    endMenu()
    pad.console = false
    showGameList(null)
  }

  private val proAvailable get() = (BuildConfig.PRO_PREVIEW && !intent.getBooleanExtra("free-preview",false)) || purchases.entitled

  private fun showComputers() {
    session.neutral()
    if (!padScreen) showController(null)
    val list = session.computers.all()
    // Each computer's name by the name rule: KAAN ADLI KİŞİNİN MACBOOK PRO'SU, MINI PC.
    val rows = list.map { computer -> LCDMenu.Row(computer.name, value = { lastPlayed(computer.lastUsed) }, adjustable = false) { computerMenu(computer) }
      .apply { titleParts = listOf(L10n.namePart(computer.name)) } }.toMutableList()
    rows.add(LCDMenu.Row(tr("Scan a new one"), tone = LCDMenu.Tone.PRIMARY) { closeSettings(); scan() })
    // One step back is the menu, on the row this list was opened from.
    rows.add(LCDMenu.Row(tr("Back")) { returnToLookRow("My computers") })
    openMenu(LCDMenu(if (list.isEmpty()) tr("No computers yet") else tr("My computers"), rows, footer = "A play · B back") { returnToLookRow("My computers") })
  }

  private fun computerMenu(computer: RememberedComputer) {
    openMenu(LCDMenu(computer.name, listOf(
      LCDMenu.Row(tr("PLAY"), tone = LCDMenu.Tone.PRIMARY) { closeSettings(); connect(computer) },
      LCDMenu.Row(tr("Forget"), tone = LCDMenu.Tone.DANGER) {
        // Forgetting the computer this phone is on ends that connection: back to the home screen,
        // not a controller that reaches nothing.
        val connected = kind != "entry" && session.computerId == computer.id
        session.unpair(computer.id)
        if (connected) { closeSettings(); leave() }
        refreshBayComputers()
        lcd.say(L10n.formatParts("Forgot {0}", arrayOf(L10n.Name(computer.name))))
        showComputers()
      },
      LCDMenu.Row(tr("Back")) { showComputers() },
    ), footer = computer.os.uppercase()) { showComputers() }.apply { titleIsName = true })
  }

  private fun lastPlayed(at: Long): String {
    val days = ((System.currentTimeMillis() - at) / 86_400_000L).toInt()
    return if (days <= 0) tr("Today") else if (days == 1) tr("1 day") else tr("{0} days", days)
  }

  /** One tap back to a computer this phone remembers. */
  private fun connect(computer: RememberedComputer, named: Boolean = false) {
    stopPractice()
    playReview.reset()
    val asks = if (!named && nameNeedsAge()) "age" else null
    VisitLog.shared.trying(VisitLog.Way.AGAIN, desktop = true, asks = asks)
    if (asks != null) { askAge({ connect(computer, true) }, { connect(computer, true) }); return }
    try {
      session.computers.secret(computer.id)?.let { feedbackPlayer.connect(Pairing.remembered(computer, it)) }
      session.connect(computer, playerNameSetting())
      refreshScanKey()
      viewKey = ""
      if (bay.active) bay.say(L10n.formatParts("CONNECTING TO {0}", arrayOf(L10n.Name(computer.name))), 3.0)
    } catch (_: Exception) {
      bay.say(tr("THAT COMPUTER NEEDS A NEW SCAN"))
      haptics.play(Haptics.Kind.WARNING)
    }
  }

  /** The name the game and the other players get: a typed name only once it may be shared (Sharing), else this phone's nickname. */
  private fun playerNameSetting() = sharing.shown(prefs.getString("name", null))
  /** A typed name is saved but nobody has answered the age question yet. */
  private fun nameNeedsAge() = prefs.getString("name", null)?.let { it.isNotBlank() && !Sharing.isNickname(it) } == true && sharing.age == Sharing.Age.UNKNOWN

  /** The game that picked a shape for its own play is over: the player's own shape comes back. */
  private fun endGameMode() {
    val was = gameMode ?: return
    gameMode = null
    if (was == currentMode || !padScreen || settingsMenu != null || kind == "surface") return
    session.neutral(); pad.reset(); surface?.reset()
    showController(if (bay.active) bay.mode else null)
  }

  private fun leave(byPlayer: Boolean = false) {
    val eligible = byPlayer && liveGameControls() && playReview.game.qualifies(SystemClock.elapsedRealtime()) &&
      sharing.age == Sharing.Age.OLDER
    playReview.reset()
    Perf.linkFlush()
    feedbackPlayer.setActive(false)
    root.clearNotice()
    pad.screen.clearMessage()
    pad.reset()
    surface?.reset()
    gameSurface?.cancelTouches()
    VisitLog.shared.left()
    session.close(forgetSeat = true)
    stopPractice(toHome = false)
    gameWantsComplete = false
    // The game's view (its compact pad, captions, letters and player's colour) leaves with the game.
    privateView = JSONObject()
    pad.playerColor = null
    legacyView = null
    volumeWords = ""; volumeSaid.clear()
    applyLabels()
    applyPadStyle()
    showEntry()
    refreshVolumeKeys()
    // Without Usage data nobody would read the answer. One question at a time: the Play review waits for another game.
    if (byPlayer && firstGame.over() && Analytics.enabled) askIfItWorked()
    else if (eligible) playReview.afterLeaving(this) {
      resumed && focused && !inputPaused && !isFinishing && !isDestroyed && hasWindowFocus() &&
        kind == "entry" && !playing && !bluetoothMode && bay.active && bay.mode == PairingBay.Mode.Pair &&
        settingsMenu == null && practice == null && scanner?.isShowing != true && codePanel?.isShowing != true &&
        controllerPanel?.dialog?.isShowing != true && updateDialog?.isShowing != true &&
        sharing.age == Sharing.Age.OLDER
    }
  }

  override fun dispatchTouchEvent(event: MotionEvent): Boolean {
    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> { playReview.cancel(); touchingController = true }
      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touchingController = false
    }
    if (event.actionMasked == MotionEvent.ACTION_DOWN && bay.offersPractice) bay.touched(held = true)
    val handled = super.dispatchTouchEvent(event)
    if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
      if (bay.offersPractice) bay.touched()
    }
    return handled
  }

  override fun dispatchKeyEvent(event: KeyEvent): Boolean {
    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
      playReview.cancel()
      if (bay.offersPractice) bay.touched()
    }
    volumeKey(event)?.let { if (volumeKeys.event(it, event.action == KeyEvent.ACTION_DOWN, event.repeatCount > 0, volumeJob(it), event.eventTime, SystemClock.uptimeMillis())) return true }
    return super.dispatchKeyEvent(event)
  }

  // The phone's volume buttons as controller buttons (VolumeKeys).

  private val volumeKeys = VolumeKeys({ ms, run -> root.postDelayed(run, ms) }, ::pressVolume)
  /** The phone's own volume button this event is about; a headset's and a keyboard's stay volume buttons. */
  private fun volumeKey(event: KeyEvent): VolumeKeys.Key? {
    val key = when (event.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> VolumeKeys.Key.UP; KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeKeys.Key.DOWN; else -> return null }
    val device = event.device ?: return key
    if (Build.VERSION.SDK_INT >= 29 && device.isExternal || device.name.contains("headset", ignoreCase = true) || device.name.contains("jack", ignoreCase = true)) return null
    return key
  }
  /** This phone has volume buttons. */
  private val hasVolumeKeys by lazy { listOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN).all(KeyCharacterMap::deviceHasKey) }
  /** What the game gives the keys to do. A Bluetooth controller has no game that could ask. */
  private val volumeWish get() = if (bluetoothMode) emptyMap() else VolumeKeys.wish(privateView)
  /** The button [key] stands for by the player's [choice]: a standard button's name, on a game's own
   *  screen the id of one of its keys. Null when the controller that is up does not have it: the key
   *  then keeps changing the volume, because nothing may exist only on a volume key. */
  private fun volumeButton(key: VolumeKeys.Key, choice: VolumeKeys.Choice = motionSettings.volumeKeys): String? {
    val button = VolumeKeys.button(key, choice, volumeWish) ?: return null
    if (kind == "surface") {
      val screen = gameSurface ?: return null
      return if (choice == VolumeKeys.Choice.GAME) button.takeIf { screen.keyName(it) != null } else VolumeKeys.index(button)?.let(screen::keySending)
    }
    val index = VolumeKeys.index(button) ?: return null
    return button.takeIf { surface?.draws(index) ?: pad.draws(index) }
  }
  /** What [key] presses now. Null while it changes the volume: with a menu or a page open, before a
   *  game, while the game does not answer, and in the background. */
  private fun volumeJob(key: VolumeKeys.Key): String? {
    if (inputPaused || menuOpen) return null
    val reachesAGame = if (bluetoothMode) kind == "bluetooth-pad" && bluetooth?.connected != null
      else practice != null || playing && session.hostAvailable != false && !session.surfaceSuspended && !bay.active && (kind == "gamepad" || kind == "surface")
    return if (reachesAGame) volumeButton(key) else null
  }
  private fun pressVolume(key: VolumeKeys.Key, button: String, down: Boolean, at: Long): Boolean {
    // Numbers no finger has.
    val pointer = -1000 - key.ordinal
    if (!down) {
      // Whichever controller holds it: another one may be up by now.
      gameSurface?.volumeUp(pointer, at); surface?.volumeUp(pointer, at); pad.volumeUp(pointer, at)
      return true
    }
    if (kind == "surface") return gameSurface?.volumeDown(pointer, button, at) == true
    val index = VolumeKeys.index(button) ?: return false
    return surface?.volumeDown(pointer, index, at) ?: pad.volumeDown(pointer, index, at)
  }
  /** What the game does with the keys, in the words of its controller; "" while it does nothing with them. */
  private var volumeWords = ""
  private fun readVolumeWords() {
    // The menu stands on a controller of its own.
    if (menuOpen) return
    volumeWords = VolumeKeys.words(VolumeKeys.Key.entries.mapNotNull { key ->
      volumeButton(key, VolumeKeys.Choice.GAME)?.let { key to volumeName(it) }
    }.toMap())
  }
  /** The game's own word for [button], or what is printed on it, in capitals. */
  private fun volumeName(button: String): String {
    if (kind == "surface") return L10n.englishCapitals(gameSurface?.keyName(button).orEmpty())
    val index = VolumeKeys.index(button) ?: return ""
    val word = pad.faceLabels?.getOrNull(index)?.takeIf { it.length > 2 } ?: pad.captions[button]
    return if (word != null) L10n.englishCapitals(word) else L10n.upper(surface?.printedName(index) ?: pad.printedName(index))
  }
  /** The jobs this game has been heard to give: each is said once. */
  private val volumeSaid = mutableSetOf<Map<VolumeKeys.Key, String>>()
  /** After a view, another controller, a menu or a pause: a held key whose button has gone lets go.
   *  A job the game gives the keys is said once on the display, after the name of its screen. */
  private fun refreshVolumeKeys() {
    volumeKeys.follow(SystemClock.uptimeMillis(), ::volumeJob)
    val wish = volumeWish
    if (wish.isEmpty() || menuOpen || !hasVolumeKeys || motionSettings.volumeKeys != VolumeKeys.Choice.GAME || !volumeSaid.add(wish)) return
    // A screen with the game's words on its glass has no name before them ([announceMode]).
    val named = kind != "surface" || gameSurface?.hasWords != true
    root.postDelayed({
      readVolumeWords()
      if (wish != volumeWish || volumeWords.isEmpty() || menuOpen || inputPaused || bay.active) volumeSaid -= wish
      else if (kind == "surface") gameSurface?.say(volumeWords, 4.0, fromGame = true)
      else lcd.say(volumeWords, 4.0, fromGame = true)
    }, if (named) 2700 else 300)
  }

  private var selectWasDown = false
  /** On the home, before a game, SELECT is the phone's own SCAN QR. (DISCONNECT, when a game has gone, is
   *  a key of its own and never a button 8: [ControllerPad.onDisconnect] and [DrawnSurface.onDisconnect].) */
  private fun scanInput(c: Controls): Boolean {
    val down = c.buttons[8] > .5
    val fresh = down && !selectWasDown
    selectWasDown = down
    if (inputPaused || settingsMenu != null || !pad.scansOnSelect || !fresh) return false
    scan()
    return true
  }

  /** Settings on the controller's LCD, opened with the MENU key. */
  private fun refreshRemoteLayout() {
    val config=remotePreferences.resolve(privateView)
    (surface as? RemoteSurface)?.let { remote ->
      remote.config = if (practice != null) RemoteConfig(hand = config.hand) else config
      val prompt=privateView.optJSONObject("centre")?.optString("prompt").orEmpty()
      remote.screen.centrePrompt=prompt.takeIf {it.length<=48 && it.none {c->Character.getType(c) in listOf(Character.CONTROL.toInt(),Character.FORMAT.toInt())}}.orEmpty()
      remote.pointing=privateView.optString("hold")=="point"
      // A line-up's target on the game's screen: the aim glass shows a person aiming at it.
      remote.aimAt=privateView.optJSONArray("aimAt")?.takeIf {it.length()==2}?.let {a->doubleArrayOf(a.optDouble(0),a.optDouble(1))}?.takeIf {it.all {n->n.isFinite() && n in 0.0..1.0}}
      remote.motionEnabled=remotePreferences.motion
      remote.screen.remoteConnected=playing
      // The game's label for the player, or the player's name: the nickname by the name rule, the
      // player's own name in the phone's language (PlayerLine.remote).
      val (line,isName)=PlayerLine.remote(GamepadInstruments.playerLabel(privateView),Plain.text(playerNameSetting(),"",80),playing,session.displayPlayerId)
      remote.screen.playerIsName = isName
      remote.screen.player = line
    }
    remoteSensors.detector.setHand(config.hand)
    remoteSensors.detector.autoCentre=privateView.optString("kind")=="remote" && privateView.opt("autoCentre")==true
    refreshStatus()
  }
  /** A stopped stream retries even when the saved preference was already on. */
  private fun toggleRemoteMotion() {
    val code=(surface as? RemoteSurface)?.motionGlass?.offCode
    if(remoteProblem?.code in listOf("M1","M2") || code in listOf("M1","M2")) {showRemoteMotionHelp();return}
    val stopped=remoteSensors.fresh()==null && (code in listOf("M3","M4") || SystemClock.uptimeMillis()-remoteBegan>=1200)
    setRemoteMotion(!remotePreferences.motion || stopped)
  }
  private fun setRemoteMotion(enabled:Boolean) {
    remotePreferences.motion=enabled
    (surface as? RemoteSurface)?.motionEnabled=enabled
    if(surface is RemoteSurface)startSurfaceMotion()
  }
  private fun showRemoteMotionHelp() {
    controllerPanel?.close()
    val panel=ControllerPanel(this,tr("Remote motion"),
      tr("Tap MOTION to turn motion on or off. If readings stop, tap MOTION to restart them.\n\nIf you enabled Sensors off in Android's Quick Settings, turn that tile off, return here and tap MOTION to retry. Not every phone has this tile.\n\nVIEW cycles PHONE 3D, TURN SPEED °/s and ACCELERATION g. °/s means degrees turned in one second. g means acceleration compared with gravity; a resting phone reads about zero.\n\nTap CENTER, or hold it for half a second, to set forward. Tilt stays visible. Drag the motion LCD to aim when motion is off."))
    panel.lcd.style=remoteGlass
    panel.actions(ControllerPanel.Action(tr("Retry motion")){panel.close();setRemoteMotion(true)},
      ControllerPanel.Action(tr("Close")){panel.close()})
    controllerPanel=panel.show()
  }
  private var linkWasPaused=false
  private fun refreshStatus() {
    val primary=session.currentStatus ?: remoteProblem
    val suspended=session.surfaceSuspended
    if (suspended != linkWasPaused) dropGas()
    if (suspended) pauseInputDelivery() else if (linkWasPaused) resendThrottle()
    linkWasPaused=suspended
    val secondary=session.notice?.takeIf { it != primary }
    val remote=surface as? RemoteSurface
    pad.screen.status=primary
    surface?.screen?.status=if(remote!=null)session.currentStatus else primary
    pad.screen.statusOverMenu=bay.active && settingsMenu==null
    surface?.screen?.statusOverMenu=bay.active && settingsMenu==null
    pad.selectDisconnects=session.canDisconnect
    remote?.disconnects=session.canDisconnect
    refreshScanKey()
    remote?.showStatus(primary,secondary)
    gameSurface?.status=primary
    gameSurface?.actionsSuspended=session.surfaceSuspended || settingsMenu!=null || inputPaused
    gameSurface?.disconnectAvailable=session.canDisconnect
    (root.getChildAt(0) as? ControllerLegacyPage)?.let {
      it.screen.status=primary;it.screen.connection=pad.connectionText
      it.disconnectAvailable=session.canDisconnect
      it.actionsSuspended=session.surfaceSuspended || settingsMenu!=null || inputPaused
    }
    val code=primary?.code
    if(surface is RemoteSurface) surface?.screen?.hint=code.orEmpty()
  }
  private fun actOnStatus(code:String) {
    when(code) {
      "S1" -> startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))
      "S2","S3","J2","J3","J4","L3","L5" -> scan()
      "V1" -> startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://controller.plus/update?platform=android")))
      "V2" -> startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://controller.plus/downloads")))
      else -> options()
    }
  }
  private fun showConnectionDetails() {
    // The app's words, and English as written: a computer's or game's notice, the route's values
    // and the steps (diagnostics, copied into support mail), which keep English letter forms.
    val parts=buildList {
      val status=session.currentStatus?.let { if(it.code == "J1") StatusCatalog.of("J1") else it }
      addAll(status?.shownLineParts ?: listOf(L10n.Part(tr("Ready"),true)))
      remoteProblem?.let { add(L10n.Part("\n",true));addAll(it.shownLineParts) }
      session.notice?.takeIf {it!=session.currentStatus}?.let { add(L10n.Part("\n",true));addAll(it.shownLineParts) }
      add(L10n.Part("\n\n",true));addAll(session.connectionDisplayParts)
      add(L10n.Part("\n\n",true))
      val steps=session.journal.text()
      // The steps are English, with a computer's name in them by the name rule.
      if(steps.isEmpty())add(L10n.Part(tr("No connection steps yet."),true))
      else addAll(L10n.englishWithNames(steps,session.computers.all().map {it.name}+listOfNotNull(session.targetName)))
    }
    val text=parts.joinToString("") {it.text}
    controllerPanel?.close()
    val panel=ControllerPanel(this,tr("Connection details"),text)
    panel.lcd.show(parts)
    if(currentMode==ControllerMode.REMOTE)panel.lcd.style=remoteGlass
    // The address in sight from connection trouble: a plain email, or the report with details.
    panel.note(tr("Contact"),tr("Email {0}.",ProblemReport.EMAIL))
    panel.actions(*buildList {
      if (session.canRetryDirect) add(ControllerPanel.Action(tr("Retry")) {
        panel.close()
        session.retryDirect()
      })
      add(ControllerPanel.Action(tr("Copy details")) {
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Connection details",text))
        panel.note(tr("Details copied"),tr("Paste them into your message."))
      })
      add(ControllerPanel.Action(tr("Report a problem")){panel.close();reportProblem()})
      add(ControllerPanel.Action(tr("EMAIL")) {
        SupportEmail.start({ SupportEmail.open(this@MainActivity) }) { panel.note(tr("Mail could not open"),ProblemReport.EMAIL) }
      })
      val code=(session.currentStatus ?: remoteProblem)?.code
      val action=when(code){"S1"->tr("Open Settings");"S2","S3","J2","J3","J4","L3","L5"->tr("Scan a code");"V1","V2"->tr("Update");"M3","M4","M5"->tr("Settings");else->null}
      if(action!=null&&code!=null)add(ControllerPanel.Action(action){panel.close();actOnStatus(code)})
      add(ControllerPanel.Action(tr("Close")){panel.close()})
    }.toTypedArray())
    controllerPanel=panel.show()
  }
  /** The controller in sight: the pad while it stands over the wheel or the flight stick. */
  private val shownController: View get() = surface?.takeIf { it.visibility == View.VISIBLE } ?: pad
  private fun reportProblem() {
    if(settingsMenu!=null) {
      closeSettings()
      // Closing Settings may replace the console with the selected controller.
      // Wait for its layout before capturing it or the attachment would be unavailable.
      root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
          val controller=shownController
          if(controller.width<=0 || controller.height<=0 || controller.isLayoutRequested)return true
          root.viewTreeObserver.removeOnPreDrawListener(this)
          root.post { if(!isFinishing && !isDestroyed) reportProblem() }
          return true
        }
      })
      root.invalidate()
      return
    }
    val c=ProblemContext("Controller+ ${AppVersion.name} (${AppVersion.code})",Build.VERSION.RELEASE,
      "${Build.MANUFACTURER} ${Build.MODEL}",session.network,
      if(playing)connectedName else "Not connected",session.targetVersion,session.routeSummary,
      session.displayPlayerId.removePrefix("p"),currentMode.title)
    val issue=session.currentStatus ?: remoteProblem
    val image=if(padScreen && kind!="surface" && settingsMenu==null)ProblemReporter.screenshot(shownController,lcd) else null
    controllerPanel?.close()
    controllerPanel=ProblemReporter(this).show(ProblemReport.subject(issue?.code),ProblemReport.parts(c,issue,session.journal),image)
  }
  /** The address printed under the menu console's screen: an email to it, or the Contact page with
   *  the address and Copy email when no mail app takes it. Before the first game the Contact page
   *  comes first: whoever writes then is most often looking for the code, and it says where that is. */
  private fun emailUs() {
    pad.reset()
    if (Newcomer.here) { showContact(); return }
    SupportEmail.start({ SupportEmail.open(this) }) { showContact(mailUnavailable = true) }
  }

  private fun showContact(mailUnavailable: Boolean = false) {
    controllerPanel?.close()
    val panel=ControllerPanel(this,tr("Contact & desktop"),tr("Questions or a problem?\n{0}\n\nFor a bug, tell us what happened. Add a screenshot if you can.\n\nPlay on your computer\nInstall Controller+ on your Mac, Windows or Linux computer. Scan its QR code with this phone, then play a game that takes a controller or game keys.\n\ncontroller.plus/downloads",ProblemReport.EMAIL))
    if(mailUnavailable)panel.note(tr("Mail could not open"),ProblemReport.EMAIL)
    else if(Newcomer.here)panel.note(tr("Scan QR code"),Newcomer.scan())
    panel.actions(
      // An email to the address on show, apart from the report: nothing is attached.
      ControllerPanel.Action(tr("EMAIL"),ControllerPanel.Action.GO) {
        SupportEmail.start({ SupportEmail.open(this) }) { panel.note(tr("Mail could not open"),ProblemReport.EMAIL) }
      },
      ControllerPanel.Action(tr("Copy email")) {
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Controller+ email",ProblemReport.EMAIL))
        panel.note(tr("Email copied"),ProblemReport.EMAIL)
      },
      ControllerPanel.Action(tr("Downloads")){try {startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://controller.plus/downloads")))}catch(_:android.content.ActivityNotFoundException){panel.note(tr("Desktop app"),tr("Open controller.plus/downloads on your computer."))}},
      ControllerPanel.Action(tr("Report a problem")){panel.close();reportProblem()},
      ControllerPanel.Action(tr("Close")){panel.close()})
    controllerPanel=panel.show()
  }
  /** WEBSITE / APP: how to play on a computer with this phone, drawn, with the link for that computer
   *  and the scanner for its code. Opened over the scanner, it leads back there ([onBack]). */
  private fun showComputer(onBack: (() -> Unit)? = null) {
    controllerPanel?.close()
    pad.reset()
    val panel = ControllerPanel(this, tr("Play on your computer"), tr("The game runs on your computer. Nothing to install there."), picture = ComputerWay(this))
    panel.actions(
      // The link goes to the computer the way this phone sends things: a message, an email, Quick Share.
      ControllerPanel.Action(tr("SEND LINK"), Colors.hex(DesktopLink.TEAL), ink = Color.WHITE) { DesktopLink.share(this, "computer") },
      ControllerPanel.Action(tr("SCAN QR"), Colors.hex(ComputerPage.GREEN), ink = Colors.hex(ComputerPage.GREEN_INK)) { panel.close(); if (onBack == null) { closeSettings(); scan() } },
      ControllerPanel.Action(tr("OPEN ON PHONE")) { DesktopLink.open(this, "computer") },
      ControllerPanel.Action(tr("CLOSE")) { panel.close() })
    onBack?.let { back -> panel.dialog.setOnDismissListener { back() } }
    controllerPanel = panel.show()
  }
  /** The installed version as one line, without parentheses when there is no version code. */
  private fun versionLine() = if (AppVersion.code > 0) "Controller+ ${AppVersion.name} (${AppVersion.code})" else "Controller+ ${AppVersion.name}"
  /** The version line and the address. The install ID for data requests sits apart and Copy never takes it. */
  private fun showVersion() {
    controllerPanel?.close()
    val line = versionLine()
    val id = if (Analytics.install.isEmpty()) "" else "\n\nID " + Analytics.install
    val panel = ControllerPanel(this, tr("Version"), line + "\n\n" + ProblemReport.EMAIL + id)
    // The version, address and ID are English as written.
    panel.lcd.show(listOf(L10n.Part(line + "\n\n" + ProblemReport.EMAIL + id, false)))
    panel.actions(
      ControllerPanel.Action(tr("Copy")) {
        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Controller+ version", line))
        panel.note(tr("Details copied"), line)
      },
      // An email to the address with only a subject; with no mail app the address is shown instead.
      ControllerPanel.Action(tr("EMAIL"), ControllerPanel.Action.GO) {
        SupportEmail.start({ SupportEmail.open(this) }) { panel.note(tr("Mail could not open"), ProblemReport.EMAIL) }
      },
      ControllerPanel.Action(tr("Close")) { panel.close() })
    controllerPanel = panel.show()
  }

  private var languagePicker: LanguagePicker? = null
  private fun showLanguage() {
    if (isFinishing || isDestroyed || languagePicker != null) return
    val selected = prefs.getString(LanguageOptions.KEY, null)
    languagePicker = LanguagePicker(this, selected) { choice ->
      L10n.configure(resources.configuration, assets, choice)
      gameSurface?.refreshKeyboardLanguage()
      prefs.edit().putString(LanguageOptions.KEY, choice).apply()
      Analytics.language = L10n.tag
      root.followLanguage()
      pad.contentDescription = tr("Controller+ gamepad")
      pad.refreshLayout()
      settingsMenu?.let { menu ->
        val here = if (menu.key == "Menu") menu.rows.getOrNull(menu.cursor)?.key else null
        returnToLookRow(here ?: "Language")
      }
      lcd.invalidate()
    }.apply {
      setOnDismissListener { languagePicker = null }
      show()
    }
  }

  private fun options() {
    playReview.game.pause()
    playReview.cancel()
    if (bluetoothMode) {
      pad.reset()
      bluetooth?.neutral()
      showBluetooth()
      return
    }
    if (settingsMenu != null) return closeSettingsByPlayer()
    readVolumeWords()
    gameSurface?.cancelTouches()
    if (kind == "surface" || !padScreen) showController(null)
    menuGroup = null
    val menu = makeMenu()
    // Before a game the cursor starts on Scan QR code, the top row. In a game or practice it starts
    // on Shape, never on Disconnect: pressing A out of habit must not end anything.
    menu.cursor = if (joining) 0 else menu.rows.indexOfFirst { it.key == "Shape" }.coerceAtLeast(0)
    openMenu(menu)
  }

  /** The open list of the menu, null on its first page and while the menu is closed. */
  private var menuGroup: MenuGroup? = null
  /** The menu's page: the first one, or the open list. */
  private fun makeMenu() = LCDMenu(tr(menuGroup?.title ?: "Menu"), menuRows(), footer = "< > change · B close", key = "Menu") { leaveGroup() }.apply { isMain = menuGroup == null }
  private fun menuRows() = MenuGroup.page(menuGroup, settingRows()) { group ->
    LCDMenu.Row(tr(group.title), value = if (group == MenuGroup.LOOK) ({ lookName }) else null, help = tr(group.help), adjustable = false, key = group.title) { openGroup(group) }
  }
  private fun openGroup(group: MenuGroup) { menuGroup = group; openMenu(makeMenu()) }
  /** One step back: from a list to the first page, on the list's own row; from there out of the menu. */
  private fun leaveGroup() {
    val group = menuGroup ?: return closeSettingsByPlayer()
    menuGroup = null
    returnToLookRow(group.title)
  }
  /** The look on the controller by its name, marked while it is only being tried. */
  private val lookName get() = (if (pad.look.finish == "mix") tr("Mix") else pad.theme.name) + if (previewingLook) " *" else ""

  private fun <T> cycle(all: List<T>, now: T, delta: Int): T = all[((all.indexOf(now).coerceAtLeast(0)) + delta + all.size) % all.size]
  private fun onOff(on: Boolean) = if (on) tr("On") else tr("Off")

  /** The game or computer this phone is connected to (in English for the problem report). */
  private val connectedName: String get() = connectedName("Game")
  private fun connectedName(fallback: String): String = session.targetName ?: session.computers.all().firstOrNull { it.id == session.computerId }?.name
      ?: privateView.optString("title").ifBlank { latest.optString("title").ifBlank { fallback } }

  private fun settingRows(): List<LCDMenu.Row> {
    val mode = currentMode
    val press = PressFeedback.get(this)
    val rows = mutableListOf<LCDMenu.Row>()
    val top = mutableListOf<LCDMenu.Row>()
    // The ways in and out come first, under no heading: leave what you are connected to, then
    // scan. Before a game the rows the home's old list had follow (Kaan, 18 Dec 2026: the menu
    // was hard to find a way through). Practice has its own key and ends with BACK.
    // The computer's or game's name by the name rule; without one, the app's "Game".
    val leaving = connectedName("")
    if (kind != "entry" || playing) top.add(LCDMenu.Row(tr("Disconnect from {0}", leaving.ifEmpty { tr("Game") }), key = "Disconnect", help = tr("Leave this game or computer and go back to pairing."), tone = LCDMenu.Tone.DANGER, adjustable = false) { closeSettings(); leave(byPlayer = true) }
      .apply { titleParts = L10n.formatParts("Disconnect from {0}", arrayOf(if (leaving.isEmpty()) tr("Game") else L10n.Name(leaving)), valuesOwn = true) })
    // A host offering its settings panel asks here, never on its own screen: only the player's Allow grants it.
    if (session.settingsOffered) top.add(LCDMenu.Row(tr("Settings"), key = SettingsConsent.MENU_KEY, help = SettingsConsent.question(session.gameOrigin, connectedName(tr("Game"))),
      adjustable = false) { askSettingsConsent() })
    top.add(LCDMenu.Row(tr("Scan QR code"), key = "Scan QR code", help = tr("Join a game or computer by scanning the QR code on its screen."), tone = LCDMenu.Tone.PRIMARY) { closeSettings(); scan() })
    // Something to do with the computer, so it stands with the ways in and out. A game has no use for it.
    if (kind != "entry" && !bluetoothMode && session.isComputer) {
      top.add(LCDMenu.Row(tr("Mouse & keys"), key = "Mouse & keys", help = tr("Ask the computer to let this phone use its mouse and keyboard.")) {
        if((session.computerId!=null || privateView.optBoolean("desktop")) && !session.pinnedDesktop) {
          session.showStatus(StatusCatalog.of("D6"))
        } else {
          session.event("desktop-mode", JSONObject().put("enabled", true))
          pad.hintFromGame = false
          pad.hint = tr("Approve on your computer")
          lcd.say(tr("Approve this phone on your computer"), 4.0)
        }
      })
    }
    val computers = session.computers.all().size
    if (joining) {
      top.add(LCDMenu.Row(tr("Enter code"), key = "Enter code", help = tr("Type the code shown under the QR on your computer or game.")) { closeSettings(); enterCode(backToMenu = true) })
      if (computers > 0) top.add(LCDMenu.Row(tr("My computers"), key = "My computers", help = tr("Computers this phone remembers: play or forget them."), value = { "${session.computers.all().size}" }, adjustable = false) { showComputers() })
      if (Build.VERSION.SDK_INT >= 28 && bluetooth?.hasAdapter == true) top.add(LCDMenu.Row(tr("Bluetooth mode"), key = "Bluetooth mode", help = tr("This phone as a Bluetooth gamepad for a computer, tablet or TV.")) { closeSettings(); openBluetooth() })
    }
    rows.add(LCDMenu.Row(tr("Language"), key = "Language", value = { LanguageOptions.nativeName(L10n.tag) }, adjustable = false) { showLanguage() })
    rows.add(LCDMenu.Row(if(proAvailable)tr("Pro is active") else tr("Get Pro"),key=if(proAvailable)"Pro is active" else "Get Pro",help=tr("Every finish and effect, the Pro network, and support for Controller+."),tone=LCDMenu.Tone.PRO,adjustable=false) {showPro()})
    rows.add(LCDMenu.Row(tr("Website / app"), key = "Website / app", help = tr("controller.plus: the free app for Mac, Windows and Linux."), adjustable = false) { showComputer() })
    rows.add(choice("mode", "Shape", "Gamepad, steering wheel, flight stick or one-handed Remote.",
      gameModes.choices.map { it.id to it.title }, { currentMode.id }) { next ->
      gameMode = null
      ControllerMode.save(this, gameModes.choose(ControllerMode.from(next)))
      Analytics.track("mode_change", mapOf("mode" to next))
      switchModeLive()
    })
    if (mode == ControllerMode.GAMEPAD) {
      // Layout keeps its five values. A controller of the player's own reads "Your own" here; a
      // computer is told the nearest built-in layout, and one that knows parts reads the rows below.
      val layout = choice("layout", "Layout", "Follow the game uses its layout. Choose Two sticks, D-pad, One stick or Two buttons, or build your own with Left side and Right side.",
        PadStyle.choices.map { it.id to it.title }, { padStyle().id },
        reportedValue = { PartsSettings.reportedLayout(PadStyle.saved(this), PadStyle.ownParts(this), privateView, gameWantsComplete) },
        display = { tr(padStyle().title) }) { next ->
        PadStyle.save(this, PadStyle.of(next) ?: PadStyle.AUTO)
        applyPadStyle()
      }
      rows.add(LCDMenu.Row(layout.title, layout.value, layout.tone, layout.help, layout.adjustable, layout.setting, layout.key) { delta ->
        val setting = layout.setting!!
        // From "Your own", right goes to the first layout and left to the last.
        if (padStyle() == PadStyle.PARTS) setting.set(if (delta < 0) setting.options.last().first else setting.options.first().first) else setting.step(delta)
      })
      // Build your own controller: what sits under each thumb, and the keys on top. A side is
      // chosen as its first part and the one under it: two rows for the report's one (where "Nine
      // buttons over stick" is a part of its own). The second is there when something fits under.
      for ((id, title, side) in listOf(Triple("part-left", "Left side", "left"), Triple("part-right", "Right side", "right"))) {
        val setting = choice(id, title, GamepadParts.PART_HELP.getValue(id), GamepadParts.PART_NAMES.toList(), { effectiveParts()[side] }) { next -> chooseParts(side, next) }.setting!!
        rows.addAll(sideRows(setting, side))
      }
      rows.add(choice("part-shoulders", "Shoulders", GamepadParts.PART_HELP.getValue("part-shoulders"), GamepadParts.SHOULDER_NAMES.toList(), { effectiveParts().shoulders },
        display = { tr(GamepadParts.SHOULDER_SHORT[effectiveParts().shoulders] ?: "") }) { next -> chooseParts("shoulders", next) })
      if (effectiveParts().shoulders == "lr-triggers") rows.add(choice("triggers", "Trigger position", "Put L2 and R2 beside the screen or above the shoulders, or hide them.",
        PadLayout.Triggers.entries.map { it.id to it.title }, { PadLayout.Triggers.saved(this).id }) { next ->
        PadLayout.Triggers.save(this, PadLayout.Triggers.entries.first { it.id == next })
        pad.refreshLayout()
      })
    }
    val saved=lookStore.saved
    val finishes=saved.map {it.id to it.name}+PadTheme.all.map {it.id to it.name}+listOf("mix" to "Mix")
    val allowedFinishes={saved.map {it.id to it.name}+PadTheme.all.filter {!it.pro || proAvailable}.map {it.id to it.name}+listOf("mix" to "Mix")}
    rows.add(choice("finish","Finish","Choose a whole finish, or choose each part below. Your saved looks come first.",
      finishes,{pad.look.finish},offered=allowedFinishes,
      reportedValue={if(pad.look.finish=="mix" || !pad.look.needsPro || proAvailable)pad.look.finish else lookStore.committed.finish.takeIf {it in ControllerLook.free} ?: "classic"},
      display={lookName},looks={lookStore.saved.map {it.metadata()}}) {next->
      if(next!="mix")pad.look.applying(JSONObject().put("finish",next),lookStore.saved)?.let {chooseLook(it,inMenu=true)}
    })
    for((id,title,help) in lookRows) {
      val opts=pad.look.options(id)+if(id in listOf("look-body","look-buttons"))listOf("own" to if(id=="look-body")"Own colour…" else "Own colours…")else emptyList()
      rows.add(choice(id,title,help,opts,{pad.look[id]},
        custom=if(id=="look-body")"color" else if(id=="look-buttons")"colors4" else null,
        display={ControllerLook.shown(id,pad.look[id],pad.look.options(id).firstOrNull {it.first==pad.look[id]}?.second)}) {value->
        if(value=="own")showOwnColours(id) else if(ControllerLook.valid(id,value))chooseLook(pad.look.changed(id,value),inMenu=true)
      })
    }
    // Your own colour for each part, and the surface (LookColour). On the wire "designed" is the
    // look's own colours; on the glass the row opens the COLOURS page.
    val colours=choice("look-colours","Colours","Change the colour of the body, buttons, D-pad or accent. Your own colours need Pro.",
      listOf(LookColour.DESIGNED to "As designed")+if(pad.look.colours.isEmpty())emptyList() else listOf(pad.look.colours to "Your own colours"),
      {pad.look.coloursValue},custom="slots") {value->
      pad.look.copy(colours=if(value==LookColour.DESIGNED)"" else value).takeIf {it.valid}?.let {chooseLook(it,inMenu=true)}
    }
    rows.add(LCDMenu.Row(colours.title,help=colours.help,setting=colours.setting,adjustable=false,key="Colours") {showColourPage()})
    rows.add(choice("look-surface","Surface","Glossy shines and catches the light as you tilt. Matte is soft, with a fine grain. Matte needs Pro.",
      listOf("glossy" to "Glossy","matte" to "Matte"),{pad.look.surface},
      offered={listOf("glossy" to "Glossy")+if(proAvailable)listOf("matte" to "Matte") else emptyList()},
      reportedValue={if(proAvailable)pad.look.surface else "glossy"}) {value->
      if(value in LookColour.SURFACES)chooseLook(pad.look.copy(surface=value),inMenu=true)
    })
    rows.add(choice("look-surprise","Surprise me","Try a random body, buttons, screen and effect. Keeping a mix needs Pro.",
      listOf("random" to "Surprise me"),{"random"}) {Analytics.track("look_surprise");chooseLook(ControllerLook.surprise(pad.look.surface),inMenu=true)})
    rows.add(choice("look-save","Save this look","Name this look and keep it on this phone. You can save up to six.",
      listOf("save" to "Save this look"),{"save"}) {saveCurrentLook()})
    rows.add(choice("effects", "Effects", "Moving light on the controller body. Needs Pro on this phone.",
      onOffOptions, { boolValue(pad.animation) }, tone = LCDMenu.Tone.PRO) { next ->
      pad.animation = next == "on"
      prefs.edit().putBoolean("controller-effects", pad.animation).apply()
    })
    rows.add(choice("pixel-fx", "Button sparks", "Presses scatter pixels, stars, hearts or coins over the body. Needs Pro on this phone.",
      PixelFX.entries.map {it.id to it.title}, {pad.pixelFX.id}, tone=LCDMenu.Tone.PRO,
      offered={PixelFX.entries.filter {it==PixelFX.OFF || proAvailable}.map {it.id to it.title}},
      reportedValue={if(proAvailable)pad.pixelFX.id else "off"},
      display={tr(pad.pixelFX.title)+if(pad.pixelFX!=PixelFX.OFF && !proAvailable)" *" else ""}) {next ->
      pad.pixelFX=PixelFX.from(next)
      previewPixels=next!="off" && !proAvailable
      if(!previewPixels)prefs.edit().putString("controller-pixel-fx",next).apply()
    })
    rows.add(choice("button-sound", "Button sound", "A sound on every press. Silent mode mutes it. Extra sound packs need Pro on this phone.",
      PressFeedback.Sound.entries.map {it.id to it.title}, {(previewSound?:press.effectiveSound).id},
      offered={PressFeedback.Sound.entries.filter {!it.pro || proAvailable}.map {it.id to it.title}},
      reportedValue={press.effectiveSound.id},
      display={(previewSound?:press.effectiveSound).let {tr(it.title)+if(it.pro && !proAvailable)" *" else ""}}) {next ->
      val pack=PressFeedback.Sound.entries.first {it.id==next}
      if(pack.pro && !proAvailable)previewSound=pack else {previewSound=null;press.sound=pack}
      KeySounds.get(this).play(Haptics.Kind.BUTTON,pack)
    })
    rows.add(choice("button-haptics", "Button vibration", "A short vibration each time you press a button.",
      PressFeedback.hapticNames.mapIndexed { i, name -> "$i" to name }, { "${press.haptics}" }) { next ->
      press.haptics = next.toInt()
      haptics.play(Haptics.Kind.BUTTON)
    })
    rows.add(choice("game-rumble", "Game rumble", "Vibration the game sends: a crash, a hit, an alert.",
      onOffOptions, { boolValue(feedbackPlayer.vibration) }) { feedbackPlayer.vibration = it == "on" })
    rows.add(choice("game-sounds", "Game sounds", "Sounds the game plays on your phone.",
      onOffOptions, { boolValue(feedbackPlayer.sound) }) { feedbackPlayer.sound = it == "on" })
    // The Shapes option is also how this phone tells a computer that it can draw them.
    rows.add(choice("labels", "Button letters", "Xbox puts A at the bottom, Nintendo puts B there, PlayStation shows shapes. Only the print changes.",
      FaceButtonLabels.options, { prefs.getString("controller-labels", "auto") ?: "auto" }) { next ->
      prefs.edit().putString("controller-labels", next).apply()
      applyLabels()
    })
    // While a game gives the keys a job, the help is that job.
    if (hasVolumeKeys) rows.add(choice("volume-keys", "Volume buttons", VolumeKeys.HELP, VolumeKeys.Choice.entries.map { it.id to it.title }, { motionSettings.volumeKeys.id },
      shownHelp = volumeWords.takeIf { it.isNotEmpty() && motionSettings.volumeKeys == VolumeKeys.Choice.GAME }) { motionSettings.volumeKeys = VolumeKeys.Choice.of(it) })
    when (mode) {
      ControllerMode.WHEEL -> {
        rows.add(choice("steering", "Steering", "Steer by tilting the phone, or by dragging the rim.",
          listOf("tilt" to "Tilt", "drag" to "Drag"), { if (motionSettings.tiltSteering) "tilt" else "drag" }) { motionSettings.tiltSteering = it == "tilt" })
        rows.add(choice("gas", "Gas pedal", "Stays: it holds where you leave it, so your right thumb is free. Returns: it goes back to zero when you let go, and the buttons move to your left thumb.",
          listOf("stays" to "Stays", "springs" to "Returns"), { if (motionSettings.gasStays) "stays" else "springs" }) { motionSettings.gasStays = it == "stays" })
        rows.add(choice("wheel-turn", "Wheel turn", "How far you turn the phone for full lock.",
          listOf(60, 90, 135, 180).map { "$it" to "${it}°" }, { "${motionSettings.wheelRange.toInt()}" }) { motionSettings.wheelRange = it.toDouble() })
        rows.add(smoothingRow())
        rows.add(choice("dead-zone", "Dead zone", "Ignores tiny turns near straight ahead.",
          listOf("0" to "Off", "0.02" to "2%", "0.05" to "5%", "0.08" to "8%"), { if(motionSettings.deadzonePercent==0)"0" else "${motionSettings.deadzonePercent/100.0}" }) { motionSettings.deadzonePercent = (it.toDouble()*100).toInt() })
      }
      ControllerMode.FLIGHT -> {
        rows.add(choice("flying", "Flying", "Fly by tilting the phone, or by dragging the instrument.",
          listOf("tilt" to "Tilt", "drag" to "Drag"), { if (motionSettings.tiltFlight) "tilt" else "drag" }) { motionSettings.tiltFlight = it == "tilt" })
        rows.add(choice("pitch", "Pitch", "Inverted swaps climbing and diving.",
          listOf("normal" to "Normal", "inverted" to "Inverted"), { if (motionSettings.invertPitch) "inverted" else "normal" }) { motionSettings.invertPitch = it == "inverted" })
        rows.add(choice("sensitivity", "Sensitivity", "How far you tilt for a full turn.",
          MotionSettings.flightRanges.mapIndexed { i, range -> "${range.toInt()}" to MotionSettings.flightRangeNames[i] },
          { "${motionSettings.flightRange.toInt()}" }) { motionSettings.flightRange = it.toDouble() })
        rows.add(smoothingRow())
        rows.add(choice("flight-trigger", tr("Throttle")+" R2", "R2", onOffOptions,
          { boolValue(motionSettings.triggerThrottle) }, key = "Throttle R2") { motionSettings.triggerThrottle = it == "on" })
      }
      ControllerMode.REMOTE -> {
        rows.add(choice("remote-hand", "Hand", "Mirrors the thumb controls and top keys for the hand holding the phone.",
          listOf("right" to "Right hand", "left" to "Left hand"), { remotePreferences.resolve(privateView).hand }) { remotePreferences.hand(it);refreshRemoteLayout();reportControlMode() })
        val keys = remoteKeyNames()
        rows.add(choice("remote-buttons", "Remote buttons", "One large ${keys.first}, or ${keys.first} and ${keys.second} under your thumb.",
          listOf("1" to "One", "2" to "Two"), { "${remotePreferences.resolve(privateView).buttons}" },
          shownHelp = tr("One large {0}, or {0} and {1} under your thumb.", FaceButtonLabels.shownKey(keys.first), FaceButtonLabels.shownKey(keys.second))) { remotePreferences.buttons(it.toInt());refreshRemoteLayout() })
        rows.add(choice("remote-stick", "Remote stick", "Adds a thumbstick beside ${keys.first} and ${keys.second}.",
          onOffOptions, { boolValue(remotePreferences.resolve(privateView).stick) },
          shownHelp = tr("Adds a thumbstick beside {0} and {1}.", FaceButtonLabels.shownKey(keys.first), FaceButtonLabels.shownKey(keys.second))) { remotePreferences.stick(it=="on");refreshRemoteLayout() })
        rows.add(choice("remote-motion", "Motion", "The MOTION key uses this setting too. CENTER sets forward and keeps tilt. Drag the LCD to aim with motion off.",
          onOffOptions, { boolValue(remotePreferences.motion) }) { setRemoteMotion(it=="on") })
        rows.add(LCDMenu.Row(tr("Motion help"), key = "Motion help", help = tr("Motion units, retry and Android's Sensors off tile.")){showRemoteMotionHelp()})
      }
      ControllerMode.GAMEPAD -> {
        rows.add(choice("stick-origin","Left stick","Left stick",listOf("fixed" to "Normal","relative" to "Drag"),
          { if(motionSettings.relativeStick) "relative" else "fixed" }) { motionSettings.relativeStick = it == "relative" })
        rows.add(choice("stick-tick",tr("Center")+" · "+tr("Button vibration"),"Center",onOffOptions,
          { boolValue(motionSettings.centerTick) }, key = "Center · Button vibration") { motionSettings.centerTick = it == "on" })
        rows.add(choice("trigger-drag","L2 / R2 · "+tr("Drag"),"L2 / R2",onOffOptions,
          { boolValue(motionSettings.analogTrigger) }, key = "L2 / R2 · Drag") { motionSettings.analogTrigger = it == "on" })
        rows.add(choice("steering", "Tilt steering", "Tilt the phone to move the left stick.",
          onOffOptions, { boolValue(tilt) }) { if ((it == "on") != tilt) toggleTilt() })
      }
    }
    rows.add(LCDMenu.Row(tr("Name"), key = "Name", help = tr("Shown to the game and the other players."), value = { playerNameSetting() }, adjustable = false) { askName() }
      .apply { valueIsPlayerName = true })
    if (resources.configuration.smallestScreenWidthDp >= 600 && mode!=ControllerMode.REMOTE) rows.add(LCDMenu.Row(tr("Orientation"), key = "Orientation", help = tr("Always landscape, or follow how you hold the device."), value = { if (prefs.getBoolean("orientation.device", false)) tr("Device") else tr("Landscape") }) {
      prefs.edit().putBoolean("orientation.device", !prefs.getBoolean("orientation.device", false)).apply()
      applyOrientation()
    })
    rows.add(LCDMenu.Row(tr("Connection details"), key = "Connection details", help = tr("Timestamped steps, route, ping and status codes.")){ showConnectionDetails() })
    rows.add(LCDMenu.Row(tr("Report a problem"), key = "Report a problem", help = tr("Review an email to hello@controller.plus, with connection details and an optional screenshot.")){ reportProblem() })
    rows.add(LCDMenu.Row(tr("Contact"), key = "Contact", value={ProblemReport.EMAIL},help = tr("Questions and bug reports: hello@controller.plus."),adjustable=false){ showContact() })
    if (!(joining && computers > 0)) rows.add(LCDMenu.Row(tr("My computers"), key = "My computers", help = tr("Computers this phone remembers: play or forget them."), value = { "${session.computers.all().size}" }, adjustable = false) { showComputers() })
    rows.add(LCDMenu.Row(tr("Guide"), key = "Guide", help = tr("A quick tour of Controller+, then every setting explained.")) { showGuide() })
    // Usage data off stops every event and attribution, and drops what was waiting.
    rows.add(LCDMenu.Row(tr("Usage data"), key = "Usage data", help = tr("A random ID links usage, purchases and install source."), value = { onOff(Analytics.enabled) }) { Analytics.enabled = !Analytics.enabled })
    // App health has its own switch: off until the player turns it on, and only with Usage data.
    rows.add(LCDMenu.Row(tr("Crash reports"), key = "Crash reports", help = tr("Crashes, launch time, smoothness and connection speed. Needs Usage data."), value = { onOff(Analytics.health) }) {
      if (Analytics.enabled) Analytics.health = !Analytics.health else lcd.say(tr("Turn on Usage data first"), 3.0, overMenu = true)
    })
    // Google Play's Families rules: an adult manages what a child shares; the policy is a key away.
    if (sharing.age == Sharing.Age.CHILD) rows.add(LCDMenu.Row(tr("Sharing"), key = "Sharing", help = tr("Typed names, words and drawings that other players see. An adult turns this on."), value = { onOff(sharing.adultAllowed) }) {
      if (sharing.adultAllowed) { sharing.setAdultAllowed(false); session.changeName(playerNameSetting()) }
      else askAdult { sharing.setAdultAllowed(true); session.changeName(playerNameSetting()) }
    })
    rows.add(LCDMenu.Row(tr("Privacy"), key = "Privacy", help = tr("What Controller+ keeps and why: controller.plus/privacy.")) { openPrivacy() })
    // The version games compare against, with the install ID to quote in a data request on its own line.
    rows.add(LCDMenu.Row(tr("Version"), key = "Version", help = tr("This app's version. A game can ask for a newer one."), value = { AppVersion.name }, adjustable = false) { showVersion() })
    rows.add(LCDMenu.Row(tr("Close"), key = "Close", help = tr("Back to the controller.")) { closeSettingsByPlayer() })
    return top + MenuGroup.sorted(rows)
  }

  private val onOffOptions = listOf("on" to "On", "off" to "Off")
  private fun boolValue(value: Boolean) = if (value) "on" else "off"

  /** The menu and the network share the same choices, persistence and effects. */
  /** A side's menu rows (PartsSettings.sideMenu): its first part, which carries the setting a
   *  computer reads, and the one under it. The menu's rows are made again after every change. */
  private fun sideRows(setting: ControllerSetting, side: String): List<LCDMenu.Row> = PartsSettings.sideMenu(effectiveParts(), side).mapIndexed { i, row ->
    LCDMenu.Row(tr(row.title), value = { tr(GamepadParts.PART_SHORT[row.value] ?: "") }, help = tr(GamepadParts.PART_HELP.getValue(row.helpId)), setting = if (i == 0) setting else null, key = row.title) { delta ->
      row.turn(delta)?.let { setting.preview(it) }
    }
  }

  /**
   * The setting keeps its English title, help and choices: a computer's settings panel reads them
   * (ControllerSetting.report). The row on the glass shows them in the player's language, all
   * translated here, at the one place they are shown; [display] and [shownHelp] are already
   * translated by the caller. [key] is the row's English name where [title] is put together from
   * translated words.
   */
  private fun choice(id: String, title: String, help: String, options: List<Pair<String, String>>, value: () -> String,
    tone: LCDMenu.Tone = LCDMenu.Tone.NORMAL, offered: () -> List<Pair<String, String>> = { options },
    reportedValue: () -> String = value, display: (() -> String)? = null, custom: String? = null, looks: (() -> List<JSONObject>)? = null,
    shownHelp: String? = null, key: String = title, change: (String) -> Unit): LCDMenu.Row {
    val setting = ControllerSetting(id, title, help, options, value, offered, reportedValue, custom, looks) { next ->
      change(next)
      if(id=="wheel-turn" || id=="gas")surface?.refreshGeometry()
      if (id=="steering" || id=="flying") surface?.loseMotion()
      if (id=="flight-trigger") (surface as? FlightSurface)?.resend()
      gameSurface?.theme = pad.theme
      settingsMenu?.takeIf { it.key == "Menu" }?.let { it.rows = menuRows() }
      lcd.invalidate()
      session.settingsChanged()
      reportMotion()
    }
    val shown = tr(title); val explained = shownHelp ?: tr(help); val valueShown = display ?: { tr(setting.titleOfValue()) }
    if (id == "finish") return LCDMenu.Row(shown, value = valueShown, help = explained, setting = setting, adjustable = false, key = key) {
      showFinishes(setting)
    }
    if(id in listOf("look-surprise","look-save"))return LCDMenu.Row(shown,help=explained,setting=setting,adjustable=false,key=key) {setting.preview(if(id=="look-save")"save" else "random")}
    return LCDMenu.Row(shown, value = valueShown, help = explained, tone = tone, setting = setting, key = key) { setting.step(it) }
  }

  /** The look this phone keeps: the saved one, or Classic while a saved Pro look has no Pro. */
  private val keptLook: ControllerLook
    get() = lookStore.committed.let { if (it.needsPro && !proAvailable) ControllerLook.matched("classic") else it }

  /** Paints a look on the controller without saving it. */
  private fun showLook(look: ControllerLook) {
    if (pad.look == look) return
    pad.look = look
    gameSurface?.theme = pad.theme
    lcd.invalidate()
  }

  /**
   * The finish list. The controller repaints in the highlighted finish as the highlight moves,
   * free or Pro, and nothing is saved until A: A keeps a finish this phone may keep and opens the
   * Pro page for one it may not; B (or closing the menu) puts the kept look back.
   */
  private fun showFinishes(setting: ControllerSetting) {
    // A four-second preview begun on a part row ends here, without its notice.
    root.removeCallbacks(endLookPreview); previewingLook = menuLooks.pending != null
    // A mix held in this menu is the look the list starts from and comes back to.
    showLook(shownLook)
    val kept = shownLook
    val slots = lookStore.saved
    fun look(id: String) = if (id == "mix") kept else kept.applying(JSONObject().put("finish", id), slots)
    openMenu(FinishCatalog.menu({ shownLook.finish }, { id ->
      look(id)?.let { next ->
        if (next.needsPro && !proAvailable) {
          proSource = if (next.finish == "mix") "mix" else "finish"
          showPro(askHeld = false)
        } else {
          setting.preview(id)
          // A saved look is a mix: list it again with its own Mix row marked.
          if (id.startsWith("saved-")) showFinishes(setting)
          lcd.invalidate()
        }
      }
    }, saved = slots, highlight = { id -> look(id)?.let(::showLook) }) {
      showLook(shownLook)
      returnToLookRow("Finish")
    })
  }

  private fun controllerSettings() = settingRows().mapNotNull { it.setting }

  /** Tilt smoothing (the one-euro filter on wheel and flight tilt): Off, Light, Normal, Strong. */
  private fun smoothingRow() = choice("smoothing", "Smoothing", "Steadies small hand shakes. More is calmer but a little slower.",
    MotionSettings.smoothingNames.mapIndexed { i, name -> "$i" to name }, { "${motionSettings.smoothing}" }) { motionSettings.smoothing = it.toInt() }

  private fun showGuide() {
    if(appGuide!=null)return
    val guide=AppGuide(this,proAvailable,kind=="entry",pad.labelSet)
    appGuide=guide
    guide.onClose={ root.removeView(guide);appGuide=null;updateFocus();updateBack() }
    guide.onPro={showPro()}
    guide.onScan={closeSettings();scan()}
    root.addView(guide,FrameLayout.LayoutParams(-1,-1))
    updateFocus();updateBack()
  }

  private val linkPresses = LinkPresses()
  private fun padLinkPaused() = session.surfaceSuspended || (bay.active && bay.mode == PairingBay.Mode.Pair)
  private fun pauseInputDelivery() {
    linkPresses.pause()
    heldParts = emptyList()
    root.removeCallbacks(partsRepeat)
  }
  private var heldParts = emptyList<String>()
  private val partsRepeat = Runnable { repeatParts() }
  /** Whether the pad's input goes to the game now (as pad.onInput decides). */
  private fun partsToGame() = !inputPaused && settingsMenu == null && !(bay.active && bay.mode == PairingBay.Mode.Pair) && !bluetoothMode && practice == null && !session.surfaceSuspended
  /** The held list goes out on every change and again every 400 ms while it is not empty, with
   *  the input frame, so the host's input watchdog sees the phone alive. Letting go always goes
   *  out, also when a menu, a pause or a new view did the letting go. */
  private fun sendParts(contacts: List<String>) {
    val held = linkPresses.parts(contacts, !partsToGame())
    heldParts = held
    root.removeCallbacks(partsRepeat)
    if (contacts.isEmpty() || partsToGame()) session.event("part-keys", JSONObject().put("held", JSONArray(held)))
    if (held.isNotEmpty()) root.postDelayed(partsRepeat, 400)
  }
  private fun repeatParts() {
    if (heldParts.isEmpty()) return
    if (partsToGame()) { session.sendInput(force = true); session.event("part-keys", JSONObject().put("held", JSONArray(heldParts))) }
    root.postDelayed(partsRepeat, 400)
  }

  private var gameWantsComplete = false
  /** The Layout choice in force: "Your own" only while there is a combination of the player's own. */
  private fun padStyle(): PadStyle = PartsSettings.style(PadStyle.saved(this), PadStyle.ownParts(this))
  /** The left part, right part and shoulder row the pad shows now, whoever chose them. */
  private fun effectiveParts() = PartsSettings.effective(PadStyle.saved(this), PadStyle.ownParts(this), privateView, gameWantsComplete)
  /** A part row changed: the combination becomes the player's own, starting from what is shown. */
  private fun chooseParts(side: String, value: String) {
    val (style, own) = PartsSettings.choose(effectiveParts(), side, value) ?: return
    if (own != null) PadStyle.saveOwnParts(this, own)
    PadStyle.save(this, style)
    applyPadStyle()
  }
  private fun applyPadStyle() {
    val saved = padStyle()
    val draw = PartsSettings.draw(PadStyle.saved(this), PadStyle.ownParts(this), privateView)
    val style = draw.style.resolve(gameWantsComplete)
    pad.parts = draw.parts
    pad.completeControls = style.complete
    pad.twoButtons = style.twoButtons
    pad.analog = style.analog
    pad.compact = if (saved == PadStyle.AUTO && draw.parts == null) CompactPad.from(privateView) else null
    val captions = privateView.optJSONObject("captions")
    pad.captions = captions?.keys()?.asSequence()?.mapNotNull { id -> (captions.opt(id) as? String)?.take(24)?.let { id to it } }?.toMap() ?: emptyMap()
    session.settingsChanged()
  }

  private var orientationGate: android.view.ViewTreeObserver.OnPreDrawListener? = null
  private fun applyOrientation() {
    val target = if (currentMode == ControllerMode.REMOTE) {
      if (BuildConfig.DEBUG && intent.getStringExtra("pose") == "upright") ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
      else ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }
    else if (resources.configuration.smallestScreenWidthDp >= 600 && prefs.getBoolean("orientation.device", false))
      ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    if (requestedOrientation != target) requestedOrientation = target
    val decor=window.decorView
    orientationGate?.let { decor.viewTreeObserver.removeOnPreDrawListener(it) }
    // The first frame waits for the final orientation, but never for long: a window the system
    // will not turn (split screen, a pop-up or desktop window, a small pane on a foldable) is
    // drawn as it is instead of staying blank.
    val began=android.os.SystemClock.uptimeMillis()
    val gate=object:android.view.ViewTreeObserver.OnPreDrawListener {
      override fun onPreDraw():Boolean {
        if(isInMultiWindowMode||android.os.SystemClock.uptimeMillis()-began>OrientationGate.MAX_WAIT_MS){
          decor.viewTreeObserver.removeOnPreDrawListener(this);if(orientationGate===this)orientationGate=null
          return true
        }
        val w=decor.width;val h=decor.height
        val forced=resources.configuration.smallestScreenWidthDp<600&&currentMode!=ControllerMode.REMOTE
        val configured=resources.configuration.orientation
        val ready=w>0&&h>0&&if(forced)w>h&&configured==android.content.res.Configuration.ORIENTATION_LANDSCAPE
          else (w>h)==(configured==android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        if(ready){decor.viewTreeObserver.removeOnPreDrawListener(this);if(orientationGate===this)orientationGate=null}
        return ready
      }
    }
    orientationGate=gate;decor.viewTreeObserver.addOnPreDrawListener(gate)
  }

  private fun askName() = namePrompt(false)

  /**
   * The player's name. It starts as a nickname ("Blue Fox"), so Play is one tap; a typed name goes
   * to other players only after the age question (asked once, here), as Google Play's Families
   * rules ask, with a reminder to be safe online where the name is typed.
   */
  private fun namePrompt(firstJoin: Boolean, play: (() -> Unit)? = null) {
    controllerPanel?.close()
    val saved=prefs.getString("name",null)?.takeIf {it.isNotBlank()}
    val shownName=if(firstJoin||saved==null)sharing.nickname() else saved
    val panel=ControllerPanel(this,if(firstJoin)tr("Your player name") else tr("Name"),shownName,editable=true)
    // The player's own name in the phone's language, as what they type; a nickname stays English
    // (Silver Tiger never reads SİLVER TİGER): L10n.playerPart.
    panel.lcd.show(listOf(L10n.playerPart(shownName)))
    val editor=panel.lcd.words as EditText
    editor.apply {
      setSingleLine(true)
      inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
      filters=arrayOf(android.text.InputFilter.LengthFilter(24))
    }
    panel.note(tr("Other players see this name"),tr("Use a nickname, not your full name."))
    fun commit(name:String) {
      prefs.edit().putString("name",name).apply()
      panel.close()
      if(firstJoin)play?.invoke() else {session.changeName(playerNameSetting());lcd.invalidate()}
    }
    fun save(value:String) {
      val name=value.trim().take(24).ifEmpty {sharing.nickname()}
      when {
        Sharing.isNickname(name) || sharing.allowed -> commit(name)
        sharing.age==Sharing.Age.UNKNOWN -> {panel.close();askAge({commit(name)},{commit(sharing.nickname())})}
        else -> {panel.lcd.show(listOf(L10n.playerPart(sharing.nickname())));editor.setSelection(editor.length());panel.note(tr("Nickname"),tr("Other players see a nickname. An adult can allow typed names in Settings, Sharing."))}
      }
    }
    panel.actions(*listOfNotNull(ControllerPanel.Action(if(firstJoin)tr("PLAY") else tr("Save"),ControllerPanel.Action.GO){save(panel.lcd.text)},
      ControllerPanel.Action(tr("Another")){panel.lcd.show(listOf(L10n.playerPart(Sharing.nickname())));editor.setSelection(0,editor.length())},
      ControllerPanel.Action(tr("Privacy")){openPrivacy()},
      if(firstJoin)null else ControllerPanel.Action(tr("Cancel")){panel.close()}).toTypedArray())
    panel.edit()
    editor.setSelection(0,editor.length())
    // Back closes it: that scan is over.
    if(firstJoin){askingName=panel;panel.dialog.setOnCancelListener {VisitLog.shared.left()}}
    controllerPanel=panel.show()
  }
  /** The name question before the first game, for Usage data's visits. */
  private var askingName:ControllerPanel?=null

  /**
   * The age question Google Play's Families rules ask for (a neutral one: no age is suggested and
   * nothing says why), asked once, before the first typed name, typed words or drawing go to other
   * players. A birth year, and the month only when the year alone cannot tell. Kept on this
   * phone, never sent. Under 13: usage data starts off; 13 or over: the campaign labels go.
   */
  private fun askAge(then: () -> Unit, cancelled: () -> Unit = {}) = askBirth(tr("Year you were born"), Sharing.CHILD_UNDER, { year, month ->
    sharing.answer(year, month)
    if (sharing.age == Sharing.Age.CHILD) Analytics.enabled = false else Analytics.olderConfirmed()
    then()
  }, cancelled)

  /** An adult's own year of birth before Sharing is turned on for a child (the rules' "adult action"). */
  private fun askAdult(then: () -> Unit) = askBirth(tr("Adult's year of birth"), Sharing.ADULT_FROM, { year, month ->
    val (nowYear, nowMonth) = today()
    if (Sharing.atLeast(Sharing.ADULT_FROM, year, month, nowYear, nowMonth) == true) then()
    else lcd.say(tr("Ask an adult to enter their own year of birth."), 4.0)
  })

  private fun askBirth(title: String, years: Int, done: (Int, Int?) -> Unit, cancelled: () -> Unit = {}) {
    controllerPanel?.close()
    val panel = ControllerPanel(this, title, "", editable = true)
    (panel.lcd.words as EditText).apply { setSingleLine(true); inputType = InputType.TYPE_CLASS_NUMBER; filters = arrayOf(android.text.InputFilter.LengthFilter(4)) }
    panel.actions(ControllerPanel.Action(tr("OK"), ControllerPanel.Action.GO) {
      val (nowYear, nowMonth) = today()
      val year = Sharing.year(panel.lcd.text, nowYear)
      if (year == null) panel.note(tr("Four digits"), tr("Type the year as four digits."))
      else { panel.close(); if (Sharing.atLeast(years, year, null, nowYear, nowMonth) == null) askBirthMonth(year, done, cancelled) else done(year, null) }
    }, ControllerPanel.Action(tr("Cancel")) { panel.close(); cancelled() })
    panel.dialog.setOnCancelListener { cancelled() }
    panel.edit(digits = true)
    controllerPanel = panel.show()
  }

  private fun askBirthMonth(year: Int, done: (Int, Int?) -> Unit, cancelled: () -> Unit) {
    val panel = ControllerPanel(this, tr("Month you were born"), "", editable = true)
    (panel.lcd.words as EditText).apply { setSingleLine(true); inputType = InputType.TYPE_CLASS_NUMBER; filters = arrayOf(android.text.InputFilter.LengthFilter(2)) }
    panel.note(tr("Month"), tr("1 for January, up to 12 for December."))
    panel.actions(ControllerPanel.Action(tr("OK"), ControllerPanel.Action.GO) {
      val month = Sharing.month(panel.lcd.text)
      if (month == null) panel.note(tr("Month"), tr("Type a number from 1 to 12.")) else { panel.close(); done(year, month) }
    }, ControllerPanel.Action(tr("Cancel")) { panel.close(); cancelled() })
    panel.dialog.setOnCancelListener { cancelled() }
    panel.edit(digits = true)
    controllerPanel = panel.show()
  }

  private fun openPrivacy() = try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ProPlanText.PRIVACY_URL))) }
    catch (_: android.content.ActivityNotFoundException) { lcd.say(tr("Privacy policy: controller.plus/privacy"), 5.0) }

  private val lookRows = listOf(
    Triple("look-body","Body","The shell's colour and material. Choose Own colour to use a swatch. Mixing parts needs Pro."),
    Triple("look-buttons","Buttons","The four face colours, D-pad and sticks. Choose Own colours to set each face colour. Mixing parts needs Pro."),
    Triple("look-screen","Screen","The LCD's glass and ink. The screen keeps its own bezel. Mixing parts needs Pro."),
    Triple("look-effect","Effect","Light and motion on the body, under the controls. None removes the effect. Mixing parts needs Pro."))

  private fun applyControllerSettings(set:JSONObject?) {
    if(set==null)return
    val lookKeys=listOf("finish")+ControllerLook.fieldIDs
    if(lookKeys.any {set.has(it)}) {
      val finish=set.opt("finish") as? String
      val allowed=finish==null || controllerSettings().firstOrNull {it.id=="finish"}?.report()?.optJSONArray("options")?.let {a->(0 until a.length()).any {a.getJSONArray(it).optString(0)==finish}}==true
      if(allowed)pad.look.applying(set,lookStore.saved)?.let {chooseLook(it)}
    }
    val rest=JSONObject(set.toString());lookKeys.forEach {rest.remove(it)}
    ControllerSetting.apply(rest) {controllerSettings()}
  }
  /**
   * A look chosen in the menu ([inMenu], while it is open) or sent by a remote. A free look (or
   * any look with Pro) is saved. A Pro look without Pro shows unsaved: in the menu it stays for
   * as long as the menu is open and Back or Close asks about it once; from a remote it is a
   * four-second preview. [quiet]: a step of a colour bar, reported once when its page closes
   * ([showSlotColour]).
   */
  internal fun chooseLook(next:ControllerLook,inMenu:Boolean=false,quiet:Boolean=false) {
    if(!next.valid)return
    root.removeCallbacks(endLookPreview)
    previewingLook=next.needsPro && !proAvailable
    pad.look=next;gameSurface?.theme=pad.theme
    if(previewingLook && inMenu && settingsMenu!=null) {
      menuLooks.edit(next)
      if(!quiet)Analytics.track("look_mix_preview",next.fields)
    } else if(previewingLook) {
      menuLooks.replaced()
      proSource=if(next.finish=="mix")"mix" else null
      if(!quiet)Analytics.track("look_mix_preview",next.fields)
      root.postDelayed(endLookPreview,4000)
    } else {
      menuLooks.replaced()
      lookStore.commit(next);proSource=null
      if(!quiet)Analytics.track("look_mix_set",next.fields)
    }
    refreshLookMenu();lcd.invalidate();session.settingsChanged()
  }
  /** The look on the controller: one held in the menu (or asked about), else the kept one. */
  private val shownLook:ControllerLook get()=menuLooks.pending ?: keptLook
  /** Back or Close on the menu: with a held Pro look the menu closes and the Get Pro page asks about it, once. */
  private fun closeSettingsByPlayer() {
    if(settingsMenu==null)return
    // Asked before closing, so the close keeps it on the controller instead of dropping it.
    val asked=if(proAvailable)null else menuLooks.ask()
    closeSettings()
    if(asked!=null)showPro()
  }
  /** Pro arrived while a held look waited: save exactly that look, once. */
  private fun keepUnlockedLook(look:ControllerLook) {
    root.removeCallbacks(endLookPreview);previewingLook=false
    lookStore.commit(look);proSource=null
    pad.look=look;gameSurface?.theme=pad.theme
    Analytics.track("look_mix_set",look.fields)
    refreshLookMenu();lcd.invalidate();session.settingsChanged()
  }
  /** The Get Pro page closed: a look it asked about is kept with Pro, otherwise the kept look comes back. */
  private fun settleAskedLook() {
    if(proAvailable) { menuLooks.unlocked()?.let(::keepUnlockedLook);return }
    if(!menuLooks.dismissed())return
    root.removeCallbacks(endLookPreview);previewingLook=false
    pad.look=keptLook;gameSurface?.theme=pad.theme
    refreshLookMenu();lcd.invalidate();session.settingsChanged()
  }
  internal fun finishLookPreview() {
    // Only a remote's timed preview ends here; a look held in the menu waits for Back or Close.
    if(!previewingLook || menuLooks.pending!=null)return
    val name=if(pad.look.finish=="mix")tr("Mix and match")else pad.theme.name
    previewingLook=false;root.removeCallbacks(endLookPreview)
    pad.look=keptLook
    gameSurface?.theme=pad.theme;refreshLookMenu();lcd.say(tr("{0} is part of Pro.\nMENU → GET PRO",name),4.0);session.settingsChanged()
  }
  /** The open settings list follows Pro the moment it changes (its Get Pro row becomes Pro is
   *  active, and back), keeping its place even though that row's title changed. */
  private fun refreshProRow() {
    settingsMenu?.takeIf { it.key == "Menu" }?.let { m ->
      val place = m.cursor; val key = m.rows.getOrNull(place)?.key
      m.rows = menuRows()
      m.cursor = m.rows.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: place.coerceIn(0, maxOf(0, m.rows.size - 1))
      lcd.invalidate()
    }
  }
  private fun refreshLookMenu() {
    settingsMenu?.takeIf {it.key=="Menu"}?.let {m->
      val key=m.rows.getOrNull(m.cursor)?.key;m.rows=menuRows();m.cursor=m.rows.indexOfFirst {it.key==key}.coerceAtLeast(0)
    }
  }
  /** The menu again, on the page it was left from and the row named [key] (its English name). */
  private fun returnToLookRow(key:String) {
    val menu=makeMenu()
    menu.cursor=menu.rows.indexOfFirst {it.key==key}.coerceAtLeast(0);openMenu(menu)
  }
  private fun showOwnColours(id:String) {
    if(id=="look-body") {
      fun current()=ControllerLook.swatches.indexOfFirst {it.first==pad.look.body}
      val row=LCDMenu.Row(tr("Colour"),value={ControllerLook.swatches.getOrNull(current())?.second?.let(::tr) ?: tr("Choose")},help=tr("Left and right choose a body colour. Keeping a mix needs Pro.")) {delta->
        val at=Math.floorMod(current()+if(delta<0)-1 else 1,16);chooseLook(pad.look.copy(body=ControllerLook.swatches[at].first),inMenu=true)
      }
      row.swatches={ControllerLook.swatches.map {Colors.hex(it.first)}};row.selectedSwatch=::current
      openMenu(LCDMenu(tr("Own colour"),listOf(row),footer="< > colour · B back") {returnToLookRow("Body")})
    } else {
      val initial=pad.look.theme.buttons.map(LookContrast::hex)
      val rows=listOf("Top","Right","Bottom","Left").mapIndexed {index,title->
        fun current()=pad.look.buttons.split(',').takeIf {it.size==4}?.get(index) ?: initial[index]
        LCDMenu.Row(tr(title),value={ControllerLook.swatches.firstOrNull {it.first==current()}?.second?.let(::tr) ?: tr("Own colour")},
          help=when(index){0->tr("Left and right choose a colour for the top face button.");1->tr("Left and right choose a colour for the right face button.")
            2->tr("Left and right choose a colour for the bottom face button.");else->tr("Left and right choose a colour for the left face button.")}) {delta->
          val colours=(pad.look.buttons.split(',').takeIf {it.size==4} ?: initial).toMutableList()
          val at=ControllerLook.swatches.indexOfFirst {it.first==colours[index]}.coerceAtLeast(0)
          colours[index]=ControllerLook.swatches[Math.floorMod(at+if(delta<0)-1 else 1,16)].first
          chooseLook(pad.look.copy(buttons=colours.joinToString(",")),inMenu=true)
        }.also {it.swatches={ControllerLook.swatches.map {swatch->Colors.hex(swatch.first)}};it.selectedSwatch={ControllerLook.swatches.indexOfFirst {swatch->swatch.first==current()}}}
      }
      openMenu(LCDMenu(tr("Own colours"),rows,footer="< > colour · B back") {returnToLookRow("Buttons")})
    }
  }
  // The look's own colours (LookColour). COLOURS lists the four slots with a swatch each; a slot's
  // page has three bars and Reset. B steps out one page at a time, and the controller around the
  // glass is the preview. The words go through tr() by name, out of these maps.
  private val slotNames=mapOf("body" to "Body","buttons" to "Buttons","dpad" to "D-pad","accent" to "Accent")
  private val slotHelp=mapOf("body" to "The controller's body and its pattern.","buttons" to "The four round buttons.",
    "dpad" to "The D-pad and the sticks.","accent" to "The + in the logo and the effect's light.")
  private val colourWords=mapOf("page" to "Colours","reset" to "Reset","resetHelp" to "Go back to the original colour.")
  private val barWords=listOf(Triple(LookColour.Bar.HUE,"Colour","Left and right change the colour."),
    Triple(LookColour.Bar.STRENGTH,"Strength","From grey to the full colour."),Triple(LookColour.Bar.LIGHT,"Brightness","From dark to light."))
  /** The look as designed: what each slot starts from and goes back to. */
  private val designedTheme:PadTheme get()=pad.look.copy(colours="").theme
  private fun slotNow(slot:String)=LookColour.parse(pad.look.colours)[slot] ?: designedTheme.slotColour(slot)
  /** A colour equal to the slot's own is not kept: Reset and "back to where it was" are the same. */
  private fun setSlot(slot:String,colour:String?,quiet:Boolean=false) {
    val colours:MutableMap<String,String?> =LookColour.parse(pad.look.colours).toMutableMap()
    colours[slot]=colour?.takeIf {it!=designedTheme.slotColour(slot)}
    chooseLook(pad.look.copy(colours=LookColour.format(colours)),inMenu=true,quiet=quiet)
  }
  private fun showColourPage(at:String?=null) {
    val rows=LookColour.SLOTS.map {slot->
      val name=slotNames.getValue(slot)
      LCDMenu.Row(tr(name),value={if(LookColour.parse(pad.look.colours)[slot]==null)"" else tr("Own colour")},help=tr(slotHelp.getValue(slot)),adjustable=false,key=name) {showSlotColour(slot)}
        .apply {swatch={LookColour.colourOf(slotNow(slot))}}
    }
    val page=colourWords.getValue("page")
    val menu=LCDMenu(tr(page),rows,footer="A choose · B back",key=page) {returnToLookRow("Colours")}
    menu.cursor=at?.let {LookColour.SLOTS.indexOf(it).coerceAtLeast(0)} ?: 0
    openMenu(menu)
  }
  private fun showSlotColour(slot:String) {
    var hsl=LookColour.hsl(slotNow(slot))
    val start=pad.look.colours
    val rows=barWords.map {(which,title,help)->
      LCDMenu.Row(tr(title),value={if(which==LookColour.Bar.HUE)"${hsl[0]}°" else "${hsl[if(which==LookColour.Bar.STRENGTH)1 else 2]}%"},help=tr(help),adjustable=true,key=title) {delta->
        hsl=LookColour.stepBar(which,hsl,delta)
        setSlot(slot,if(hsl==LookColour.hsl(designedTheme.slotColour(slot)))null else LookColour.hexOfHsl(hsl[0],hsl[1],hsl[2]),quiet=true)
      }.apply {bar={LookColour.barStops(which,hsl).map(LookColour::colourOf) to LookColour.barAt(which,hsl)};repeats=true}
    }+LCDMenu.Row(tr(colourWords.getValue("reset")),help=tr(colourWords.getValue("resetHelp")),adjustable=false,key=colourWords.getValue("reset")) {
      setSlot(slot,null,quiet=true);hsl=LookColour.hsl(slotNow(slot))
    }
    val name=slotNames.getValue(slot)
    openMenu(LCDMenu(tr(name),rows,footer="< > change · B back",key=name) {
      // The page's changes were quiet: the look is reported once, as it is now.
      if(pad.look.colours!=start)Analytics.track(if(pad.look.needsPro && !proAvailable)"look_mix_preview" else "look_mix_set",pad.look.fields)
      showColourPage(slot)
    })
  }
  private fun saveCurrentLook() {
    val look=pad.look
    if(lookStore.saved.size==6) {
      val rows=lookStore.saved.map {slot->LCDMenu.Row(slot.name,help=tr("Replace this saved look. The other five stay saved."),adjustable=false) {nameLook(look,slot.id)}}
      openMenu(LCDMenu(tr("Replace a look"),rows,footer="A choose · B cancel") {returnToLookRow("Save this look")})
    } else nameLook(look)
  }
  private fun nameLook(look:ControllerLook,replacing:String?=null) {
    controllerPanel?.close()
    val initial=lookStore.saved.firstOrNull {it.id==replacing}?.name ?: tr("My look")
    val panel=ControllerPanel(this,tr("Save this look"),initial,editable=true)
    (panel.lcd.words as EditText).apply {setSingleLine(true);inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS;filters=arrayOf(android.text.InputFilter.LengthFilter(24))}
    panel.actions(ControllerPanel.Action(tr("Save"),ControllerPanel.Action.GO) {
      if(!lookStore.save(look,panel.lcd.text,replacing)){panel.note(tr("Name this look"),tr("Enter a name before saving."));return@Action}
      Analytics.track("look_saved",look.fields)
      panel.close();returnToLookRow("Save this look");session.settingsChanged()
    },ControllerPanel.Action(tr("Cancel")) {panel.close()})
    panel.edit();controllerPanel=panel.show()
  }

  private fun applySavedSkin() {
    pad.animation = prefs.getBoolean("controller-effects", true)
    pad.proActive=proAvailable
    pad.pixelFX=if(proAvailable)PixelFX.from(prefs.getString("controller-pixel-fx",null)) else PixelFX.OFF
    val press=PressFeedback.get(this)
    press.proActive=proAvailable
    if(BuildConfig.DEBUG)intent?.getStringExtra("pixel")?.let {pad.pixelFX=PixelFX.from(it)}
    // A screenshot run's finish wins over the saved one (debug builds only).
    if (BuildConfig.DEBUG) intent?.getStringExtra("skin")?.let { pad.skinName = PadTheme.named(it).id; return }
    if (!previewingLook) pad.look = if(purchases.checkingSavedLook) lookStore.committed else keptLook
    // The finish list keeps showing its highlighted finish (Pro bought from its own Pro page).
    settingsMenu?.let { it.onHighlight?.invoke(it.cursor) }
  }

  private fun applyLabels() {
    val preference = prefs.getString("controller-labels", "auto")
    // The player's choice, or for Follow the game what the view suggests: "standard", "classic"
    // or "playstation" (a computer whose games see a PlayStation controller).
    pad.labelSet = FaceLabelSet.active(preference, privateView.optString("labels"))
    // Letters the computer or game sets say what each button sends. With shapes shown they are
    // drawn as the shapes of those buttons.
    pad.faceLabels = FaceButtonLabels.from(privateView)
  }
  /** What the Remote's two keys are called in hints and help: A and B, or Cross and Circle. */
  private fun remoteKeyNames() = FaceButtonLabels.menuKeys(pad.labelSet)

  /**
   * The Get Pro page. Opened while a Pro look is held in the menu ([askHeld]), it asks about that
   * look: it shows it, and its closing keeps it with Pro or puts the kept look back.
   */
  private fun showPro(askHeld:Boolean=true) {
    if(proView!=null)return
    val asked=if(askHeld && !proAvailable)menuLooks.ask() ?: menuLooks.deciding else null
    asked?.let {look->proSource=if(look.finish=="mix")"mix" else "finish";showLook(look)}
    Analytics.track("paywall_view",proSource?.let {mapOf("source" to it)} ?: emptyMap());proSource=null
    val page=ProView(this,purchases,capturePrice)
    page.previewLook=asked
    proView=page
    page.onClose={root.removeView(page);proView=null;settleAskedLook();updateFocus();updateBack()}
    root.addView(page,FrameLayout.LayoutParams(-1,-1))
    updateFocus();updateBack()
  }

  // Joining

  private fun scan() {
    playReview.cancel()
    if (bluetoothMode) leaveBluetooth()
    session.neutral()
    pad.reset()
    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.CAMERA), 71)
    else openScanner()
  }

  private fun openScanner() {
    // Until a computer is saved, the scanner shows the way to one.
    val desktop: ((() -> Unit) -> Unit)? = if (session.computers.all().isEmpty()) ({ back -> showComputer(back) }) else null
    val share: (() -> Unit)? = desktop?.let { { DesktopLink.share(this, "scanner") } }
    scanner = QRScanner(this,::scannerProblem,{ root.post { session.journal.add(it) } },{ reportProblem() },desktop,share,{ joinByCode(it) }) {
      Analytics.track("qr_scan");join(it,"qr")
    }.apply { show() }
  }

  /** What the scanner cannot do right now, or null once its camera works again. Each new problem counts once. */
  private fun scannerProblem(code: String?) {
    val shown = session.linkStatus?.code
    if (code == null) { if (shown == "S1" || shown == "S4") session.showStatus(null); return }
    if (code != shown) Analytics.track("status_code", mapOf("code" to code))
    session.showStatus(StatusCatalog.of(code))
  }

  /** The app's own scanner and ENTER CODE while open, so a link from the camera can close them. */
  private var scanner: QRScanner? = null
  private var codePanel: JoinCodePanel? = null

  /** The pairing menu's Enter code (the scanner opens its own ENTER CODE, over the camera). */
  /** BACK goes one step back: to the menu's Enter code row when the panel was opened from there. */
  private fun enterCode(backToMenu: Boolean = false) {
    playReview.cancel()
    if (bluetoothMode) leaveBluetooth()
    session.neutral()
    pad.reset()
    codePanel = JoinCodePanel(this, onBack = { if (backToMenu && kind == "entry" && !isFinishing) returnToLookRow("Enter code") }) { joinByCode(it) }.apply { show() }
  }

  /**
   * A link found by its code goes exactly where a scanned QR code's link goes: the same parsing,
   * name prompt, trust checks and pairing. ENTER CODE has already counted it (join_code ok).
   */
  private fun joinByCode(link: String) = join(link, "code")


  private fun join(raw: String, method: String = "link", named: Boolean = false, way: VisitLog.Way = VisitLog.way(method)) {
    playReview.reset()
    if (bluetoothMode) leaveBluetooth()
    try {
      val pairing = Pairing.parse(raw)
      stopPractice()
      // A first game join asks for a name; pairing with a computer and a kept seat never wait.
      // A typed name saved before the age question: asked once, and the join goes ahead either way.
      val asks = if (prefs.getString("name", null).isNullOrBlank() && !session.skipsNamePrompt(raw)) "name" else if (!named && nameNeedsAge()) "age" else null
      VisitLog.shared.trying(way, desktop = pairing.fingerprint != null || pairing.computerJoin != null, asks = asks)
      if (asks == "name") { namePrompt(true) { join(raw, method, true, way) }; return }
      if (asks == "age") { askAge({ join(raw, method, true, way) }, { join(raw, method, true, way) }); return }
      feedbackPlayer.connect(pairing)
      gameModes.clear()
      endGameMode()
      session.join(raw, playerNameSetting(), method)
      viewKey = ""
      refreshStatus()
    } catch (e: Exception) {
      session.showStatus(StatusCatalog.of("S2"))
      if (bay.active) haptics.play(Haptics.Kind.WARNING)
    }
  }

  override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
    super.onRequestPermissionsResult(requestCode, permissions, grantResults)
    if (requestCode == 71) {
      openScanner()
    }
    if (requestCode == 72) {
      if (bluetoothPermissions()) { bluetooth?.probe(); if (bluetoothMode) bluetooth?.start() }
      if (bluetoothMode) showBluetooth()
    }
  }

  // Frames from the game

  private fun reportControlMode() {
    val modes=privateView.optJSONArray("modes")
    val supported=if(modes==null)emptyList()else (0 until modes.length()).mapNotNull {modes.opt(it) as? String}
    modeReporter.next(playing&&!bluetoothMode,privateView.optString("kind"),supported,currentMode,remotePreferences.resolve(privateView).hand)
      ?.let {session.event("controller-mode",it)}
  }

  private fun receive(type: String, f: JSONObject) {
    if (bluetoothMode) return
    when (type) {
      "welcome" -> {
        modeReporter.joined()
        // A real game takes over from practice.
        stopPractice(toHome = false)
        session.submitEntitlement(purchases.proof)
        showPlayer(null) { session.displayPlayerId.ifEmpty { null }?.let(::playerName) ?: tr("PLAYER") }
        if (bay.active && root.welcomeText.isBlank()) bay.connected(pad.player, pad.playerIsName)
        reportControlMode()
      }
      "feedback" -> feedbackPlayer.play(f)
      "feedback-catalog" -> feedbackPlayer.register(f.optJSONArray("entries"))
      "state" -> {
        if (session.hostAvailable == false) playReview.pause()
        latest = f.optJSONObject("game") ?: JSONObject()
        if(surface is RemoteSurface && session.targetName!=null)refreshRemoteLayout()
        gameSurface?.sharedState(latest, watchesDrawing())
        if (legacyView?.optString("kind") == "keypad") refreshLegacySurface()
      }
      "view" -> f.optJSONObject("view")?.takeIf { it.has("kind") }?.let { render(it) }
      "surface-patch" -> f.optJSONObject("patch")?.let { patch ->
        if (kind == "surface" && gameSurface?.patch(patch) == true) privateView.put("surface", gameSurface?.surfaceSnapshot())
      }
      "update-required" -> askToUpdate(f)
      "haptic" -> feedbackPlayer.play(LegacyHaptic.frame(f.opt("intensity")))
    }
  }

  /** Reuses the surface instance so menus and same-id updates keep typed text and tools. */
  private fun mountGameSurface() {
    val drawn = gameSurface ?: return
    removeSurface()
    applyOrientation()
    immersive(true)
    secureSurface()
    pad.attract = false
    if (bay.active) bay.hide()
    currentFocus?.let { focus ->
      (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(focus.windowToken, 0)
      focus.clearFocus()
    }
    drawn.theme = pad.theme
    root.post { refreshLookTilt() }
    // A game not trusted with settings draws below a phone-owned strip: its real origin and a Disconnect it cannot hide.
    val origin = if (session.gameOriginShown) session.gameOrigin else null
    val strip = originStrip.takeIf { origin != null }
    strip?.show(origin, drawn.layout?.parts?.any { it.node.optString("type") == "keyboard" } == true)
    val top = strip?.stripHeight ?: 0
    if (drawn.parent !== root || root.childCount != (if (strip == null) 1 else 2) || (drawn.layoutParams as? FrameLayout.LayoutParams)?.topMargin != top) {
      root.removeAllViews()
      (drawn.parent as? ViewGroup)?.removeView(drawn)
      (originStrip.parent as? ViewGroup)?.removeView(originStrip)
      root.addView(drawn, FrameLayout.LayoutParams(-1, -1).apply { topMargin = top })
      if (strip != null) root.addView(strip, FrameLayout.LayoutParams(-1, top, android.view.Gravity.TOP))
    }
  }
  private val originStrip by lazy { GameOriginStrip(this).apply { onDisconnect = { leave(byPlayer = true) } } }

  private fun secureSurface() {
    if (gameSurface?.hasSecret == true) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
  }

  private var pendingViewResult: Pair<String, String>? = null
  private fun announceMode(v: JSONObject) {
    val kind=v.optString("kind");if(kind=="waiting")return
    val id=v.optJSONObject("surface")?.optString("id")?:""
    val profile=v.optString("profileName").ifBlank { if(v.has("captions") && v.optString("hint").endsWith(" preset active."))v.optString("hint").removeSuffix(" preset active.") else "" }
    val label=when {
      id=="desktop/trackpad" -> tr("Trackpad")
      id=="desktop/keyboard" -> tr("Keyboard")
      id.startsWith("deck/") -> tr("Button deck")
      kind in listOf("gamepad","remote") -> v.optString("modeName").ifBlank { profile.takeIf { it.isNotBlank() }?.let { tr("Keys and mouse · {0}", it) } ?: if(currentMode==ControllerMode.GAMEPAD)tr("Game controller") else tr(currentMode.title) }
      else -> v.optString("title").ifBlank { id.substringBefore('/').ifBlank { tr("Game screen") } }
    }
    if(label==announcedMode)return
    announcedMode=label
    // A game's own name for its mode or screen keeps English capitals; the app's words take its language's.
    val fromGame=when {
      id=="desktop/trackpad" || id=="desktop/keyboard" || id.startsWith("deck/") -> false
      kind in listOf("gamepad","remote") -> v.optString("modeName").isNotBlank()
      else -> v.optString("title").isNotBlank() || id.substringBefore('/').isNotBlank()
    }
    val screen=gameSurface
    // A screen with words on its glass says itself what it is: a notice on top would hide them.
    if(screen?.hasWords==true)screen.announceForAccessibility(label)
    else if(screen!=null)screen.say(label,2.6,fromGame)else lcd.say(label,2.6,fromGame)
  }

  /** The hint on screen is the desktop app's own words, now in the phone's language. */
  private var desktopOwnHint = false
  private fun render(incoming: JSONObject) {
    // The desktop app's own words (its deck, trackpad, keyboard and hints) in the phone's language.
    val desk = DesktopWords.localized(incoming)
    val v = desk.view
    desktopOwnHint = desk.ownHint
    fun supported(view: JSONObject) = when(view.optString("kind")) {
      "surface" -> GameSurfaceModel.normalizeSurface(view.optJSONObject("surface")) != null
      "gamepad", "remote", "waiting", "secret-role", "drawing", "keypad", "choices", "desktop" -> true
      else -> false
    }
    val legacy = v.optJSONObject("legacy")
    val status = if(supported(v)) "shown" else if(legacy != null && supported(legacy)) "fallback" else "unsupported"
    pendingViewResult = (v.opt("id") as? String)?.takeIf { it.length in 1..64 }?.let { it to status }
    if(status == "unsupported") session.showStatus(StatusCatalog.of("V3"))
    val selected = if(status == "fallback") legacy!! else v
    if (selected.optString("kind") in LegacySurface.kinds) {
      if (legacyView?.optString("id") != selected.optString("id") ||
          legacyView?.optString("kind") != selected.optString("kind") || legacyView?.optString("phase") != selected.optString("phase")) {
        selectedDial = 0; legacyChoicePage = 0
      }
      legacyView = JSONObject(selected.toString())
      refreshLegacySurface()
    } else { legacyView = null; renderContent(selected) }
    refreshGameMenu()
    announceMode(selected)
    feedbackPlayer.view(v)
    refreshStatus()
    reportMotion()
    refreshVolumeKeys()
    root.invalidate()
  }

  private fun refreshLegacySurface() {
    legacyView?.let { LegacySurface.adapt(it,latest,selectedDial,legacyChoicePage)?.let { view -> renderContent(view) } }
  }

  private fun surfaceEvent(name: String, payload: Any) {
    VisitLog.shared.pressed()
    if(name=="surface-switch")Analytics.track("mode_change",mapOf("mode" to ((payload as? JSONObject)?.optString("to")?:""),"source" to "surface-quick"))
    val data = payload as? JSONObject ?: JSONObject()
    if (inputPaused || settingsMenu != null || session.surfaceSuspended) {
      if (isSurfaceRelease(data)) session.event(name,payload)
      return
    }
    if (legacyView == null) { session.event(name,payload); return }
    when (name) {
      LegacySurface.SELECT -> { selectedDial=data.optInt("index").coerceIn(0,3); session.event("select",JSONObject().put("index",selectedDial)); refreshLegacySurface() }
      LegacySurface.DIGIT -> session.event("dial",JSONObject().put("index",selectedDial).put("value",data.optInt("value").coerceIn(0,9)))
      LegacySurface.PAGE -> { legacyChoicePage=data.optInt("page").coerceAtLeast(0); refreshLegacySurface() }
      else -> session.event(name,payload)
    }
  }

  private fun renderContent(v: JSONObject) {
    if (v.optString("kind") == "surface") {
      if (GameSurfaceModel.normalizeSurface(v.optJSONObject("surface")) == null) return
      pad.instruments = GamepadInstruments.NONE
      pad.playerColor = BodyGlow.player(v.opt("playerColor"))
      val entering = kind != "surface"
      if (entering) { session.neutral(); pad.reset(); dropMenu(); stopPractice(toHome = false) }
      privateView = v
      kind = "surface"
      val drawn = gameSurface ?: GameSurfaceView(this).also {
        it.onEvent = { name, payload -> surfaceEvent(name,payload) }
        it.onGameAction = { if (liveGameControls()) playReview.game.action(SystemClock.elapsedRealtime()) }
        it.onMenu = { options() }
        it.onDisconnect = { leave(byPlayer = true) }
        it.onDetails = { showConnectionDetails() }
        it.sharingAllowed = { sharing.allowed }
        it.sharingBlocked = {
          if (sharing.age == Sharing.Age.UNKNOWN) askAge({})
          else gameSurface?.say(tr("Typing and drawing are off. An adult can turn them on in Settings, Sharing."), 5.0)
        }
        it.onButton = { button, down ->
          if(button==8 && down && session.canDisconnect) { leave(byPlayer = true) }
          else if ((!inputPaused && settingsMenu == null && !session.surfaceSuspended) || !down) {
            session.controls = session.controls.copy().also { controls ->
              controls.buttons[button] = if(down) 1.0 else 0.0
              controls.at = gameSurface?.inputAt ?: SystemClock.uptimeMillis().toDouble()
            }
            session.sendInput(force = !down, at = gameSurface?.inputAt)
          }
        }
        gameSurface = it
      }
      drawn.show(v)
      secureSurface()
      drawn.sharedState(latest, watchesDrawing())
      if (settingsMenu == null) mountGameSurface()
      refreshStatus()
      return
    }
    if (kind == "surface") { gameSurface?.cancelTouches(); dropMenu(); viewKey = "" }

    if (privateView.optString("kind") != v.optString("kind") || privateView.optString("phase") != v.optString("phase")) {
      session.neutral(); pad.reset()
      // Another round never starts with the gas on.
      dropGas()
      // The throttle has no spring: its lever still stands where it was, so the game gets it again.
      resendThrottle()
    }
    privateView = v
    pad.instruments = GamepadInstruments.from(v)
    // Like the label it belongs to the view: a phone that reconnects keeps it, leaving the game ends it.
    pad.playerColor = BodyGlow.player(v.opt("playerColor"))
    val next = v.optString("kind", "waiting")
    if (next == "gamepad" || next == "remote") {
      showPlayer(GamepadInstruments.playerLabel(v)) { if (session.displayPlayerId.isEmpty()) "CLASSIC" else playerName(session.displayPlayerId) }
      val modes = v.optJSONArray("modes")
      val ids = if (modes == null) emptyList() else (0 until modes.length()).mapNotNull { modes.opt(it) as? String }
      // Another game that names no modes: the earlier game's choice of controller is over.
      if (gameModes.endsEarlierGame(v.optString("title"), ids)) gameMode = null
      val chosen = gameModes.receive(v.optString("title"), ids, currentMode)
      // The game's choice lasts for this game only: the player's own shape is never overwritten.
      if (chosen != currentMode) gameMode = chosen
      gameWantsComplete = v.optBoolean("completeControls")
      pad.cockpit = Cockpit.from(v)
      applyPadStyle()
      applyLabels()
      val newPad = kind != "gamepad"
      if (newPad || (surface?.mode ?: ControllerMode.GAMEPAD) != currentMode) showPad()
      refreshRemoteLayout()
      reportControlMode()
      // Readouts resend the whole view up to 20 times a second: set the hint only when it changes
      // (or the gamepad is new), so local messages on the LCD are not overwritten.
      // The game's own hint as it sent it; READY is the app's word for none.
      val hint = if (!v.has("hint")) tr("READY") else v.optString("hint")
      if (newPad || hint != lastViewHint) { pad.hintFromGame = v.has("hint") && !desktopOwnHint; pad.hint = hint; lastViewHint = hint }
      return
    }
    val stable = JSONObject(v.toString()).apply { remove("ink"); remove("feedback") }.toString()
    if (stable == viewKey) return
    viewKey = stable
    kind = next
    if (next == "waiting") {
      window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      pad.attract = true
      showController(PairingBay.Mode.Waiting(if (!v.has("title")) tr("Your game") else v.optString("title"), isName = v.has("title")))
      // The game's own words: English capitals.
      v.optString("text").takeIf { it.isNotEmpty() }?.let { bay.say(it, 4.0, fromGame = true) }
      return
    }
    pad.attract = false
    if (bay.active) bay.hide()
    dropMenu()
    if(next=="desktop") {
      applyOrientation()
      immersive(true)
      window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
      val page=ControllerLegacyPage(this).apply {
        onMenu={options()};onDisconnect={leave(byPlayer = true)}
        showDesktop(v) {name,payload->VisitLog.shared.pressed();if(!inputPaused || payload.opt("down")==false)session.event(name,payload)}
        screen.onStatusTap={showConnectionDetails()}
      }
      root.removeAllViews();root.addView(page,FrameLayout.LayoutParams(-1,-1))
      refreshStatus()
      return
    }
    showController(PairingBay.Mode.Waiting(if (!v.has("title")) tr("Your game") else v.optString("title"), isName = v.has("title")))
    session.showStatus(StatusCatalog.of("V3"))
  }

  // Bluetooth controller mode (Android 9+): this phone as a Bluetooth gamepad.

  private fun bluetoothPermissions() = Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
  private fun prepareBluetooth() { if (Build.VERSION.SDK_INT >= 28 && bluetooth == null) bluetooth = BluetoothGamepad(this).apply { onChanged = { bluetoothChanged() } } }
  private fun bluetoothExplanation() = when {
    Build.VERSION.SDK_INT < 28 -> tr("Bluetooth controller requires Android 9 or later.")
    bluetooth?.hasAdapter != true -> tr("This phone does not support Bluetooth controller mode.")
    !bluetoothPermissions() -> tr("Allow Nearby devices access to use Bluetooth controller.")
    else -> bluetooth?.message ?: tr("This phone does not support Bluetooth controller mode.")
  }

  private fun requestBluetoothPermissions() {
    if (Build.VERSION.SDK_INT < 31) return
    val permissions = arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
    val asked = prefs.getBoolean("bluetooth-permission-asked", false)
    if (asked && permissions.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED && !shouldShowRequestPermissionRationale(it) })
      startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
    else {
      prefs.edit().putBoolean("bluetooth-permission-asked", true).apply()
      requestPermissions(permissions, 72)
    }
  }

  private fun bluetoothAction(action: () -> Unit) {
    try { action() } catch (_: SecurityException) {
      if (bluetoothMode) showBluetooth() else lcd.say(tr("Allow Nearby devices access to use Bluetooth controller."))
    } catch (_: android.content.ActivityNotFoundException) {
      bluetoothNotice(tr("Bluetooth is unavailable on this device."))
    }
  }
  private fun bluetoothNotice(text:String) {
    controllerPanel?.close()
    val panel=ControllerPanel(this,tr("Bluetooth"),text)
    panel.actions(ControllerPanel.Action(tr("Close")){panel.close()})
    controllerPanel=panel.show()
  }

  @Suppress("DEPRECATION")
  private fun enableBluetooth() {
    if (!bluetoothPermissions()) { requestBluetoothPermissions(); return }
    bluetoothAction { startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 73) }
  }

  /**
   * The computer is picked in Android's own device list (the Companion Device Manager), as Google
   * Play's Families rules ask: the app sees only the computer the player picks, never the phone's
   * other devices, and the phone is never made visible to everyone nearby.
   */
  private var bluetoothHint: String? = null
  @Suppress("DEPRECATION")
  private fun chooseComputer() {
    if (!bluetoothPermissions()) { requestBluetoothPermissions(); return }
    val manager = getSystemService(CompanionDeviceManager::class.java)
    if (manager == null || !packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) { bluetoothNotice(tr("This phone cannot pick Bluetooth devices for apps.")); return }
    bluetoothHint = null
    val request = AssociationRequest.Builder().addDeviceFilter(BluetoothDeviceFilter.Builder().build()).setSingleDevice(false).build()
    val callback = object : CompanionDeviceManager.Callback() {
      private fun open(chooser: IntentSender) {
        try { startIntentSenderForResult(chooser, 75, null, 0, 0, 0) } catch (_: Exception) { bluetoothNotice(tr("Android's device list did not open; try again.")) }
      }
      @Deprecated("Android 12 and earlier call this; later versions call onAssociationPending.")
      override fun onDeviceFound(chooser: IntentSender) = open(chooser)
      override fun onAssociationPending(chooser: IntentSender) = open(chooser)
      override fun onFailure(error: CharSequence?) {
        if (isFinishing || isDestroyed) return
        bluetoothHint = tr("No computer chosen. If yours was not in the list, open Bluetooth settings on your computer so it can be found, then tap Choose computer again. Some phones also need Location turned on while they search.")
        if (bluetoothMode && kind == "bluetooth") showBluetooth()
      }
    }
    try { if (Build.VERSION.SDK_INT >= 33) manager.associate(request, mainExecutor, callback) else manager.associate(request, callback, null) }
    catch (_: Exception) { bluetoothNotice(tr("Android's device list did not open; try again.")) }
  }

  /** The device picked in Android's list (classic Bluetooth, so a BluetoothDevice). */
  @Suppress("DEPRECATION")
  private fun chosenDevice(data: Intent?): BluetoothDevice? {
    data ?: return null
    val device = if (Build.VERSION.SDK_INT >= 33) data.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)
      else data.getParcelableExtra<BluetoothDevice>(CompanionDeviceManager.EXTRA_DEVICE)
    if (device != null || Build.VERSION.SDK_INT < 33) return device
    val mac = data.getParcelableExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, android.companion.AssociationInfo::class.java)?.deviceMacAddress?.toString() ?: return null
    return remoteDevice(mac)
  }
  private fun remoteDevice(mac: String) = try { (getSystemService(BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager)?.adapter?.getRemoteDevice(mac.uppercase()) } catch (_: Exception) { null }

  /** The computers picked in Android's list before: the only devices this app knows of. */
  @Suppress("DEPRECATION")
  private fun chosenComputers(): List<BluetoothDevice> {
    val manager = getSystemService(CompanionDeviceManager::class.java) ?: return emptyList()
    val macs = try { if (Build.VERSION.SDK_INT >= 33) manager.myAssociations.mapNotNull { it.deviceMacAddress?.toString() } else manager.associations } catch (_: Exception) { emptyList() }
    return macs.map { it.uppercase() }.distinct().mapNotNull { remoteDevice(it) }
  }

  @Deprecated("Activity result")
  override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
    @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
    if (requestCode == 73) {
      if (bluetoothPermissions()) { bluetooth?.probe(); if (bluetoothMode) bluetooth?.start() }
      if (resultCode != RESULT_OK) bluetoothNotice(tr("Turn on Bluetooth to use Bluetooth controller."))
      if (bluetoothMode) showBluetooth()
    }
    if (requestCode == 75) {
      val device = if (resultCode == RESULT_OK) chosenDevice(data) else null
      if (device != null) bluetooth?.choose(device)
      if (bluetoothMode) showBluetooth()
    }
  }

  private fun openBluetooth() {
    if (!bluetoothMode) {
      session.close()
      feedbackPlayer.setActive(false)
      sensors.unregisterListener(this)
      bluetoothMode = true
      pad.reset()
      bluetoothHost = null
    }
    prepareBluetooth()
    showBluetooth()
    if (bluetoothPermissions()) bluetooth?.start()
  }

  private fun bluetoothChanged() {
    if (isFinishing || isDestroyed) return
    val device = bluetooth?.connected
    val connectedNow = device != null && device != bluetoothHost
    bluetoothHost = device
    if (!bluetoothMode) return
    pad.showConnection(ConnectionIndicator.bluetooth(device != null, bluetooth?.connecting == true))
    pad.cellular = false
    pad.connectionText = bluetoothExplanation()
    if (connectedNow && resumed) { showPad(true); return }
    if (kind == "bluetooth-pad" && device == null) { pad.reset(); showBluetooth() } else if (kind == "bluetooth") showBluetooth()
  }

  private fun showBluetooth() {
    kind = "bluetooth"
    dropMenu()
    if (bay.active) bay.hide()
    pad.attract = false
    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    applyOrientation()
    immersive(false)
    val s = column(tr("Bluetooth controller"))
    s.addView(label(bluetoothHint ?: bluetoothExplanation()))
    val allowed = bluetoothPermissions()
    val ready = allowed && bluetooth?.registered == true
    s.addView(label(tr("On your computer or TV, open Bluetooth settings so it can be found. Then tap Choose computer, pick it in Android’s list and accept the pairing code on both screens."), 14f))
    if (!allowed && Build.VERSION.SDK_INT >= 31) s.addView(button(tr("Allow Bluetooth access")) { requestBluetoothPermissions() })
    if (allowed && bluetooth?.hasAdapter == true && bluetooth?.enabled != true) s.addView(button(tr("Turn on Bluetooth")) { enableBluetooth() })
    val canChoose = ready && bluetooth?.busy == false
    s.addView(button(tr("Choose computer")) { chooseComputer() }.apply { isEnabled = canChoose; alpha = if (canChoose) 1f else 0.45f })
    s.addView(label(tr("Your computers"), 23f))
    val devices = if (allowed) chosenComputers() else emptyList()
    if (devices.isEmpty()) s.addView(label(tr("None yet. Tap Choose computer to add one."), 14f))
    for (device in devices) {
      val line = row(s)
      line.gravity = Gravity.CENTER_VERTICAL
      line.addView(label(bluetooth?.name(device) ?: tr("Computer")).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
      val enabled = ready && bluetooth?.connected == null && bluetooth?.busy == false
      line.addView(button(tr("Connect")) { bluetooth?.choose(device) }.apply { isEnabled = enabled; alpha = if (enabled) 1f else 0.45f })
    }
    if (bluetooth?.connected != null) s.addView(button(tr("Show controller"), "yellow") { showPad(true) })
    val canDisconnect = bluetooth?.connected != null || bluetooth?.busy == true
    s.addView(button(tr("Disconnect"), "dark") { pad.reset(); bluetooth?.disconnect() }.apply { isEnabled = canDisconnect; alpha = if (canDisconnect) 1f else 0.45f })
    s.addView(button(tr("Back"), "dark") { leaveBluetooth() })
  }

  private fun leaveBluetooth() {
    pad.reset()
    bluetooth?.close()
    bluetooth = null
    bluetoothMode = false
    applyNetwork()
    bluetoothHost = null
    pad.completeControls = false
    applyLabels()
    if (tilt && started) startSensors()
    prepareBluetooth()
    showEntry()
    if (bluetoothPermissions()) bluetooth?.probe()
  }

  private fun backFromBluetooth() {
    if (kind == "bluetooth-pad") { pad.reset(); bluetooth?.neutral(); showBluetooth() } else leaveBluetooth()
  }

  /**
   * System Back (predictive back on Android 13 and later): closes an open LCD menu or settings, goes
   * back in a game's open list, leaves practice or Bluetooth mode, and only then leaves the app as
   * usual. It is enabled only while there is something to close, so otherwise the system's own Back
   * runs (and animates).
   */
  private val back = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() {
      when (backKey) {
        BackKey.PRO -> proView?.onClose?.invoke()
        BackKey.GUIDE -> appGuide?.onClose?.invoke()
        BackKey.BLUETOOTH -> backFromBluetooth()
        BackKey.SETTINGS -> if (lcd.menu?.back != null) lcd.goBack() else closeSettings()
        // The menu pad's red key goes down and up, so the game hears its button 1.
        BackKey.GAME_LIST -> pad.tap(1 - FaceButtonLabels.acceptIndex(pad.labelSet))
        BackKey.PRACTICE -> closePractice()
        null -> {}
      }
      updateBack()
    }
  }
  private val backKey get() = BackKey.of(pro = proView != null, guide = appGuide != null, bluetooth = bluetoothMode, settings = settingsMenu != null,
    gameList = ::pad.isInitialized && pad.gameMenu != null, practice = practice != null)

  private fun updateBack() {
    back.isEnabled = backKey != null
    refreshScanKey()
  }

  // Tilt steering and physical gamepads

  @Volatile private var lastMotionSample = 0L
  private val motionReport = object : Runnable {
    override fun run() {
      reportMotion()
      if (started) VisitLog.shared.see(visitScreen())
      if (started) root.postDelayed(this, 400)
    }
  }
  private fun reportMotion() {
    if (!::sensors.isInitialized) return
    val mode = surface?.mode ?: currentMode
    if(mode==ControllerMode.REMOTE) {
      val receiving=surface is RemoteSurface && remoteSensors.fresh()!=null && started && !inputPaused && settingsMenu==null
      val code=if(!remotePreferences.motion)"M5" else if(!remoteSensors.available)"M3" else if(!receiving && SystemClock.uptimeMillis()-remoteBegan>=1200)"M4" else null
      (surface as? RemoteSurface)?.showMotionState(code)
      val problem=if(surface is RemoteSurface && started && !inputPaused && settingsMenu==null)code?.let { StatusCatalog.of(it,mainKey=remoteKeyNames().first) } else null
      if(remoteProblem != problem){remoteProblem=problem;problem?.let{session.journal.add(it.text,it.code)};refreshStatus()}
      session.reportMotion(if(!remoteSensors.available)"unavailable" else if(remotePreferences.motion)"on" else "off",receiving)
      return
    }
    if(remoteProblem!=null){remoteProblem=null;refreshStatus()}
    val sensor = if (mode == ControllerMode.GAMEPAD) sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
      else sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val enabled = !bluetoothMode && kind != "surface" && when(mode) {
      ControllerMode.GAMEPAD -> tilt
      ControllerMode.WHEEL -> motionSettings.tiltSteering
      ControllerMode.FLIGHT -> motionSettings.tiltFlight
      ControllerMode.REMOTE -> remotePreferences.motion
    }
    val receiving = enabled && started && !inputPaused && settingsMenu == null &&
      lastMotionSample > 0 && SystemClock.elapsedRealtime() - lastMotionSample < 400 &&
      (if (mode == ControllerMode.GAMEPAD) tiltReady else newestGravity?.let { Motion.screenAngle(it.g) != null } == true)
    if (surface == null && tiltReady && !receiving) releaseTilt()
    session.reportMotion(if(sensor == null) "unavailable" else if(enabled) "on" else "off", receiving)
  }

  private fun releaseTilt() {
    if (!tiltReady) return
    tiltReady = false; tiltValue = 0.0
    if (surface == null && !bluetoothMode && !inputPaused && !menuOpen && !bay.active && !session.surfaceSuspended) {
      val next = session.controls.copy(); next.axes[0] = 0.0; session.controls = next; session.sendInput()
    }
  }

  private fun toggleTilt() {
    tilt = !tilt
    tiltReady = false
    tiltValue = 0.0
    prefs.edit().putBoolean("controller-tilt", tilt).apply()
    if (tilt) {
      if (sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) == null) {
        tilt = false
        prefs.edit().putBoolean("controller-tilt", false).apply()
        lcd.say(tr("Motion sensors are not available here"))
        return
      }
      startSensors()
    } else {
      sensors.unregisterListener(this)
      val c = session.controls.copy()
      c.axes[0] = 0.0
      session.controls = c
    }
  }

  private fun startSensors() {
    sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
  }

  /** The gamepad's tilt steering (rotation vector); the wheel and flight read gravity on their own thread. */
  override fun onSensorChanged(e: SensorEvent) {
    if (!tilt || inputPaused || bluetoothMode || session.surfaceSuspended || surface != null || e.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
    lastMotionSample = SystemClock.elapsedRealtime()
    val matrix = FloatArray(9)
    SensorManager.getRotationMatrixFromVector(matrix, e.values)
    // The third row is world up in device axes. The wheel uses gravity (down).
    val g = DeviceGravity(-matrix[6].toDouble(),-matrix[7].toDouble(),-matrix[8].toDouble())
    val angle = Motion.screenAngle(g) ?: return releaseTilt()
    val turn = Motion.wrapDegrees(angle - Motion.levelAngle(displayRotation()) - motionSettings.wheelCentre)
    tiltValue = Motion.deadzone((turn / (motionSettings.wheelRange/2)).coerceIn(-1.0,1.0),motionSettings.deadzone)
    tiltReady = true
    if (!menuOpen && !bay.active) {
      val c = session.controls.copy()
      c.axes[0] = tiltValue
      if (touchingController) played(c)
      c.at = SystemClock.uptimeMillis().toDouble() - (SystemClock.elapsedRealtimeNanos() - e.timestamp) / 1e6
      session.controls = c
      session.sendInput()
    }
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

  override fun onGenericMotionEvent(e: MotionEvent): Boolean {
    if (bluetoothMode || inputPaused) return super.onGenericMotionEvent(e)
    if (e.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK && e.action == MotionEvent.ACTION_MOVE) {
      return physicalInput(e.deviceId, e.eventTime) { c ->
        physicalPads.getValue(e.deviceId).let { if (listOpen) it.readList(c, e::getAxisValue) else it.read(c, e::getAxisValue) }
        if (kind == "entry" && c.axes.any { kotlin.math.abs(it) > .25 }) playReview.cancel()
      }
    }
    return super.onGenericMotionEvent(e)
  }

  /** A game's list is what the controls work now, not the app's own menu over it. */
  private val listOpen get() = settingsMenu == null && pad.gameMenu != null

  /** A gamepad connected to the phone does what the drawn controls do: it drives the open menu, the home, practice or the game. */
  private fun physicalInput(device: Int, at: Long, change: (Controls) -> Unit): Boolean {
    if (settingsMenu == null && practice == null && session.surfaceSuspended) return true
    physicalPads.getOrPut(device) { PhysicalAxes() }
    val c = (if (settingsMenu != null || bay.active) menuPrevious else if (practice != null) practiceControls else session.controls).copy()
    change(c)
    c.at = at.toDouble()
    if (settingsMenu != null) { menuInput(c); return true }
    if (bay.active && bay.mode == PairingBay.Mode.Pair) { homeInput(c); return true }
    if (practice != null) { practiceInput(c); return true }
    played(c)
    session.controls = c
    session.sendInput()
    return true
  }

  private val gameKeys = mapOf(
    KeyEvent.KEYCODE_BUTTON_A to 0, KeyEvent.KEYCODE_BUTTON_B to 1, KeyEvent.KEYCODE_BUTTON_X to 2, KeyEvent.KEYCODE_BUTTON_Y to 3,
    KeyEvent.KEYCODE_BUTTON_L1 to 4, KeyEvent.KEYCODE_BUTTON_R1 to 5, KeyEvent.KEYCODE_BUTTON_L2 to 6, KeyEvent.KEYCODE_BUTTON_R2 to 7,
    KeyEvent.KEYCODE_BUTTON_SELECT to 8, KeyEvent.KEYCODE_BUTTON_START to 9, KeyEvent.KEYCODE_BUTTON_THUMBL to 10, KeyEvent.KEYCODE_BUTTON_THUMBR to 11,
    KeyEvent.KEYCODE_DPAD_UP to 12, KeyEvent.KEYCODE_DPAD_DOWN to 13, KeyEvent.KEYCODE_DPAD_LEFT to 14, KeyEvent.KEYCODE_DPAD_RIGHT to 15,
  )

  /** Its SELECT went down while the one on the screen said DISCONNECT. */
  private var selectLeaves = false
  /** SELECT on the screen says DISCONNECT. On a game's own wheel or flight stick START says it. */
  private val selectSaysLeave get() = session.canDisconnect && settingsMenu == null && pad.gameMenu == null && surface?.cockpit == null

  private fun physicalKey(keyCode: Int, event: KeyEvent, down: Boolean): Boolean {
    val i = gameKeys[keyCode] ?: return false
    if(inputPaused)return true
    if (i in 6..7 && PhysicalAxes.hasTriggers(event.device)) return true
    if (!PhysicalAxes.counts(i, down, event.repeatCount, listOpen)) return true
    if (down) PressFeedback.press(this, if (i >= 12) Haptics.Kind.DPAD else if (i in 4..7) Haptics.Kind.SHOULDER else Haptics.Kind.BUTTON)
    if (i == 8 && down && settingsMenu == null && pad.scansOnSelect) { scan(); return true }
    if (i == 8) {
      val began = selectLeaves
      selectLeaves = down && selectSaysLeave
      if (selectLeaves) return true
      if (began) { if (selectSaysLeave) leave(byPlayer = true); return true }
    }
    return physicalInput(event.deviceId, event.eventTime) { it.buttons[i] = if (down) 1.0 else 0.0 }
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
    if (!bluetoothMode && padScreen && physicalKey(keyCode, event, true)) return true
    return super.onKeyDown(keyCode, event)
  }

  override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
    if (!bluetoothMode && padScreen && physicalKey(keyCode, event, false)) return true
    return super.onKeyUp(keyCode, event)
  }

  // Network, versioning and practice.

  /** Wi-Fi or mobile data: told to the game, and on mobile data a quiet mark on the controller's screen. */
  private fun applyNetwork() {
    val kind = if (fakeCellular) "cellular" else networkWatch.kind
    session.networkChanged(kind)
    pad.cellular = !bluetoothMode && kind == "cellular"
    if (kind == "cellular" && playing) remindCellular()
  }

  /** Once per launch, after joining, a 3-second line on the controller's screen; the mark stays. */
  private fun remindCellular() {
    if (cellularHinted || settingsMenu != null || !padScreen) return
    cellularHinted = true
    // After the "connected" message, not on top of it.
    root.postDelayed({ if (settingsMenu == null) lcd.say(tr("On mobile data · Wi-Fi is faster"), 3.0) }, 2500)
  }

  /**
   * The player's own answer to a host that offers its settings panel (docs/settings-consent.md).
   * A phone-owned panel names the host this phone actually opened; Allow covers this connection
   * only and Not now changes nothing. The game keeps its input while the panel is closed.
   */
  private fun askSettingsConsent() {
    if (isFinishing || isDestroyed || !session.settingsOffered) return
    val peer = session.peerKey
    val origin = session.gameOrigin
    closeSettings()
    val panel = ControllerPanel(this, tr("Settings"), SettingsConsent.question(origin, connectedName(tr("Game"))))
    panel.actions(ControllerPanel.Action(tr("Allow"), ControllerPanel.Action.GO) {
        panel.close()
        // The connection may have changed while the panel was open: never grant a different peer.
        if (SettingsConsent.sameOffer(peer, session.peerKey, session.settingsOffered)) session.allowSettings()
      }, ControllerPanel.Action(tr("Not now")) { panel.close() })
    panel.show()
  }

  /** A game that needs a newer Controller+: which version, and Controller+'s own update page. */
  private fun askToUpdate(f: JSONObject) {
    if (isFinishing || isDestroyed || updateDialog?.isShowing == true) return
    val minimum = (f.opt("minimum") as? String)?.takeIf { AppVersion.valid(it) }
    Analytics.track("update_prompt", mapOf("minimum" to (minimum ?: "unknown")))
    // The link is never taken from the server (a hostile one could send anything): Update always
    // opens Controller+'s own update page. The game's name is shown as plain, short text.
    val prompt=UpdatePrompt.parts(f.opt("game") as? String, minimum, AppVersion.name)
    val panel=ControllerPanel(this,"V1 · "+tr("Update Controller+"),prompt.joinToString("") {it.text})
    panel.lcd.show(prompt)
    panel.actions(ControllerPanel.Action(tr("Update"),ControllerPanel.Action.GO) {
        try {
          startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpdatePrompt.URL)))
        } catch (_: android.content.ActivityNotFoundException) {
          panel.note(tr("Update"),tr("Open controller.plus/update to update."))
        }
      },ControllerPanel.Action(tr("Not now")){panel.close()})
    updateDialog=panel.dialog
    panel.show()
  }

  /**
   * Capture and test runs record and send nothing (see [CaptureRun]): debug entry points, a test
   * harness, the monkey, and Firebase Test Lab, where Play's pre-launch report runs release builds.
   */
  private fun captureRun(i: Intent?): Boolean {
    val extras = try { i?.extras?.keySet().orEmpty() } catch (_: RuntimeException) { emptySet() }
    val testLab = try { android.provider.Settings.System.getString(contentResolver, "firebase.test.lab") } catch (_: RuntimeException) { null }
    return CaptureRun.of(BuildConfig.DEBUG, extras, testLab, ActivityManager.isUserAMonkey(),
      Build.VERSION.SDK_INT >= 29 && ActivityManager.isRunningInUserTestHarness())
  }

  private val practiceFrame = object : Choreographer.FrameCallback {
    override fun doFrame(frameTimeNanos: Long) {
      val game = practice ?: return
      if (settingsMenu != null) return
      Choreographer.getInstance().postFrameCallback(this)
      if (inputPaused) { game.clock.reset(); return }
      val count = game.clock.steps(frameTimeNanos)
      if (count == 0) return
      val screen = lcd
      repeat(count) { game.step(practiceControls, screen, practiceChanged) }
      surface?.let { it.practiceCharge = game.charge(it.cockpit) }
      game.render()
      screen.invalidate()
    }
  }

  private fun startPractice() = startPractice(null, false, false)

  private fun startPractice(gameId: String?, bot: Boolean, result: Boolean) {
    if (!padScreen || (practice == null && !canPractice)) return
    playReview.cancel()
    stopPracticeFrames()
    practice?.finish()
    val mode = currentMode
    val game = PracticeGame.open(mode, getSharedPreferences("practice", MODE_PRIVATE), feedbackPlayer,
      pad.labelSet, pad.theme, gameId, bot, result) ?: return stopPractice()
    practice = game
    Analytics.practicing(true, mode.id)
    feedbackPlayer.preparePractice()
    if (bay.active) bay.hide()
    pad.attract = false
    pad.showConnection(ConnectionIndicator.of(ConnectionIndicator.State.OFF))
    pad.selectCloses = true
    refreshScanKey()
    pad.reset()
    surface?.reset()
    releasePracticeControls()
    pad.screen.practice = null
    surface?.screen?.practice = null
    lcd.clearMessage()
    showPracticeControls()
    resendThrottle()
    game.step(practiceControls, lcd, practiceChanged)
    game.render()
    updateBack()
    startPracticeFrames()
  }

  private fun showPracticeControls() {
    val game = practice ?: return
    lcd.practice = game
    when (game.mode) {
      ControllerMode.GAMEPAD -> pad.practiceSticks = game.sticks
      ControllerMode.WHEEL, ControllerMode.FLIGHT -> surface?.cockpit = game.cockpit()
      ControllerMode.REMOTE -> refreshRemoteLayout()
    }
  }

  private fun startPracticeFrames() {
    practice?.clock?.reset()
    stopPracticeFrames()
    Choreographer.getInstance().postFrameCallback(practiceFrame)
  }

  private fun stopPracticeFrames() = Choreographer.getInstance().removeFrameCallback(practiceFrame)

  private fun releasePracticeControls() {
    practiceControls.buttons.fill(0.0)
    practiceControls.axes.fill(0.0)
    practice?.controls?.clear()
  }

  private fun practiceInput(c: Controls) {
    val close = c.buttons[8] > .5 && practiceControls.buttons[8] <= .5
    c.buttons.copyInto(practiceControls.buttons)
    c.axes.copyInto(practiceControls.axes)
    practice?.controls?.buttons(c, pad.labelSet)
    if (close) closePractice()
  }

  private fun closePractice() {
    val game = practice ?: return
    if (!game.leaveRound()) return stopPractice()
    dropGas()
    lcd.practiceChanged()
  }

  private fun stopPractice(toHome: Boolean = true) {
    val game = practice ?: return
    stopPracticeFrames()
    game.finish()
    dropGas()
    feedbackPlayer.stop()
    Analytics.practicing(false)
    practice = null
    if (!bluetoothMode) pad.showConnection(session.indicator)
    pad.selectCloses = false
    pad.practiceSticks = null
    pad.screen.practice = null
    surface?.screen?.practice = null
    surface?.practiceCharge = null
    surface?.cockpit = pad.cockpit
    if (surface is RemoteSurface) { usedRemote = null; refreshRemoteLayout() }
    refreshScanKey()
    if (toHome && kind == "entry") {
      bay.attach(lcd)
      bay.show(PairingBay.Mode.Pair)
      pad.attract = true
    }
    updateBack()
  }

  // Lifecycle: losing focus pauses input; only the background drops the connection.

  override fun onStart() {
    super.onStart()
    started = true
    bay.touched()
    VisitLog.shared.opened(newInstall = Analytics.firstRun)
    if (::root.isInitialized) root.post { refreshLookTilt() }
    // At launch and back in front: a saved relay list older than its max age is fetched again.
    session.relays.refreshIfStale()
    if((getSystemService(POWER_SERVICE) as android.os.PowerManager).isPowerSaveMode) {
      session.journal.add("Android Battery Saver is on. If the connection stops in the background, check Controller+'s battery settings.","N7")
    }
    if (!bluetoothMode) session.resumeConnection()
    if (surface != null) startSurfaceMotion() else if (tilt && !bluetoothMode) startSensors()
    root.removeCallbacks(motionReport)
    root.post(motionReport)
    practice?.let {
      if (settingsMenu == null) startPracticeFrames()
      Analytics.practicing(true, it.mode.id, fresh = false)
    }
    healthStart()
  }

  // App health (Performance.kt): frame counts, foreground time and round trips, summarised every
  // 45 seconds of visible time at most and when the window stops; nothing unless Crash reports is on.

  /** The same screens for Usage data's visits, with the dialogs over them and each of a computer's own pages by name. */
  private fun visitScreen(): String {
    if (askingName?.dialog?.isShowing == true) return "name"
    if (controllerPanel?.let { it.pictured && it.dialog.isShowing } == true) return "computer"
    if (codePanel?.isShowing == true || scanner?.typing == true) return "code"
    if (scanner?.isShowing == true) return "scanner"
    val screen = healthScreen()
    if (screen != "game" && kind != "desktop") return screen
    val page = privateView.optJSONObject("surface")?.optString("id").orEmpty()
    return when {
      page == "desktop/trackpad" -> "trackpad"
      page == "desktop/keyboard" -> "keyboard"
      page.startsWith("deck/") -> "deck"
      else -> if (kind == "desktop") "desktop" else screen
    }
  }
  /** The connection's own callback, for Usage data: the game answers, the line is down for now, or it is
   *  over. A game the player leaves has been told about before its connection closes. */
  private fun logConnection(ready: Boolean) {
    if (ready) VisitLog.shared.ready(currentMode.id)
    // The reason goes on the screen right after the connection has closed.
    else if (session.connectionState == ControllerSession.ConnectionState.STOPPED) root.post { VisitLog.shared.ended() }
    else VisitLog.shared.dropped()
  }

  private fun healthScreen() = PerfScreen.of(appGuide != null, proView != null, settingsMenu != null, practice != null,
    bluetoothMode, kind, currentMode.id)

  private val healthTick = object : Runnable {
    override fun run() {
      val screen = healthScreen()
      Analytics.screen = screen
      frameWatch?.checkpoint(screen)
      Perf.visitTick()
      Perf.linkTick()
      root.postDelayed(this, 45_000)
    }
  }

  private fun healthStart() {
    root.removeCallbacks(healthTick)
    if (!started || !Analytics.healthActive) return
    Analytics.screen = healthScreen()
    frameWatch?.start()
    Perf.visitStart()
    root.postDelayed(healthTick, 45_000)
  }

  /** The window stops being visible; a recreation (a language change) keeps the visit going. */
  private fun healthStop() {
    root.removeCallbacks(healthTick)
    val screen = healthScreen()
    frameWatch?.stop(screen)
    if (!isChangingConfigurations) Perf.visitStop(closing = isFinishing)
    Perf.linkFlush()
  }

  private val healthListener: () -> Unit = { healthChanged() }

  /** Usage data or Crash reports was switched on or off. */
  private fun healthChanged() {
    if (Analytics.healthActive) healthStart()
    else { root.removeCallbacks(healthTick); frameWatch?.reset(); Perf.reset() }
  }

  override fun onResume() {
    super.onResume()
    resumed = true
    val camera=session.linkStatus?.code
    if(camera=="S4" || camera=="S1" && checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)session.showStatus(null)
    scanner?.takeIf { it.isShowing }?.wake()
    if (bluetoothPermissions()) { bluetooth?.resume(); bluetooth?.probe() }
    if (bluetoothMode) {
      if (bluetooth?.connected != null && kind == "bluetooth") showPad(true) else bluetoothChanged()
    }
    if (!BuildConfig.PRO_PREVIEW) purchases.sync()
    if (padScreen) immersive(true)
    updateFocus()
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (!hasFocus) { touchingController = false; playReview.pause() }
    focused = hasFocus
    updateFocus()
  }

  override fun onPause() {
    touchingController = false
    playReview.pause()
    resumed = false
    KeySounds.get(this).stop()
    bluetooth?.pause()
    super.onPause()
    updateFocus()
  }

  /** In the background: effects, sensors and the connection stop; coming back resumes them. */
  override fun onStop() {
    // A language or size change builds the activity again: the visit goes on.
    if (!isChangingConfigurations) VisitLog.shared.closed(visitScreen())
    playReview.reset()
    started = false
    bay.touched(held = true)
    scanner?.sleep()
    refreshLookTilt()
    root.removeCallbacks(motionReport)
    reportMotion()
    stopSurfaceMotion()
    sensors.unregisterListener(this)
    feedbackPlayer.setActive(false)
    session.suspend()
    stopPracticeFrames()
    Analytics.practicing(false)
    healthStop()
    Analytics.background()
    super.onStop()
  }

  /**
   * A shiny look on the controller follows the phone while the app is in front, effects are on and the
   * system keeps its animations; otherwise it rests on its still look and the sensor stays off.
   */
  private fun refreshLookTilt() {
    if (!::pad.isInitialized || !::sensors.isInitialized) return
    val follow = started && !inputPaused && surface == null && pad.isShown && pad.shiny && pad.animation && android.animation.ValueAnimator.areAnimatorsEnabled()
    lookTilt.rotation = displayRotation()
    if (follow == lookSensing) return
    if (follow) {
      val sensor = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
      lookSensing = sensors.registerListener(lookGravity, sensor, 33_333)
    } else {
      sensors.unregisterListener(lookGravity)
      lookSensing = false
      lookTilt.stop()
    }
  }

  private fun displayRotation() = (if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay)?.rotation ?: android.view.Surface.ROTATION_90

  /** Input runs only while this window is in front and focused. */
  private fun updateFocus() {
    val paused = !(resumed && focused) || proView!=null || appGuide!=null
    if (paused == inputPaused) return
    inputPaused = paused
    refreshLookTilt()
    if (paused) { remoteSensors.pause();inactive() }
    else {
      if(started && surface is RemoteSurface) { if(remoteSensors.resume()) remoteBegan=SystemClock.uptimeMillis() else startSurfaceMotion() }
      resendThrottle()
    }
    if(::root.isInitialized){refreshStatus();refreshVolumeKeys()}
  }

  /**
   * Losing focus (the notification shade, a dialog, the recents screen): hide private views and
   * release every control, but keep the connection, so play resumes the moment the app is back
   * in front instead of reconnecting. Tilt resumes on the first frame after focus returns.
   */
  private fun inactive() {
    pad.reset()
    surface?.reset()
    gameSurface?.cancelTouches()
    (root.getChildAt(0) as? ControllerLegacyPage)?.cancelTouches()
    menuPrevious = Controls()
    selectLeaves = false
    // Practice never keeps a stick or button held across the pause (the release above is not delivered).
    releasePracticeControls()
    if (bluetoothMode) bluetooth?.neutral() else session.neutral()
    viewKey = ""
  }

  override fun onDestroy() {
    playReview.reset()
    languagePicker?.dismiss()
    scanner?.dismiss()
    codePanel?.dismiss()
    root.removeCallbacks(endLookPreview)
    root.removeCallbacks(healthTick)
    frameWatch?.reset()
    frameWatch = null
    if (Analytics.onActiveChanged === healthListener) Analytics.onActiveChanged = null
    controllerPanel?.close()
    updateDialog?.dismiss()
    bluetooth?.close()
    bluetooth = null
    (getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager).unregisterInputDeviceListener(physicalListener)
    if (!isChangingConfigurations) session.close()
    purchases.close()
    practice?.finish()
    feedbackPlayer.close()
    KeySounds.get(this).close()
    networkWatch.stop()
    motionThread?.quitSafely()
    motionThread = null
    super.onDestroy()
  }
}

/** The activity's root: one screen at a time, cross-fading when the controller changes shape. */
class Stage(context: Context) : FrameLayout(context) {
  var onContentDrawn: () -> Unit = {}
  internal var welcomeText = ""; private set
  private var welcomeUntil = 0L
  /** [welcomeText] by parts: the app's words, a player's name in them by the name rule. */
  private var welcomeParts = listOf<L10n.Part>()
  private val clearWelcome = Runnable { welcomeText="";welcomeParts=emptyList();contentDescription=null;invalidate() }
  private fun controllerLCD():LCDScreen? = if(childCount!=1)null else when(val child=getChildAt(0)) {
    is ControllerPad->child.screen
    is DrawnSurface->child.screen
    is ControllerLegacyPage->child.screen
    else->null
  }
  fun welcome(text: String) = welcome(listOf(L10n.Part(text,true)))
  /** The app's words over the controller for a while, with a player's name in them ("Welcome
   *  back, {0}") by the name rule. TalkBack reads the text as written. */
  fun welcome(parts: List<L10n.Part>) {
    val text=parts.joinToString("") {it.text}
    welcomeText=text;welcomeParts=parts;contentDescription=text
    welcomeUntil=SystemClock.uptimeMillis()+3500
    controllerLCD()?.say(parts,3.5)
    (getChildAt(0) as? GameSurfaceView)?.say(parts,3.5)
    announceForAccessibility(text)
    removeCallbacks(clearWelcome);postDelayed(clearWelcome,3500)
    invalidate()
  }
  fun clearNotice() {
    removeCallbacks(clearWelcome);clearWelcome.run();welcomeUntil=0
    controllerLCD()?.clearMessage()
    (getChildAt(0) as? GameSurfaceView)?.clearNotice()
  }
  override fun onViewAdded(child: View) {
    super.onViewAdded(child)
    val remaining=(welcomeUntil-SystemClock.uptimeMillis())/1000.0
    if(remaining<=0 || welcomeText.isEmpty())return
    when(child) {
      is ControllerPad -> child.screen.say(welcomeParts,remaining)
      is DrawnSurface -> child.screen.say(welcomeParts,remaining)
      is ControllerLegacyPage -> child.screen.say(welcomeParts,remaining)
      is GameSurfaceView -> child.say(welcomeParts,remaining)
    }
  }
  private fun controller(v: View) = v is ControllerPad || v is DrawnSurface || v is GameSurfaceView
  /** The height a game's screen leaves free at the top, where the phone's own strip names the game's address. */
  private fun above(v: View) = (v.layoutParams as? MarginLayoutParams)?.topMargin ?: 0
  override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
    super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    for(i in 0 until childCount) {
      val child=getChildAt(i)
      if(controller(child)) {
        val available=maxOf(0,measuredHeight-above(child))
        // A portrait tablet gets the same landscape controller box, centred between black bars.
        val h=if(child !is RemoteSurface && child !is GameSurfaceView && resources.configuration.smallestScreenWidthDp>=600 && measuredWidth<available)
          minOf(available,(measuredWidth*450f/940f).toInt()) else available
        child.measure(MeasureSpec.makeMeasureSpec(measuredWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY))
      }
    }
  }
  override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
    super.onLayout(changed,left,top,right,bottom)
    for(i in 0 until childCount) {
      val child=getChildAt(i)
      if(controller(child)) {
        val free=above(child)
        val y=free+maxOf(0,(height-free-child.measuredHeight)/2)
        child.layout(0,y,child.measuredWidth,y+child.measuredHeight)
      }
    }
  }
  private val fingers = LeftFingers()
  override fun onViewRemoved(child: View) {
    super.onViewRemoved(child)
    if (controller(child)) fingers.leave()
  }
  override fun dispatchTouchEvent(e: MotionEvent): Boolean {
    if (e.actionMasked == MotionEvent.ACTION_MOVE && fingers.none) return super.dispatchTouchEvent(e)
    val (action, rest) = fingers.heard(e.actionMasked, e.actionIndex, List(e.pointerCount, e::getPointerId)) ?: return true
    if (rest.size == e.pointerCount) return super.dispatchTouchEvent(e)
    val who = Array(rest.size) { i -> MotionEvent.PointerProperties().also { e.getPointerProperties(rest[i], it) } }
    val at = Array(rest.size) { i -> MotionEvent.PointerCoords().also { e.getPointerCoords(rest[i], it) } }
    val own = MotionEvent.obtain(e.downTime, e.eventTime, action, rest.size, who, at, e.metaState, e.buttonState, e.xPrecision, e.yPrecision, e.deviceId, e.edgeFlags, e.source, e.flags)
    super.dispatchTouchEvent(own); own.recycle()
    return true
  }
  private var snapshot: Bitmap? = null
  /** What was on the screen is being kept for a fade: nobody sees this draw. */
  private var capturing = false
  private var began = 0L
  private val blit = Paint(Paint.FILTER_BITMAP_FLAG)

  /** Runs a change that swaps or reshapes the controller, fading out what was on screen. */
  fun crossFade(change: () -> Unit) {
    snapshot?.recycle()
    snapshot = null
    if (width > 0 && height > 0 && isShown && android.animation.ValueAnimator.areAnimatorsEnabled()) {
      try {
        // Half resolution is plenty for a quarter-second fade, and a quarter of the memory.
        val b = Bitmap.createBitmap(max(1, width / 2), max(1, height / 2), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(b)
        // The stage's size, not the canvas's: the snapshot is the whole screen, scaled down.
        canvas.scale(b.width / width.toFloat(), b.height / height.toFloat())
        capturing = true
        try { draw(canvas) } finally { capturing = false }
        snapshot = b
        began = android.os.SystemClock.uptimeMillis()
      } catch (_: OutOfMemoryError) {}
    }
    change()
    invalidate()
  }

  override fun dispatchDraw(c: Canvas) {
    super.dispatchDraw(c)
    if (capturing) return
    // Observe this paint synchronously. A queued callback could otherwise acknowledge a newer
    // view that arrived before the callback, but has not been drawn yet.
    val s = snapshot ?: run { onContentDrawn(); return }
    val k = (android.os.SystemClock.uptimeMillis() - began) / 250f
    if (k >= 1f) {
      snapshot = null
      s.recycle()
      onContentDrawn()
      return
    }
    blit.alpha = ((1 - k) * 255).toInt()
    c.drawBitmap(s, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), blit)
    postInvalidateOnAnimation()
  }
  override fun onDetachedFromWindow(){removeCallbacks(clearWelcome);super.onDetachedFromWindow()}
}

/** How long the first frame may wait for the final orientation before it is drawn anyway. */
object OrientationGate { const val MAX_WAIT_MS = 1000L }
