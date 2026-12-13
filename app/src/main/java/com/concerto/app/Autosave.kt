package com.concerto.app

import java.io.File

class Autosave(private val dir: File) {
    private val file = File(dir, "autosave.cnp")
    private val lock = Any()
    private var generation = 0
    private var running = false

    fun exists(): Boolean = file.exists()

    fun store(data: SavedProject) {
        var gen = 0
        synchronized(lock) {
            if (running) return
            running = true
            gen = generation
        }
        Thread {
            val tmp = File(dir, "autosave.tmp")
            try {
                tmp.outputStream().use { ProjectFile.write(data, it) }
                synchronized(lock) {
                    if (gen == generation) {
                        file.delete()
                        tmp.renameTo(file)
                    } else {
                        tmp.delete()
                    }
                }
            } catch (e: Throwable) {
                tmp.delete()
            }
            synchronized(lock) { running = false }
        }.start()
    }

    fun clear() {
        synchronized(lock) {
            generation++
            file.delete()
        }
    }

    fun load(): LoadedProject? = try {
        file.inputStream().use { ProjectFile.read(it) }
    } catch (e: Throwable) {
        null
    }
}
