package io.github.cyberowl7.nagare.player

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * What the player shows until the first picture (after Stremio's): the show's fan art or banner instead of black,
 * and its title in its own lettering (the logo), gently pulsing; the show's name in large type when it has no logo.
 * [status] (finding streams, peers, buffered amount) goes below.
 */
@Composable
fun LoadingSplash(art: ShowArt, title: String, status: String?, modifier: Modifier = Modifier) {
    val pulse by rememberInfiniteTransition(label = "logo").animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "alpha",
    )
    Box(modifier.fillMaxSize().background(Color.Black)) {
        art.backdropUrl?.let { url ->
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 1f to Color.Black.copy(alpha = 0.85f))))
        BoxWithConstraints(Modifier.fillMaxSize().evenSafePadding(vertical = true).padding(32.dp), contentAlignment = Alignment.Center) {
            val w = maxWidth
            val h = maxHeight
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                var logoFailed by remember(art.logoUrl) { mutableStateOf(false) }
                val logo = art.logoUrl?.takeUnless { logoFailed }
                if (logo != null) {
                    AsyncImage(
                        model = logo,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        onError = { logoFailed = true },
                        modifier = Modifier.widthIn(max = w * 0.6f).heightIn(max = h * 0.35f).fillMaxWidth()
                            .graphicsLayer { alpha = pulse },
                    )
                } else {
                    Text(
                        title,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = w * 0.8f).graphicsLayer { alpha = pulse },
                    )
                }
                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
                if (status != null) {
                    Text(status, color = Color.White.copy(alpha = 0.85f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/**
 * While the video waits for data: a spinner in the very middle, where the play button is, and [text] (a torrent's
 * numbers) below it. With the controls up ([underBar]) their play button spins instead, and the text goes on one line
 * under the top bar, clear of the seek buttons; not when the stream is [slow], whose banner is there and says it.
 */
@Composable
fun BoxScope.BufferingStatus(text: String?, underBar: Boolean, slow: Boolean) {
    val back = Color.Black.copy(alpha = 0.6f)
    if (!underBar) {
        Box(Modifier.align(Alignment.Center).size(72.dp).background(back, CircleShape), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(40.dp), color = Color.White, strokeWidth = 3.dp)
        }
    }
    if (text == null || (underBar && slow)) return
    Text(
        if (underBar) text.replace("\n", " · ") else text,
        color = Color.White,
        textAlign = TextAlign.Center,
        style = if (underBar) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium,
        maxLines = if (underBar) 1 else 3,
        overflow = TextOverflow.Ellipsis,
        modifier = (if (underBar) Modifier.align(Alignment.TopCenter).evenSafePadding().padding(top = 72.dp) else Modifier.align(Alignment.Center).offset(y = 84.dp))
            .padding(horizontal = 24.dp).background(back, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
