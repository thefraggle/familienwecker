package de.familienwecker.famwake.ui.screens

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.familienwecker.famwake.R
import de.familienwecker.famwake.ui.components.FamWakeBanner
import de.familienwecker.famwake.ui.components.FamWakeBannerSeverity
import de.familienwecker.famwake.ui.components.FamWakeSectionCard
import de.familienwecker.famwake.ui.components.FamWakeSpacing
import de.familienwecker.famwake.ui.components.bounceClick
import de.familienwecker.famwake.ui.theme.LocalDarkTheme
import de.familienwecker.famwake.ui.viewmodel.*
import de.familienwecker.famwake.util.findActivity

@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun FamilySetupScreen(
    viewModel: FamilyViewModel,
    onSetupComplete: () -> Unit,
    onLogout: () -> Unit,
    onNavigateToLogin: () -> Unit = {},
    isAnonymous: Boolean = false
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    BackHandler {
        context.findActivity()?.finish()
    }

    var isCreateMode by remember { mutableStateOf(true) }
    var familyName by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var isClipboardCodeDetected by remember { mutableStateOf(false) }

    fun readCodeFromClipboard(): String? {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val item = clip.getItemAt(0)?.text?.toString()?.trim()?.uppercase()
                if (item != null && item.matches(Regex("^[A-Z0-9]{6}$"))) {
                    item
                } else null
            } else null
        } catch (_: Exception) {
            null
        }
    }

    val pendingJoinCode by viewModel.pendingJoinCode.collectAsStateWithLifecycle()
    val pendingPlanImport by viewModel.pendingPlanImport.collectAsStateWithLifecycle()
    val familyId by viewModel.familyId.collectAsStateWithLifecycle()
    var selectedClaimIndex by remember(pendingPlanImport) { mutableStateOf<Int?>(if (pendingPlanImport != null) 0 else null) }
    val defaultImportFamilyName = stringResource(R.string.setup_default_family_name)

    fun readPlanFromClipboard(): de.familienwecker.famwake.model.ImportedPlan? {
        return try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val item = clip.getItemAt(0)?.text?.toString()
                de.familienwecker.famwake.model.PlanImportCodec.parseClipboardText(item)
            } else null
        } catch (_: Exception) {
            null
        }
    }

    LaunchedEffect(Unit) {
        val detectedPlan = if (pendingPlanImport == null) readPlanFromClipboard() else null
        if (detectedPlan != null) {
            viewModel.setPendingPlanImport(detectedPlan)
            isCreateMode = true
            if (familyName.isBlank()) familyName = defaultImportFamilyName
            return@LaunchedEffect
        }
        val detected = readCodeFromClipboard()
        if (detected != null && joinCode.isEmpty()) {
            joinCode = detected
            isCreateMode = false
            isClipboardCodeDetected = true
        }
    }

    LaunchedEffect(pendingPlanImport) {
        if (pendingPlanImport != null) {
            isCreateMode = true
            if (familyName.isBlank()) familyName = defaultImportFamilyName
        }
    }

    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()

    val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
    val isDarkTheme = when (themePreference) {
        "dark" -> true
        "light" -> false
        else -> LocalDarkTheme.current
    }
    val backgroundGradient = androidx.compose.ui.graphics.Brush.verticalGradient(
        colors = if (isDarkTheme) {
            listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.background)
        } else {
            listOf(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f), MaterialTheme.colorScheme.background)
        }
    )

    LaunchedEffect(pendingJoinCode, familyId) {
        val code = pendingJoinCode ?: return@LaunchedEffect
        if (familyId == null && !isLoading) {
            isLoading = true
            viewModel.joinFamily(code) { success ->
                isLoading = false
                viewModel.clearPendingJoinCode()
                if (success) onSetupComplete()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundGradient)
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(
                        buildAnnotatedString {
                            val appShortName = stringResource(R.string.app_name_short)
                            val prefix = stringResource(R.string.app_name_brand_prefix)
                            val suffix = appShortName.removePrefix(prefix).trim()
                            withStyle(style = SpanStyle(fontWeight = FontWeight.ExtraBold)) {
                                append(prefix)
                            }
                            if (suffix.isNotEmpty()) {
                                withStyle(style = SpanStyle(fontWeight = FontWeight.Normal)) {
                                    append(" $suffix")
                                }
                            }
                        }
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FamWakeSectionCard(
                    isDarkTheme = isDarkTheme,
                    contentSpacing = FamWakeSpacing.lg
                ) {
                    PrimaryTabRow(
                        selectedTabIndex = if (isCreateMode) 0 else 1,
                        containerColor = Color.Transparent,
                        divider = {}
                    ) {
                        Tab(selected = isCreateMode, onClick = { isCreateMode = true }) {
                            Text(stringResource(R.string.setup_create_tab), modifier = Modifier.padding(14.dp))
                        }
                        Tab(selected = !isCreateMode, onClick = { isCreateMode = false }) {
                            Text(stringResource(R.string.setup_join_tab), modifier = Modifier.padding(14.dp))
                        }
                    }

                    Crossfade(targetState = isCreateMode, label = "SetupMode") { mode ->
                        if (mode) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(FamWakeSpacing.lg)
                            ) {
                                val activePlan = pendingPlanImport
                                if (activePlan != null) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.setup_import_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.setup_import_desc,
                                                    activePlan.members.size,
                                                    activePlan.globalBufferMinutes
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            activePlan.members.forEach { m ->
                                                val leaveStr = "${m.leaveHomeTime.hour.toString().padStart(2, '0')}:${m.leaveHomeTime.minute.toString().padStart(2, '0')}"
                                                Text(
                                                    text = "• ${m.name} · $leaveStr · ${m.bathroomDurationMinutes} min",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = stringResource(R.string.setup_import_pick_profile),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(top = 4.dp)
                                            )
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                activePlan.members.forEachIndexed { idx, m ->
                                                    FilterChip(
                                                        selected = selectedClaimIndex == idx,
                                                        onClick = { selectedClaimIndex = idx },
                                                        label = { Text(m.name, maxLines = 1) }
                                                    )
                                                }
                                                FilterChip(
                                                    selected = selectedClaimIndex == null,
                                                    onClick = { selectedClaimIndex = null },
                                                    label = { Text(stringResource(R.string.setup_import_pick_none), maxLines = 1) }
                                                )
                                            }
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = familyName,
                                    onValueChange = { familyName = it },
                                    label = { Text(stringResource(R.string.setup_family_name)) },
                                    leadingIcon = { Icon(Icons.Default.Home, contentDescription = null) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                                )

                                val createInteractionSource = remember { MutableInteractionSource() }
                                Button(
                                    onClick = {
                                        isLoading = true
                                        if (activePlan != null) {
                                            viewModel.importWebPlan(familyName, activePlan, selectedClaimIndex) { success ->
                                                isLoading = false
                                                if (success) onSetupComplete()
                                            }
                                        } else {
                                            viewModel.createFamily(familyName) { success ->
                                                isLoading = false
                                                if (success) onSetupComplete()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .bounceClick(createInteractionSource),
                                    interactionSource = createInteractionSource,
                                    enabled = familyName.isNotBlank() && !isLoading
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Text(
                                            stringResource(
                                                if (activePlan != null) R.string.setup_import_confirm_button
                                                else R.string.setup_create_button
                                            ),
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                    }
                                }
                                if (activePlan != null) {
                                    TextButton(
                                        onClick = { viewModel.clearPendingPlanImport() },
                                        enabled = !isLoading,
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    ) {
                                        Text(stringResource(R.string.setup_import_dismiss_button))
                                    }
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(FamWakeSpacing.md)
                            ) {
                                OutlinedTextField(
                                    value = joinCode,
                                    onValueChange = { input ->
                                        val sanitized = input.filter { it.isLetterOrDigit() }.uppercase()
                                        if (sanitized.length <= 6) {
                                            if (sanitized != joinCode) {
                                                isClipboardCodeDetected = false
                                            }
                                            joinCode = sanitized
                                        }
                                    },
                                    label = { Text(stringResource(R.string.setup_join_code_label)) },
                                    leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.titleMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        letterSpacing = 2.sp,
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    supportingText = { Text("${joinCode.length}/6") },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text(stringResource(R.string.setup_join_code_placeholder)) },
                                    trailingIcon = {
                                        IconButton(
                                            onClick = {
                                                val detected = readCodeFromClipboard()
                                                if (detected != null) {
                                                    joinCode = detected
                                                    isClipboardCodeDetected = true
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.ContentPaste,
                                                contentDescription = stringResource(R.string.setup_paste_clipboard),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Characters,
                                        autoCorrectEnabled = false,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                                )

                                if (isClipboardCodeDetected && joinCode.length == 6) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = stringResource(R.string.setup_clipboard_code_detected, joinCode),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }

                                val joinInteractionSource = remember { MutableInteractionSource() }
                                Button(
                                    onClick = {
                                        isLoading = true
                                        viewModel.joinFamily(joinCode) { success ->
                                            isLoading = false
                                            if (success) onSetupComplete()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                                        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .bounceClick(joinInteractionSource),
                                    interactionSource = joinInteractionSource,
                                    enabled = joinCode.length == 6 && !isLoading
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Text(stringResource(R.string.setup_join_button), style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                        }
                    }

                    errorMessage?.let { error ->
                        FamWakeBanner(
                            text = error.asString(),
                            severity = FamWakeBannerSeverity.Error,
                            isDarkTheme = isDarkTheme,
                            onDismiss = { viewModel.clearError() }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(FamWakeSpacing.lg))

                if (isAnonymous) {
                    FamWakeBanner(
                        title = stringResource(R.string.anonymous_warning_title),
                        text = stringResource(R.string.anonymous_warning_desc),
                        severity = FamWakeBannerSeverity.Info,
                        isDarkTheme = isDarkTheme,
                        actionLabel = stringResource(R.string.settings_anonymous_login_button),
                        onAction = onNavigateToLogin
                    )
                } else {
                    val logoutInteractionSource = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = onLogout,
                        modifier = Modifier.fillMaxWidth().bounceClick(logoutInteractionSource),
                        interactionSource = logoutInteractionSource,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.settings_logout))
                    }
                }
            }
        }
    }
}
