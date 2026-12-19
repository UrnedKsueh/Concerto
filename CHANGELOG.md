# Changelog

All notable changes to Concerto are recorded here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses [Semantic Versioning](https://semver.org/).

## [Unreleased]

## [1.5] - 2026-12-18

### Added
- A visual **Equalizer**. The window now has a graph of the curve with a draggable dot for each of the four bands. Drag a dot sideways for frequency and up or down for gain, double tap it to set its gain back to zero, and tap a dot to bring up its knobs. The sound going in is drawn faintly behind the curve.
- A live **Analyzer** effect with a Spectrum tab (log or linear scale, smoothing, tilt, a peak hold line, a freeze switch and a readout when you touch the graph) and a Scope tab for the waveform.
- The Export window now also lets you choose the **sample rate** (44.1 or 48 kHz, converted with a high quality filter), **normalize** the level so the loudest peak sits at -1 dB, and switch **dither** on or off for 16-bit files.
- Exporting shows a **progress bar with a Cancel button**. Cancelling removes the half written file. When an export finishes you can **Share** the files, or **Open** the file or the folder.
- A **What's new** page. It opens once after an update, and it waits until nothing else is on screen, so it never covers the Quick setup, the tour or the crash recovery prompts. New installs do not see it. It is also under Help, What's new.
- A **Help** section on phones, in the floating menu, with What's new, Check for update, Quick setup, Take the tour, About and Performance report. Before this, Help was only on tablets.
- On phones, Concerto now opens on a **Projects page** instead of straight into an empty project. It has a New project card, an Open other card, your recent projects as a grid or list, and a search box. The project you have open shows first as "Open now", so it is easy to go back to. Press Back in the editor, or choose File, Projects, to return to this page. Back from the Projects page leaves the app.
- An effects button on each track header on phones, beside the track name, so the track's effect chain opens with one tap like it does on tablets. It turns purple while the track has effects switched on.
- A new Export window. Choose to mix down to one file, export **each track as its own file** (stems, all the same length, named after the tracks, saved in a folder you pick), or export **the selection only**. Stems include track effects, volume and pan, and skip muted tracks unless you tick Include muted tracks.
- The chosen bit depth is now drawn clearly filled in the Export window, and starts on the format that suits your tracks.
- Four new live effects, in the Add effect menu of every track and the master. **Equalizer** has a low shelf, two bells and a high shelf. **Filter** is a high-pass and a low-pass in one, with resonance and an optional steeper slope. **Noise Gate** has threshold, floor, attack, hold and release, with a short lookahead and a level graph. **Delay** has time, feedback, tone, mix and ping-pong.
- Frequency knobs move evenly per octave, so low and high frequencies are equally easy to set. The arrows next to a frequency box step by a semitone.
- Unit tests for the new live effects, including saving and loading them in a project.

### Changed
- The build workflow can be started by hand from the Actions tab, and it saves the debug APK before it runs the unit tests.

### Fixed
- Menus that opened beside a row, like the live effects list under Add effect, ran off the bottom of a short landscape screen and could not be scrolled. They now slide up to fit, and scroll when they are still taller than the screen. Dropdowns under a button do the same.
- The keypad generator unit test expected the wrong digits for the word "concerto", so builds showed one failing test. The generator itself was already correct.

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
