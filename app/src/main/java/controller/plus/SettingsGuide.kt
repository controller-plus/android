package controller.plus

/** The final tour page explains every Android setting. */
object SettingsGuide {
    data class Section(val title: String, val items: List<Pair<String, String>>)
    val sections = listOf(
      Section("The ways out", listOf(
        "End practice" to "Stops the practice game. While you practise, the SELECT key turns red and reads CLOSE: press it to leave.",
        "Disconnect" to "Leaves the game or computer you are connected to and goes back to the pairing screen.",
        "Scan a code" to "Opens the camera to join a game or computer by its QR code. Scanning a new code leaves the current one.",
      )),
      Section("Controller", listOf(
        "Shape" to "Gamepad, Wheel, Flight or Remote. Every mode sends ordinary controller buttons and sticks.",
        "Hand, Remote buttons, Remote stick" to "Remote only. Choose the hand holding the phone, one or two buttons, and an optional thumbstick. Your choices take priority over the game. CENTER sets forward and keeps tilt visible.",
        "Layout" to "Gamepad only. Follow the game uses its layout. Two sticks adds both sticks, a D-pad, four buttons and triggers. D-pad, One stick and Two buttons offer simpler layouts. Your own is the controller you build below.",
        "Left side, Right side, Shoulders" to "Gamepad only. Build your own controller: under each thumb a D-pad, a stick, a stick over a D-pad, two, four, six or nine buttons, a stick with four buttons, or nothing; on top no keys, L and R, or L and R with L2 and R2. Changing one makes the layout Your own. Follow the game goes back to the game's.",
        "Trigger position" to "When the controller has L2 and R2. Put them beside the screen or above the shoulders, or hide them.",
        "Button letters" to "Follow the game uses the game’s or computer’s print. Xbox style puts A at the bottom; Nintendo style puts B there; PlayStation style draws Cross, Circle, Square and Triangle. This changes the print, not what a press does.",
        "Volume buttons" to VolumeKeys.HELP,
        "Finish" to "Choose a colour from Free, Camo, Metal, Mixes, Pop, Pastel, Throwback, See-through, Materials or Alive. Classic, Brick, Graphite, Snow, Sand, Slate and Olive are free. The other shelves need Pro on this phone.",
        "Effects" to "Moving light on the controller body. Needs Pro on this phone. Remove animations in Android Settings turns them off.",
        "Button sparks" to "Presses scatter pixels, stars, hearts or coins over the body. Needs Pro on this phone.",
      )),
      Section("Sound and vibration", listOf(
        "Button sound" to "A short sound every time you press a key: in games, in menus, in practice and before you connect. Click and Retro are free; Pro adds Bubble, Laser, Coin, Chiptune, Mechanical, Wood block, Drum kit, Typewriter, Chime and Squeaky toy. Silent and vibrate modes mute it.",
        "Button vibration" to "A short vibration each time you press a button. Choose Light, Normal or Strong.",
        "Game rumble" to "Vibration the game sends, for a crash, a hit or an alert. It is separate from button vibration.",
        "Game sounds" to "Sounds the game plays on your phone. They are separate from the button sound.",
      )),
      Section("Motion", listOf(
        "Remote motion" to "Tap the MOTION key to turn tracking on or off. Tap it to retry if readings stop. The Motion setting controls the same preference. If you enabled Sensors off in Android's Quick Settings, turn that tile off, return here and tap MOTION.",
        "Remote VIEW" to "Cycles PHONE 3D, TURN SPEED °/s and ACCELERATION g. °/s means degrees turned in one second. g means acceleration compared with gravity; a resting phone reads about zero. X points right across the portrait screen, Y toward the phone's top, Z out of the screen. Hand changes the layout, not these axes.",
        "Remote CENTER" to "Tap to set forward when you release, or hold for half a second to centre once. Tilt stays visible. The pointer returns to the middle. CENTER works without a game. Scan QR and Disconnect are in MENU.",
        "Tilt steering" to "Gamepad only. Tilt the phone to move the left stick.",
        "Steering" to "Wheel only. Tilt the phone to steer, or drag the rim with a thumb. Tap CENTER to make the way you hold the phone straight ahead.",
        "Gas pedal" to "Stays: it holds where you leave it, so your right thumb is free. Returns: it goes back to zero when you let go, and the buttons move to your left thumb.",
        "Wheel turn" to "How far you turn the phone for full lock: 60 degrees is quick, 180 degrees is gentle.",
        "Smoothing" to "Steadies small hand shakes. Higher is calmer but responds a little later.",
        "Dead zone" to "Ignores tiny movements around straight ahead.",
        "Flying, Pitch, Sensitivity" to "Flight only. Tilt or drag to fly. Inverted swaps climbing and diving. Sensitivity sets how far you tilt for a full turn. LEVEL makes the way you hold the phone level.",
      )),
      Section("Connection and account", listOf(
        "Name" to "Shown to the game and to the other players. Use a nickname, not your full name. It starts as one; Another picks a new one.",
        "Mouse & keys" to "Asks the computer to let this phone move its mouse and type. You approve it on the computer.",
        "Connection details" to "How this phone is connected, the measured ping, and the last 100 timestamped steps. Tap a status code or the LCD to open it.",
        "Report a problem" to "Review an email to hello@controller.plus with connection details. Add what happened and screenshots. Copy report works without a mail app.",
        "Contact" to "Questions and bug reports: hello@controller.plus. Controller+ for Mac, Windows and Linux turns this phone into a controller for any game on your computer. Get it at controller.plus/downloads.",
        "My computers" to "Computers this phone remembers. Pick one to play again, or forget it.",
        "Get Pro" to "Every finish, effect and sound pack, Button sparks, and the Pro network: the closest relay worldwide, up to 120 updates a second. Pro also supports Controller+.",
        "Usage data" to "A random install ID links app activity, purchases and install sources. Turn this off to stop sending reports.",
        "Crash reports" to "Off unless you turn it on. Sends crash reports, launch time, smoothness and connection speed with the random install ID, so problems can be found and fixed. Needs Usage data. Turning it off deletes reports not yet sent.",
        "Sharing" to "Only on a phone whose player is under 13: typed names, words and drawings that other players see. An adult turns it on with their own year of birth.",
        "Privacy" to "Opens controller.plus/privacy: what Controller+ keeps, why and for how long.",
        "Version" to "This app's version. A game can ask for a newer one.",
      )),
    )
}
