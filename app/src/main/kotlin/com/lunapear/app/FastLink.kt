package com.lunapear.app

/** State shared between [FastLinkService] and the screen. Main thread only. */
object FastLink {
    enum class State { OFF, CONNECTING, ACTIVE, REFUSED, BLUETOOTH_OFF }

    var state = State.OFF
        private set

    /** The controller's Bluetooth services, one per line, from the last connection. */
    var services: List<String> = emptyList()

    var listener: (() -> Unit)? = null

    fun update(newState: State) {
        state = newState
        listener?.invoke()
    }
}
