package io.github.cyberowl7.nagare.player

import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.cyberowl7.nagare.R
import io.github.cyberowl7.nagare.core.data.AppSettings
import io.github.cyberowl7.nagare.core.data.BackgroundPlay

/**
 * The player's media session (Media3): what the media notification, the lock screen, Bluetooth buttons and Android's
 * media controls show and do. Its buttons follow Settings → Player → Notification: seek back and forward (by the seek
 * step), next episode, close. The notification itself comes from [PlaybackService] while it's wanted.
 */
@OptIn(UnstableApi::class)
class PlayerSession(
    private val context: Context,
    player: Player,
    private val onNext: () -> Unit,
    private val onClose: () -> Unit,
) {
    private var settings: AppSettings? = null
    private var hasNext = false

    val session: MediaSession = MediaSession.Builder(context, player)
        .setId("nagare-player")
        .setSessionActivity(
            PendingIntent.getActivity(
                context, 0,
                // singleTask: brings the open player back (an intent without a request plays nothing new).
                Intent(context, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setCallback(Callback())
        .build()

    /** Applies [s] and whether a next episode exists; shows or hides the notification. */
    fun update(s: AppSettings, hasNextEpisode: Boolean) {
        val before = settings
        if (before == s && hasNext == hasNextEpisode) return
        settings = s
        hasNext = hasNextEpisode
        session.setMediaButtonPreferences(buttons(s))
        // Background sound needs the notification: Android keeps a player running only in the foreground.
        if (s.notification.enabled || s.backgroundPlay == BackgroundPlay.AUDIO) PlaybackService.attach(context, session)
        else PlaybackService.detach(context, session)
    }

    fun release() {
        PlaybackService.detach(context, session)
        session.release()
    }

    private fun buttons(s: AppSettings): List<CommandButton> {
        val n = s.notification
        val step = s.seekStepSeconds
        return buildList {
            if (n.seekButtons) {
                add(
                    CommandButton.Builder(backIcon(step)).setPlayerCommand(Player.COMMAND_SEEK_BACK)
                        .setDisplayName("Back $step seconds").setSlots(CommandButton.SLOT_BACK).build(),
                )
                add(
                    CommandButton.Builder(forwardIcon(step)).setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
                        .setDisplayName("Forward $step seconds").setSlots(CommandButton.SLOT_FORWARD).build(),
                )
            }
            if (n.nextButton && hasNext) {
                add(
                    CommandButton.Builder(CommandButton.ICON_NEXT).setSessionCommand(NEXT).setDisplayName("Next episode")
                        .setSlots(if (n.seekButtons) CommandButton.SLOT_OVERFLOW else CommandButton.SLOT_FORWARD).build(),
                )
            }
            if (n.stopButton) {
                add(
                    CommandButton.Builder(CommandButton.ICON_STOP).setSessionCommand(CLOSE).setDisplayName("Close the player")
                        .setSlots(CommandButton.SLOT_OVERFLOW).build(),
                )
            }
        }
    }

    private inner class Callback : MediaSession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            val s = settings ?: AppSettings()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(NEXT).add(CLOSE).build())
                .setAvailablePlayerCommands(PLAYER_COMMANDS)
                .setMediaButtonPreferences(buttons(s))
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                NEXT.customAction -> onNext()
                CLOSE.customAction -> onClose()
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    companion object {
        private val NEXT = SessionCommand("io.github.cyberowl7.nagare.NEXT_EPISODE", Bundle.EMPTY)
        private val CLOSE = SessionCommand("io.github.cyberowl7.nagare.CLOSE_PLAYER", Bundle.EMPTY)

        /** One episode at a time: no previous/next track buttons (next episode is a button of its own). */
        private val PLAYER_COMMANDS = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
            .removeAll(
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            )
            .build()

        private fun backIcon(step: Int) = when (step) {
            5 -> CommandButton.ICON_SKIP_BACK_5
            10 -> CommandButton.ICON_SKIP_BACK_10
            15 -> CommandButton.ICON_SKIP_BACK_15
            30 -> CommandButton.ICON_SKIP_BACK_30
            else -> CommandButton.ICON_SKIP_BACK
        }

        private fun forwardIcon(step: Int) = when (step) {
            5 -> CommandButton.ICON_SKIP_FORWARD_5
            10 -> CommandButton.ICON_SKIP_FORWARD_10
            15 -> CommandButton.ICON_SKIP_FORWARD_15
            30 -> CommandButton.ICON_SKIP_FORWARD_30
            else -> CommandButton.ICON_SKIP_FORWARD
        }

        /** "Show · Episode 3" as the notification's title and line below it, with the show's picture if wanted. */
        fun metadata(title: String, art: ShowArt, withArtwork: Boolean): MediaMetadata {
            val show = title.substringBeforeLast(" · ")
            val episode = title.substringAfterLast(" · ", "").takeIf { it.isNotBlank() && it != title }
            return MediaMetadata.Builder()
                .setTitle(show)
                .setDisplayTitle(show)
                .setArtist(episode)
                .apply { if (withArtwork) (art.backdropUrl ?: art.coverUrl)?.let { setArtworkUri(it.toUri()) } }
                .build()
        }
    }
}

/** The picture-in-picture window's own buttons: back, play/pause and forward by the seek step. */
object PipControls {
    const val ACTION = "io.github.cyberowl7.nagare.PIP_CONTROL"
    const val EXTRA = "control"
    const val REWIND = 1
    const val TOGGLE = 2
    const val FORWARD = 3

    fun actions(context: Context, playing: Boolean, stepSeconds: Int): List<RemoteAction> = listOf(
        action(context, REWIND, R.drawable.ic_pip_rewind, "Back $stepSeconds seconds"),
        if (playing) action(context, TOGGLE, R.drawable.ic_pip_pause, "Pause") else action(context, TOGGLE, R.drawable.ic_pip_play, "Play"),
        action(context, FORWARD, R.drawable.ic_pip_forward, "Forward $stepSeconds seconds"),
    )

    private fun action(context: Context, control: Int, icon: Int, label: String): RemoteAction {
        val intent = Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA, control)
        val pending = PendingIntent.getBroadcast(context, control, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return RemoteAction(Icon.createWithResource(context, icon), label, label, pending)
    }
}
