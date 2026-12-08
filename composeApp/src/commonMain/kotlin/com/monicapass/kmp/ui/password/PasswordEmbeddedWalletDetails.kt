package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.EmbeddedWalletDetailAsset
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.secondary.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val detailWalletJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Only a projection: neither legacy fields nor synthetic stack/card identities are persisted. */
internal fun passwordDetailWalletSnapshots(entry: VaultEntry, paymentTitle: String, addressTitle: String): List<EmbeddedWalletContent.Snapshot> {
    val kinds = (EntryContentFields.order(entry.customFields).mapNotNull { when (it) {
        "PAYMENT" -> EmbeddedWalletContent.Kind.BANK_CARD
        "DOCUMENT" -> EmbeddedWalletContent.Kind.DOCUMENT
        "CONTACT", "ADDRESS" -> EmbeddedWalletContent.Kind.ADDRESS
        "NOTES" -> EmbeddedWalletContent.Kind.NOTE
        else -> null
    } } + listOf(EmbeddedWalletContent.Kind.BANK_CARD, EmbeddedWalletContent.Kind.DOCUMENT,
        EmbeddedWalletContent.Kind.ADDRESS, EmbeddedWalletContent.Kind.NOTE)).distinct()
    return kinds.mapNotNull { kind -> when (val saved = readPasswordWallet(entry.customFields, kind)) {
        is EmbeddedWalletContent.ReadResult.Available -> saved.snapshot
        is EmbeddedWalletContent.ReadResult.Unavailable -> null
        EmbeddedWalletContent.ReadResult.Missing -> when (kind) {
            EmbeddedWalletContent.Kind.BANK_CARD -> if (hasPasswordWalletSection(entry, kind)) {
                val data = detailWalletJson.encodeToJsonElement(VaultBankCardData(entry.creditCardNumber, entry.creditCardHolder,
                    entry.creditCardExpiry.substringBefore('/', ""), entry.creditCardExpiry.substringAfter('/', ""), entry.creditCardCVV)).jsonObject
                val extras = entry.customFields.filter { it.title.startsWith("monica.content.payment.") }
                    .associate { it.title.substringAfterLast('.') to JsonPrimitive(it.value) }
                EmbeddedWalletContent.create(kind, paymentTitle, JsonObject(data + extras), id = "legacy:${entry.id}:payment")
            } else null
            EmbeddedWalletContent.Kind.ADDRESS -> if (hasPasswordWalletSection(entry, kind)) {
                fun extra(section: String, key: String) = EntryContentFields.value(entry.customFields, section, key)
                val fullName = extra("ADDRESS", "fullName").ifBlank { extra("CONTACT", "fullName") }
                val company = extra("ADDRESS", "company").ifBlank { extra("CONTACT", "company") }
                val data = VaultBillingAddressData(fullName = fullName, company = company,
                    streetAddress = entry.addressLine, apartment = extra("ADDRESS", "apartment"), city = entry.city,
                    stateProvince = entry.state, postalCode = entry.zipCode, country = entry.country,
                    email = entry.email.ifBlank { extra("ADDRESS", "email") }, phone = entry.phone.ifBlank { extra("ADDRESS", "phone") })
                val canonical = mapOf("fullName" to fullName, "company" to company, "apartment" to data.apartment,
                    "email" to data.email, "phone" to data.phone)
                val extras = entry.customFields.filter { (it.title.startsWith("monica.content.contact.") || it.title.startsWith("monica.content.address.")) &&
                    it.value.isNotEmpty() && canonical[it.title.substringAfterLast('.')] != it.value }.map {
                    VaultSecureField(it.title.removePrefix("monica.content."), it.value, if (it.isProtected) VaultSecureFieldType.HIDDEN else VaultSecureFieldType.TEXT)
                }
                EmbeddedWalletContent.create(kind, addressTitle, detailWalletJson.encodeToJsonElement(data.copy(customFields = extras)).jsonObject,
                    id = "legacy:${entry.id}:address")
            } else null
            else -> null
        }
    } }
}

