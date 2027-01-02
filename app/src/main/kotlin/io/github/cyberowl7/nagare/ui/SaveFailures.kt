package io.github.cyberowl7.nagare.ui

import android.database.SQLException
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.IOException
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Handles a change that couldn't be written, as when the phone's storage is full: the user is told ([NagareApp] shows
 * [failures]) and Nagare stays open, where the exception used to close it. Anything but a failed write is a bug, and
 * still crashes, so that it's reported.
 */
object SaveFailures : AbstractCoroutineContextElement(CoroutineExceptionHandler), CoroutineExceptionHandler {
    private val _failures = MutableSharedFlow<Throwable>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val failures: SharedFlow<Throwable> = _failures.asSharedFlow()

    override fun handleException(context: CoroutineContext, exception: Throwable) {
        if (exception !is IOException && exception !is SQLException) {
            val thread = Thread.currentThread()
            thread.uncaughtExceptionHandler?.uncaughtException(thread, exception)
            return
        }
        Log.e("Nagare", "Couldn't save a change", exception)
        _failures.tryEmit(exception)
    }
}

/** Launches [block], which writes something the user changed; see [SaveFailures]. */
fun CoroutineScope.launchSaving(block: suspend CoroutineScope.() -> Unit): Job = launch(SaveFailures, block = block)

/** [launchSaving] for as long as this view model lives. */
fun ViewModel.saving(block: suspend CoroutineScope.() -> Unit): Job = viewModelScope.launchSaving(block)
