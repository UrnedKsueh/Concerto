<p align="center">
  <img src="docs/images/logo.jpg" alt="Concerto logo" width="120">
</p>

<h1 align="center">Concerto</h1>

<p align="center">
  A multitrack audio editor for Android. Record, cut, arrange, process and export sound on your phone or tablet.
</p>

<p align="center">
  <a href="https://github.com/UrnedKsueh/Concerto/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/UrnedKsueh/Concerto?style=flat-square"></a>
  <a href="https://github.com/UrnedKsueh/Concerto/actions/workflows/build.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/UrnedKsueh/Concerto/build.yml?style=flat-square"></a>
  <img alt="Android 7.0+" src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-Apache%202.0-blue?style=flat-square"></a>
  <a href="https://ko-fi.com/urnedksueh"><img alt="Ko-fi" src="https://img.shields.io/badge/Ko--fi-support-FF5E5B?style=flat-square&logo=kofi&logoColor=white"></a>
</p>

Concerto is a touch-first audio editor that scales from a portrait phone to a landscape tablet. It is free, has no ads, needs no account, and does not ask for the internet permission, so your audio stays on your device.

It is written in Kotlin with Android Views and Canvas, with a little C++ for audio processing, and has **no third-party libraries**, so it builds offline and the whole code base is easy to read.

