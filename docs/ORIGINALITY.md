# Originality and provenance

This file records how Concerto's code, artwork and wording were checked before release. It is a maintainer's record, not legal advice.

## Own work

- All Kotlin source in `app/` (including the built-in Piano Roll and Step Sequencer) and `plugins/` is original. The app uses plain Android Views and Canvas with no third-party libraries.
- All icons in `app/src/main/res/drawable/ic_*.xml` were drawn from scratch with original geometry, and the launcher icon is a custom shape.
- The spectrogram colour schemes (Ember, Rainbow, Grayscale, Inverse grayscale) are original gradients.
- Interface text, feature names and effect names are Concerto's own. Distinctive names that matched other editors were renamed, for example Match loudness, Shaped fade, Blend clips, Tail fade, Deep stretch, Tempo and pitch glide, Tone curve EQ, Band EQ, Pop remover, Peak rebuild, Shorten silences, Hard limiter, Band tools, Manage plugins, Track tags, Quick setup and Find plugins. Internal identifiers, files and icons were renamed to match.
- Workspaces are named Simple, Full and Studio.

## Public algorithms

These are published techniques, implemented from their descriptions, with no code copied: Karplus-Strong plucked strings, a Freeverb-style reverb topology, Paul Kellet's pink-noise filter, radix-2 FFT, the standard dual-tone keypad frequency pairs, the published biquad filter formulas (bell, shelf, low-pass and high-pass) from the Audio EQ Cookbook, a feedback delay line with a one-pole low-pass in the loop, and a lookahead noise gate with hold and hysteresis, a windowed Fourier transform for the spectrum, a normalized cross-correlation to find clicks for the latency measurement, and the textbook compressor transfer curve and Butterworth filter sections for the pictures in the effect windows. The live Equalizer graph, Analyzer, Filter, Delay and Noise Gate were written from these descriptions alone. No code from other editors or plugins was read or copied.

## Third-party files in the repository

- `gradlew`, `gradlew.bat` and `gradle/wrapper/gradle-wrapper.jar` are from Gradle (Apache License 2.0). Keep their headers.
- Build and test only: JUnit 4.13.2 (Eclipse Public License 1.0) and `org.json` (JSON License). Neither is shipped in the app.
- Android's default system fonts are used through the system and are not bundled.

## Name

The project was renamed from Harmony to Concerto before its first public release. "Concerto" is a common word and is used by other software, so the trademark and app-store search below is required before publishing under this name.

## Before each release

- Search trademark databases and app stores for the name "Concerto" in the audio and software classes.
- Confirm that no new asset, icon, sound or code was added without a licence.
- Re-check `app/build.gradle` for new dependencies and update `NOTICE.md`.
