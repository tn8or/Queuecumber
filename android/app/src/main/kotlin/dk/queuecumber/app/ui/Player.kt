// This Source Code Form is subject to the terms of the Mozilla Public
// License, v. 2.0. If a copy of the MPL was not distributed with this
// file, You can obtain one at https://mozilla.org/MPL/2.0/.

package dk.queuecumber.app.ui

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import dk.queuecumber.app.R
import dk.queuecumber.core.playback.SleepTimer
import dk.queuecumber.core.storage.Episode
import kotlinx.coroutines.delay

/** Where the current episode is, read twice a second while shown. */
@Composable
private fun rememberProgress(model: AppModel): Pair<Double, Double?> {
    var progress by remember { mutableStateOf(model.progress()) }
    LaunchedEffect(model.player) {
        while (true) {
            progress = model.progress()
            delay(500)
        }
    }
    return progress
}

/** The bar above the tabs while an episode is loaded: tap it for Now Playing. */
@Composable
fun MiniPlayer(model: AppModel, onOpen: () -> Unit) {
    val state = model.player
    val episode = state.current ?: return
    val (position, duration) = rememberProgress(model)
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth().testTag("miniPlayer")) {
        Column(Modifier.clickable(onClick = onOpen)) {
            LinearProgressIndicator(
                progress = { duration?.takeIf { it > 0 }?.let { (position / it).toFloat().coerceIn(0f, 1f) } ?: 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(model.snapshot.artwork(episode), 44.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(episode.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        model.snapshot.showTitle(episode.podcastKey), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PlayPauseButton(model, big = false)
                SkipButton(R.drawable.ic_replay, model.skipForwardSeconds, pluralStringResource(R.plurals.skip_forward, model.skipForwardSeconds, model.skipForwardSeconds), mirrored = true) {
                    model.skipForward()
                }
            }
        }
    }
}

@Composable
private fun PlayPauseButton(model: AppModel, big: Boolean) {
    val playing = model.player.isPlaying
    val label = stringResource(if (playing) R.string.pause else R.string.play)
    val icon = painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow)
    if (big) {
        FilledIconButton(onClick = model::togglePlayPause, modifier = Modifier.size(80.dp).testTag("playPause")) {
            Icon(icon, label, modifier = Modifier.size(48.dp))
        }
    } else {
        IconButton(onClick = model::togglePlayPause, modifier = Modifier.testTag("miniPlayPause")) { Icon(icon, label) }
    }
}

/** A circular arrow with the seconds in it, like the iOS "gobackward.15". */
@Composable
private fun SkipButton(@DrawableRes icon: Int, seconds: Int, label: String, mirrored: Boolean, big: Boolean = false, onClick: () -> Unit) {
    val size = if (big) 56.dp else 40.dp
    IconButton(onClick = onClick, modifier = Modifier.size(size + 8.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, modifier = Modifier.size(size).scale(scaleX = if (mirrored) -1f else 1f, scaleY = 1f))
            Text(
                seconds.toString(),
                fontSize = if (big) 13.sp else 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = if (big) 4.dp else 3.dp),
            )
        }
    }
}

/** The full player: artwork or the video, where you are, the buttons, speed and sleep timer. */
@Composable
fun NowPlayingScreen(model: AppModel, onClose: () -> Unit, onOpenSeries: (String) -> Unit) {
    val state = model.player
    val episode = state.current
    LaunchedEffect(episode == null) { if (episode == null) onClose() }
    if (episode == null) return
    val fold = rememberHalfFold()
    if (fold != null) {
        HalfFoldedNowPlaying(model, episode, fold, onClose, onOpenSeries)
        return
    }
    // A video turned sideways on a phone fills the screen, as on iPhone. A
    // tablet keeps the whole player, video included, as an iPad does.
    val configuration = LocalConfiguration.current
    if (episode.isVideo && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        configuration.smallestScreenWidthDp < LARGE_SCREEN_DP
    ) {
        FullScreenVideo(model, onClose)
        return
    }
    if (isShortWindow()) {
        ShortNowPlaying(model, episode, onClose, onOpenSeries)
        return
    }
    Surface(Modifier.fillMaxSize().testTag("nowPlaying")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), stringResource(R.string.close)) }
            }
            Spacer(Modifier.height(8.dp))
            if (episode.isVideo) {
                // As wide as a phone allows, but on a tablet no wider than leaves room for the buttons.
                Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    VideoSurface(model, Modifier.fillMaxSize())
                }
            } else {
                Artwork(model.snapshot.artwork(episode), 300.dp, Modifier.widthIn(max = 300.dp))
            }
            Spacer(Modifier.height(24.dp))
            Text(
                episode.title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("nowPlaying.title"),
            )
            SeriesName(model, episode, MaterialTheme.typography.bodyLarge, onOpenSeries)
            Spacer(Modifier.height(16.dp))
            Scrubber(model)
            Spacer(Modifier.height(16.dp))
            BigControls(model)
            Spacer(Modifier.height(24.dp))
            PlayerActions(model, episode, onOpenSeries)
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Now Playing where there is little height, such as a flip phone's cover
 * screen: the artwork small beside the title, so the position and the buttons
 * are there without scrolling.
 */
