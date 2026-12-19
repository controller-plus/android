package controller.plus

import android.graphics.Color

/** Finish colours and materials shared with the iOS controller. */
object Finishes {
  private fun ink(color: Int, dark: Int = Colors.hex("#26222e")): Int =
    if ((.299 * Color.red(color) + .587 * Color.green(color) + .114 * Color.blue(color)) / 255 > .62) dark else Color.WHITE

  internal fun finish(
    id: String, name: String, pro: Boolean = true, fx: PadTheme.FX = PadTheme.FX.SHEEN,
    body: Pair<String, String>, alpha: Pair<Float, Float> = 1f to 1f,
    buttons: List<String>, labels: List<String>? = null,
    dpad: String = "#26262b", dish: String? = null, recess: String? = null, print: String? = null,
    bumper: String? = null, stick: String = "#25252b", bezel: String = "#3f3d49",
    lcd: Pair<String, String> = "#a9b88d" to "#1f3020", lcdGlow: Boolean = false,
    rim: String = "#ffffff", rimAlpha: Float = .6f, accent: List<String> = emptyList(),
    split: List<String>? = null, texture: PadTheme.Texture = PadTheme.Texture.NONE,
  ): PadTheme {
    val top = Colors.hex(body.first); val bottom = Colors.hex(body.second)
    val mid = Colors.mix(top, bottom, .5f); val face = buttons.map(Colors::hex)
    return PadTheme(id, name, pro, fx, Colors.alpha(top, alpha.first), Colors.alpha(bottom, alpha.second),
      Colors.alpha(Colors.hex(rim), rimAlpha),
      dish?.let(Colors::hex) ?: Colors.alpha(Colors.shade(mid, -.16f), alpha.second),
      recess?.let(Colors::hex) ?: Colors.alpha(Colors.shade(top, -.07f), alpha.first), Colors.hex(dpad),
      face, labels?.map(Colors::hex) ?: face.map { ink(it) }, Colors.mix(bottom, Color.BLACK, .45f),
      print?.let(Colors::hex) ?: ink(mid, Colors.shade(mid, -.55f)),
      bumper?.let(Colors::hex) ?: Colors.alpha(Colors.shade(top, .05f), alpha.first),
      Colors.hex(stick), Colors.hex(bezel), Colors.hex(lcd.first), Colors.hex(lcd.second), lcdGlow,
      accent.map(Colors::hex), split?.map(Colors::hex), texture)
  }

  private fun clear(id: String, name: String, top: String, bottom: String, lcdInk: String, ink: String) =
    finish(id, name, fx = PadTheme.FX.CRYSTAL, body = top to bottom, alpha = .55f to .72f,
      buttons = listOf("#f2c12e", "#e5393b", "#3a78d8", "#2fbf5b"), dpad = "#1d2530", print = ink,
      stick = "#1d2530", bezel = "#14141a", lcd = "#0d0d14" to lcdInk, lcdGlow = true,
      rimAlpha = .85f, accent = listOf("#ffffff", lcdInk))

  val graphite = finish("graphite", "Graphite", pro = false, fx = PadTheme.FX.NONE, body = "#4b4c55" to "#2a2b31",
    buttons = listOf("#f2c12e", "#e0473f", "#3fb35f", "#3a78d8"), dpad = "#18181c", print = "#a9a9b6", bezel = "#202026")

  val snow = finish("snow", "Snow", pro = false, fx = PadTheme.FX.NONE, body = "#f7f7f5" to "#dadad6",
    buttons = listOf("#2d2d33", "#2d2d33", "#2d2d33", "#2d2d33"), labels = listOf("#f2c12e", "#ff5a52", "#4cd47a", "#58a6ff"), dpad = "#2d2d33", print = "#8b8b96")

