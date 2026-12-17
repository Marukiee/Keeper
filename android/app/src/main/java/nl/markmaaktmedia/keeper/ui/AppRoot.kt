package nl.markmaaktmedia.keeper.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import nl.markmaaktmedia.keeper.convert.ConvertOptions
import nl.markmaaktmedia.keeper.convert.ConvertState
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.MediaStore
import nl.markmaaktmedia.keeper.scan.MediaScanner
import nl.markmaaktmedia.keeper.scan.Photo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import nl.markmaaktmedia.keeper.MainViewModel
import nl.markmaaktmedia.keeper.R
import nl.markmaaktmedia.keeper.graph
import nl.markmaaktmedia.keeper.scan.Status
import nl.markmaaktmedia.keeper.ui.settings.SettingsPage
import nl.markmaaktmedia.keeper.ui.components.KeeperConfirmDialog
import nl.markmaaktmedia.keeper.ui.components.PillNavItem
import nl.markmaaktmedia.keeper.ui.components.PillNavigationBar
import nl.markmaaktmedia.keeper.ui.theme.KeeperIcons

private enum class Sub { None, Viewer, Overview, Page }

/** De foto's die het groot-bekijken-scherm doorloopt, vast bij het openen. */
private data class ViewerRequest(val ids: List<Long>, val startId: Long)

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val state by vm.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var sub by remember { mutableStateOf(Sub.None) }
    // De instellingenpagina die open staat als sub Page is.
    var page by remember { mutableStateOf(SettingsPage.Look) }
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    // De foto die de viewer nu toont, en waar de tegels staan: voor de vlucht van de foto terug naar zijn tegel.
    var viewerCurrent by remember { mutableStateOf<Long?>(null) }
    val tileBounds = remember { TileBounds() }
    var permitted by remember { mutableStateOf(granted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }

    // Verwijderen is altijd naar de prullenbak; Keeper wist nooit zelf iets. De bevestiging komt van Android, tenzij Keeper de speciale toegang Mediabeheer
    // heeft (zie "Originelen verbergen"): dan keurt het systeem elk verzoek zelf goed en verschijnt er niets. Dan vragen we het zelf, in de app, voor elk
    // pad dat hier langskomt (enkele foto, selectie, Opruimen), want anders staat de foto na één tik zonder vraag in de prullenbak.
    val trashLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) vm.refresh()
    }
    val trashNow: (List<Photo>) -> Unit = { photos ->
        if (photos.isNotEmpty()) {
            val uris = photos.map { MediaScanner.imageUri(it.item.id) }
            val request = MediaStore.createTrashRequest(context.contentResolver, uris, true)
            trashLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
        }
    }
    var trashAsk by remember { mutableStateOf<List<Photo>>(emptyList()) }
    val trash: (List<Photo>) -> Unit = { photos ->
        if (photos.isNotEmpty()) {
            if (context.graph.hider.canManageMedia) trashAsk = photos else trashNow(photos)
        }
    }
    if (trashAsk.isNotEmpty()) {
        val photos = trashAsk
        KeeperConfirmDialog(
            title = stringResource(R.string.trash_confirm_title),
            body = if (photos.size == 1) stringResource(R.string.trash_confirm_one) else stringResource(R.string.trash_confirm_many, photos.size),
            confirmLabel = stringResource(R.string.trash_confirm_button),
            cancelLabel = stringResource(R.string.cleanup_cancel),
            onConfirm = { trashNow(photos) },
            onDismiss = { trashAsk = emptyList() },
            destructive = true,
        )
    }

    // Originelen verbergen (instelling, standaard uit): wat de laatste run klaarzette gaat na controle naar de prullenbak, met één verzoek aan Android voor het
    // hele pakket (met een bevestiging, of zonder als Keeper mediabeheer heeft). Dat kan alleen terwijl de app vooraan staat (de bevestiging is een scherm); wat dan nog klaarstaat,
    // komt aan de beurt zodra de app weer vooraan komt. Weigert Mark de bevestiging, dan vragen we er niet opnieuw om; de originelen blijven gewoon staan.
    val hider = context.graph.hider
    val hideOn by context.graph.prefs.hideOriginals.collectAsState(initial = false)
    val hideScope = rememberCoroutineScope()
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var hideAsked by remember { mutableStateOf<List<nl.markmaaktmedia.keeper.convert.HideEntry>>(emptyList()) }
    var hideCheck by remember { mutableIntStateOf(0) }
    val hideLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val asked = hideAsked
        val hidden = result.resultCode == android.app.Activity.RESULT_OK
        if (hidden && asked.isNotEmpty()) {
            Toast.makeText(context, context.resources.getQuantityString(R.plurals.originals_moved, asked.size, asked.size), Toast.LENGTH_LONG).show()
        }
        // Eerst van de lijst af, pas daarna weer vrijgeven: de app komt direct na het sluiten van de dialoog weer vooraan (ON_RESUME) en zou anders de nog
        // niet geschrapte regels opnieuw voorleggen.
        hideScope.launch {
            hider.finished(asked)
            hideAsked = emptyList()
            if (hidden) vm.refresh()
        }
    }

    // Originelen opruimen (snelle knop in het overzicht en in het verslag na een run): wat al klaar is gaat op verzoek naar de prullenbak, met dezelfde controle als
    // bij Originelen verbergen. Eerst een vraag in de app (met hoeveel het is en wat er blijft), dan het verzoek aan Android. Keeper wist zelf niets.
    var removeAsk by remember { mutableStateOf<List<nl.markmaaktmedia.keeper.convert.HideEntry>>(emptyList()) }
    val removable = remember(state.photos) { state.photos.filter(nl.markmaaktmedia.keeper.convert.OriginalsHiding::eligibleDone) }
    val startRemove: () -> Unit = {
        if (hideAsked.isEmpty()) hideScope.launch {
            val entries = hider.collectDone(vm.state.value.photos)
            if (entries.isEmpty()) Toast.makeText(context, R.string.remove_originals_none, Toast.LENGTH_LONG).show() else removeAsk = entries
        }
    }
    if (removeAsk.isNotEmpty()) {
        val entries = removeAsk
        val sdr = entries.count { !it.hdr }
        KeeperConfirmDialog(
            title = stringResource(R.string.remove_originals_title),
            body = pluralStringResource(R.plurals.remove_originals_body, entries.size, entries.size, formatBytes(entries.sumOf { it.originalSize })) +
                if (sdr > 0) "\n\n" + pluralStringResource(R.plurals.remove_originals_sdr, sdr, sdr) else "",
            confirmLabel = stringResource(R.string.trash_confirm_button),
            cancelLabel = stringResource(R.string.cleanup_cancel),
            onConfirm = {
                removeAsk = emptyList()
                hideScope.launch {
                    val batch = hider.verify(entries)
                    if (batch.ready.isEmpty()) Toast.makeText(context, R.string.remove_originals_failed, Toast.LENGTH_LONG).show() else {
                        if (batch.dropped > 0) Toast.makeText(context, context.resources.getQuantityString(R.plurals.remove_originals_skipped, batch.dropped, batch.dropped), Toast.LENGTH_LONG).show()
                        hideAsked = batch.ready
                        hideLauncher.launch(IntentSenderRequest.Builder(hider.request(batch.ready)).build())
                    }
                }
            },
            onDismiss = { removeAsk = emptyList() },
            destructive = true,
        )
    }

    // Omzetten: de locatie van de foto's en meldingen (voortgang, verslag) vragen we vlak voor de eerste run. Zonder locatie begint hij niet,
    // want dan zou Android de GPS-gegevens uit elk bestand halen en kwamen ze niet in de uitvoer.
    val converter = context.graph.converter
    val convertState by converter.state.collectAsState()
    val outputFolder by context.graph.prefs.outputFolder.collectAsState(initial = "")
    val hasLocation = { ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED }
    // Wat er na het vragen van de toestemming gestart moet worden: alles wat meegaat, of alleen één foto.
    var pendingConvert by remember { mutableStateOf(ConvertOptions()) }
    val convertPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocation()) converter.start(pendingConvert) else Toast.makeText(context, R.string.convert_need_location, Toast.LENGTH_LONG).show()
    }
    val beginConvert: (ConvertOptions) -> Unit = { options ->
        val missing = buildList {
            if (!hasLocation()) add(Manifest.permission.ACCESS_MEDIA_LOCATION)
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (missing.isEmpty()) converter.start(options) else { pendingConvert = options; convertPermissions.launch(missing.toTypedArray()) }
    }
    val startConvert: () -> Unit = { beginConvert(ConvertOptions()) }
    // Alleen deze foto, uit de viewer: de selectie blijft zoals ze is, en staat er al een versie (of dezelfde naam) dan komt er een tweede naast.
    val convertOne: (Photo) -> Unit = { photo -> beginConvert(ConvertOptions(only = setOf(photo.item.id), newVersion = true)) }
    val converting = convertState is ConvertState.Running
    // Na een pauze heet de knop Doorgaan; het onthouden zit in de instellingen, dus het geldt ook na het afsluiten van de app.
    val paused by context.graph.prefs.convertPaused.collectAsState(initial = false)
    // Zodra een run klaar is, staat er misschien van alles anders in de uitvoermap: opnieuw kijken.
    LaunchedEffect(convertState is ConvertState.Finished) { if (convertState is ConvertState.Finished && permitted) vm.refresh() }
    LaunchedEffect(hideOn, permitted, hideCheck, convertState is ConvertState.Finished) {
        if (!hideOn || !permitted || hideAsked.isNotEmpty() || convertState is ConvertState.Running) return@LaunchedEffect
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val batch = hider.verify()
        if (batch.ready.isEmpty()) return@LaunchedEffect
        hideAsked = batch.ready
        hideLauncher.launch(IntentSenderRequest.Builder(hider.request(batch.ready)).build())
    }

    // Elke keer dat de app weer vooraan komt: opnieuw kijken, want er kunnen foto's bij zijn gekomen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hideCheck++
        permitted = granted(context)
        if (permitted) vm.refresh()
    }
    LaunchedEffect(permitted) { if (permitted) vm.refresh() }
    // Ook als de app al dagen in het geheugen staat; de updater houdt zelf bij of het tijd is.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { context.graph.updater.checkIfDueAsync() }

    // Uiterlijk hoort bij Uiterlijk en taal en gaat daarheen terug; elke andere pagina gaat terug naar het overzicht.
    val pageBack: () -> Unit = { if (page == SettingsPage.Appearance) page = SettingsPage.Look else sub = Sub.None }
    BackHandler(enabled = sub != Sub.None) { if (sub == Sub.Page) pageBack() else sub = Sub.None }

    val needsEdit = state.photos.count { it.status == Status.NeedsEdit }
    val items = listOf(
        PillNavItem(stringResource(R.string.nav_gallery), { KeeperIcons.Photos }),
        PillNavItem(stringResource(R.string.nav_edit), { KeeperIcons.Palette }, badgeCount = needsEdit),
        PillNavItem(stringResource(R.string.nav_settings), { KeeperIcons.Settings }, { KeeperIcons.SettingsFilled }),
    )
    val padding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 112.dp)

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        // De galerij blijft onder de viewer staan (de viewer ligt er als laag overheen), zodat je hem tijdens het naar beneden
        // slepen langzaam terug ziet komen, en op dezelfde plek van de lijst staat als je terugkomt.
        AnimatedContent(
            targetState = Triple(if (sub == Sub.Viewer) Sub.None else sub, tab, if (sub == Sub.Page) page else null),
            transitionSpec = { (slideInVertically { it / 12 } + fadeIn()) togetherWith fadeOut() },
            label = "screen",
        ) { (currentSub, currentTab, currentPage) ->
            when (currentSub) {
                Sub.Viewer -> Unit
                Sub.Overview -> TodayScreen(state, permitted, { ask.launch(Manifest.permission.READ_MEDIA_IMAGES) }, { tab = 1; sub = Sub.None }, startConvert, converting, paused, { sub = Sub.None }, padding, removable.size, removable.sumOf { it.item.size }, startRemove)
                Sub.Page -> SettingsPageScreen(currentPage ?: SettingsPage.Look, { page = it }, pageBack, padding)
                Sub.None -> when (currentTab) {
                    0 -> GalleryScreen(
                        state, GalleryFilter.entries[filter], { filter = it.ordinal }, permitted, { ask.launch(Manifest.permission.READ_MEDIA_IMAGES) },
                        { photos -> vm.select(photos, true) },
                        { photos -> vm.reject(photos) },
                        { photo, shown -> viewer = ViewerRequest(shown.map { it.item.id }, photo.item.id); viewerCurrent = null; sub = Sub.Viewer },
                        { sub = Sub.Overview },
                        trash,
                        startConvert, converting, paused,
                        { vm.clearSelection() },
                        bounds = tileBounds,
                        onCleanupTrash = trashNow,
                        removableCount = removable.size,
                        removableBytes = removable.sumOf { it.item.size },
                        onRemoveOriginals = startRemove,
                        // Zolang de viewer open staat blijft de tegel van de getoonde foto leeg.
                        hiddenId = if (sub == Sub.Viewer) viewerCurrent else null,
                    )
                    1 -> EditScreen(state.photos, { photo, use -> vm.useCameraVersion(photo, use) }, { photo -> trash(listOf(photo)) }, padding)
                    else -> SettingsScreen({ page = it; sub = Sub.Page }, padding)
                }
            }
        }
        ConvertDialog(convertState, outputFolder, { converter.requestPause() }, startConvert, { converter.acknowledge() }, removable.size, { converter.acknowledge(); startRemove() })
        PillNavigationBar(
            items = items,
            selectedIndex = tab,
            onSelect = { tab = it; sub = Sub.None },
            // Zoals in Tandem: 20 dp van de zijkanten, niet tot de rand.
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        )
        // Boven alles, ook boven de navigatiebalk. De achtergrond van de viewer wordt doorzichtig bij het slepen.
        AnimatedVisibility(
            visible = sub == Sub.Viewer,
            // De viewer laat zichzelf binnenkomen: de foto groeit uit zijn tegel.
            enter = EnterTransition.None,
            exit = fadeOut(tween(220)),
        ) {
            viewer?.let { request ->
                ViewerScreen(
                    request.ids, request.startId, state.photos,
                    { photo, on -> vm.select(listOf(photo), on) }, { photo -> vm.reject(listOf(photo)) }, { photo -> trash(listOf(photo)) }, { sub = Sub.None },
                    onUndoReject = { photo -> vm.undoReject(listOf(photo)) },
                    bounds = tileBounds, onCurrent = { viewerCurrent = it },
                    onConvertOne = convertOne, converting = converting,
                )
            }
        }
    }
}

private fun granted(context: android.content.Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
