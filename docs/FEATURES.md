# Concerto feature reference

This is the complete list of what Concerto does. For a short overview see the [README](../README.md).

## Layouts

- **Tablet and landscape layout** (windows 640 dp wide or more): menu bar, Home and Project tabs, an icon toolbar, a master strip beside the timeline, wide track headers, a ruler and a status bar.
- **Phone layout**: title and clock, compact track headers and a rounded bottom bar. A floating menu opens the File, Edit, Effects, View and Grid lists in place. The app opens on a Projects page with your recent projects, and Back from the editor returns to it.
- Concerto starts full screen. **View > Full screen** turns this off.
- **Workspaces**: Simple, Full and Studio, plus custom workspaces. Each remembers its own toolbar. Studio adds a tempo box, time signature menu, and a ruler that counts bars and beats.
- **Themes**: Light and Dark, an accent colour, a high-contrast option and a choice of interface font.

## Timeline and selection

- Waveforms, pinch zoom, fling scrolling, a draggable playhead and a snap grid (seconds, beats or bars).
- Range selection by long-press and drag, with grips to adjust. Edges scroll the timeline.
- Select menu: All audio, selected track, selected clip, regions around the playhead, and move to the nearest zero crossing.
- Loop region: set from the selection, toggle, clear, or set in and out points.
- Drag a clip to move it in time or to another track. Drag below the last track to create a new track.
- Drag an audio file from the browser onto the timeline to place it.
- Clip handles trim; split, join, duplicate and group clips.
- Label tracks with labels you can add, rename, export, or generate at regular intervals or from detected sounds.
- Time formats for the clock and selection boxes: seconds, hh:mm:ss variants, samples, film and video frame rates, CD frames, and bar:beat.

## Tracks

- Mono, stereo and label tracks.
- Per-track volume, pan (balance for stereo clips), mute, solo and colour.
- Track menu: rename, duplicate, delete, move, visualization (waveform, spectrogram, multi-view, half-wave), vertical rulers with linear or logarithmic scales, meters and monitoring, make stereo, sample format (16-bit, 24-bit, 32-bit float), sample rate and resample.

## Recording

- Record to the selected track or a new track, with a lead-in countdown, input monitoring with the track's live effects, a microphone level meter, adjustable input gain and latency compensation. Recordings are captured as 32-bit float where the phone allows it. Choose the input type (Raw, Voice or Standard), pick a channel on a multichannel USB interface, and let Measure latency set the compensation for you. Recording carries on with the screen off, with a notification showing.
- A live preview clip grows on the timeline while recording.
- Choose playback and recording devices (speakers, headphones, Bluetooth, USB) from the Audio setup menu.
- With the metronome on, recording also plays the existing tracks. Use headphones.

## Editing and effects

All effects work on the selected range, the selected clip, or all audio when nothing is selected, and each is a single undo step. Repeat last effect repeats it with the same settings.

| Group | Effects |
|---|---|
| Volume and compression | Amplify, Compressor, Limiter, Match loudness, Normalize, Remove DC offset |
| Fading | Fade in, Fade out, Shaped fade, Blend clips, Blend tracks, Tail fade |
| Pitch and tempo | Change pitch, Deep stretch, Tempo and pitch glide |
| EQ and filters | Bass and Treble, Tone curve EQ, Band EQ, High-pass, Low-pass, Notch, Shelf |
| Noise removal and repair | Pop remover, Noise reduction, Repair, Peak rebuild, Noise gate |
| Delay and reverb | Reverb, Delay |
| Distortion and modulation | Vocoder, Tremolo |
| Special | Invert, Reverse, Shorten silences |
| Band tools | Amplify or delete a frequency band |
| Older tools | Hard limiter |

Clip and track operations also include pitch and speed rendering, tempo follow, and clipping and RMS overlays.

## Live effects

Each track and the master have a non-destructive effect chain: Bass and Treble, Compressor, Limiter, Reverb, Equalizer (four bands, with a graph you can drag), Filter (high-pass and low-pass), Noise Gate, Delay (with feedback, tone and ping-pong) and Analyzer (live spectrum and waveform). The chain runs before volume and pan, is used by playback and export, is saved with the project, and takes part in undo. Windows float over the editor, can be dragged and scaled, and have knobs, number boxes, per-effect presets and live level graphs.

## Generators

Sweep, Keypad tones, Noise, Silence, Tone, Plucked string, Click pattern and Layered drum. They share one window with presets, sliders, a preview of up to 15 seconds, and Apply, which adds the sound as a clip at the playhead.

## Analysis

- Spectrogram with selectable scale, colour scheme, window, range and gain.
- Measure RMS, tempo estimate, and mark sounds.
- Optional tempo detection when the first audio is added.

## Projects and files

- Projects save as one `.cnp` file (a zip containing `project.json` and 16-bit audio). The file type can be opened from a file manager.
- Autosave when the app goes to the background; on the next launch Concerto offers to restore the session.
- Import MP3, WAV, M4A, OGG and FLAC using Android's own decoders.
- Every effect in the Effect menu opens a window with knobs, chips for choices and a Reset button. EQ and filters, dynamics, fades, delay, reverb and tremolo also draw a picture of what they will do, which follows the knobs. Amplify, Match loudness, Pitch and Deep stretch show the amount as a big number.
- Export WAV as 16-bit, 24-bit or 32-bit float. Title, artist, album and other tags are written to a `LIST INFO` chunk.
- Export one mixed file, one file per track (stems, all the same length, named after the tracks and saved in a folder you pick), or just the selected range. Stems include each track's effects, volume and pan, and leave out the master effects. Choose 44.1 or 48 kHz, normalize to -1 dB and switch dither on or off. A progress bar with Cancel shows while it writes, and Share and Open buttons appear when it finishes.
- Share audio through the system share sheet.
- Track tags editor with templates and defaults for new projects.
- Sample data export and import as text.

## Preferences

General, Appearance, Audio settings, Audio editing, Playback and recording, Spectral display, Music, Export and Plugins pages. Highlights: engine sample rate (44.1 or 48 kHz), buffer length, dither, playback quality, delete and paste behaviour, crossfade length, skip distances, toolbar layout per workspace, and Reset preferences.

## Plugins

Concerto can use plugin apps for generators and effects. Install, trust and manage them from **Find plugins** and **Manage plugins**. The plugin contract is described in [PLUGINS.md](../PLUGINS.md).
- Performance report (Help menu): start it, play a project for 30 seconds, then open it again to see frame times, audio load and dropouts. The result can be copied.
- Startup animation: a short animated logo on launch. Tap to skip, or turn it off in View > Startup animation.
- Generators: the built-in Step Sequencer is described in [GENERATORS.md](GENERATORS.md).
