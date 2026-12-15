# MyCarAdblock — development handoff

**Updated:** 2026-11-29  
**Repository:** https://github.com/JPLuker/MyCarAdblock  
**Active branch:** `feature/cinema-adblock`  
**PR:** https://github.com/JPLuker/MyCarAdblock/pull/1 (open; do not merge yet)  
**Previous verified HEAD:** `b024cffffd0050822908bf8b1f79190da9de4aa8` (CI run 46290793470)  
**Test builds:** each run of Build on this branch publishes a pre-release `debug-<versionCode>` with the debug APK, its matching Firefox engine ZIP and SHA256SUMS: https://github.com/JPLuker/MyCarAdblock/releases (always use the newest `debug-*`; recheck CI before claiming anything).

## Objective and boundaries

Finish the existing Cinema/Firefox/phone-media PR to **code complete**, fix regressions, then obtain a successful installable APK and complete device acceptance testing. Preserve existing user data, saved settings, web sessions, and Bluetooth behavior. Do not merge until acceptance gates pass. The user's planned personal fork (built-in Vela Maps, GPS presentation, persistent mini-map, five pinned apps, Tailscale and self-hosted channels) is a **separate future project**; do not scope-creep it into PR #1.

## Verified current state

- GitHub Actions run `46290793470` completed successfully at HEAD `b024cfff`: Gradle build and tests, split signing/identity checks, bundled script validation, translations, and base-APK startup on Android emulator all passed.
- The run has artifact `myCar-debug-b024cffffd0050822908bf8b1f79190da9de4aa8` (artifact container, not an independently extracted APK link). Obtain APK and any matching optional Gecko split from **the same run**.
- User reported **PASS on physical car** for: Cinema full-width Vela Maps surface layering; Maps + Cinema split rendering; YouTube controls unobstructed; Firefox keyboard no dropped characters. Do not needlessly reopen these unless a regression appears.
- User reported **FAIL** for Spotify phone media mirroring: Spotify was actively playing via Bluetooth but the car showed full-width Vela Maps without the expected music panel. The fixes below are source/CI verified only, **not device verified**.

## Session of 2026-12-15: media buttons after the Nov 30 car test

- Nov 30 car test on `debug-421`: the column showed the song, but ▶ did nothing and ⏸ didn't pause after starting playback on the phone. Which panel got the tap (phone column or car player) and which app was playing are unknown; no log came back.
- Two field rounds failed, so per InternalDesignGuidelines CODING 1.9 this change hardens and instruments instead of guessing again: `media/MediaTap.kt` (+ `MediaTapTest`). Each phone-panel tap picks play or pause from the session's real state, uses a controller read fresh from Android, checks after 1.5 s (skips 4 s), then retries with a media key to the app's session, then (only if it's Android's top session) a key through `AudioManager`. Every step is logged; the car player's ▶/⏸ now logs which app it went to.
- Status: committed, CI pending at time of writing, **not device verified**. Next car test must include sending the live log (Settings → Help & tools → Live log → Share) right after the media steps.

## Session of 2026-11-29 (evening): what changed

Status legend: **committed** / **CI-verified** (build, unit tests, translations, emulator base-APK startup, publish) / **device-verified**.

| Item | Committed | CI | Device |
|---|---|---|---|
| Phone media: one listener-driven state (`PhoneMediaMirror`), pure rules `PhoneMediaPick` + `PhonePanelReopen` with tests, no X on the panel (user asked), dock song toggles the column, logs | yes | yes | **no** |
| Blacklist: phone-only players listed before they play (browser services, Media3 session services, media-button receivers), sorted by label; access row refreshes | yes | yes | **no** |
| Notification privacy: `NotificationRedaction` (+ tests), Private blanks package/icon/actions/lines/missed call, tightening clears history/popup/dot and stops a read-aloud, private read-aloud says only "New notification." | yes | yes | **no** |
| Firefox engine without manual ZIP: debug builds download from their own `debug-<versionCode>` pre-release; release builds unchanged (`v<versionName>`, asset `myCar-gecko-arm64-v8a.zip`, matches release.yml) | yes | yes (publish job ran, asset digest present, URL matches `trustedUrl`) | **no** |