  val brick = finish("brick", "Brick", pro = false, fx = PadTheme.FX.NONE, body = "#cbc7c1" to "#aaa6a0",
    buttons = listOf("#9e2a5e", "#9e2a5e", "#9e2a5e", "#9e2a5e"), dpad = "#2b2b2e", print = "#2f2c6e", bezel = "#5c5a66",
    lcd = "#8bac0f" to "#0f380f")

  val superPurple = finish("super-purple", "Super Purple", body = "#d6d3cd" to "#b5b1ab",
    buttons = listOf("#c4bdea", "#5b4fa6", "#5b4fa6", "#c4bdea"), labels = listOf("#3c3375", "#ffffff", "#ffffff", "#3c3375"),
    dpad = "#2b2a30", dish = "#a9a3c8", print = "#5b4fa6")

  val eightBit = finish("eight-bit", "Eight-Bit", body = "#dcd9d3" to "#bdb9b3",
    buttons = listOf("#c8202f", "#c8202f", "#c8202f", "#c8202f"), dpad = "#151517", dish = "#1f1f22", recess = "#2a2a2e", print = "#c8202f")

  val cube = finish("cube", "Cube", body = "#5c50bb" to "#372d84",
    buttons = listOf("#cbc8dc", "#e5393b", "#2fbf5b", "#cbc8dc"), labels = listOf("#372d84", "#ffffff", "#ffffff", "#372d84"),
    dpad = "#241f5c", print = "#d9d5ff", bezel = "#1f1a4f", rim = "#d9d5ff")

  val spice = finish("spice", "Spice", body = "#f6932d" to "#c85e0e",
    buttons = listOf("#f3dcc2", "#e5393b", "#2fbf5b", "#f3dcc2"), labels = listOf("#8a3f05", "#ffffff", "#ffffff", "#8a3f05"),
    dpad = "#5a2c05", print = "#fff1df", bezel = "#4a2405", rim = "#ffe2c2")

  val robotWhite = finish("robot-white", "Robot White", body = "#f3f4f6" to "#d2d5db",
    buttons = listOf("#1b1c20", "#1b1c20", "#1b1c20", "#1b1c20"), labels = listOf("#f2c12e", "#ff5a52", "#4cd47a", "#58a6ff"),
    dpad = "#1b1c20", dish = "#c9ccd3", print = "#7c808b", accent = listOf("#4fc3f7"))

  val midnightSix = finish("midnight-six", "Midnight Six", body = "#2c2c31" to "#121214",
    buttons = listOf("#3b3b42", "#3b3b42", "#3b3b42", "#3b3b42"), labels = listOf("#ff5252", "#ff5252", "#ff5252", "#ff5252"),
    dpad = "#0e0e10", print = "#d8d8de", bezel = "#0b0b0d", rim = "#9a9aa6", rimAlpha = 0.35f, accent = listOf("#ff5252"))

  val swirl = finish("swirl", "Swirl", body = "#f3f1ec" to "#d4d1c9",
    buttons = listOf("#f2c12e", "#e0473f", "#3a78d8", "#3fb35f"), dpad = "#3a3a40", print = "#e8721c",
    lcd = "#16161b" to "#ff8a2a", lcdGlow = true, accent = listOf("#ff8a2a"))

  val redVisor = finish("red-visor", "Red Visor", fx = PadTheme.FX.NEON, body = "#1c0a0d" to "#0a0304",
    buttons = listOf("#c1121f", "#c1121f", "#c1121f", "#c1121f"), labels = listOf("#ffd6d9", "#ffd6d9", "#ffd6d9", "#ffd6d9"),
    dpad = "#2a0b0e", print = "#ff6b6b", bumper = "#2a0e12", bezel = "#120304", lcd = "#120000" to "#ff2b2b", lcdGlow = true,
    rim = "#ff2b2b", rimAlpha = 0.35f, accent = listOf("#ff2b2b", "#ff6a6a", "#b3001b", "#ff2b2b"))

