package com.ricmakepeace.courier.data

/** The time, as a seam so tests can control it. Production code uses [SYSTEM]. */
fun interface Clock {
    fun nowMillis(): Long

    companion object {
        val SYSTEM = Clock(System::currentTimeMillis)
    }
}
