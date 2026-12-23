# Design philosophy

> Made for the love of it. Simple. Intuitive. No nonsense. Beautiful.

For small, personal Android apps that fill one everyday need (Samay, Tring, Tring++), built by people and AI agents alike. When a choice isn't covered here, pick the simpler, quieter one.

## What the app is

It does one job well, nothing more. No ads, no accounts, no tracking, no servers, no upsell. Free and open source.

## Principles

1. **Fewer options.** Every setting is a question the user has to answer. Add one only when people really differ. Remove any that has an obvious right answer.
2. **Don't show what's already done.** A card asking for a permission disappears once it's granted. A status line speaks only when there's something to say.
3. **Let people discover.** No tutorials, no gesture lists, no "tip:" lines, no coach marks. Swipe, hold and tap work where a person would try them. If a gesture needs explaining, the design is wrong.
4. **One look everywhere.** Every screen uses the same header, blur, type scale, spacing and motion. Ask yourself whether a new screen would look like it belongs if you put it next to the existing ones. Different chrome on one screen is a major bug, not polish.
5. **Quiet by default.** No badges for their own sake, no loud colours, no red unless something is wrong. The interface steps back so the content comes forward.
6. **Clever, not flashy.** Motion explains something about what's happening. If an animation doesn't tell you anything, cut it.
7. **Safe when wrong.** Whatever the app guesses, it fails toward the safe behaviour, and there is always a way through. Aim for good enough and safe, not exact.
8. **Everything on the phone.** Nothing leaves the device unless the user sends it.

## Look

- Material 3 Expressive in Jetpack Compose, close to Google's own apps, with Google Sans Flex.
- **Header (every main screen):**
  - The title is `displaySmallEmphasized` at 24 dp from the left edge, 8 dp under the status bar.
  - Under it is one quiet `labelLarge` line in `onSurfaceVariant`.
  - Behind it sits a fading surface scrim, with a soft fade under the clock.
- **Edges:** content blurs as it slides under the header and into the band above the navigation bar. The bottom blur eases in (cubic), so there's no visible line where it starts.
- **Shapes:** groups of rows have big outer corners (`24 dp`) and small inner ones (`4 dp`) separated by `2 dp` gaps. Use material shapes (cookie, clover, sunny) for the few things that deserve character, like a settings button or selected colour swatch.
- **Theme:** every screen follows the user's palette (app colours or wallpaper), pure black and blur settings.
- **Bottom sheets:** content that barely overflows shouldn't scroll, or the sheet stutters. Scroll only past a small slack, with no overscroll.

## Settings (suite standard: Samay, Tring, Tring++)

Every app in the suite uses the exact same settings grammar so moving between apps feels native and calm:

- **Segmented Expressive cards, never bare text rows:** Group related controls into vertical card stacks (`surfaceContainerHigh` inside a sheet, `surfaceContainer` on a full page) with `24 dp` outer corners, `4 dp` inner seam corners, and `2 dp` spacing between cards.
- **Short section eyebrows:** One or two words (`Look`, `Alarms`, `Timers`, `Calls`, `More`) in `labelLargeEmphasized` tinted `primary`. Never a sentence.
- **Show the value, not a manual:** Row titles are **1–3 words** with **no explanatory subtitle** under self-evident controls. A subtitle is allowed *only* for a missing permission warning or a dynamic system state that cannot fit on the trailing edge.
- **Visual-first Look card:** Theme mode (`Auto` / `Light` / `Dark`) sits as a compact 3-up icon + label connected pill directly above the horizontal morphing colour swatch strip (`Circle -> Cookie9Sided`) inside one cohesive card. Swatches preview the selected mode, not only the system mode.
- **Collapsed value pills (inline accordion):** Multi-option choices never sit permanently open as walls of buttons. At rest, the row shows only its icon, title, and a **tinted value pill** (`10 min`, `15 s`, `Phone`). Tapping smoothly expands its connected `ChoiceGroup` inline inside that same card; at most one choice tray stays open at a time, and picking a value collapses it.
- **Consistent row anatomy:** `36 dp` circular tinted icon container on the left, `titleMedium` title, and a single trailing affordance (`Switch`, value pill, or subtle chevron + current value). No redundant `"Change"` or `"Edit"` text buttons.
- **Hide what isn't relevant:** Hide `Pure black` when theme is forced to Light; hide permission prompts once granted; hide unsupported device actions instead of showing instructions.
- **Quiet footer:** One centered muted line at the bottom: `<App> <Version> · Offline · Open source`.

## Motion

- Every screen gets small, purposeful motion: a staged arrival, press feedback, a reaction to success, and a living loader while something is waiting.
- Use the theme's expressive motion scheme. Springs over durations.
- Nothing jumps. A list that shrinks animates its height; an element that moves animates its position, not its size first.
- **Digits roll per slot, never as a whole string:** Unchanged characters and separators (`:`) must remain completely stationary.

## Haptics

- **Tight, never rattly.** Use only short damped transient primitives (`PRIMITIVE_TICK` and `PRIMITIVE_CLICK`) at restrained amplitudes. Never use ramped or booming primitives (`QUICK_RISE`, `QUICK_FALL`, `SLOW_RISE`, `THUD`) for touch UI — they smear and rattle on LRA motors.
- **Actuator brake gate:** Rapid continuous ticks (winding, scrubbing, paging) enforce a minimum spacing (~28 ms) so the actuator finishes braking between detents instead of chattering.
- **Switches:** one crisp click when turning on, a quieter tick when turning off.
- **Swipes & snaps:** one crisp click as a gesture crosses the commit or snap point. Nothing while it slides freely.
- **No double-buzzing:** When using a custom long-press haptic on `combinedClickable`, pass `hapticFeedbackEnabled = false` so Compose doesn't layer Android's default long-press buzz underneath.
- **Stronger pairs only for decisive moments** (saving, starting, dismissing): two tight spaced transients, never a long rumble.

## Words

- Write plainly, the way a person would say it: "Rings in 7 hours", not "Alarm scheduled successfully".
- Name things by what people recognise.
- Release notes say only what changed since the last version, in one or two human sentences.
- Never claim certainty the app doesn't have.

## How decisions get made

- **The owner picks** names, version numbers, default screens and anything users will see first. Suggest; don't decide.
- **Find the cause before fixing.** Get evidence from the device (logs, dumpsys) first. No speculative fixes.
- **Explaining is not changing.** When asked "why" or "how", answer; don't edit code.
- **Change only what was objected to.** Don't redesign the neighbourhood.
- **Screenshots and store assets:** blur family members, contacts and phone numbers. Check the status bar too.

## Deliberately not here

- **Ads, accounts, analytics, paid tiers.**
- **Settings for things with one right answer.**
- **Hint text, onboarding tours, verbose setting subtitles, and gesture cheat sheets.**