  val arcade = finish("arcade", "Arcade", body = "#1e1e25" to "#0d0d11",
    buttons = listOf("#ffd400", "#ff2e3d", "#00c853", "#1e88e5"), dpad = "#e8e8ec", print = "#ffffff", bezel = "#0a0a0d",
    lcd = "#050508" to "#39ff8e", lcdGlow = true, rim = "#ff2e3d", rimAlpha = 0.3f, accent = listOf("#ff2e3d", "#ffd400"))

  val atomic = clear("atomic", "Atomic", "#7d4bb3", "#3e2066", lcdInk = "#e0c8ff", ink = "#eadcff")

  val jungle = clear("jungle", "Jungle", "#43a851", "#1d5a26", lcdInk = "#c8ffcf", ink = "#e2ffe6")

  val ice = clear("ice", "Ice", "#8fd3ff", "#2c6c9c", lcdInk = "#d6f1ff", ink = "#eaf8ff")

  val fire = clear("fire", "Fire", "#ff6d3f", "#a3201b", lcdInk = "#ffd2bf", ink = "#fff0e8")

  val smoke = clear("smoke", "Smoke", "#6d6d78", "#1d1d23", lcdInk = "#e6e6f0", ink = "#f2f2f7")

  val mint = finish("mint", "Mint", body = "#c4f2de" to "#94d8bc",
    buttons = listOf("#ff9ec7", "#ffd6a5", "#a0c4ff", "#cdb4db"), labels = listOf("#5a2b45", "#5a3a12", "#1f3b6b", "#3e2a4f"), dpad = "#4f6b62", print = "#3f6b5c")

  val bubblegum = finish("bubblegum", "Bubblegum", body = "#ffc6df" to "#f59ac2",
    buttons = listOf("#ffffff", "#7ee0e0", "#ffffff", "#7ee0e0"), labels = listOf("#c2457e", "#1e6b6b", "#c2457e", "#1e6b6b"), dpad = "#b8417a", print = "#a8346a")

  val lavender = finish("lavender", "Lavender", body = "#dccbf7" to "#b9a1e8",
    buttons = listOf("#fff3b0", "#ffb3c6", "#bde0fe", "#caffbf"), labels = listOf("#5b4b8a", "#5b4b8a", "#5b4b8a", "#5b4b8a"), dpad = "#5b4b8a", print = "#5b4b8a")

  val peach = finish("peach", "Peach", body = "#ffdcbd" to "#f4b087",
    buttons = listOf("#118ab2", "#ff8fab", "#ffd166", "#06d6a0"), dpad = "#8a4b3a", print = "#8a4b3a")

  val gold = finish("gold", "Gold", body = "#f7da7d" to "#b5832a",
    buttons = listOf("#1c1c1f", "#1c1c1f", "#1c1c1f", "#1c1c1f"), labels = listOf("#f7da7d", "#f7da7d", "#f7da7d", "#f7da7d"),
    dpad = "#1c1c1f", dish = "#9a6e1f", print = "#5a3d08", bumper = "#ecca66", rim = "#fff6d0", rimAlpha = 0.9f, accent = listOf("#fff1b8"))

  val chrome = finish("chrome", "Chrome", body = "#eef0f3" to "#959ca7",
    buttons = listOf("#2b2f36", "#2b2f36", "#2b2f36", "#2b2f36"), labels = listOf("#f2c12e", "#ff5a52", "#4cd47a", "#58a6ff"),
    dpad = "#2b2f36", dish = "#7b828d", print = "#3b4049", rim = "#ffffff", rimAlpha = 0.95f, accent = listOf("#ffffff"))

  val splitNeon = finish("split-neon", "Split Neon", body = "#22c6f0" to "#0a96bd",
    buttons = listOf("#2b2b30", "#2b2b30", "#2b2b30", "#2b2b30"), labels = listOf("#ffffff", "#ffffff", "#ffffff", "#ffffff"),
    dpad = "#2b2b30", print = "#ffffff", bezel = "#18181c", split = listOf("#0ab9e6", "#ff3c28"))

