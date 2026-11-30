package io.github.cyberowl7.nagare.ui.components

import android.view.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import io.github.cyberowl7.nagare.R

/**
 * Material's AlertDialog, but its window slides up from the bottom and back down (like every card in Nagare) instead
 * of the platform's zoom and fade from the centre.
 */
@Composable
fun SlideAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            SlideDialogWindow()
            confirmButton()
        },
        modifier = modifier,
        dismissButton = dismissButton,
        title = title,
        text = text,
    )
}

/** Sets the window of the dialog this is composed in to slide. */
@Composable
private fun SlideDialogWindow() = DialogWindowEffect { setWindowAnimations(R.style.NagareDialogAnimation) }

/**
 * Runs [setUp] once on the window of the dialog this is composed in. Composition comes before the window's first
 * frame, so window animations set here apply to its opening too.
 */
@Composable
internal fun DialogWindowEffect(setUp: Window.() -> Unit) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    DisposableEffect(window) {
        window?.setUp()
        onDispose {}
    }
}