### Phone media design
- `PhoneMediaMirror.acquire/release` (held by `CarHome` while the car screen is up). Android's `OnActiveSessionsChangedListener` + a `MediaController.Callback` per session drive `PhoneMediaMirror.current: StateFlow<PhoneNow?>`; a 5 s check retries registration (access granted or revoked mid-drive). No more 1 s polls.
- Pick: PLAYING > BUFFERING/CONNECTING > paused with a title; STOPPED/NONE/ERROR never; myCar's own sessions (Xonos inside, web players) excluded; blocked apps excluded.
- `mirrorWins`: car player keeps the column while it plays or is the same app; another phone app playing takes over from a paused car player.
- No X on the phone panel: the dock song closes and reopens the column. Reopen after a close only for a new listening session: another app, or the same app after 30 s not playing. Pause/resume, track change and short gaps keep the close. The dock shows the phone song so the driver can bring the column back.
- Logs to look for in a device log: `phone media: access=… sessions=N (pkg:state, …) blocked=N selected=pkg:state`, `phone media: … started a new session, music column back`, `home: beside the map: …` (says what the column shows or exactly why nothing: forceMapOnly, panel, musicShown, phone and car state).

### Known gaps / follow-ups
- All texts this branch adds are in the 9 languages (`strings_phone_media.xml`, `strings_firefox.xml`, commit `1bf59a1`); no piratesco versions yet (they fall back to the normal language, which the project allows).
- Private mode: a private notification still pops up for alert-worthy posts (by design: "New notification"). Switching Off/Private → Full does not re-seed notifications already on the phone; new ones show in full.
- Debug pre-releases are public on the releases page; only the newest 3 are kept. The updater ignores `debug-*` tags.

## Earlier commits on this branch

- `720b0f65`: bring back music panel for newly playing phone media sessions; respect explicit close during the same playback session; add session-change logs.
- `3aae8b27`: expose notification listener access state and log SecurityException rather than silently swallowing it.
- `bd447ede`: notification access shortcut in Music Settings.
- `da4f1690`: include installed MediaCatalog apps in music blacklist discovery and improve layout spacing.
- `eb7bdb20`: persistent notification privacy enum, default PRIVATE.
- `2796b2c1`: redact mirrored notifications in PRIVATE and suppress them in OFF; FULL retains content/actions.
- `b024cfff`: Full / Private / No show radio controls under Settings > General.

## Implementation work — priority order (items 1-4 code complete as of 2026-11-29 evening; device verification pending)

1. **Spotify and phone-media reliability.** Inspect `media/PhoneMediaMirror.kt`, `car/CarHomeScreen.kt`, `car/CarNavigator.kt`, `notify/MyCarNotificationListener.kt`, and `ui/MusicSettings.kt`. Current implementation polls `MediaSessionManager.getActiveSessions(ComponentName(...))` once per second; the UI independently polls again. Prefer one lifecycle-aware observable media state, listen for active-session and controller changes, prioritize PLAYING > BUFFERING > metadata-bearing paused sessions, and log listener access/session count/selected package/panel visibility. Check `forceMapOnly`, `SidePanel.NONE`, `sideApp`, and `musicShown` conditions. Avoid forcibly reopening the panel after a deliberate user close. Test Spotify/NPR switching, pause/resume, album art and transport actions, Bluetooth audio routing, and blacklist persistence.
2. **Blacklist usability.** Verify that installed music apps are discoverable even before playback; the current MediaCatalog only lists car-enabled MediaBrowserService apps, so ordinary phone-only players may still require discovery through sessions. Ensure exclusion toggles persist, hidden apps remain available for unblocking, and the UI doesn't overlap.
3. **Firefox setup without manually importing a ZIP.** `cinema/CinemaGeckoInstaller.kt` already implements **release** download, progress, hash/size verification, install, cancel/retry, and signed split checks. However, `BuildConfig.DEBUG` deliberately blocks download and `ui/CinemaSettings.kt` requires manual matching ZIP import in debug builds. Implement an automatic, secure, **same-build** debug feature retrieval strategy or otherwise remove the manual ZIP requirement in a safe supported distribution model. Do not download an arbitrary/latest mismatched signed split. Android must validate package/version/signature; never bypass it. The optional Firefox engine remains optional, with WebView fallback. Verify release asset publication actually matches the installer URL/version scheme.
4. **Notification privacy hardening.** Current `notify/NotificationPrivacy.kt`, listener and General Settings implement the requested modes; check that changing modes while connected immediately clears/suppresses stale history and popups, that PRIVATE exposes no sender, message, app identity, icon or actions anywhere (including accessibility, spoken readout, notifications screen), and OFF truly suppresses all mirrored notifications. Notification listener access must remain available to media sessions even when notification display is OFF. Add focused tests.
5. **Regression and acceptance.** Test Firefox extension install/enable/disable, SponsorBlock, fullscreen and split-screen, switching back to Maps and resuming playback, parked-only video cover, settings persistence across over-install, notification modes, Bluetooth and Spotify mirroring. Build a successful APK and inspect CI. Real head-unit behavior cannot be inferred from emulator-only success.

