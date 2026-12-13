# Changelog

All notable changes to Concerto are recorded here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.4] - 2026-12-13

### Added
- Apache 2.0 licence, NOTICE, contributing guide, security policy, issue and pull request templates, and a build workflow.
- Documentation in `docs/`: feature reference, architecture map and originality record.
- **Help > Performance report**: measures the time to the first screen, how long frames take to draw while a project plays, how busy the audio mixer is and how many audio dropouts happen. It does nothing until you tap Start, and the result can be copied.
- An animated start screen: the Concerto mark settles into place and the name fades in underneath, with no badge behind it. It lasts about 1.3 seconds, a tap skips it, and it is skipped when system animations are off. Turn it off in **View > Startup animation**. On Android 12 and newer the system start screen shows the same mark, so the animation carries on without a jump.

### Fixed
- Big effect windows (Limiter, Compressor and others) are shrunk to fit the screen, so they are no longer cut off on phones.
- The "previous session quit unexpectedly" prompt, the crash report prompt and the first run pages now wait for the start animation to finish, instead of covering the logo.

### Changed
- The playhead is now its own narrow view on top of the timeline. While a project plays and only the playhead moves, it just slides sideways and the lanes, clips and track headers are not drawn again. Before, every waveform column was redrawn on every frame.
- The Performance report now also shows how many frames took over 16.7 ms and 33 ms, and where the time of a frame goes (layout, drawing, sync, render commands, buffer swap).
- The Piano Roll is switched off for now. It no longer appears in Generate or Find plugins. Its code is still in the project and can be turned back on (see the comment in `PluginHost.kt`).
- The Step Sequencer now has an icon in the Generate menu, and the built-in generators also appear in the Generate dial, next to Sweep, Noise and the rest.
- `MainActivity.kt` is split: about 1,350 lines of commands moved into `MainGenerate.kt`, `MainLabels.kt`, `MainClip.kt`, `MainRange.kt` and `MainFiles.kt`. Behaviour is unchanged. This makes builds and later changes easier.
- During playback the timeline redraws only when the playhead has moved to a new pixel or the view has scrolled, and the clock and selection read-outs update only when their text changes. This saves battery and keeps long projects smooth.
- Release builds can be shrunk and optimised with R8 by building with `-Pr8=true`. It is off by default, because an R8 that is older than the Kotlin compiler (as in some on-device builders) can produce an app that closes on start.
- Playback no longer allocates memory in the audio loop, which avoids garbage-collection pauses and possible crackles at loop points and on tracks with effects.
- Send in the Piano Roll and Step Sequencer now hands the audio to Concerto through its private cache. It works on every supported Android version and leaves no file in the Music folder. Save WAV, Share and Save MIDI still write to `Music/Concerto Piano Roll` and `Music/Concerto Step Sequencer`.
- The Piano Roll's sound editor uses Concerto's accent colour, and its tabs are named WAVES, LEVELS, FX, ENV/LFO and ROUTING.
- README rewritten with install steps, an FAQ, build help and a disclaimer.
- The Piano Roll (0.5) and the Step Sequencer (0.4) are built into Concerto. They no longer need to be installed as separate apps, appear in Generate and Find plugins as Built in, and need no Trust step. Separate plugin apps still work as before.
- The app was renamed from Harmony to Concerto. The package is now `com.concerto.app`, plugin intents and extras use `com.concerto.*`, and project files use the `.cnp` extension.
- Help > About now links to Ko-fi and Buy Me a Coffee instead of the author credit line. The two support icons are original drawings.
- Effect, menu and window names that echoed other editors were replaced with Concerto's own names (see `docs/ORIGINALITY.md`). Internal identifiers were renamed to match, so some saved presets and a few preferences start fresh.
- Help > Check for update now opens the GitHub releases page.
- The README was rewritten for a public release.

### Removed
- Unused functions, preferences, locals, imports and disabled placeholder menu items.

Initial development version of Concerto: multitrack editor, effects, live effects, generators, spectrogram, plugins, workspaces and the `.cnp` project format.
