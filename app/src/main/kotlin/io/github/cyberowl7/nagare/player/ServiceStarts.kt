package io.github.cyberowl7.nagare.player

/**
 * [StreamingService]'s start and stop bookkeeping. A `startForegroundService()` whose `onStartCommand` hasn't run yet
 * must not be followed by a stop: Android then kills the app ("did not then call startForeground"), even when the
 * service is in the foreground already. So starts are counted until they arrive, and a stop asked for meanwhile waits
 * for them; the service then stops itself.
 */
internal class ServiceStarts {
    private var pending = 0
    private var stopWanted = false

    /** Starts sent that haven't arrived yet. */
    val pendingStarts: Int @Synchronized get() = pending

    /**
     * A start is about to be sent: counted, and it overrides a stop still waiting for an earlier one. Returns what to
     * hand [startFailed] if sending it throws.
     */
    @Synchronized
    fun beforeStart(): Boolean {
        val stopWas = stopWanted
        stopWanted = false
        pending++
        return stopWas
    }

    /** Sending the start threw: it won't arrive, and a stop it overrode stands again. */
    @Synchronized
    fun startFailed(stopWas: Boolean) {
        pending = (pending - 1).coerceAtLeast(0)
        stopWanted = stopWas
    }

    /**
     * A start reached the service ([counted] if it came through [beforeStart]; the notification's Stop action doesn't).
     * An [external] open takes the service over, so a stop for the stream before it no longer counts. True when the
     * service should stop at once: a stop was asked for while this start was on its way.
     */
    @Synchronized
    fun arrived(counted: Boolean, external: Boolean): Boolean {
        if (counted) pending = (pending - 1).coerceAtLeast(0)
        if (pending == 0 && external) stopWanted = false
        return (stopWanted && pending == 0).also { if (it) stopWanted = false }
    }

    /** A stop: true if the service can be stopped now; otherwise it stops itself once the pending starts arrive. */
    @Synchronized
    fun stopRequested(): Boolean {
        if (pending == 0) return true
        stopWanted = true
        return false
    }
}