internal fun hasPasswordWalletSection(entry: VaultEntry, kind: EmbeddedWalletContent.Kind): Boolean =
    readPasswordWallet(entry.customFields, kind) !is EmbeddedWalletContent.ReadResult.Missing || when (kind) {
        EmbeddedWalletContent.Kind.BANK_CARD -> listOf(entry.creditCardNumber, entry.creditCardHolder, entry.creditCardExpiry, entry.creditCardCVV).any(String::isNotBlank) ||
            entry.customFields.any { it.title.startsWith("monica.content.payment.") && it.value.isNotBlank() }
        EmbeddedWalletContent.Kind.ADDRESS -> listOf(entry.addressLine, entry.city, entry.state, entry.zipCode, entry.country, entry.email, entry.phone).any(String::isNotBlank) ||
            entry.customFields.any { (it.title.startsWith("monica.content.contact.") || it.title.startsWith("monica.content.address.")) && it.value.isNotBlank() }
        else -> false
    }

/** Conservatively protect possible managed assets when classifying destructive operations. */
internal fun passwordEmbeddedAssetIds(entry: VaultEntry): Set<String> {
    val fields = entry.customFields.filter { EmbeddedWalletContent.isMetadata(it.title) }
    val reads = fields.map { EmbeddedWalletContent.read(it.value) }
    val names = reads.filterIsInstance<EmbeddedWalletContent.ReadResult.Available>().flatMap { it.snapshot.assets }.mapTo(hashSetOf()) { it.name }
    val opaque = reads.any { it is EmbeddedWalletContent.ReadResult.Unavailable }
    return entry.attachments.filter { it.id in names || it.fileName in names ||
        (opaque && (it.id.startsWith("wallet-") || it.fileName.startsWith("wallet-"))) }.mapTo(hashSetOf()) { it.id }
}

/** Read-only details hide only assets reachable through a readable child. Prefixes prove no role. */
internal fun passwordEmbeddedPreviewAssetIds(entry: VaultEntry): Set<String> {
    val names = EmbeddedWalletContent.Kind.entries.map { readPasswordWallet(entry.customFields, it) }
        .filterIsInstance<EmbeddedWalletContent.ReadResult.Available>()
        .flatMap { it.snapshot.assets }.mapTo(hashSetOf()) { it.name }
    return entry.attachments.filter { it.id in names || it.fileName in names }.mapTo(hashSetOf()) { it.id }
}

private class PasswordWalletDetailModel(val snapshot: EmbeddedWalletContent.Snapshot, parent: VaultEntry) {
    val assets = snapshot.assets.map { EmbeddedWalletDetailAsset(EmbeddedWalletAssetRequirement(it.name, it.size, it.sha256), it.displayName, it.mimeType) }
    private val projected = EmbeddedWalletDraftAdapter(snapshot, parent.attachments).initial
    private val byId = snapshot.assets.associateBy {
        resolveEmbeddedWalletAttachment(EmbeddedWalletAssetRequirement(it.name, it.size, it.sha256), parent.attachments).id
    }
    val item = projected.copy(id = "embedded:${parent.id}:${snapshot.kind.name}:${snapshot.id}",
        createdAtEpochMillis = parent.createdAtEpochMillis, updatedAtEpochMillis = parent.updatedAtEpochMillis,
        attachments = projected.attachments.map { file -> byId.getValue(file.id).let { file.copy(fileName = it.displayName, mimeType = it.mimeType) } })
    val files = item.attachments.filter { byId[it.id]?.role == EmbeddedWalletContent.AssetRole.ATTACHMENT }
    val inlineImageIds = byId.filterValues { it.role == EmbeddedWalletContent.AssetRole.INLINE_IMAGE }.keys
}

@Composable
internal fun PasswordEmbeddedWalletDetails(entry: VaultEntry, state: VaultAppState?, detailScope: PasswordDetailScope? = null) {
    PasswordEmbeddedDetails(entry, state, noteOnly = false, detailScope)
}