@Composable
private fun ShortNowPlaying(model: AppModel, episode: Episode, onClose: () -> Unit, onOpenSeries: (String) -> Unit) {
    Surface(Modifier.fillMaxSize().testTag("nowPlaying")) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), stringResource(R.string.close)) }
                if (!episode.isVideo) Artwork(model.snapshot.artwork(episode), 48.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        episode.title, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("nowPlaying.title"),
                    )
                    SeriesName(model, episode, MaterialTheme.typography.bodyMedium, onOpenSeries, maxLines = 1)
                }
            }
            if (episode.isVideo) {
                Box(Modifier.padding(top = 8.dp).widthIn(max = 320.dp).fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    VideoSurface(model, Modifier.fillMaxSize())
                }
            }
            Scrubber(model)
            BigControls(model)
            Spacer(Modifier.height(8.dp))
            PlayerActions(model, episode, onOpenSeries)
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * Now Playing on a phone standing half folded: the video or artwork on the
 * upper half, the title and the buttons on the lower one, and nothing on the
 * fold. The player covers the window, so the fold's place in the window is its
 * place here.
 */
@Composable
private fun HalfFoldedNowPlaying(model: AppModel, episode: Episode, fold: Fold, onClose: () -> Unit, onOpenSeries: (String) -> Unit) {
    Surface(Modifier.fillMaxSize().testTag("nowPlaying.halfFolded")) {
        Column {
            Column(
                Modifier.fillMaxWidth().height(fold.top)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_keyboard_arrow_down), stringResource(R.string.close)) }
                BoxWithConstraints(
                    Modifier.fillMaxWidth().weight(1f).padding(start = 16.dp, end = 16.dp, bottom = BESIDE_FOLD),
                    contentAlignment = Alignment.Center,
                ) {
                    if (episode.isVideo) {
                        // As wide as the screen, or as high as the half where that is less.
                        val wide = maxWidth / maxHeight < 16f / 9f
                        Box(
                            Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = !wide).background(Color.Black)
                                .testTag("nowPlaying.picture"),
                        ) { VideoSurface(model, Modifier.fillMaxSize()) }
                    } else {
                        Artwork(model.snapshot.artwork(episode), minOf(maxWidth, maxHeight), Modifier.testTag("nowPlaying.picture"))
                    }
                }
            }
            Spacer(Modifier.height(fold.bottom - fold.top))
            Column(
                Modifier.fillMaxWidth().weight(1f)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(top = BESIDE_FOLD)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        episode.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("nowPlaying.title"),
                    )
                    SeriesName(model, episode, MaterialTheme.typography.bodyMedium, onOpenSeries, maxLines = 1)
                }
                Column { Scrubber(model) }
                BigControls(model)
                PlayerActions(model, episode, onOpenSeries)
            }
        }
    }
}

/** Kept clear on both sides of the fold, where the screen bends. */
private val BESIDE_FOLD = 12.dp

/** The series' name under the episode's title: tap it to open the series, as with the button below. */
@Composable
private fun SeriesName(model: AppModel, episode: Episode, style: TextStyle, onOpenSeries: (String) -> Unit, maxLines: Int = Int.MAX_VALUE) {
    Text(
        model.snapshot.showTitle(episode.podcastKey), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clickable(onClickLabel = stringResource(R.string.go_to_series), role = Role.Button) { onOpenSeries(episode.podcastKey) }
            .testTag("nowPlaying.seriesName"),
    )
}

/** Speed, sleep timer, share, the series and the next episode: on two lines where one is too narrow. */
@Composable
private fun PlayerActions(model: AppModel, episode: Episode, onOpenSeries: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SpeedMenu(model.player.speed, model::setSpeed)
        SleepMenu(model.player.sleepTimer, model::setSleepTimer)
        val show = model.snapshot.shows[episode.podcastKey]
        val context = LocalContext.current
        shareLink(episode, show)?.let { link ->
            IconButton(
                onClick = { share(context, shareText(episode, show), link) },
                colors = IconButtonDefaults.filledTonalIconButtonColors(),
                modifier = Modifier.testTag("nowPlaying.share"),
            ) { Icon(painterResource(R.drawable.ic_share), stringResource(R.string.share)) }
        }
        IconButton(
            onClick = { onOpenSeries(episode.podcastKey) },
            colors = IconButtonDefaults.filledTonalIconButtonColors(),
            modifier = Modifier.testTag("nowPlaying.series"),
        ) { Icon(painterResource(R.drawable.ic_podcasts), stringResource(R.string.go_to_series)) }
        IconButton(
            onClick = model::skipToNextEpisode,
            colors = IconButtonDefaults.filledTonalIconButtonColors(),
        ) { Icon(painterResource(R.drawable.ic_skip_next), stringResource(R.string.next_episode)) }
    }
}

