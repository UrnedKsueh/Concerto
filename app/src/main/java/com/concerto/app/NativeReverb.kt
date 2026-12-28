package com.concerto.app

object NativeReverb {
    external fun create(sizes: IntArray, preDelaySize: Int): Long

    external fun clear(handle: Long)

    external fun destroy(handle: Long)

    external fun process(
        handle: Long, buf: FloatArray, frames: Int, fb: Float, damp: Float, w1: Float, w2: Float, delay: Int,
        wetG: Float, dryG: Float, useLp: Boolean, useHp: Boolean, lpA: Float, hpA: Float
    )
}
