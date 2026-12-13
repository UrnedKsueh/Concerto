# Built-in generators

Concerto includes a Step Sequencer that makes audio from nothing. The Piano Roll described below is switched off in this release.

 Open them from **Generate**. They also show in **Find plugins** as *Built in*. Tap **Send** in either one to put the result on a new track at the playhead, or close it to leave without sending. Send passes the audio to Concerto privately and writes no file to your Music folder. Both use the same plugin contract as separate plugin apps (see [PLUGINS.md](../PLUGINS.md)), so you can switch either off in **Manage plugins**.

## Piano Roll (switched off for now)

A note editor with its own wavetable synth. It opens as a panel docked to the right edge, so the timeline stays in view.

- **Notes:** tap to add, press and hold then drag to set the length, drag to move, drag the right end to resize. Snap 1/4 to 1/32, tempo 30 to 300, 1 to 32 bars in 4/4, loop, undo and redo.
- **Keys:** hold a key on the left to play it. Notes you press or move in the roll sound while your finger is down.
- **Synth:** two wavetable oscillators with 9 built-in tables, warp modes, unison up to 7 voices, a sub oscillator and noise, five filter types, two envelopes, two LFOs and a 6-slot modulation matrix.
- **Effects:** chorus, tempo-synced ping pong delay and reverb. Tails are included in the audio sent to Concerto.
- **Sounds:** 14 presets, and your work is saved automatically.
- **Export:** Save WAV puts a file in `Music/Concerto Piano Roll`, and Save MIDI keeps the notes so another synth can play them.

## Step Sequencer (0.4)

A channel rack with a note grid, in a floating window.

- **Channels:** each has a mute light, volume and pan knobs and a name. Tap a name to hear the channel, hold it to rename, clear or delete it.
- **Grid:** tap to place a note, drag to move it (also into another channel), drag its right end to resize. Patterns run up to 64 bars. Snap 1/4 to 1/32, tempo 30 to 300.
- **Sounds:** four built-in synthesized drum sounds, plus your own audio (wav, mp3, ogg, flac or m4a) from folders you add. The first 20 seconds of each file are used.
- **Export:** Save WAV puts a file in `Music/Concerto Step Sequencer`, or share it.

Both keep their state between sessions and use no third-party libraries. Their source is in `app/src/main/java/com/concerto/app/pianoroll` and `.../stepseq`.