@Composable
internal fun PasswordEmbeddedNoteDetails(entry: VaultEntry, state: VaultAppState?, detailScope: PasswordDetailScope? = null) {
    PasswordEmbeddedDetails(entry, state, noteOnly = true, detailScope)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PasswordEmbeddedDetails(entry: VaultEntry, state: VaultAppState?, noteOnly: Boolean, detailScope: PasswordDetailScope?) {
    val fields = remember(entry.customFields, noteOnly) { entry.customFields.filter {
        EmbeddedWalletContent.isMetadata(it.title) &&
            (it.title == EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.NOTE)) == noteOnly
    } }
    if (state == null) { PasswordEmbeddedWalletFieldDetails(fields); return }
    val contentScope = detailScope ?: resolvePasswordDetailScope(entry, state.entries)
    if (!state.isUnlocked || state.selectedEntryId != contentScope.navigationEntry.id || entry != contentScope.contentOwner || !contentScope.matches(state.entries)) return
    val paymentTitle = stringResource(Res.string.payment_info)
    val addressTitle = stringResource(Res.string.address_info)
    val snapshots = remember(entry, paymentTitle, addressTitle, noteOnly) {
        passwordDetailWalletSnapshots(entry, paymentTitle, addressTitle)
            .filter { (it.kind == EmbeddedWalletContent.Kind.NOTE) == noteOnly }
    }
    val models = remember(entry, snapshots) { snapshots.map { snapshot -> snapshot to runCatching { PasswordWalletDetailModel(snapshot, entry) } } }
    val wallets = models.filter { it.first.kind != EmbeddedWalletContent.Kind.NOTE }.mapNotNull { it.second.getOrNull() }
    val preserved = fields.any { field ->
        val read = EmbeddedWalletContent.read(field.value)
        read !is EmbeddedWalletContent.ReadResult.Available || field.title != EmbeddedWalletContent.fieldName(read.snapshot.kind) ||
            entry.customFields.count { it.title == field.title } != 1
    } || models.any { it.second.isFailure }
    key(contentScope, state.passwordDetailGeneration) {
        var selected by remember { mutableStateOf<PasswordWalletDetailModel?>(null) }
        var openStack by rememberSaveable(entry.id) { mutableStateOf(false) }
        var focused by rememberSaveable(entry.id) { mutableStateOf(wallets.firstOrNull()?.item?.id) }
        var origin by remember { mutableStateOf<Rect?>(null) }
        var coverVisible by remember { mutableStateOf(true) }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (wallets.size == 1) PasswordWalletDetailFace(wallets.single(), entry, state, contentScope,
                Modifier.fillMaxWidth().aspectRatio(85.6f / 53.98f).testTag("password_wallet_cover").clickable { selected = wallets.single() })
            else if (wallets.size > 1) {
                val cover = wallets.firstOrNull { it.item.id == focused } ?: wallets.first()
                Box(Modifier.fillMaxWidth().padding(bottom = 14.dp).testTag("password_wallet_stack").combinedClickable(
                    onClick = { openStack = true }, onLongClick = { openStack = true })) {
                    Box(Modifier.fillMaxWidth().aspectRatio(85.6f / 53.98f).testTag("password_wallet_cover")
                        .onGloballyPositioned { origin = it.boundsInWindow() }) {
                        WalletStackBackplates((wallets.size - 1).coerceAtMost(3), Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (coverVisible) 1f else 0f }) {
                            PasswordWalletDetailFace(cover, entry, state, contentScope, Modifier.fillMaxSize())
                            Surface(Modifier.align(Alignment.TopEnd).padding(8.dp), shape = MaterialTheme.shapes.extraLarge,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f)) {
                                Text(stringResource(Res.string.migration_wallet_wallet_stack_count, wallets.size), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            models.filter { it.first.kind == EmbeddedWalletContent.Kind.NOTE }.forEach { (_, result) -> result.getOrNull()?.let { model ->
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
                    modifier = Modifier.fillMaxWidth().testTag("password_embedded_note_preview").rowAction { selected = model },
                ) {
                    ListItem(
                        headlineContent = { Text(model.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(stringResource(Res.string.embedded_wallet_independent_assets, model.snapshot.assets.size)) },
                        leadingContent = { Icon(MonicaIcons.Field.notes, null) },
                        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                    )
                }
            } }
            if (preserved) PasswordDetailSurface(stringResource(Res.string.migration_content_block_unavailable)) {
                Text(stringResource(Res.string.migration_content_block_preserved))
            }
        }
        if (openStack && wallets.size > 1) FullScreenDialog(onDismissRequest = { openStack = false; coverVisible = true }) {
            WalletStackOverlayHost {
                val cards = wallets.map { it.item }
                val stack = VaultWalletStack("embedded:${entry.id}", cards.map { it.id }, focused ?: cards.first().id)
                WalletStackBrowser(stack, cards, state, originBounds = origin, initialCardId = focused ?: cards.first().id, animateEntrance = true,
                    onOpened = { coverVisible = false }, onFocusedCardChanged = { focused = it }, onCollapseStart = { focused = it },
                    onRevealCover = { coverVisible = true }, onDismiss = { openStack = false; coverVisible = true },
                    onOpenCard = { card -> selected = wallets.single { it.item.id == card.id } }, onManage = null,
                    title = stringResource(Res.string.embedded_wallet_detail_title), reduceAnimations = state.reduceAnimations,
                    loopEnabled = state.walletStackLoopEnabled,
                    cardFace = { card, modifier -> PasswordWalletDetailFace(wallets.single { it.item.id == card.id }, entry, state, contentScope, modifier) })
            }
            selected?.let { model -> PasswordWalletDetailDialog(model, entry, state, contentScope) { selected = null } }
        } else selected?.let { model -> PasswordWalletDetailDialog(model, entry, state, contentScope) { selected = null } }
    }
}

@Composable
private fun PasswordWalletDetailFace(model: PasswordWalletDetailModel, entry: VaultEntry, state: VaultAppState, detailScope: PasswordDetailScope, modifier: Modifier) {
    val access = remember(detailScope, model.snapshot.encode(), state.passwordDetailGeneration) { state.createEmbeddedWalletDetailAccess(entry, model.assets, detailScope) }
    DisposableEffect(access) { onDispose { access.close() } }
    if (access.isCurrent) WalletStackFace(model.item, state, modifier, elevation = 0.dp, readAttachment = access::read)
}

@Composable
private fun PasswordWalletDetailDialog(model: PasswordWalletDetailModel, entry: VaultEntry, state: VaultAppState, detailScope: PasswordDetailScope, onClose: () -> Unit) {
    val access = remember(detailScope, model.snapshot.encode(), state.passwordDetailGeneration) { state.createEmbeddedWalletDetailAccess(entry, model.assets, detailScope) }
    DisposableEffect(access) { onDispose { access.close() } }
    val scope = rememberCoroutineScope()
    var exportFailed by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    val export: (String) -> Unit = { id -> if (!exporting && access.isCurrent) scope.launch {
        exporting = true; exportFailed = false
        try { access.export(id) } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (access.isCurrent) exportFailed = true }
        finally { exporting = false }
    }; Unit }
    if (!access.isCurrent) return
    FullScreenDialog(onDismissRequest = onClose) {
        PlatformBackHandler { onClose() }
        Box(Modifier.fillMaxSize().testTag("embedded_wallet_detail_${model.snapshot.kind.name}")) {
            if (model.snapshot.kind == EmbeddedWalletContent.Kind.NOTE) NoteDetailContent(model.item, access.isCurrent,
                readAttachment = access::read, onExportAttachment = export, onBack = onClose, attachmentOwnerId = entry.id,
                inlineImageAttachmentIds = model.inlineImageIds, fileAttachments = model.files,
                attachmentIsCurrent = { access.isCurrent }, onSaveAttachment = access::export, attachmentOwnerKey = access)
            else MigratedWalletDetail(model.item, state, embeddedAccess = WalletEmbeddedDetailAccess(entry.id, access::read, export, model.files, onClose,
                isCurrent = { access.isCurrent }, save = access::export, ownerKey = access))
            if (exporting) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth())
            if (exportFailed) Surface(Modifier.align(Alignment.BottomCenter).padding(16.dp), color = MaterialTheme.colorScheme.errorContainer) {
                Text(stringResource(Res.string.embedded_wallet_detail_export_failed), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
