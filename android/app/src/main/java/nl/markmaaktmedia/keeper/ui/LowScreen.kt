package nl.markmaaktmedia.keeper.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/** Een telefoon op zijn kant: te laag voor alles wat rechtop onder elkaar past. */
@Composable
internal fun isLowScreen(): Boolean = LocalConfiguration.current.screenHeightDp < 480
