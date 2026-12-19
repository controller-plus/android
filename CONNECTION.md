# Connection ownership

| State | Event | Result |
| --- | --- | --- |
| Stopped, suspended or retrying | Open | Leave the old incarnation first. Clear controls, pacer work, snapshots, epoch, journal, format and transports. Keep remembered computer and permitted seat cache. |
| Connecting | Welcome | Install that socket's features and format, then permit input. |
| Ready | Direct probe | Own one bounded candidate; keep input on the retained route. |
| Probing | Failure, timeout or stale callback | Resolve only the matching attempt. Preserve the live journal. Replay deferred connection loss through the normal exit. |
| Probing | Matching authenticated welcome | Flush the old route in its negotiated format, transfer or fence its numbered suffix, retain its resources, then replay current controls on direct input. |
| Draining | Receipt | Trim only the acknowledged contiguous prefix. A receipt alone does not end the boundary. |
| Draining | Peer failure or fence retry | Transfer the remaining suffix and marker on the retained socket. Keep resources until handoff acknowledgement. |
| Draining | Handoff acknowledgement | Close the retained peer and socket; clear boundary and journal exactly once. |
| Ready, probing or draining | Input send fails | Enter ordinary socket fallback without recursively flushing the pacer. Transfer pending transitions and send this snapshot on the working socket, including a repeat. Suppress a socket copy only after this packet succeeded. |
| Any live state | Receive or watchdog loss | Run `leaveConnection(RETRYING)` and schedule a generation-checked retry. |
| Any live state | Terminal close, suspend or stop | Optional final neutral while live, then run the same exit. Cancel all owned work before closing transports. Departed generations cannot act. |

Binary packets and negotiated JSON fallback share `inputEpoch` and `inputSeq`.
JSON `seq` remains its separate, nonwrapping compatibility counter. A JSON copy
uses the pacer's emitted snapshot; its cache is tied to that packet's identity.
Pending controls cannot change a repeated packet. Button revisions remain
independent of analog sequences and apply once across both routes.

Accepted repeats must reach a working route before the receiver's freshness
window expires. Queued candidates own no input until promotion. The desktop
enforces authoritative activity and refreshes native output as documented in
[the desktop state machine](../macos/tests/direct-upgrade-state-machine.md).

The normal unit suite runs 3,000 seeded model runs through the real session,
pacer, planner and journal. Recording transports introduce send failures and a
reference receiver delays, drops and duplicates packets. Every step checks
packet identity, the unacknowledged journal and lifecycle ownership. Cleanup
checks clocks, journals and every created transport. `UPGRADE_SEED` replays a
single run and failures print a short trace.

Controller screens follow the same ownership. A missing game releases controls
and keeps G2, its private-screen cover and DISCONNECT through a direct probe.
Promotion keeps that cover until the direct host supplies a controller view;
receipts and address hints cannot uncover it. Leaving during a probe or drain
uses the shared exit, so late welcomes cannot reopen the game. Reconnect status
N3 takes priority over game absence until the new connection is admitted.

Certificate renewal accepts the saved public-key pin as well as the QR's leaf
pin, with validity and hostname checks. Identity help on a failed candidate
preserves the live relay's input journal. If relay loss was deferred, resolve
that loss first and show reconnect status while retrying.

`AppIntegrationInstrumentation` checks those screen transitions on a standard
phone. It joins a real loopback room on port 49128, uses a scripted in-memory
direct candidate, taps DISCONNECT during probing and draining, and checks the
private-screen cover through promotion and a fresh view. It does not test TLS
or a physical network handoff. Build with
`-PtestRunner=controller.plus.AppIntegrationInstrumentation :app:assembleDebug :app:assembleDebugAndroidTest`,
install both APKs on an owned emulator, then run:

```sh
adb -s "$ANDROID_SERIAL" shell am instrument -w -r \
  debug.controller.plus.test/controller.plus.AppIntegrationInstrumentation
```

## Saved pairing compatibility

Computer metadata and credentials survive address and name changes. Saving a
new computer does not evict older entries or entries with the same address. The
verified TLS handshake supplies the stable public-key pin independently of the
computer's welcome, so older computers also migrate to key pins.

Hello includes `pairingUpdates: 1`. A pinned `paired` frame stores the credentials
on the current connection. The older `1012 / Let in` close is an intentional
approval step. Saved credentials ignore the old welcome's matching code; only
an explicit pending state asks for approval. Refusals retain the host's plain
text and are deduplicated for the connection.

The activity chooses its orientation before creating its screens. Desktop and
Bluetooth panels retain that policy rather than requesting an unspecified
orientation as they appear.

A new QR key field still matches an older saved entry with the same certificate;
either verified fingerprint is sufficient to reuse the saved credential.

A received pairing immediately replaces the QR ticket in the active session and
transfers its seat cache. Forget stops retries and clears the in-memory
credential, including while offline. A paired phone never falls back to an
anonymous QR relay join.

Legacy key/text/deck bursts are queued in order within the older computer's
limit. Movement, compact input and game events keep their normal pacing. The
queue is cleared at controller and connection boundaries; `eventRate` in a
newer computer's welcome permits immediate action delivery.

Requesting orientation is asynchronous on Android. The phone's first draw is
held until its window geometry and configuration match the final controller
orientation. A new orientation request replaces that draw check. Tablet/device
orientation remains governed by the device policy.
