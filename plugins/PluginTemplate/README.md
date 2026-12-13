# Concerto Plugin Template

A small working effect plugin to copy when making a new Concerto plugin. It makes the selected clip half as loud.

1. Copy this folder and rename it (and `rootProject.name` in `settings.gradle`).
2. Change `namespace` and `applicationId` in `app/build.gradle`, and the package folder `com/concerto/plugintemplate`.
3. In `AndroidManifest.xml` set the label (the name shown in Concerto's menu) and the type: `effect` or `generator`.
4. Replace `process()` and the little window in `PluginActivity.kt`.
5. Build it, install the APK, then in Concerto pick it from the Effect menu (effect) or the Generate menu (generator). The rules are in `PLUGINS.md` one folder up.

Status: build the template yourself before relying on it; it has not been published as a prebuilt APK.