> [!WARNING]
> Concerto is an early release by one developer. Expect rough edges, and please report what you find on the [issue tracker](https://github.com/UrnedKsueh/Concerto/issues).

<table align="center">
  <tr>
    <td align="center"><img src="docs/images/phone-timeline.jpg" width="170"><br><sub>Timeline</sub></td>
    <td align="center"><img src="docs/images/phone-menu.jpg" width="170"><br><sub>Menu</sub></td>
    <td align="center"><img src="docs/images/phone-add-track.jpg" width="170"><br><sub>Add track</sub></td>
    <td align="center"><img src="docs/images/phone-browser.jpg" width="170"><br><sub>Browser</sub></td>
  </tr>
</table>

<table align="center">
  <tr>
    <td align="center"><img src="docs/images/tablet-home.jpg" width="380"><br><sub>Home on a tablet</sub></td>
    <td align="center"><img src="docs/images/tablet-project.jpg" width="380"><br><sub>Project on a tablet</sub></td>
  </tr>
</table>

## Install

1. Open the [latest release](https://github.com/UrnedKsueh/Concerto/releases/latest) on your phone and download the `.apk`.
2. Open the file. The first time, Android asks you to allow installs from your browser or file manager. Allow it, and you can switch it off again afterwards.
3. Open Concerto. There is nothing to sign in to.

To update, install the newer APK over the old one. Your projects are separate files, so they stay where you saved them.

> [!TIP]
> Only download Concerto from this repository's releases page. A copy from anywhere else could have been changed. Releases are signed with the same key each time, and the checksum is in the release notes.

## What it does

- **Multitrack timeline** with waveforms, pinch zoom, range selection, snapping, loop region and a master level meter.
- **Editing**: cut, copy, paste, split, join, trim, silence, fades, group clips, labels and 50 steps of undo and redo.
- **Mono and stereo tracks** with volume, pan, mute, solo, colour, sample format and sample rate.
- **30+ effects**: compressor, limiter, EQ, filters, reverb, delay, noise reduction, pitch and tempo tools, and more.
- **Live effects**: non-destructive chains per track and on the master, with presets, level graphs, a draggable Equalizer and a live spectrum Analyzer.
- **Generators**: a built-in [Step Sequencer](docs/GENERATORS.md) with drums and your own sounds, plus tones, noise, sweeps and clicks.
- **Analysis**: spectrogram, RMS measurement, tempo estimate and automatic sound marking.
- **Projects**: one `.cnp` file per project, with autosave and crash recovery.
- **Export**: WAV at 16-bit, 24-bit or 32-bit float, with track tags. Export one mix, one file per track (stems), or just the selection, at 44.1 or 48 kHz, with optional normalizing and dither.
- **Plugins**: add your own effects and generators as ordinary Android apps. See [PLUGINS.md](PLUGINS.md).
- **Workspaces**: Simple, Full and Studio layouts, or make your own.

The full list is in [docs/FEATURES.md](docs/FEATURES.md).

## Quick start

1. Tap **Import audio** or **Record** to put sound on the timeline.
2. Tap a clip to select it, or long-press a track and drag to select a time range.
3. Use the **Effect** menu, the toolbar or a track's **Effects** button to process it.
4. Choose **File > Save** for a `.cnp` project, or **File > Export WAV** to render the mix.

Want to make sound from scratch? Open **Generate > Step Sequencer**, write a pattern, then tap **Send** to drop it on a new track at the playhead.

## FAQ

**Does Concerto collect my data or need an account?**
No. It has no accounts and does not request the internet permission. The only permission it asks for is the microphone, and only when you record. While a recording runs it shows a notification, which is what lets Android keep recording with the screen off. On Android 13 and newer it asks once for permission to show that notification. (On Android 9 and older it can also ask for storage, to save exports to your Music folder.)

**Where are my projects and exports?**
Projects are saved wherever you choose in Android's file picker. Exported WAV files go where you pick too, and stems go into a folder you pick. The Step Sequencer only writes to `Music/Concerto Step Sequencer` when you tap Save WAV. **Send** does not leave any files behind.

**Why does Android warn me when I install the APK?**
Android does that for any app that does not come from a store. Check that you downloaded it from this repository's releases.

**Which Android versions work?**
Android 7.0 and newer.

**Can I add my own effects?**
Yes. Plugins are normal Android apps. The guide is in [PLUGINS.md](PLUGINS.md), and `plugins/PluginTemplate` is a starting point.

**Is there cloud sync?**
Not in Concerto. Projects are plain files, so any sync app can handle them.

## Build it yourself

You only need this if you want to change the code.

**You need:** JDK 17, the Android SDK (platform 35), the Android NDK and CMake. Android Studio or Android Code Studio can open the folder directly.

```sh
git clone https://github.com/UrnedKsueh/Concerto.git
cd Concerto
./gradlew :app:assembleDebug      # debug APK
./gradlew :app:testDebugUnitTest  # unit tests
```

The APK lands in `app/build/outputs/apk/debug/`. A debug build is signed with a throwaway key, so it will not install over a release build. Uninstall one before installing the other.

**If the build fails**

- Odd `Unresolved reference` errors: delete the `build/` folders and `.gradle/`, then build again.
- Killed on a low-memory machine: lower `org.gradle.jvmargs -Xmx` in `gradle.properties`.
- Wrong Java: Gradle must use JDK 17.
- Still stuck? Open an [issue](https://github.com/UrnedKsueh/Concerto/issues) with the error text.

A map of the source is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Release steps for maintainers are in [RELEASING.md](RELEASING.md).

## Known limitations

- Audio runs at 44.1 kHz or 48 kHz (set in Preferences), through Android's `AudioTrack` and `AudioRecord`. Other audio hosts are not available.
- Band tools work on the whole selected range as a single band. Free-form spectral shapes are not supported.
- The interface is in English only.
- Updates are manual: **Help > Check for update** opens the releases page.

## Roadmap

- Bring back the built-in Piano Roll, which is switched off for now.

## Contributing

Bug reports, ideas and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first. To report a security problem, see [SECURITY.md](SECURITY.md).

## Support

If Concerto is useful to you, a tip keeps it going. It is optional and unlocks nothing.

- [Support me on Ko-fi](https://ko-fi.com/urnedksueh)
- [Buy me a coffee](https://buymeacoffee.com/UrnedKsueh)

The same links are in **Help > About** in the app.

## Disclaimer

Concerto is an independent project, provided as is, without warranty. It is not affiliated with or endorsed by Google, Ko-fi, Buy Me a Coffee or any other company named in this repository. All names and brands belong to their owners. You are responsible for the audio you record and edit, including any rights in it.

## Credits and license

Concerto is released under the [Apache License 2.0](LICENSE). Third-party notices, the techniques it implements from public descriptions, and the originality review are in [NOTICE.md](NOTICE.md) and [docs/ORIGINALITY.md](docs/ORIGINALITY.md).

Made by [UrnedKsueh](https://github.com/UrnedKsueh).
