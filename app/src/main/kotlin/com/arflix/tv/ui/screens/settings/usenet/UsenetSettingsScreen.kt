package com.arflix.tv.ui.screens.settings.usenet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.arflix.tv.R
import com.arflix.tv.data.usenet.NewznabIndexer
import com.arflix.tv.data.usenet.UsenetQualityFilter
import com.arflix.tv.data.usenet.UsenetSource
import com.arflix.tv.data.usenet.UsenetServerConfig
import com.arflix.tv.ui.components.SettingsToggleRow
import com.arflix.tv.ui.screens.settings.InputField
import com.arflix.tv.ui.screens.settings.InputModal
import com.arflix.tv.ui.screens.settings.ToggleField
import com.arflix.tv.ui.skin.resolveAccentColor
import com.arflix.tv.ui.theme.AccentYellow
import com.arflix.tv.ui.theme.ArflixTypography
import com.arflix.tv.ui.theme.ErrorRed
import com.arflix.tv.ui.theme.SuccessGreen
import com.arflix.tv.ui.theme.TextPrimary
import com.arflix.tv.ui.theme.TextSecondary
import com.arflix.tv.ui.theme.appBackgroundDark
import com.arflix.tv.ui.theme.contrastingContentColor
import com.arflix.tv.util.LocalDeviceType

