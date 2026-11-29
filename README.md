# Quest Companion

Type into your Meta Quest 3 from your phone instead of the hand controllers, and send text or
links to it that show up in a feed on the headset.

Two apps, one repo:

- **`:quest`** — installs on the headset. Turn on its accessibility service once, then tap
  "New pairing code" to show a 6-digit code.
- **`:phone`** — installs on your phone. Discovers the headset over the same Wi-Fi (or lets you
  pair once with the code), then:
  - **Keyboard**: whatever you type live fills the currently focused text field inside the
    headset, character by character — no controller typing needed.
  - **Send**: type or paste text/a link and send it; it appears in a feed on the headset, and
    tapping a link there opens it.

Everything stays on your local Wi-Fi — no servers, no accounts.

Both apps sideload onto the Quest via `adb install` (enable Developer Mode in the Meta Horizon
app first) and onto your phone normally. Built by GitHub Actions: artifacts `phone-debug` and
`quest-debug`.
