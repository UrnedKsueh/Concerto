# Architecture

Concerto is a single-module Android app written in Kotlin. It uses plain Android Views and Canvas, with no third-party libraries. The package is `com.concerto.app`, in `app/src/main/java/com/concerto/app/`.

## Core model and audio

| File | Purpose |
|---|---|
| `Model.kt` | Project, tracks, clips, undo history, colours, track options and the engine sample rate. |
| `Audio.kt` | Decoding, recording, the playback engine, the mixer and dithering. |
| `RtFx.kt` | Live (non-destructive) effects: bass and treble, compressor, limiter, reverb. |
| `Dsp.kt` | Offline effects used by the Effect menu. Functions return new arrays and never change their input. |
| `Effects.kt` | Small helpers: gain, scaling, fades and normalizing. |
| `Gen.kt` | Sound generators for the Generate menu. |
| `Spectro.kt` | Spectrogram computation, scales and colour tables. |
| `Spectral.kt` | Spectral editing of frequency bands. |
| `TrackOps.kt` | Track menu edits: format, rate, resample, make stereo. |
| `TimeFmt.kt` | Time formats for the clock and selection boxes. |
| `WavExport.kt` | WAV writer for 16-bit, 24-bit and 32-bit float, with `LIST INFO` tags. |
| `ProjectFile.kt` | The `.cnp` project format (a zip with `project.json` and audio). |
| `Autosave.kt` | Session autosave and recovery. |
| `AudioDevices.kt` | Playback and recording device selection. |
| `ConcertoApp.kt` | Application class. Fixes the engine sample rate before any screen is built. |

## Screens and views

| File | Purpose |
|---|---|
| `MainActivity.kt` | The activity: layouts, workspaces, the toolbar, transport, recording and the lifecycle. |
| `MainGenerate.kt`, `MainLabels.kt`, `MainClip.kt`, `MainRange.kt`, `MainFiles.kt` | The rest of the activity's commands, written as extension functions of `MainActivity`: Generate, Analyze and Help menus; labels, groups and history; clip properties and sample data; range editing; plugins, import, projects, export and recovery. |
| `TimelineView.kt` | The timeline: tracks, waveforms, ruler, selection, gestures and drawing. |
| `Home.kt` | The Home tab with recent projects. |
| `TabsBar.kt` | Home and Project tabs with the Audio setup, Share audio and Find plugins actions. |
| `Menus.kt` | Desktop dropdown menus, with automatic icon picking. |
| `SpeedDial.kt` | The phone menu. |
| `IconButton.kt` | Toolbar and bottom-bar buttons and their tap animations. |
| `ToolbarItems.kt` | The toolbar items that can be shown or hidden per workspace. |
| `WorkspaceUi.kt` | The Workspaces and New workspace windows. |
| `Browser.kt` | The file browser and audio preview. |
| `Meter.kt`, `MicLevel.kt` | Master meter, level slider and microphone level popup. |
| `AddTrackPopup.kt` | The Add track popup. |
| `Dialogs.kt`, `AppFont.kt` | Dialog theme and interface font. |

## Effects and generator windows

| File | Purpose |
|---|---|
| `FxMenu.kt` | Effect definitions, the settings window and Manage plugins. |
| `FxUi.kt` | The Live effects panel, floating effect windows, knobs, presets and graphs. |
| `GenUi.kt` | The shared Generate window and generator definitions. |
| `MetadataUi.kt` | Track tags editor and Share audio dialog. |

## Preferences and onboarding

| File | Purpose |
|---|---|
| `Prefs.kt` | Preference values, stored in one `SharedPreferences` file. |
| `PreferencesDialog.kt` | The Preferences dialog. |
| `PrefArt.kt` | The small pictures in Preferences, drawn with Canvas. |
| `QuickSetup.kt` | The first-run pages. |
| `Tour.kt` | The guided tour. |

## Plugins

| File | Purpose |
|---|---|
| `PluginHost.kt` | Finding plugin apps, sending them audio through a read-only content provider (`PluginFiles`) and installing plugin APKs. |
| `pianoroll/` | Piano Roll generator, switched off for now: notes, wavetable synth, sound editor, MIDI and WAV export. |
| `stepseq/` | Built-in Step Sequencer generator: channel rack, drum synth, sample browser, WAV export. Started through `PluginHost` like any plugin. |
| `FindPlugins.kt` | The Find plugins window. |

The plugin contract is documented in [PLUGINS.md](../PLUGINS.md).

## Design notes

- **One sample rate.** `SR` is fixed once at start-up from Preferences, so a change applies after a restart. Projects store their rate and are converted when opened at another rate. Audio is always edited as 32-bit float.
- **Live effects and offline effects** do similar maths in `RtFx.kt` and `Dsp.kt`. Merging them is possible but would need careful testing.
- **Undo** stores snapshots of clip and track state, up to 50 steps.
- **Tests** live in `app/src/test`: generator maths, WAV export, project files and time formats.
