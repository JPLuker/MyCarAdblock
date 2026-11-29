# MyCarAdblock — development handoff

**Updated:** 2026-11-29  
**Repository:** https://github.com/JPLuker/MyCarAdblock  
**Active branch:** `feature/cinema-adblock`  
**PR:** https://github.com/JPLuker/MyCarAdblock/pull/1 (open; do not merge yet)  
**Verified HEAD at handoff:** `b024cffffd0050822908bf8b1f79190da9de4aa8`  
**CI:** PASS — https://github.com/JPLuker/MyCarAdblock/actions/runs/46290793470

## Objective and boundaries

Finish the existing Cinema/Firefox/phone-media PR to **code complete**, fix regressions, then obtain a successful installable APK and complete device acceptance testing. Preserve existing user data, saved settings, web sessions, and Bluetooth behavior. Do not merge until acceptance gates pass. The user's planned personal fork (built-in Vela Maps, GPS presentation, persistent mini-map, five pinned apps, Tailscale and self-hosted channels) is a **separate future project**; do not scope-creep it into PR #1.

## Verified current state

- GitHub Actions run `46290793470` completed successfully at HEAD `b024cfff`: Gradle build and tests, split signing/identity checks, bundled script validation, translations, and base-APK startup on Android emulator all passed.
- The run has artifact `myCar-debug-b024cffffd0050822908bf8b1f79190da9de4aa8` (artifact container, not an independently extracted APK link). Obtain APK and any matching optional Gecko split from **the same run**.
- User reported **PASS on physical car** for: Cinema full-width Vela Maps surface layering; Maps + Cinema split rendering; YouTube controls unobstructed; Firefox keyboard no dropped characters. Do not needlessly reopen these unless a regression appears.
- User reported **FAIL** for Spotify phone media mirroring: Spotify was actively playing via Bluetooth but the car showed full-width Vela Maps without the expected music panel. The fixes below are source/CI verified only, **not device verified**.

## Recently implemented commits

- `720b0f65`: bring back music panel for newly playing phone media sessions; respect explicit close during the same playback session; add session-change logs.
- `3aae8b27`: expose notification listener access state and log SecurityException rather than silently swallowing it.
- `bd447ede`: notification access shortcut in Music Settings.
- `da4f1690`: include installed MediaCatalog apps in music blacklist discovery and improve layout spacing.
- `eb7bdb20`: persistent notification privacy enum, default PRIVATE.
- `2796b2c1`: redact mirrored notifications in PRIVATE and suppress them in OFF; FULL retains content/actions.
- `b024cfff`: Full / Private / No show radio controls under Settings > General.

## Open implementation work — priority order

1. **Spotify and phone-media reliability.** Inspect `media/PhoneMediaMirror.kt`, `car/CarHomeScreen.kt`, `car/CarNavigator.kt`, `notify/MyCarNotificationListener.kt`, and `ui/MusicSettings.kt`. Current implementation polls `MediaSessionManager.getActiveSessions(ComponentName(...))` once per second; the UI independently polls again. Prefer one lifecycle-aware observable media state, listen for active-session and controller changes, prioritize PLAYING > BUFFERING > metadata-bearing paused sessions, and log listener access/session count/selected package/panel visibility. Check `forceMapOnly`, `SidePanel.NONE`, `sideApp`, and `musicShown` conditions. Avoid forcibly reopening the panel after a deliberate user close. Test Spotify/NPR switching, pause/resume, album art and transport actions, Bluetooth audio routing, and blacklist persistence.
2. **Blacklist usability.** Verify that installed music apps are discoverable even before playback; the current MediaCatalog only lists car-enabled MediaBrowserService apps, so ordinary phone-only players may still require discovery through sessions. Ensure exclusion toggles persist, hidden apps remain available for unblocking, and the UI doesn't overlap.
3. **Firefox setup without manually importing a ZIP.** `cinema/CinemaGeckoInstaller.kt` already implements **release** download, progress, hash/size verification, install, cancel/retry, and signed split checks. However, `BuildConfig.DEBUG` deliberately blocks download and `ui/CinemaSettings.kt` requires manual matching ZIP import in debug builds. Implement an automatic, secure, **same-build** debug feature retrieval strategy or otherwise remove the manual ZIP requirement in a safe supported distribution model. Do not download an arbitrary/latest mismatched signed split. Android must validate package/version/signature; never bypass it. The optional Firefox engine remains optional, with WebView fallback. Verify release asset publication actually matches the installer URL/version scheme.
4. **Notification privacy hardening.** Current `notify/NotificationPrivacy.kt`, listener and General Settings implement the requested modes; check that changing modes while connected immediately clears/suppresses stale history and popups, that PRIVATE exposes no sender, message, app identity, icon or actions anywhere (including accessibility, spoken readout, notifications screen), and OFF truly suppresses all mirrored notifications. Notification listener access must remain available to media sessions even when notification display is OFF. Add focused tests.
5. **Regression and acceptance.** Test Firefox extension install/enable/disable, SponsorBlock, fullscreen and split-screen, switching back to Maps and resuming playback, parked-only video cover, settings persistence across over-install, notification modes, Bluetooth and Spotify mirroring. Build a successful APK and inspect CI. Real head-unit behavior cannot be inferred from emulator-only success.

## Gecko-specific historical context

`docs/CINEMA_TEST_HANDOFF.md` contains the November 12 native Gecko startup investigation and resource-path correction. It is **historical**, not a reliable summary of the latest PR status; do not interpret its old 'not verified' statements as overriding the later user-confirmed Cinema tests. Review it for crash hypotheses and matching split installation rules when relevant. Keep Gecko feature APK paired with its base APK from the same CI run.

## Acceptance checklist

- [x] Latest HEAD builds; CI unit/build/signing/emulator jobs pass.
- [x] Physical car: full-width Cinema, Maps/Cinema split, YouTube controls, keyboard.
- [ ] Spotify playing over Bluetooth reliably opens appropriate player; artwork/controls work.
- [ ] Switching music apps, paused sessions, explicit panel close and blacklist behavior pass.
- [ ] Firefox optional component installs without a manual ZIP in the intended user workflow.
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
