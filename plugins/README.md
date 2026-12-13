# Concerto plugins

The folder here is a separate Android project that builds into its own APK. Concerto itself does not build them (its `settings.gradle` only includes `:app`), so open a plugin folder as its own project in Android Studio or Android Code Studio.

The Piano Roll and the Step Sequencer used to live here. Their code is now part of Concerto. The Step Sequencer is in the Generate menu, and the Piano Roll is switched off for now.

- `PluginTemplate` is an effect that makes the selected clip half as loud (bottom of the Effect menu). Copy it to start a new plugin.

Install a plugin APK, or in Concerto use Effect, Manage plugins, Import plugin. The rules plugins follow are in `../PLUGINS.md`.
