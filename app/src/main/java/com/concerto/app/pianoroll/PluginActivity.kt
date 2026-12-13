package com.concerto.app.pianoroll

/** The same piano roll, opened by Concerto as a panel docked to the right edge that slides in beside Concerto's timeline. */
class PluginActivity : MainActivity() {
    override val floating: Boolean get() = true
}
