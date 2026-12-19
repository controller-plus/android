# Player settings and game requests

The phone keeps two kinds of choices apart.

**Game requests** last for one game and are never saved. A game asks for them in its view
(`modes`, `completeControls`, its layout and screens) or, while it is not trusted with settings,
with the `mode` key of a `settings` frame. They end when the game ends, the player leaves or a
different game connects. The player's own Layout "Follow the game" is what lets a game's layout
apply.

**Player settings** are everything else in the settings menu: sound, vibration, game rumble and
sounds, motion and tilt, labels, finishes and looks, Remote options and sharing. Only these may
change or read them from the other end:

- a computer this phone already remembers, and only once this connection has authenticated that
  saved pairing (`ControllerSession.rememberedAuthenticated`): a pinned direct connection that
  presented the saved pairing key, or a relay join whose computer answered the pairing challenge,
  welcomed on that connection. A pairing saved automatically during this connection (a fresh
  scan), a remembered id reached another way, or a computer the player has since forgotten does
  not count; or
- a peer the player allowed locally on this phone (`ControllerSession.allowSettings()`), kept in
  `SettingsConsent` for that one peer.

## The player's Allow

When a connected host offers its settings panel (`settings: 1` in its welcome) and is not
trusted, the phone's own menu shows a **Settings** row near Disconnect
(`ControllerSession.settingsOffered`, `SettingsConsent.MENU_KEY`). Nothing pops up over the game,
so ordinary play is not interrupted. Choosing the row opens a phone-owned panel that names the
host this phone actually opened (`GameOrigin.target`, the same text as the origin strip), with
**Allow** and **Not now**. Not now changes nothing. Allow calls `allowSettings()` only if the
connection is still the one the panel was opened for (`SettingsConsent.sameOffer`); otherwise it
grants nothing. Game frames, game-drawn screens and the host's welcome text have no path to
`allowSettings()`.

A welcome that says `settings: 1`, `computer`, `desktop` or `policy.desktopControl` is the host
describing itself. It turns the settings frames on, but it is never taken as the player's
consent. For an untrusted peer the phone drops everything in `settings.set` except `mode`, which
it applies as a temporary game mode, and reports only the `mode` row back.

## Scope and reset

The peer is the remembered computer's id, or otherwise the pairing's origin and room. A local
grant ends when the session is closed (`close()`, which the player's Disconnect uses) or any new connection starts
(`join`, `connect`). Automatic reconnects to the same peer keep it; a different room or service
never inherits it. A remembered computer that the player forgets loses its trust at once.

## Game-drawn screens

Unless the peer is an authenticated remembered computer (`ControllerSession.gameOriginShown`),
a game's own screens (`kind: "surface"`, including its
keyboards) are drawn under a phone-owned strip (`GameOriginStrip`). The strip shows the host the
phone actually opened (no path, query, fragment or user info). For a relay game it shows the
relay's domain and then the game's own name in quotes, marking it as the game's claim. On a screen
with a keyboard it reads "To: …", so typed text plainly goes to that game. Its Disconnect key
works whatever the game draws. The game's screen gets the space below it. The player's local
settings Allow does not remove the strip: it covers settings, not the game's content.

Account, permission, age and payment prompts come only from the phone's own screens, never from
game content.

Tests: `SettingsConsentTest` (including the player's Allow path and the authenticated-pairing
rule), `GameOriginTest` (unit). `ControllerSettingsChecks` and
`ShapesInstrumentation` stand for a locally allowed settings panel.
