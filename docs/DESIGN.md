# AirQ design

**One layout, two palettes.** AirQ combines Signal’s waveform and pattern markers with Comfort’s large targets and grouped rows. Both themes use the same hierarchy. In the Android app, follow system appearance by default. Night colours never enable quiet hours.

## Palette

| Role | Day | Night |
| --- | --- | --- |
| Canvas | Warm white #FFF6EF | Deep teal #071819 |
| Card | White #FFFFFF | Petrol #102A2A |
| Main text | Espresso #2B1F1C | Soft white #F0FBF6 |
| Action | Coral #C63822 | Mint #63EDC6 |
| Secondary surface | Apricot #FFE3D7 | Moss #173E38 |

Use a static ribbon on the status card. Pair it with words for every status. The illustration carries no diagnostic or signal-strength meaning. Use motion only for a requested pattern preview and respect reduced motion.

## Stable controls

- Keep the wordmark and Settings in the top bar. Status text and the master switch occupy separate spaces. Keep an app's row in place when its pattern changes to Off. Append new apps to the list.
- Pin Quiet hours, Pause or Resume, and Test alert at the bottom of Home. Scroll the list when it grows. Keep Save in the footer of the native rule editor. Long labels can wrap. Avoid moving controls when status or theme changes.
- Tap a saved app to edit its rhythm. Choose Off, Single, Double, Triple or Spaced double. Back discards a draft. Preview is visual. Motor strength is outside the pattern editor.
- Offer a daily or selected-day window, including overnight, plus quick pause and Do Not Disturb following. No caller exceptions by default. The demo uses one illustrative window. The Kotlin policy can model several.

## Setup and failure

Confirm the existing Google Health pairing explicitly. Explain notification access before opening Android Settings. Start empty, select one personal app and request a test manually. Distinguish a confirmed command from a felt pulse. In this studio the preview is visual and Finish replaces the sample rules.

Treat unknown identity, missing permissions and active sync as reasons to stop. Wait for the chosen Air without searching for alternatives. Discard missed alerts. A recovery hold must block delivery until the previous outcome is understood.

## Native acceptance

Use Compose Material 3 with system type, 16sp body, 14sp supporting text, 28–32sp titles, 16–20dp margins and targets of at least 48dp. Check keyboard and TalkBack order. Announce pattern and state changes. Test 200% font scaling, long app names, narrow widths, landscape and split screen. Allow extra height or scrolling for accessibility. The native app scrolls long settings and uses a stacked, scrollable footer when height or font scale requires it. Delivery setup and Google Health breaks are native screens. An unconfirmed first alert remains off. An optional Checks panel shows local counts, with no activity feed.