## Consolidated device test checklist (newest `debug-*` pre-release)

Install `myCar-debug.apk` from the newest `debug-*` pre-release over the current debug install (settings and sessions are kept: same signer). Then, in order:

1. Phone settings > Music > Phone media controls: no "Enable notification access" row (or grant it). Spotify, NPR (and any other installed player) are listed even if never played.
2. Car: play Spotify on the phone over Bluetooth. Expect the column beside the map with Spotify's song, cover and Previous/Play-Pause/Next; the dock shows the song. Buttons work.
3. Pause on the phone: column stays (paused). Resume: same.
4. Close the column by tapping the song in the dock. Pause and resume Spotify within 30 s: column stays closed. Tap the dock song: it comes back.
5. Close it again, start NPR: the column comes back with NPR. Switch back to Spotify: Spotify shown.
6. Block Spotify in phone settings while it plays: column switches to the next session or closes; unblock: back.
7. Notifications (Settings > General): Full shows sender/text/reply; Private shows only "New notification" (no app name, icon, sender, reply; Read says only "New notification."); No show shows nothing. Switching Full -> Private while a popup is up clears it at once. Spotify mirroring still works in No show.
8. Cinema settings: Download Firefox engine (no ZIP import), Install; myCar restarts itself and reopens Cinema settings (no force-stop), choose Firefox. SponsorBlock, fullscreen, split with Maps, back to Maps and resume, parked-only cover.
9. Send the myCar log (Settings > share log) after steps 2-6: lines `phone media:` and `home: beside the map:` show what it saw.

## Gecko-specific historical context

`docs/CINEMA_TEST_HANDOFF.md` contains the November 12 native Gecko startup investigation and resource-path correction. It is **historical**, not a reliable summary of the latest PR status; do not interpret its old 'not verified' statements as overriding the later user-confirmed Cinema tests. Review it for crash hypotheses and matching split installation rules when relevant. Keep Gecko feature APK paired with its base APK from the same CI run.

## Acceptance checklist

- [x] Latest HEAD builds; CI unit/build/signing/emulator jobs pass.
- [x] Physical car: full-width Cinema, Maps/Cinema split, YouTube controls, keyboard.
- [ ] Spotify playing over Bluetooth reliably opens appropriate player; artwork/controls work.
- [ ] Switching music apps, paused sessions, explicit panel close and blacklist behavior pass.
- [ ] Firefox optional component installs without a manual ZIP in the intended user workflow (code + CI done: download from `debug-<versionCode>`; device pending).
- [ ] Notification Full/Private/No show pass privacy and UI tests.
- [ ] Firefox/adblock/SponsorBlock, media continuity, upgrade persistence and parked gating pass.
- [ ] Final APK and matching optional split are linked from a successful run; physical-car acceptance completed.
- [ ] Only then consider merging PR #1.

## Next engineer's workflow

1. Read this document, current PR diff, recent commits, and open issues. Recheck HEAD and Actions status before claiming anything is done.
2. Fix highest-priority open code items, add regression tests, push to `feature/cinema-adblock`, and resolve any CI failures. Avoid modifying `main` directly.
3. Report **committed**, **CI-verified**, and **device-verified** separately. Don't claim code completion merely because CI passes.
4. When device involvement is necessary, provide one consolidated test checklist and matching artifact link. Never request repeated tests of known-crashing or already-confirmed builds.

## Personal fork backlog (out of scope for PR #1)

Built-in Vela Maps UI; GTA VI-inspired route guidance (functional visual inspiration, not Miami styling); persistent movable mini-map over Cinema/Music; optional app drawer with five configurable pinned apps; Tailscale access using Android's existing VPN/tailnet, LAN fallback, MagicDNS/manual endpoints; modular Plex/Jellyfin/Tunarr/ErsatzTV/M3U self-hosted media/channel integrations. Audio-first while driving; video remains parked-only. These are **planned, not implemented** in this PR.
