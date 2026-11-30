package com.nsr.evdashboard.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nsr.evdashboard.domain.model.BuiltInTheme
import com.nsr.evdashboard.domain.model.NowPlaying
import com.nsr.evdashboard.domain.model.ThemeVariant
import com.nsr.evdashboard.ui.theme.DashboardTheme
import com.nsr.evdashboard.ui.theme.LocalThemeConfig
import com.nsr.evdashboard.ui.theme.ThemeConfig
import com.nsr.evdashboard.ui.theme.ThemePalettes

/** Stable test tags and accessibility texts of [MediaControllerBar]. */
object MediaControllerBarTags {
    const val ROOT = "media_bar"
    const val PREVIOUS = "media_bar_previous"
    const val PLAY_PAUSE = "media_bar_play_pause"
    const val NEXT = "media_bar_next"
    const val TITLE = "media_bar_title"
    const val ARTIST = "media_bar_artist"
    const val NO_MEDIA = "media_bar_no_media"
    const val REQUEST_ACCESS = "media_bar_request_access"

    /** Content description of the Previous button. */
    const val DESC_PREVIOUS = "Lagu sebelumnya"

    /** Content description of the Play/Pause button (independent of [isPlaying] state). */
    const val DESC_PLAY_PAUSE = "Putar atau jeda"

    /** Content description of the Next button. */
    const val DESC_NEXT = "Lagu berikutnya"

    /** Label of the button that opens the notification-access settings. */
    const val TEXT_REQUEST_ACCESS = "Izinkan akses notifikasi"

    /** Text shown when access is granted but no session exposes a track. */
    const val TEXT_NO_MEDIA = "Tidak ada lagu diputar"
}

/** Minimum touch target of each media button (Requirement 18.1). */
val MEDIA_BUTTON_MIN_SIZE = 56.dp

private val MediaBarShape = RoundedCornerShape(8.dp)

/**
 * Quick Media_Controller (Requirement 18): Previous, Play/Pause, and Next buttons, each with a
 * touch area of [MEDIA_BUTTON_MIN_SIZE] × [MEDIA_BUTTON_MIN_SIZE] (Requirement 18.1), plus the
 * title and artist of the active track when [nowPlaying] is known (Requirement 18.5).
 *
 * Stateless: the caller forwards the callbacks to `MediaController.playPause()`, `next()`, and
 * `previous()` (Requirements 18.2–18.4).
 *
 * @param nowPlaying metadata of the active session, or `null` when unknown.
 * @param hasAccess whether notification-listener access is granted. When `false`, no track is
 *   known, and [onRequestAccess] is not `null`, a "Izinkan akses notifikasi" button is shown.
 * @param isPlaying chooses the Play or Pause icon; the button always sends play/pause.
 */
@Composable
fun MediaControllerBar(
    nowPlaying: NowPlaying?,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    hasAccess: Boolean = true,
    isPlaying: Boolean = false,
    onRequestAccess: (() -> Unit)? = null,
) {
    val theme = LocalThemeConfig.current
    Row(
        modifier = modifier
            .testTag(MediaControllerBarTags.ROOT)
            .background(color = theme.surface, shape = MediaBarShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TrackInfo(
            nowPlaying = nowPlaying,
            hasAccess = hasAccess,
            onRequestAccess = onRequestAccess,
            theme = theme,
            modifier = Modifier.weight(1f),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MediaButton(
                icon = Icons.Filled.SkipPrevious,
                description = MediaControllerBarTags.DESC_PREVIOUS,
                tag = MediaControllerBarTags.PREVIOUS,
                onClick = onPrevious,
                theme = theme,
                emphasized = false,
            )
            MediaButton(
                icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                description = MediaControllerBarTags.DESC_PLAY_PAUSE,
                tag = MediaControllerBarTags.PLAY_PAUSE,
                onClick = onPlayPause,
                theme = theme,
                emphasized = true,
            )
            MediaButton(
                icon = Icons.Filled.SkipNext,
                description = MediaControllerBarTags.DESC_NEXT,
                tag = MediaControllerBarTags.NEXT,
                onClick = onNext,
                theme = theme,
                emphasized = false,
            )
        }
    }
}

@Composable
private fun TrackInfo(
    nowPlaying: NowPlaying?,
    hasAccess: Boolean,
    onRequestAccess: (() -> Unit)?,
    theme: ThemeConfig,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        when {
            nowPlaying != null -> {
                Text(
                    text = nowPlaying.title,
                    modifier = Modifier.testTag(MediaControllerBarTags.TITLE),
                    color = theme.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (nowPlaying.artist.isNotBlank()) {
                    Text(
                        text = nowPlaying.artist,
                        modifier = Modifier.testTag(MediaControllerBarTags.ARTIST),
                        color = theme.textSecondary,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            !hasAccess && onRequestAccess != null -> {
                TextButton(
                    onClick = onRequestAccess,
                    modifier = Modifier.testTag(MediaControllerBarTags.REQUEST_ACCESS),
                ) {
                    Text(
                        text = MediaControllerBarTags.TEXT_REQUEST_ACCESS,
                        color = theme.accentPrimary,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> {
                Text(
                    text = MediaControllerBarTags.TEXT_NO_MEDIA,
                    modifier = Modifier.testTag(MediaControllerBarTags.NO_MEDIA),
                    color = theme.textSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MediaButton(
    icon: ImageVector,
    description: String,
    tag: String,
    onClick: () -> Unit,
    theme: ThemeConfig,
    emphasized: Boolean,
) {
    FilledIconButton(
        onClick = onClick,
        modifier = Modifier
            .size(MEDIA_BUTTON_MIN_SIZE)
            .testTag(tag),
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = if (emphasized) theme.accentPrimary else theme.surfaceVariant,
            contentColor = if (emphasized) theme.background else theme.textPrimary,
        ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(28.dp),
        )
    }
}

// -----------------------------------------------------------------------------------------
// Previews
// -----------------------------------------------------------------------------------------

@Composable
private fun MediaControllerBarPreviewContent(config: ThemeConfig) {
    DashboardTheme(config = config) {
        Column(
            modifier = Modifier
                .background(config.background)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MediaControllerBar(
                nowPlaying = NowPlaying(title = "Sepanjang Jalan Kenangan", artist = "Tetty Kadi"),
                onPrevious = {},
                onPlayPause = {},
                onNext = {},
                isPlaying = true,
                modifier = Modifier.fillMaxWidth(),
            )
            MediaControllerBar(
                nowPlaying = null,
                onPrevious = {},
                onPlayPause = {},
                onNext = {},
                hasAccess = false,
                onRequestAccess = {},
                modifier = Modifier.fillMaxWidth(),
            )
            MediaControllerBar(
                nowPlaying = null,
                onPrevious = {},
                onPlayPause = {},
                onNext = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Preview(name = "Media bar - EV Neon Night", widthDp = 360)
@Composable
private fun MediaControllerBarNightPreview() {
    MediaControllerBarPreviewContent(ThemePalettes.of(BuiltInTheme.EV_NEON_RGB, ThemeVariant.NIGHT))
}

@Preview(name = "Media bar - Cyber Cyan Day", widthDp = 360)
@Composable
private fun MediaControllerBarDayPreview() {
    MediaControllerBarPreviewContent(ThemePalettes.of(BuiltInTheme.CYBER_CYAN, ThemeVariant.DAY))
}
