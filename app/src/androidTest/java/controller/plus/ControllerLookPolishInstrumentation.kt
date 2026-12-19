package controller.plus

import android.app.*
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.os.*
import android.view.*
import android.widget.*
import org.json.*
import java.io.*

/** R2/R4/R6: real native pixels at four profiles, both orientations, with no store/network flow. */
class ControllerLookPolishInstrumentation : Instrumentation() {
  private var activity: MainActivity? = null
  private var device = "standard"
  private var baseline = false
  private var part = "all"
  private val captures = JSONArray()
  private val checks = JSONArray()
  private val measurements = JSONArray()
  private val longNotice = AppStatus("X42", "The game needs every phone to stay open. Match your answer on the LCD, then press the blue key when everyone is ready. Keep the phone connected to this game.", "info")
  override fun onCreate(args: Bundle?) { super.onCreate(args); device = args?.getString("device") ?: device; baseline = args?.getString("baseline") == "true"; part=args?.getString("part")?:part; start() }
  private fun <T> main(work: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(work) }; return r!!.getOrThrow() }
  private fun field(name: String) = activity!!.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
  private fun call(name: String, vararg args: Any?) = activity!!.javaClass.declaredMethods.first { it.name == name && it.parameterCount == args.size }.apply { isAccessible = true }.invoke(activity, *args)
  private fun shell(command: String) = uiAutomation.executeShellCommand(command).use { FileInputStream(it.fileDescriptor).bufferedReader().readText() }
  private fun await(name: String, ready: () -> Boolean) { val end = SystemClock.uptimeMillis() + 12000; while (SystemClock.uptimeMillis() < end) { if (ready()) return; SystemClock.sleep(50) }; error("Timed out: $name") }
  private fun frame() { waitForIdleSync(); SystemClock.sleep(180) }
  private fun close() { activity?.let { a -> main { a.finish() }; await("activity closed") { main { a.isDestroyed } } }; activity = null }
  private fun launch(mode: String = "gamepad") {
    close()
    main {
      for (name in listOf("modes", "controller", "press-feedback", "remote")) targetContext.getSharedPreferences(name, 0).edit().clear().commit()
      ControllerMode.save(targetContext, ControllerMode.from(mode)); PressFeedback.get(targetContext).sound = PressFeedback.Sound.OFF
    }
    activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("mode", mode).putExtra("show-controller", true).putExtra("effects", false).putExtra("fake-price", "fixture")) as MainActivity
    await("activity") { main { activity!!.hasWindowFocus() && (field("root") as View).width > 0 } }
    main { call("stopSurfaceMotion"); (field("root") as Stage).removeCallbacks(field("motionReport") as Runnable); (field("pad") as ControllerPad).attract = false; (field("root") as Stage).clearNotice() }; frame()
  }
  private fun rotate(portrait: Boolean) {
    main { activity!!.requestedOrientation = if (portrait) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
    val r = if (portrait) 0 else 1; shell("wm user-rotation lock $r"); uiAutomation.setRotation(r)
    await("orientation") { main { val root = field("root") as View; (root.height > root.width) == portrait } }; frame()
  }
  private fun capture(name: String, settle: Boolean = true) {
    if(settle)frame(); val bitmap = uiAutomation.takeScreenshot() ?: error("No screenshot")
    val filename = "polish-$device-$name.png"
    File(targetContext.filesDir, filename).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    captures.put(JSONObject().put("file", filename).put("width", bitmap.width).put("height", bitmap.height)); bitmap.recycle()
  }
  private fun tree(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { tree(v.getChildAt(it)) } else emptyList()
  private fun visible(v: View) = v.isShown && v.getGlobalVisibleRect(Rect())
  private fun touch(v: View, point: FloatArray) {
    val p = main { val xy = IntArray(2); v.getLocationOnScreen(xy); floatArrayOf(xy[0] + point[0], xy[1] + point[1]) }
    val began = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(began, SystemClock.uptimeMillis(), action, p[0], p[1], 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }; sendPointerSync(e); e.recycle() }; frame()
  }
  private fun tap(v: View) = touch(v, main { floatArrayOf(v.width / 2f, v.height / 2f) })
  private fun demos() {
    val demos = JSONObject(context.assets.open("controller-look-polish-views.json").bufferedReader().use { it.readText() })
    for (portrait in listOf(true, false)) {
      launch(); rotate(portrait)
      for (game in listOf("ink-heist", "signal-vault")) {
        val surface = main { GameSurfaceView(activity!!).apply { captureElapsed = 0; check(show(demos.getJSONObject(game))); val surface=this; (field("root") as Stage).apply{removeAllViews();addView(surface, FrameLayout.LayoutParams(-1, -1))} } }
        capture("$game-${if (portrait) "portrait" else "landscape"}")
        measurements.put(main { JSONObject().put("game", game).put("portrait", portrait).put("parts", JSONArray(surface.layout!!.parts.map { p -> JSONObject().put("type", p.node.optString("type")).put("rect", p.rect.toString()).put("keys", JSONArray(if (p.node.optString("type") == "keys") GameSurfaceModel.keyGrid(p.node, p.rect).map { it.rect.toString() } else emptyList<String>())) })) })
        if (!baseline) checkSurface(surface, game)
        main { (field("root") as Stage).removeView(surface) }
      }
    }
  }
  private fun checkSurface(surface: GameSurfaceView, game: String) {
    main {
      check(surface.height == (field("root") as Stage).height) { "Portrait surfaces must use the whole viewport on tablets too" }
      val layout = surface.layout!!
      for (p in layout.parts.filter { it.node.optString("type") == "keys" }) for (key in GameSurfaceModel.keyGrid(p.node, p.rect)) check(key.rect.h / key.rect.w < 1.8f) { "Stretched $game key: ${key.rect}" }
    }
    var details=0
    main{surface.onDetails={details++}}
    touch(surface,main{surface.targetCenter("lcd")!!})
    check(main{details==0}){"A normal game LCD must keep its existing touch behavior"}
    if (game == "ink-heist") { touch(surface, main { surface.targetCenter("char:q")!! }); check(main { surface.enteredText == "q" }) }
    else { val events = mutableListOf<String>(); main { surface.onEvent = { name, _ -> events.add(name) } }; for (id in listOf("dial-0", "d1", "open")) touch(surface, main { surface.targetCenter(id)!! }); check(events.containsAll(listOf("select", "digit", "submit"))) }
    checks.put("R2: $game geometry and real touches passed.")
  }
  private fun notices(portrait: Boolean = false) {
    for (mode in if(part=="full")listOf("full")else listOf("full", "gamepad", "wheel", "flight")) {
      launch(if(mode=="full")"gamepad" else mode); rotate(portrait)
      if(mode=="full")main{(field("pad") as ControllerPad).completeControls=true}
      frame()
      val screen = main { if (mode in listOf("gamepad","full")) (field("pad") as ControllerPad).screen else (field("surface") as DrawnSurface).screen }
      main { screen.menu = null; screen.clearMessage(); screen.status = longNotice; screen.statusOverMenu = true }
      frame()
      main{val xy=IntArray(2);screen.getLocationOnScreen(xy);measurements.put(JSONObject().put("notice",mode).put("lcd",JSONObject().put("x",xy[0]).put("y",xy[1]).put("width",screen.width).put("height",screen.height)))}
      val name=mode+if(portrait)"-portrait"else""
      capture("notice-$name-first")
      if (!baseline) checkNotice(screen, name)
    }
  }
  private fun otherNotices(portrait: Boolean = true) {
    launch("remote"); rotate(portrait)
    val suffix=if(portrait)""else"-landscape"
    val remote=main{(field("surface") as RemoteSurface).also{it.showStatus(longNotice)}}
    capture("notice-remote$suffix-first")
    if(!baseline) {
      check(main{remote.screen.remoteSummary==longNotice})
      val page=main{remote.telemetry.page}
      main{remote.showStatus(StatusCatalog.of("N3",2))};frame()
      main{remote.showStatus(StatusCatalog.of("N3",9999))};frame()
      check(main{remote.telemetry.page==page&&remote.screen.remoteSummary?.code=="N3"})
      checks.put("R4: Remote notices stay on the status LCD and preserve the motion page.")
    }
    launch();rotate(!portrait)
    val surfaceSuffix=if(portrait)""else"-portrait"
    val packet=JSONObject(context.assets.open("controller-look-polish-views.json").bufferedReader().use{it.readText()}).getJSONObject("ink-heist")
    val surface=main{GameSurfaceView(activity!!).apply{captureElapsed=0;check(show(packet));status=longNotice;val surface=this;(field("root") as Stage).apply{removeAllViews();addView(surface,FrameLayout.LayoutParams(-1,-1))}}}
    capture("notice-surface$surfaceSuffix-first")
    if(!baseline) {
      val count=main{surface.noticeReaders.values.first().pages.size}
      val words=mutableListOf<String>()
      repeat(count){i->
        main{check(surface.noticeReaders.values.first().page==i);surface.noticeInk.filter{it.body}.forEach{check(it.size/surface.resources.displayMetrics.density>=10f);words.add(it.text)}}
        if(i<count-1)touch(surface,main{surface.targetCenter("lcd")!!})
      }
      check(words.joinToString("").filterNot{it.isWhitespace()}==longNotice.text.uppercase().filterNot{it.isWhitespace()})
      capture("notice-surface$surfaceSuffix-last")
      checks.put("R4: game surface uses the same readable pages; every word rendered.")
      main{
        val lcd=packet.getJSONObject("surface").getJSONObject("root").getJSONArray("children").getJSONObject(0)
        lcd.remove("entry");lcd.put("secret",true).put("text","POINTED PRIVATE CARD")
        check(surface.show(packet));surface.status=null;surface.actionsSuspended=true
      };frame()
      main{
        val provider=surface.accessibilityNodeProvider!!
        val root=provider.createAccessibilityNodeInfo(View.NO_ID)!!
        val labels=(1..root.childCount).mapNotNull{provider.createAccessibilityNodeInfo(it)?.contentDescription?.toString()}
        check(labels.any{it.contains("Reconnecting")});check(labels.none{it.contains("POINTED")})
      }
      checks.put("R4: a paused private LCD hides its secret from TalkBack even without an explicit status.")
    }
  }
  private fun checkNotice(screen: LCDScreen, mode: String) {
    val reader = screen.noticeReader
    val first = main { reader.page }
    SystemClock.sleep(3000); frame()
    val count = main { reader.pages.size }
    check(main { reader.page == (first + 1) % count }) { "Notices must advance after 2.5 seconds" }
    capture("notice-$mode-after-3seconds")
    main { reader.reset(); screen.invalidate() }; frame()
    val all = mutableListOf<String>()
    repeat(count) { index ->
      main {
        check(reader.page == index)
        check(screen.drawnInk.isNotEmpty())
        screen.drawnInk.forEach {
          check(it.bounds.left >= it.slot.left - 1 && it.bounds.right <= it.slot.right + 1 && it.bounds.top >= it.slot.top - 1 && it.bounds.bottom <= it.slot.bottom + 1) { "$mode clipped ${it.text}: ${it.bounds} / ${it.slot}" }
          if (it.noticeBody) {
            check(it.size / screen.resources.displayMetrics.density >= 10f)
            check(it.bounds.height() / screen.resources.displayMetrics.density >= 5f) { "Unreadable $mode: ${it.bounds}" }
            all.add(it.text)
          }
        }
        measurements.put(JSONObject().put("notice", mode).put("page", reader.page).put("count", count).put("ink", JSONArray(screen.drawnInk.map { JSONObject().put("text", it.text).put("heightDp", it.bounds.height() / screen.resources.displayMetrics.density).put("sizeDp", it.size / screen.resources.displayMetrics.density).put("body", it.noticeBody) })))
      }
      capture("notice-$mode-page-${index + 1}")
      if (index < count - 1) touch(screen, main { floatArrayOf(screen.width / 2f, screen.height / 2f) })
    }
    check(all.joinToString("").filterNot{it.isWhitespace()} == longNotice.text.uppercase().filterNot{it.isWhitespace()}) { "Not every notice character was rendered: $all" }
    if (count > 1) { touch(screen, main { floatArrayOf(screen.width / 2f, screen.height / 2f) }); check(main { reader.page == 0 }) }
    checks.put("R4: $mode $count readable pages, every word rendered, automatic turn after 2.5 seconds and manual NEXT.")
    if(device=="small"&&mode=="full") {
      main{screen.status=null;screen.say(longNotice.text,.05)};frame();SystemClock.sleep(100)
      check(main{screen.message!=null}){"A transient notice expired before its pages were read"}
      val pages=main{reader.pages.size}
      repeat(pages-1){touch(screen,main{floatArrayOf(screen.width/2f,screen.height/2f)})}
      check(main{screen.message!=null});SystemClock.sleep(300)
      check(main{screen.message!=null}){"The final page had no reading time"}
      await("transient expires after all pages"){main{screen.message==null}}
      checks.put("R4: transient survives unread pages and gives the final page reading time.")
      main{screen.menu=LCDMenu("Menu",emptyList());screen.status=longNotice;screen.statusOverMenu=false;screen.say("Saved",.05)}
      capture("notice-transient-over-menu")
      await("menu feedback expires while connection status is hidden"){main{screen.message==null}}
      checks.put("R4: menu feedback expires after reading even with a connection notice behind the menu.")
      main{screen.menu=null;screen.statusOverMenu=true;screen.status=AppStatus("X123","A\n".repeat(240),"info")};frame()
      main{
        val ink=screen.drawnInk
        check(reader.pages.size>=100)
        ink.forEach{check(it.bounds.left>=it.slot.left-1&&it.bounds.right<=it.slot.right+1&&it.bounds.top>=it.slot.top-1&&it.bounds.bottom<=it.slot.bottom+1){"Compact notice header clipped: ${it.text}"}}
        for(i in ink.indices)for(j in i+1 until ink.size)check(!RectF.intersects(ink[i].bounds,ink[j].bounds)){"Notice badge, counter or body overlap"}
        check(ink.filter{it.noticeBody}.all{it.size/screen.resources.displayMetrics.density>=10f})
      }
      capture("notice-compact-counter")
      checks.put("R4: a four-character code and three-digit page count fit without overlap or smaller body type.")
    }
  }
  private fun pro() {
    for (portrait in listOf(true, false)) {
      launch(); rotate(portrait); main { (field("pad") as ControllerPad).onPro() }; capture("pro-${if (portrait) "portrait" else "landscape"}")
      if (!baseline) {
        val pro = main { field("proView") as ProView }
        val name = if (portrait) "portrait" else "landscape"
        val dp = targetContext.resources.displayMetrics.density
        fun box(v: View) = Rect().also { v.getGlobalVisibleRect(it) }
        fun reveal(v: View) {
          main { v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), true) }
          frame()
          main { check(visible(v) && box(v).height() == v.height) { "Unreachable Pro control: ${v.contentDescription}" } }
        }
        // Small displays scroll prices, terms and action together. Check the whole group is
        // reachable, including when an unusually long translation pushes the key down.
        for (row in pro.rows) reveal(row)
        reveal(pro.cta)
        main {
          // One page: the controller, three whole-row plans, the chosen plan's terms and Get Pro.
          check(tree(pro).none { it is ControllerLCD || it is PhoneFrame }) { "Pro still uses LCD readouts or a phone frame" }
          check(pro.rows.size == 3 && pro.rows.all { it.height >= 48 * dp }) { "Plan rows are hidden or under 48dp" }
          check(pro.rows.map { it.name.text.toString() } == ProPlan.entries.map { ProPlanText.title(it) })
          check(visible(pro.cta) && box(pro.cta).height() >= 48 * dp && pro.cta.text.toString().startsWith(tr("★ GET PRO")))
          check(visible(pro.closeKey) && pro.closeKey.width >= 48 * dp && pro.closeKey.height >= 48 * dp && pro.closeKey.contentDescription == tr("Close"))
          check(visible(pro.terms) && pro.terms.text.toString() == ProPlanText.terms(ProPlan.MONTHLY, CaptureProPrices.forCapture(true)[ProPlan.MONTHLY]))
          // Get Pro never shows while the terms it buys under are cut off.
          if (visible(pro.cta)) check(box(pro.terms).height() == pro.terms.height) { "Get Pro shows over cut-off terms: ${box(pro.terms)}" }
          check(pro.rows.first().price.text.toString() == CaptureProPrices.forCapture(true).getValue(ProPlan.MONTHLY).text()) { "Monthly price is not the full store price" }
          // Readable sizes: no micro type for prices, plan names, terms or the finish.
          val scaled = targetContext.resources.displayMetrics.scaledDensity
          (pro.rows.flatMap { listOf(it.name, it.price) } + listOf(pro.finishName)).forEach { check(it.textSize / scaled >= 14.9f) { "Small Pro text: ${it.text} ${it.textSize / scaled}sp" } }
          val screen = Rect(0, 0, pro.width, pro.height).also { val xy = IntArray(2); pro.getLocationOnScreen(xy); it.offset(xy[0], xy[1]) }
          val short = pro.width > pro.height && pro.height / dp < 500f
          check(pro.terms.textSize / scaled >= (if (short) 13.9f else 14.9f)) { "Renewal text too small" }
          // Every visible tap target is whole-screen, comfortable and apart from the others.
          val targets = (pro.rows + listOf(pro.cta, pro.closeKey, pro.previousFinish, pro.nextFinish)).filter { visible(it) }
          targets.forEach { check(screen.contains(box(it))) { "Pro control off screen: ${box(it)}" } }
          val whole = targets.filter { box(it).height() == it.height }
          for (i in whole.indices) for (j in i + 1 until whole.size) check(!Rect.intersects(box(whole[i]), box(whole[j]))) { "Pro controls overlap: ${box(whole[i])} / ${box(whole[j])}" }
          check(!Rect.intersects(box(pro.closeKey), box(pro.wordmark)))
        }
        // One tap anywhere on a row chooses it; its terms and the Get Pro price follow.
        for (plan in listOf(ProPlan.YEARLY, ProPlan.LIFETIME, ProPlan.MONTHLY)) {
          val row = main { pro.rows.first { it.plan == plan } }
          reveal(row)
          touch(row, main { floatArrayOf(row.width * .85f, row.height * .5f) })
          main {
            check(pro.selectedPlan == plan && pro.rows.single { it.chosen }.plan == plan)
            val price = CaptureProPrices.forCapture(true)[plan]
            check(pro.terms.text.toString() == ProPlanText.terms(plan, price) && pro.cta.text.toString() == ProPlanText.button(price))
            val info = android.view.accessibility.AccessibilityNodeInfo.obtain(); row.onInitializeAccessibilityNodeInfo(info)
            check(info.isCheckable && info.isChecked && info.className == RadioButton::class.java.name) { "Plan row is not an accessible checked choice" }
          }
          if (plan == ProPlan.YEARLY) capture("pro-$name-yearly")
        }
        reveal(pro.cta)
        tap(main { pro.cta })
        reveal(pro.statusText)
        main { check(pro.statusText.text.toString() == tr("Preview prices. Purchases are off in this preview.") && visible(pro.statusText)) }
        capture("pro-$name-preview-message")
        val original = main { pro.finishName.text.toString() }
        reveal(pro.nextFinish)
        tap(main { pro.nextFinish }); main { check(pro.finishName.text.toString() != original) }
        tap(main { pro.previousFinish }); main { check(pro.finishName.text.toString() == original) }
        // The player's own mix is shown exactly, under Mix and match, with no finish arrows.
        val mix = ControllerLook.matched("cherry").changed("look-buttons", "gold")
        main { pro.previewLook = mix }; frame()
        main { check(pro.showcase.look == mix && pro.finishName.text.toString() == tr("Mix and match") && !pro.previousFinish.isShown && !pro.nextFinish.isShown) }
        capture("pro-$name-mix")
        main { pro.previewLook = null }
        // Secondary words scroll with an ordinary finger scroll to the account keys.
        main { pro.leadScroll.fullScroll(View.FOCUS_DOWN); if (pro.sideScroll.isShown) pro.sideScroll.fullScroll(View.FOCUS_DOWN) }; frame()
        main { check(visible(pro.restore) && visible(pro.termsKey) && visible(pro.privacy) && visible(pro.benefits)) { "Restore, Terms, Privacy or benefits cannot be reached" } }
        capture("pro-$name-scrolled")
        checks.put("R6: one-page Pro with whole-row plans, terms beside Get Pro, readable sizes and reachable account keys.")
      }
      val pro = main { field("proView") as ProView }
      if (baseline) main { pro.onClose() }
      else {
        tap(main { pro.closeKey })
        main { check(field("proView") == null); pro.onClose() }
        check(main { field("proView") == null }) { "A second close reopened or broke the page" }
      }
    }
  }
  private fun proMotion() {
    launch();rotate(false)
    try {
      shell("settings put global animator_duration_scale 1")
      await("animations enabled"){main{android.animation.ValueAnimator.areAnimatorsEnabled()}}
      main{(field("pad") as ControllerPad).onPro()}
      val pro=main{field("proView") as ProView}
      await("animated Pro layout"){main{pro.width>0&&!pro.isLayoutRequested}}
      check(main{pro.finishCaption.text.toString()==tr("PRO · ANIMATED")}){"The first Pro finish should move"}
      val pad=main{Rect().also{pro.showcase.getGlobalVisibleRect(it)}}
      SystemClock.sleep(300);capture("pro-animation-first",false)
      SystemClock.sleep(850);capture("pro-animation-later",false)
      val first=BitmapFactory.decodeFile(File(targetContext.filesDir,"polish-$device-pro-animation-first.png").path)
      val later=BitmapFactory.decodeFile(File(targetContext.filesDir,"polish-$device-pro-animation-later.png").path)
      var changes=0
      for(i in 1..19)for(j in 1..9){val x=pad.left+pad.width()*i/20;val y=pad.top+pad.height()*j/10;if(first.getPixel(x,y)!=later.getPixel(x,y))changes++}
      first.recycle();later.recycle();check(changes>0){"The live Pro finish stopped moving"}
      measurements.put(JSONObject().put("proAnimationChangedSamples",changes))
      checks.put("R6: the live controller's Pro finish changes native pixels; no other motion on the page.")
    } finally {shell("settings put global animator_duration_scale 0")}
  }
  override fun onStart() {
    val output = Bundle(); var result = Activity.RESULT_CANCELED
    // Animations, rotation and the app's settings go back to how they were, even after a failure.
    val kept = DeviceState(this, listOf("modes", "controller", "press-feedback", "remote", MainActivity::class.java.name))
    try {
      shell("settings put system accelerometer_rotation 0")
      // The full-screen hint would take the window's focus and stop notice paging. The other
      // runners confirm it too; DeviceState puts the setting back afterwards.
      shell("settings put secure immersive_mode_confirmations confirmed")
      for(setting in listOf("animator_duration_scale","transition_animation_scale","window_animation_scale"))shell("settings put global $setting 0")
      if(part=="all") {
        demos();notices();otherNotices();pro()
        if(device=="tablet"){notices(true);otherNotices(false)}
        if(!baseline&&device=="standard")proMotion()
      } else if(part=="full")notices()
      output.putBoolean("passed", true); result = Activity.RESULT_OK
    }
    catch (e: Throwable) { checks.put("FAIL: ${e.stackTraceToString()}"); output.putBoolean("passed", false) }
    finally { runCatching { close() }; runCatching { kept.restore() }.onFailure { checks.put("Could not restore the device: $it") }.onSuccess { checks.put("Restored: ${kept.summary}") }; File(targetContext.filesDir, "polish-$device-results.json").writeText(JSONObject().put("baseline", baseline).put("captures", captures).put("checks", checks).put("measurements", measurements).toString(2)); output.putString("stream", "\n$checks\n") }
    finish(result, output)
  }
}
