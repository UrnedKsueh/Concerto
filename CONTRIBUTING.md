# Contributing to Concerto

Thank you for your interest in Concerto. Bug reports, ideas, documentation fixes and pull requests are all welcome.

## Reporting a bug

Open an [issue](https://github.com/UrnedKsueh/Concerto/issues/new/choose) and include:

- What you did, what you expected, and what happened instead.
- Your device model, Android version and Concerto version (Help > About).
- Whether it happens on a phone layout or a tablet and landscape layout.
- A short sample file or steps to reproduce, if you can.

Please do not report security problems in public issues. See [SECURITY.md](SECURITY.md).

## Suggesting a feature

Open an issue describing the problem you want to solve before writing code. Concerto aims to stay small, dependency-free and touch-friendly, so a feature should fit that.

## Development setup

1. Install JDK 17 and the Android SDK (platform 35), or use Android Studio.
2. Clone the repository and run `./gradlew :app:assembleDebug`.
3. Run the tests with `./gradlew :app:testDebugUnitTest`.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for where things live.

## Pull requests

- Keep changes focused. One topic per pull request.
- Follow the existing style: plain Kotlin, Android Views and Canvas, official Kotlin code style, and **no new third-party libraries** in the app.
- Add or update unit tests when you change generators, file formats, time formats or other pure logic.
- Use Concerto's own wording for new interface text. Do not copy names, icons, text or code from other applications.
- Update `README.md`, `docs/` and `CHANGELOG.md` when behaviour changes.
- Make sure the build and tests pass.

## Licence

By contributing you agree that your contribution is licensed under the [Apache License 2.0](LICENSE), the same as the project.