/**
 * Settings > Usenet: the user's news server (provider) and Newznab indexers. Both are needed:
 * the indexer finds NZBs for a title, the provider serves the articles they list.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun UsenetSettingsScreen(
    onBack: () -> Unit,
    showHeader: Boolean = true,
    viewModel: UsenetSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsState()
    val serverChecks by viewModel.serverChecks.collectAsState()
    val indexerChecks by viewModel.indexerChecks.collectAsState()
    val isMobile = LocalDeviceType.current.isTouchDevice()

    // null = closed, -1 = new provider, else the index being edited.
    var editServerIndex by remember { mutableStateOf<Int?>(null) }
    // null = closed, "" = new indexer, else the id being edited.
    var editIndexerId by remember { mutableStateOf<String?>(null) }

    if (showHeader && editServerIndex == null && editIndexerId == null) BackHandler { onBack() }

    val firstRow = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!isMobile) runCatching { firstRow.requestFocus() } }
    // A phone or tablet driven with a D-pad or keyboard starts without a focused row: the first key
    // press then lands on the first row, with a visible focus ring.
    val inputMode = LocalInputModeManager.current
    LaunchedEffect(inputMode.inputMode) {
        if (inputMode.inputMode == InputMode.Keyboard) runCatching { firstRow.requestFocus() }
    }

    val rootModifier = if (showHeader) Modifier.fillMaxSize().background(appBackgroundDark()) else Modifier.fillMaxWidth()
    val padding = if (isMobile && !showHeader) PaddingValues(horizontal = 20.dp, vertical = 8.dp) else PaddingValues(horizontal = 32.dp, vertical = 24.dp)

    Box(modifier = rootModifier) {
        // Embedded in the phone settings page, the page scrolls already: a second scroller would be
        // measured with unbounded height and crash.
        Column(
            modifier = if (showHeader) {
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
            } else {
                Modifier.fillMaxWidth().padding(padding)
            },
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showHeader) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    var backFocused by remember { mutableStateOf(false) }
                    val backAccent = resolveAccentColor(fallback = AccentYellow)
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .onFocusChanged { backFocused = it.isFocused }
                            .background(if (backFocused) Color.White.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(10.dp))
                            .border(if (backFocused) 2.dp else 0.dp, if (backFocused) backAccent else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable { onBack() }
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = TextPrimary
                        )
                    }
                    val headerAccent = resolveAccentColor(fallback = AccentYellow)
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .background(headerAccent.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                            .border(1.dp, headerAccent.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                            .padding(8.dp)
                    ) {
                        Icon(imageVector = Icons.Default.Cloud, contentDescription = null, tint = headerAccent, modifier = Modifier.size(20.dp))
                    }
                    Text(text = stringResource(R.string.usenet_title), style = ArflixTypography.sectionTitle, color = TextPrimary)
                }
            }
            Text(
                text = stringResource(R.string.usenet_intro),
                style = ArflixTypography.caption.copy(fontSize = 13.sp),
                color = TextSecondary,
                modifier = Modifier.widthIn(max = 720.dp)
            )
            Spacer(Modifier.height(6.dp))

            var enabledFocused by remember { mutableStateOf(false) }
            SettingsToggleRow(
                icon = Icons.Default.Cloud,
                title = stringResource(R.string.usenet_enabled),
                subtitle = "",
                isEnabled = settings.enabled,
                isFocused = enabledFocused,
                onToggle = { viewModel.setEnabled(it) },
                modifier = Modifier
                    .widthIn(max = 900.dp)
                    .focusRequester(firstRow)
                    .onFocusChanged { enabledFocused = it.isFocused }
            )

            SectionLabel(stringResource(R.string.usenet_providers))
            val providers = settings.providers
            if (providers.isEmpty()) {
                UsenetRow(
                    title = stringResource(R.string.usenet_provider_not_set),
                    value = stringResource(R.string.usenet_set_up),
                    icon = Icons.Default.Dns,
                    onClick = { editServerIndex = -1 }
                )
            }
            providers.forEachIndexed { index, server ->
                val check = serverChecks[index] ?: UsenetCheck.Idle
                val role = stringResource(if (server.backup) R.string.usenet_provider_backup_tag else R.string.usenet_provider_main_tag)
                val details = listOfNotNull(
                    if (server.ssl) "SSL" else null,
                    server.username.takeIf { u -> u.isNotBlank() },
                    stringResource(R.string.usenet_connections_count, server.connections)
                ).joinToString(" · ")
                UsenetRow(
                    title = "${server.host}:${server.port}",
                    subtitle = "$role · " + checkText(check).ifBlank { details },
                    subtitleColor = checkColor(check),
                    value = stringResource(R.string.usenet_edit),
                    icon = Icons.Default.Dns,
                    onClick = { editServerIndex = index }
                )
            }
            if (providers.isNotEmpty()) {
                UsenetRow(
                    title = stringResource(R.string.usenet_add_provider),
                    subtitle = stringResource(R.string.usenet_add_provider_desc),
                    value = "",
                    icon = Icons.Default.Add,
                    onClick = { editServerIndex = -1 }
                )
                UsenetRow(
                    title = stringResource(if (providers.size > 1) R.string.usenet_test_connections else R.string.usenet_test_connection),
                    value = "",
                    icon = Icons.Default.Refresh,
                    onClick = { viewModel.testAllServers() }
                )
            }

            SectionLabel(stringResource(R.string.usenet_indexers))
            settings.indexers.forEach { idx ->
                val check = indexerChecks[idx.id] ?: UsenetCheck.Idle
                UsenetRow(
                    title = idx.name,
                    subtitle = checkText(check).ifBlank { idx.url },
                    subtitleColor = checkColor(check),
                    value = stringResource(R.string.usenet_edit),
                    icon = Icons.Default.Search,
                    onClick = { editIndexerId = idx.id }
                )
            }
            UsenetRow(
                title = stringResource(R.string.usenet_add_indexer),
                value = "",
                icon = Icons.Default.Add,
                onClick = { editIndexerId = "" }
            )

            QualitySection(settings.quality, viewModel::updateQuality)

            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.usenet_note_supported),
                style = ArflixTypography.caption.copy(fontSize = 12.sp),
                color = TextSecondary.copy(alpha = 0.75f),
                modifier = Modifier.widthIn(max = 720.dp)
            )
            Spacer(Modifier.height(24.dp))
        }

        editServerIndex?.let { index ->
            val existing = settings.providers.getOrNull(index)
            ServerDialog(
                initial = existing,
                canMoveToTop = existing != null && index > 0,
                onSave = { config, moveToTop ->
                    viewModel.saveServer(index.takeIf { existing != null }, config, moveToTop)
                    editServerIndex = null
                },
                onDismiss = { editServerIndex = null }
            )
        }
        editIndexerId?.let { id ->
            IndexerDialog(
                initial = settings.indexers.firstOrNull { it.id == id },
                onSave = { name, url, key ->
                    viewModel.saveIndexer(id.ifBlank { null }, name, url, key)
                    editIndexerId = null
                },
                onDismiss = { editIndexerId = null }
            )
        }
    }
}

@Composable
private fun checkText(check: UsenetCheck): String = when (check) {
    UsenetCheck.Idle -> ""
    UsenetCheck.Running -> stringResource(R.string.usenet_checking)
    UsenetCheck.Ok -> stringResource(R.string.usenet_check_ok)
    is UsenetCheck.Failed -> check.message
}

private fun checkColor(check: UsenetCheck): Color = when (check) {
    UsenetCheck.Ok -> SuccessGreen
    is UsenetCheck.Failed -> ErrorRed
    else -> TextSecondary
}

@Composable
private fun ServerDialog(
    initial: UsenetServerConfig?,
    canMoveToTop: Boolean,
    onSave: (UsenetServerConfig?, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var host by remember { mutableStateOf(initial?.host.orEmpty()) }
    var port by remember { mutableStateOf((initial?.port ?: 563).toString()) }
    var ssl by remember { mutableStateOf(initial?.ssl ?: true) }
    var user by remember { mutableStateOf(initial?.username.orEmpty()) }
    var pass by remember { mutableStateOf(initial?.password.orEmpty()) }
    var conns by remember { mutableStateOf((initial?.connections ?: 8).toString()) }
    var backup by remember { mutableStateOf(initial?.backup ?: false) }
    var moveToTop by remember { mutableStateOf(false) }
    InputModal(
        title = stringResource(R.string.usenet_provider),
        supportingText = stringResource(R.string.usenet_provider_help) +
            if (initial != null) "\n\n" + stringResource(R.string.usenet_provider_remove_hint) else "",
        fields = listOf(
            InputField(stringResource(R.string.usenet_label_host), host, placeholder = "news.example.com", onValueChange = { host = it }),
            InputField(stringResource(R.string.usenet_label_port), port, placeholder = "563", onValueChange = { port = it.filter(Char::isDigit) }),
            InputField(stringResource(R.string.settings_label_username), user, onValueChange = { user = it }),
            InputField(stringResource(R.string.settings_label_password), pass, isSecret = true, onValueChange = { pass = it }),
            InputField(stringResource(R.string.usenet_label_connections), conns, placeholder = "8", helper = stringResource(R.string.usenet_connections_help), onValueChange = { conns = it.filter(Char::isDigit) })
        ),
        toggleFields = listOf(
            ToggleField(stringResource(R.string.usenet_label_ssl), ssl) { on ->
                ssl = on
                // Follow the usual ports when the user hasn't picked their own.
                if (port == "563" && !on) port = "119" else if (port == "119" && on) port = "563"
            },
            ToggleField(stringResource(R.string.usenet_label_backup), backup) { backup = it }
        ) + if (canMoveToTop) listOf(
            ToggleField(stringResource(R.string.usenet_label_move_top), moveToTop) { moveToTop = it }
        ) else emptyList(),
        onConfirm = {
            val h = host.trim().removePrefix("nntps://").removePrefix("nntp://").substringBefore('/')
            if (h.isNotBlank()) {
                onSave(
                    UsenetServerConfig(
                        host = h,
                        port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: if (ssl) 563 else 119,
                        ssl = ssl,
                        username = user.trim(),
                        password = pass,
                        connections = (conns.toIntOrNull() ?: 8).coerceIn(1, 50),
                        backup = backup
                    ),
                    moveToTop
                )
            } else if (initial != null) onSave(null, false) else onDismiss()
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun IndexerDialog(initial: NewznabIndexer?, onSave: (String, String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var url by remember { mutableStateOf(initial?.url.orEmpty()) }
    var key by remember { mutableStateOf(initial?.apiKey.orEmpty()) }
    InputModal(
        title = stringResource(if (initial == null) R.string.usenet_add_indexer else R.string.usenet_edit_indexer),
        supportingText = stringResource(R.string.usenet_indexer_help) +
            if (initial != null) "\n\n" + stringResource(R.string.usenet_indexer_remove_hint) else "",
        fields = listOf(
            InputField(stringResource(R.string.usenet_label_indexer_name), name, placeholder = "My indexer", onValueChange = { name = it }),
            InputField(stringResource(R.string.usenet_label_indexer_url), url, placeholder = "https://api.indexer.example", onValueChange = { url = it }),
            InputField(stringResource(R.string.usenet_label_api_key), key, isSecret = true, onValueChange = { key = it })
        ),
        onConfirm = {
            if (url.isBlank() && initial == null) onDismiss() else onSave(name.trim(), url.trim(), key.trim())
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun QualitySection(quality: UsenetQualityFilter, update: ((UsenetQualityFilter) -> UsenetQualityFilter) -> Unit) {
    val any = stringResource(R.string.usenet_quality_any)
    val resolutions = listOf("") + UsenetQualityFilter.RESOLUTIONS.reversed() // "", SD, 720p, 1080p, 4K
    fun <T> next(list: List<T>, current: T): T = list[(list.indexOf(current) + 1).mod(list.size)]

    SectionLabel(stringResource(R.string.usenet_quality))
    Text(
        text = stringResource(R.string.usenet_quality_desc),
        style = ArflixTypography.caption.copy(fontSize = 12.sp),
        color = TextSecondary,
        modifier = Modifier.widthIn(max = 720.dp).padding(bottom = 2.dp)
    )
    UsenetRow(
        title = stringResource(R.string.usenet_quality_min_res),
        value = quality.minResolution.ifBlank { any },
        onClick = { update { it.copy(minResolution = next(resolutions, it.minResolution)) } }
    )
    UsenetRow(
        title = stringResource(R.string.usenet_quality_max_res),
        value = quality.maxResolution.ifBlank { any },
        onClick = { update { it.copy(maxResolution = next(resolutions, it.maxResolution)) } }
    )
    val sources = listOf("") + UsenetSource.ALL.filterNot { it == UsenetSource.CAM }
    UsenetRow(
        title = stringResource(R.string.usenet_quality_source),
        subtitle = stringResource(R.string.usenet_quality_source_desc),
        value = quality.preferredSource.ifBlank { stringResource(R.string.usenet_quality_none) },
        onClick = { update { it.copy(preferredSource = next(sources, it.preferredSource)) } }
    )
    val languages = listOf(UsenetQualityFilter.LANGUAGE_AUTO, "") + UsenetQualityFilter.LANGUAGES
    UsenetRow(
        title = stringResource(R.string.usenet_quality_language),
        subtitle = stringResource(R.string.usenet_quality_language_desc),
        value = when (quality.language) {
            UsenetQualityFilter.LANGUAGE_AUTO -> stringResource(R.string.usenet_quality_language_auto)
            "" -> any
            else -> languageName(quality.language)
        },
        onClick = { update { it.copy(language = next(languages, it.language.takeIf { l -> l in languages } ?: UsenetQualityFilter.LANGUAGE_AUTO)) } }
    )
    val minSizes = listOf(0, 300, 1024, 2048, 5120)
    UsenetRow(
        title = stringResource(R.string.usenet_quality_min_size),
        value = sizeLabel(quality.minSizeMb, any),
        icon = Icons.Default.Storage,
        onClick = { update { it.copy(minSizeMb = next(minSizes, it.minSizeMb.takeIf { v -> v in minSizes } ?: 0)) } }
    )
    val maxSizes = listOf(0, 2048, 5120, 10240, 20480, 40960, 61440)
    UsenetRow(
        title = stringResource(R.string.usenet_quality_max_size),
        value = sizeLabel(quality.maxSizeMb, any),
        icon = Icons.Default.Storage,
        onClick = { update { it.copy(maxSizeMb = next(maxSizes, it.maxSizeMb.takeIf { v -> v in maxSizes } ?: 0)) } }
    )
    UsenetRow(
        title = stringResource(R.string.usenet_quality_hide_cam),
        value = stringResource(if (quality.hideCam) R.string.on else R.string.off),
        onClick = { update { it.copy(hideCam = !it.hideCam) } }
    )
    val sorts = listOf(UsenetQualityFilter.SORT_QUALITY, UsenetQualityFilter.SORT_SIZE_DESC, UsenetQualityFilter.SORT_SIZE_ASC)
    UsenetRow(
        title = stringResource(R.string.usenet_quality_sort),
        value = stringResource(
            when (quality.sort) {
                UsenetQualityFilter.SORT_SIZE_DESC -> R.string.usenet_quality_sort_largest
                UsenetQualityFilter.SORT_SIZE_ASC -> R.string.usenet_quality_sort_smallest
                else -> R.string.usenet_quality_sort_best
            }
        ),
        onClick = { update { it.copy(sort = next(sorts, it.sort.takeIf { s -> s in sorts } ?: UsenetQualityFilter.SORT_QUALITY)) } }
    )
}

/** The language's own name in the app's language ("de" -> "Deutsch" / "German"). */
private fun languageName(code: String): String {
    val locale = java.util.Locale.forLanguageTag(code)
    return locale.getDisplayLanguage(java.util.Locale.getDefault()).ifBlank { code }
        .replaceFirstChar { it.uppercase() }
}

private fun sizeLabel(mb: Int, any: String): String = when {
    mb <= 0 -> any
    mb < 1024 -> "$mb MB"
    else -> "${mb / 1024} GB"
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = ArflixTypography.label.copy(fontSize = 12.sp, letterSpacing = 1.sp),
        color = TextSecondary,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp)
    )
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun UsenetRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    subtitleColor: Color = TextSecondary,
    icon: ImageVector = Icons.Default.Tune
) {
    var focused by remember { mutableStateOf(false) }
    val accent = resolveAccentColor(fallback = AccentYellow)
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 900.dp)
            .onFocusChanged { focused = it.isFocused }
            .background(if (focused) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f), shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) accent else Color.Transparent, shape)
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = ArflixTypography.cardTitle.copy(fontSize = 16.sp),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = ArflixTypography.caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (value.isNotBlank()) {
            Spacer(Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .background(if (focused) accent else accent.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                    .border(1.dp, accent.copy(alpha = if (focused) 0.85f else 0.32f), RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = value.uppercase(),
                    style = ArflixTypography.label.copy(fontSize = 11.sp, letterSpacing = 0.5.sp),
                    color = if (focused) contrastingContentColor(accent) else accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