/**
 * The picture. Before Android 14 it's drawn in a texture, as part of the
 * screen: with a surface of its own, everything around it turned black when the
 * window changed size (folding, turning) with the video on screen.
 */
@OptIn(UnstableApi::class) // PlayerSurface
@Composable
private fun VideoSurface(model: AppModel, modifier: Modifier) {
    val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) SURFACE_TYPE_SURFACE_VIEW else SURFACE_TYPE_TEXTURE_VIEW
    PlayerSurface(player = model.videoPlayer, modifier = modifier, surfaceType = type)
}

/** The position slider, with the time played and the time left under it. */
@Composable
private fun Scrubber(model: AppModel) {
    val (position, duration) = rememberProgress(model)
    var dragging by remember { mutableStateOf<Float?>(null) }
    val total = duration?.takeIf { it > 0 }
    val shown = dragging?.toDouble() ?: position
    Slider(
        value = total?.let { (shown / it).toFloat().coerceIn(0f, 1f) } ?: 0f,
        onValueChange = { dragging = it * (total ?: 0.0).toFloat() },
        onValueChangeFinished = {
            dragging?.let { model.seek(it.toDouble()) }
            dragging = null
        },
        enabled = total != null,
        modifier = Modifier.testTag("scrubber"),
    )
    Row(Modifier.fillMaxWidth()) {
        Text(Format.clock(shown), style = MaterialTheme.typography.labelMedium, modifier = Modifier.testTag("elapsed"))
        Spacer(Modifier.weight(1f))
        Text(
            total?.let { "-" + Format.clock(it - shown) } ?: "", style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.testTag("remaining"),
        )
    }
}

/** Back, play or pause, and forward. */
@Composable
private fun BigControls(model: AppModel) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        SkipButton(R.drawable.ic_replay, model.skipBackSeconds, pluralStringResource(R.plurals.skip_back, model.skipBackSeconds, model.skipBackSeconds), mirrored = false, big = true) {
            model.skipBack()
        }
        PlayPauseButton(model, big = true)
        SkipButton(R.drawable.ic_replay, model.skipForwardSeconds, pluralStringResource(R.plurals.skip_forward, model.skipForwardSeconds, model.skipForwardSeconds), mirrored = true, big = true) {
            model.skipForward()
        }
    }
}

/** Screens at least this wide both ways are tablets (and unfolded foldables): they keep the whole player in landscape. */
private const val LARGE_SCREEN_DP = 600

/**
 * The video alone, on black, with the status and navigation bars hidden until it's
 * turned upright again. A tap shows the controls over it, as on iPhone; they go
 * again a few seconds after the last touch while it plays.
 */
@Composable
private fun FullScreenVideo(model: AppModel, onClose: () -> Unit) {
    var controls by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(0) }
    val playing = model.player.isPlaying
    LaunchedEffect(controls, touched, playing) {
        if (controls && playing) {
            delay(CONTROLS_SECONDS * 1_000L)
            controls = false
        }
    }
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("nowPlaying.fullScreenVideo"),
        contentAlignment = Alignment.Center,
    ) {
        VideoSurface(
            model,
            // As high as the screen, or as wide where that would cut the sides off (a flip phone's cover screen).
            modifier = Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = true).testTag("nowPlaying.fullScreenVideo.picture"),
        )
        // Over the video, which is an Android view and would take the touch itself.
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { controls = true })
        if (controls) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                        .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); touched++ } }
                        .clickable(interactionSource = null, indication = null) { controls = false }
                        .testTag("nowPlaying.videoControls"),
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                        Icon(painterResource(R.drawable.ic_keyboard_arrow_down), stringResource(R.string.close))
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 48.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BigControls(model)
                        Scrubber(model)
                    }
                }
            }
        }
    }
}

/** How long the controls stay over a playing full-screen video after the last touch. */
private const val CONTROLS_SECONDS = 4

@Composable
private fun SleepMenu(timer: SleepTimer?, onPick: (SleepTimer?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_bedtime), null)
            Text(
                when (timer) {
                    null -> stringResource(R.string.sleep_timer)
                    SleepTimer.EndOfEpisode -> stringResource(R.string.sleep_end_of_episode)
                    is SleepTimer.After -> (timer.seconds / 60).toInt().let { pluralStringResource(R.plurals.sleep_minutes, it, it) }
                },
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val pick = { choice: SleepTimer? ->
                open = false
                onPick(choice)
            }
            for (minutes in listOf(15, 30, 45, 60)) {
                DropdownMenuItem(text = { Text(pluralStringResource(R.plurals.sleep_minutes, minutes, minutes)) }, onClick = { pick(SleepTimer.After(minutes * 60.0)) })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.sleep_end_of_episode)) }, onClick = { pick(SleepTimer.EndOfEpisode) })
            if (timer != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.sleep_off)) }, onClick = { pick(null) })
            }
        }
    }
}
