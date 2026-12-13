# Making a plugin for Concerto

A Concerto plugin is a normal Android app (an APK). Concerto finds it, starts it, and takes the audio it sends back. The plugin does not have to be built with Concerto's code. The Step Sequencer built into Concerto is the reference generator.

## Installing a plugin
Install the APK the usual way, or in Concerto open **Effect > Manage plugins > Import plugin** (or **Preferences > Plugins > Import plugin**), pick the APK and confirm. Concerto checks that the app is a plugin before it hands it to Android's installer. The first time, Android asks you to allow Concerto to install apps.

Concerto detects installed plugins by itself. Open **Effect > Find plugins** (or **Generate > Find plugins**) to see every plugin found on the device and tap **Trust** on the ones you want to use. Only trusted plugins are used. A generator plugin shows up in the **Generate** menu once trusted. An effect plugin shows up at the bottom of the **Effect** menu. **Manage plugins** lists them and can switch them off.

## What the plugin app needs
In `AndroidManifest.xml`, an exported activity like this:

```xml
<activity android:name=".MainActivity" android:exported="true" android:label="Piano Roll">
    <intent-filter>
        <action android:name="com.concerto.action.PLUGIN" />
        <category android:name="android.intent.category.DEFAULT" />
    </intent-filter>
    <meta-data android:name="com.concerto.plugin.type" android:value="generator" />
    <meta-data android:name="com.concerto.plugin.description" android:value="Piano roll with a built-in synth" />
</activity>
```

- `com.concerto.plugin.type` is `generator` (makes audio from nothing) or `effect` (changes audio Concerto sends). The meta-data is also what lets Concerto accept the APK when importing.
- The activity label is the name shown in the menus.

## What Concerto sends (extras on the start intent)
| Extra | Type | Meaning |
|---|---|---|
| `com.concerto.extra.MODE` | String | `generator` or `effect` |
| `com.concerto.extra.BPM` | double | the project tempo |
| `com.concerto.extra.START` | double | seconds where the result will be placed (the playhead, or the start of the clip for an effect) |
| `com.concerto.extra.SAMPLE_RATE` | int | 44100 |

For an **effect** the intent data is also a `content://` URI of a WAV file with the selected clip (16-bit, mono or stereo, 44100 Hz). Concerto gives the plugin read permission for it. Read it with `contentResolver.openInputStream(intent.data)`.

Concerto starts the plugin with `startActivityForResult`, so the plugin must keep the default launch mode (or `singleTop`).

## What the plugin sends back
Finish with `RESULT_OK` and an intent whose data is a URI to an audio file Concerto can decode (WAV, MP3, M4A...), with `FLAG_GRANT_READ_URI_PERMISSION` set:

```kotlin
setResult(RESULT_OK, Intent().apply {
    data = uri
    putExtra("com.concerto.extra.NAME", "Piano roll")   // optional clip name
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
})
finish()
```

Concerto places the audio on a **new track** at the START time, so nothing already in the project is replaced. Cancel (or `RESULT_CANCELED`) changes nothing.

A simple way to make the URI on Android 10 and newer is to insert the file into MediaStore (as the Piano Roll source does) or to serve it from your own `FileProvider`.

## Floating window (optional)
A plugin can open as a window over Concerto instead of a full screen. Give the plugin activity a dialog theme (for example a style with parent `android:Theme.Material.Dialog.NoActionBar` and `android:windowBackground` set to transparent), then size the window in `onCreate` with `window.setLayout(...)`. The Piano Roll source does this in its `PluginActivity`. Concerto stays visible behind it, dimmed, and cannot be touched until the plugin closes.

## Plugins in this project
The `plugins` folder holds `PluginTemplate`, a small effect to copy for your own plugin. It builds as its own project.

Concerto's own Step Sequencer follows this same contract but ships inside the Concerto APK, so it is always available, needs no install and no Trust step, and is not exported to other apps. Its source is in `app/src/main/java/com/concerto/app/stepseq` and is a worked example of a generator.
