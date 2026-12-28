package com.concerto.app

object NativeFft {
    val ready: Boolean = try {
        System.loadLibrary("concertodsp")
        true
    } catch (e: Throwable) {
        false
    }

    external fun run(re: FloatArray, im: FloatArray, cos: FloatArray, sin: FloatArray, rev: IntArray)
}
