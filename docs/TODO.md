# Samay: owner's asks

Every ask from the owner, so none get dropped. `[x]` = built and checked on the Pixel, `[~]` = built, not yet seen on the phone, `[ ]` = not built.

## Done earlier
- [x] Header stays fixed (no hiding on scroll)
- [x] Timer winder ticks like a texture (soft per mark, firmer on round values)
- [x] Winder is logarithmic and starts at 5 s
- [x] One settings sheet from every tab, in Tring's style; Privacy and Permissions removed
- [x] World Clock can be hidden and is off by default
- [x] Swipe between tabs; dragging the winder doesn't change tabs
- [x] Samay's own palette (was "Concept") is the default
- [~] Haptics on every control
- [~] Rolling timer digits no longer crop
- [~] Widget picker shows the real face (generated preview)
- [~] Tapping the widget grows the app out of the face, no ghost rectangle
- [~] Timer and stopwatch are Live Updates with a status-bar chip (MetricStyle on Android 17)

## In progress
- [~] Alarm Horizon: interactive 24h day-night solar curve above the alarm grid showing sleep runway, active/skipped pins, and scrub-to-create alarm
- [~] Tight zero-rattle haptics: transient TICK/CLICK impulses only, actuator brake cooldown, no double long-press buzzes
- [~] Per-digit timer rolling: each digit rolls independently with direction awareness; unchanged digits and colons stay completely still
- [~] Suite Settings redesign (codified in DESIGN.md for Samay, Tring, Tring++): segmented 24 dp / 4 dp cards, visual Look hero card, zero explanatory prose, inline-expanding value pills
- [~] Alarm grid: pairs split 2/3 + 1/3 when one tile carries more; a lone alarm is a wide card (clock left, switch top-right, days bottom-right); one-time says Today/Tomorrow, every day says so (lone card checked on the Pixel; pairs not yet)
- [~] Skip next alarm: editor toggle, hold menu, and an "Alarm at …" notification 10 min before with Skip; it clears itself when the alarm rings (exact schedule checked on the Pixel)
- [~] More Expressive motion: Winder momentum inertia + end-stop haptics, PillDial shortest-arc spring hand, breathing halo + slide-to-dismiss on ringing screen, living stopwatch colon pulse + fastest-lap cookie badge, dock color/press transitions, World Clock ±12h time-travel dial scrubber
- [~] More widgets: Next Alarm widget (with one-tap Skip) and Timer widget (zero-wakeup Chronometer + quick-start 1m/5m/10m pills)
- [~] More than one timer at once (upstream issue #5), with hero focus, inline rename, independent scheduling, and multi-timer Live Update notification
- [~] Android OS integration: full AlarmClock voice/app intents (SET_ALARM, SET_TIMER, SHOW_*, DISMISS_*, SNOOZE_*), Quick Settings tile, dynamic launcher shortcuts, Direct Boot alarm mirror, AudioFocus + gradual volume crescendo, volume-key snooze, predictive back

## Promised, not started
- [ ] Own visual design, moving away from the copied Google concept
