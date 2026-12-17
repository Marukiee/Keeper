package nl.markmaaktmedia.keeper.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import nl.markmaaktmedia.keeper.R
import nl.markmaaktmedia.keeper.convert.HideEntry
import nl.markmaaktmedia.keeper.ui.components.KeeperDialog
import nl.markmaaktmedia.keeper.ui.theme.KeeperIcons
import nl.markmaaktmedia.keeper.ui.components.PrimaryPillButton
import nl.markmaaktmedia.keeper.ui.components.SecondaryPillButton
import nl.markmaaktmedia.keeper.ui.components.SwitchRow

/**
 * De vraag bij "Originelen opruimen": hoeveel het is en wat er blijft. Staan er ook RAW's bij, dan is dat een aparte schakelaar die uit staat, want met de RAW
 * verdwijnt het bewerkbare bestand. Zijn er alleen RAW's, dan gaat de hele vraag daarover en is de schakelaar er niet.
 */
@Composable
fun RemoveOriginalsDialog(entries: List<HideEntry>, onConfirm: (List<HideEntry>) -> Unit, onDismiss: () -> Unit) {
    val (raws, photos) = remember(entries) { entries.partition { it.isRaw } }
    // Niet bewaard over een draai van het scherm: de vraag zelf is dan ook weg, en bij de volgende vraag hoort de schakelaar weer uit te staan.
    var withRaws by remember { mutableStateOf(false) }
    val onlyRaws = photos.isEmpty()
    val chosen = if (onlyRaws || withRaws) photos + raws else photos
    val sdr = chosen.count { it.losesHdr }
    KeeperDialog(
        title = stringResource(if (onlyRaws) R.string.remove_raws_title else R.string.remove_originals_title),
        body = listOfNotNull(
            pluralStringResource(R.plurals.remove_originals_body, chosen.size, chosen.size, formatBytes(chosen.sumOf { it.originalSize })),
            if (chosen.any { it.isRaw }) stringResource(R.string.remove_raws_note) else null,
            if (sdr > 0) pluralStringResource(R.plurals.remove_originals_sdr, sdr, sdr) else null,
        ).joinToString("\n\n"),
        icon = KeeperIcons.Delete,
        iconTint = MaterialTheme.colorScheme.error,
        onDismiss = onDismiss,
        closeLabel = stringResource(R.string.cleanup_cancel),
        content = if (onlyRaws || raws.isEmpty()) null else ({
            SwitchRow(
                0, 1, KeeperIcons.Image, stringResource(R.string.remove_raws_switch),
                pluralStringResource(R.plurals.remove_raws_switch_sub, raws.size, raws.size, formatBytes(raws.sumOf { it.originalSize })),
                withRaws, { withRaws = it },
            )
        }),
        actions = {
            SecondaryPillButton(stringResource(R.string.cleanup_cancel), onDismiss)
            PrimaryPillButton(
                stringResource(R.string.trash_confirm_button), { onConfirm(chosen) },
                container = MaterialTheme.colorScheme.errorContainer, content = MaterialTheme.colorScheme.onErrorContainer,
            )
        },
    )
}