  val woodgrain = finish("woodgrain", "Woodgrain", body = "#28252a" to "#121013",
    buttons = listOf("#3a3539", "#f08a24", "#f08a24", "#3a3539"), dpad = "#151314", dish = "#1d1a1c", print = "#e9d8b8", bezel = "#0c0b0c", texture = PadTheme.Texture.WOOD)

  val carbon = finish("carbon", "Carbon", body = "#2d2f34" to "#16171a",
    buttons = listOf("#e6e6ea", "#ff4d4d", "#4dd0ff", "#ffd24d"), dpad = "#0f1012", print = "#c8cad2", bezel = "#0a0a0c",
    rim = "#c8cad2", rimAlpha = 0.4f, accent = listOf("#ff4d4d"), texture = PadTheme.Texture.CARBON)

  val camo = finish("camo", "Camo", body = "#6c7b50" to "#4a5536",
    buttons = listOf("#c2b280", "#8b5a2b", "#c2b280", "#8b5a2b"), dpad = "#2e3324", print = "#e6dcc0", bezel = "#262a1e", texture = PadTheme.Texture.CAMO)

  val galaxy = finish("galaxy", "Galaxy", fx = PadTheme.FX.GALAXY, body = "#1c1344" to "#070513",
    buttons = listOf("#b388ff", "#ff80ab", "#80d8ff", "#ccff90"), dpad = "#0d0a24", print = "#c9bfff", bezel = "#05030e",
    lcd = "#05030f" to "#d1c4ff", lcdGlow = true, rim = "#b388ff", rimAlpha = 0.4f, accent = listOf("#b388ff", "#80d8ff", "#ff80ab"))

  val lava = finish("lava", "Lava", fx = PadTheme.FX.LAVA, body = "#3c0e0c" to "#170403",
    buttons = listOf("#ffb300", "#ff3d00", "#ffd180", "#ff6e40"), dpad = "#200605", print = "#ffb08a", bezel = "#120302",
    lcd = "#1a0500" to "#ff9e40", lcdGlow = true, rim = "#ff6e40", rimAlpha = 0.45f, accent = listOf("#ff6e40", "#ffb300", "#ff3d00"))

  val synthwave = finish("synthwave", "Synthwave", fx = PadTheme.FX.SYNTHWAVE, body = "#2d0b45" to "#6b0f5a",
    buttons = listOf("#00e5ff", "#ff2e88", "#ffe259", "#7c4dff"), dpad = "#180626", print = "#ff9be6", bezel = "#0f0318",
    lcd = "#12001f" to "#ff8ae2", lcdGlow = true, rim = "#ff2e88", rimAlpha = 0.5f, accent = listOf("#ff2e88", "#00e5ff", "#ffe259"))

  val aurora = finish("aurora", "Aurora", fx = PadTheme.FX.AURORA, body = "#0d2d3c" to "#05111a",
    buttons = listOf("#69f0ae", "#40c4ff", "#b388ff", "#ffff8d"), dpad = "#06161f", print = "#a7ffeb", bezel = "#03090d",
    lcd = "#021018" to "#9fffe0", lcdGlow = true, rim = "#69f0ae", rimAlpha = 0.4f, accent = listOf("#69f0ae", "#40c4ff", "#b388ff"))

  val rainbow = finish("rainbow", "Rainbow", fx = PadTheme.FX.RAINBOW, body = "#1d1d25" to "#0c0c11",
    buttons = listOf("#ff5252", "#ffd740", "#69f0ae", "#40c4ff"), dpad = "#101015", print = "#e0e0ea", bezel = "#08080b",
    lcd = "#07070a" to "#ffffff", lcdGlow = true, accent = listOf("#ff5252", "#ffd740", "#69f0ae", "#40c4ff", "#b388ff", "#ff5252"))

}
