package de.familienwecker.famwake.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.AccessAlarm
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Bathtub
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FreeBreakfast
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.familienwecker.famwake.R
import de.familienwecker.famwake.model.DayProfile
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.defaultLegacyMemberDayProfiles
import de.familienwecker.famwake.model.defaultNewMemberDayProfiles
import de.familienwecker.famwake.model.selectActiveTooltipKey
import de.familienwecker.famwake.model.toJavaLocalTime
import de.familienwecker.famwake.model.toKmpLocalTime
import de.familienwecker.famwake.model.togglePresetDays
import de.familienwecker.famwake.ui.components.FamWakeBanner
import de.familienwecker.famwake.ui.components.FamWakeBannerSeverity
import de.familienwecker.famwake.ui.components.FamWakeDivider
import de.familienwecker.famwake.ui.components.FamWakeSectionCard
import de.familienwecker.famwake.ui.components.FamWakeSpacing
import de.familienwecker.famwake.ui.components.FamWakeStepper
import de.familienwecker.famwake.ui.components.FamWakeToggleRow
import de.familienwecker.famwake.ui.components.TooltipBubble
import de.familienwecker.famwake.ui.components.bounceClick
import de.familienwecker.famwake.ui.components.isReducedMotionEnabled
import de.familienwecker.famwake.ui.theme.LocalDarkTheme
import de.familienwecker.famwake.ui.viewmodel.*
import de.familienwecker.famwake.util.findActivity
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val WEEKDAY_KEYS = 1..7

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddMemberScreen(
    viewModel: FamilyViewModel,
    memberId: String? = null,
    initialDay: Int? = null,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val members by viewModel.members.collectAsStateWithLifecycle()
    val memberToEdit = remember(memberId, members) { members.find { it.id == memberId } }
    val tooltipsEnabled by viewModel.tooltipsEnabled.collectAsStateWithLifecycle()
    val tooltipWeekdaysSeen by viewModel.tooltipWeekdaysSeen.collectAsStateWithLifecycle()
    val tooltipWakeWindowSeen by viewModel.tooltipWakeWindowSeen.collectAsStateWithLifecycle()
    val tooltipBathroomSeen by viewModel.tooltipBathroomSeen.collectAsStateWithLifecycle()
    val tooltipBufferSeen by viewModel.tooltipBufferSeen.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val myMemberId by viewModel.myMemberId.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val offlineWriteHint by viewModel.offlineWriteHint.collectAsStateWithLifecycle()
    val globalBufferMinutes by viewModel.globalBufferMinutes.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current

    val initialName = remember(memberId) { memberToEdit?.name ?: "" }
    val initialDayProfiles = remember(memberId) {
        memberToEdit?.dayProfiles ?: if (memberToEdit != null) {
            defaultLegacyMemberDayProfiles(
                earliestWakeUp = memberToEdit.earliestWakeUp,
                latestWakeUp = memberToEdit.latestWakeUp,
                bathroomDurationMinutes = memberToEdit.bathroomDurationMinutes,
                wantsBreakfast = memberToEdit.wantsBreakfast,
                leaveHomeTime = memberToEdit.leaveHomeTime,
                breakfastDurationMinutes = memberToEdit.breakfastDurationMinutes,
                isSimpleMode = memberToEdit.isSimpleMode
            )
        } else {
            defaultNewMemberDayProfiles()
        }
    }

    var name by remember(memberId) { mutableStateOf(initialName) }
    var dayProfiles by remember(memberId) { mutableStateOf(initialDayProfiles) }
    val initialSelectedDay = remember(memberId, initialDayProfiles, initialDay) {
        if (initialDay != null && initialDay in 1..7) {
            initialDay
        } else {
            val today = java.time.LocalDate.now().dayOfWeek.value
            var targetDay = today
            if (initialDayProfiles[today]?.isActive != true) {
                for (offset in 1..6) {
                    val checkDay = (today - 1 + offset) % 7 + 1
                    if (initialDayProfiles[checkDay]?.isActive == true) {
                        targetDay = checkDay
                        break
                    }
                }
            }
            targetDay
        }
    }
    var selectedDay by remember(memberId, initialDay) { mutableStateOf(initialSelectedDay) }
    var showCopyDialog by remember { mutableStateOf(false) }
    var showDiscardConfirmDialog by remember { mutableStateOf(false) }
    var showNameError by remember { mutableStateOf(false) }

    val hasChanges by remember { derivedStateOf { name != initialName || dayProfiles != initialDayProfiles } }

    val handleBack = {
        if (hasChanges) {
            showDiscardConfirmDialog = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler(enabled = true) {
        when {
            showCopyDialog -> showCopyDialog = false
            showDiscardConfirmDialog -> showDiscardConfirmDialog = false
            else -> handleBack()
        }
    }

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

    val hasAtLeastOneActiveDay by remember { derivedStateOf { dayProfiles.values.any { it.isActive } } }
    val hasAnyValidationError by remember {
        derivedStateOf {
            dayProfiles.entries.any { (_, profile) ->
                profile.isActive && validateDayProfile(profile).isNotEmpty()
            }
        }
    }

    val activeTooltipKey = remember(
        tooltipsEnabled,
        tooltipWeekdaysSeen,
        tooltipWakeWindowSeen,
        tooltipBathroomSeen,
        tooltipBufferSeen
    ) {
        selectActiveTooltipKey(
            tooltipsEnabled = tooltipsEnabled,
            candidates = listOf(
                viewModel.tooltipKeyWeekdays to tooltipWeekdaysSeen,
                viewModel.tooltipKeyWakeWindow to tooltipWakeWindowSeen,
                viewModel.tooltipKeyBathroom to tooltipBathroomSeen,
                viewModel.tooltipKeyBuffer to tooltipBufferSeen
            )
        )
    }

    if (showCopyDialog) {
        val currentProfile = dayProfiles[selectedDay]
        val otherDays = WEEKDAY_KEYS.filter { it != selectedDay }
        val selectedTargets = remember { mutableStateMapOf<Int, Boolean>().apply { otherDays.forEach { put(it, false) } } }

        val workdays = (1..5).filter { it != selectedDay }.toSet()
        val weekend = (6..7).filter { it != selectedDay }.toSet()
        val allDays = otherDays.toSet()

        AlertDialog(
            onDismissRequest = { showCopyDialog = false },
            title = { Text(stringResource(R.string.add_member_copy_dialog_title)) },
            text = {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "${dayLabelShort(1)}–${dayLabelShort(5)}" to workdays,
                            "${dayLabelShort(6)}–${dayLabelShort(7)}" to weekend,
                            "${dayLabelShort(1)}–${dayLabelShort(7)}" to allDays
                        ).forEach { (presetLabel, presetDays) ->
                            val isPresetSelected = presetDays.isNotEmpty() && presetDays.all { selectedTargets[it] == true }
                            FilterChip(
                                selected = isPresetSelected,
                                onClick = {
                                    val newValue = !isPresetSelected
                                    presetDays.forEach { selectedTargets[it] = newValue }
                                },
                                label = {
                                    Text(
                                        text = presetLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    otherDays.forEach { day ->
                        val isChecked = selectedTargets[day] == true
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clickable { selectedTargets[day] = !isChecked },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { selectedTargets[day] = it }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(dayLabel(day))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (currentProfile != null) {
                        val updated = dayProfiles.toMutableMap()
                        selectedTargets.filter { it.value }.keys.forEach { d ->
                            updated[d] = currentProfile
                        }
                        dayProfiles = updated
                    }
                    showCopyDialog = false
                }) { Text(stringResource(R.string.add_member_copy_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showCopyDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }

    if (showDiscardConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirmDialog = false },
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardConfirmDialog = false
                        onNavigateBack()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.unsaved_changes_discard))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirmDialog = false }) {
                    Text(stringResource(R.string.unsaved_changes_keep))
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(backgroundGradient)
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            if (memberId == null) stringResource(R.string.add_member_title_add)
                            else stringResource(R.string.add_member_title_edit)
                        )
                    },
                    navigationIcon = {
                        val backInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = handleBack,
                            modifier = Modifier.bounceClick(backInteractionSource),
                            interactionSource = backInteractionSource
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back_desc))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.Transparent,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            bottomBar = {
                val unknownStr = stringResource(R.string.add_member_unknown)
                val saveInteractionSource = remember { MutableInteractionSource() }
                Button(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .height(56.dp)
                        .bounceClick(saveInteractionSource),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f),
                        disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    interactionSource = saveInteractionSource,
                    onClick = {
                        if (name.isBlank()) {
                            showNameError = true
                            return@Button
                        }
                        val refProfile = dayProfiles.values.firstOrNull { it.isActive }
                            ?: dayProfiles[1]
                            ?: dayProfiles.values.firstOrNull()
                        val memberToSave = FamilyMember(
                            id = memberId ?: java.util.UUID.randomUUID().toString(),
                            name = name.ifEmpty { unknownStr },
                            earliestWakeUp = refProfile?.earliestWakeUp ?: LocalTime.of(6, 0).toKmpLocalTime(),
                            latestWakeUp = refProfile?.latestWakeUp ?: LocalTime.of(7, 30).toKmpLocalTime(),
                            bathroomDurationMinutes = refProfile?.bathroomDurationMinutes ?: 20L,
                            wantsBreakfast = refProfile?.wantsBreakfast ?: true,
                            leaveHomeTime = refProfile?.leaveHomeTime,
                            breakfastDurationMinutes = refProfile?.breakfastDurationMinutes,
                            isPaused = memberToEdit?.isPaused ?: false,
                            isAwakeToday = memberToEdit?.isAwakeToday ?: false,
                            deviceAlarmEnabled = memberToEdit?.deviceAlarmEnabled,
                            lastResetDate = memberToEdit?.lastResetDate ?: "",
                            snoozeUntil = memberToEdit?.snoozeUntil,
                            snoozeCount = memberToEdit?.snoozeCount ?: 0,
                            claimedByUserId = memberToEdit?.claimedByUserId
                                ?: if (memberId != null && memberId == myMemberId) viewModel.currentUserId else null,
                            claimedByUserName = memberToEdit?.claimedByUserName
                                ?: if (memberId != null && memberId == myMemberId) viewModel.auth.currentUser?.displayName else null,
                            claimedByDeviceId = memberToEdit?.claimedByDeviceId
                                ?: if (memberId != null && memberId == myMemberId) viewModel.appSettings.deviceId else null,
                            createdAt = memberToEdit?.createdAt ?: System.currentTimeMillis(),
                            sequenceOrder = memberToEdit?.sequenceOrder ?: members.size,
                            dayProfiles = dayProfiles,
                            isSimpleMode = refProfile?.isSimpleMode ?: false
                        )
                        viewModel.addOrUpdateMember(memberToSave)
                        context.findActivity()?.let { viewModel.checkAndShowReview(it) }
                        onNavigateBack()
                    },
                    enabled = !hasAnyValidationError
                ) {
                    Text(stringResource(R.string.add_member_submit))
                }
            }
        ) { padding ->
            val scrollState = rememberScrollState()
            val reducedMotion = isReducedMotionEnabled()
            val infiniteTransition = rememberInfiniteTransition(label = "scrollHint")
            val animatedBounce by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 10f,
                animationSpec = infiniteRepeatable(
                    animation = androidx.compose.animation.core.tween(600, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "scrollHintBounce"
            )
            val scrollHintBounce = if (reducedMotion) 0f else animatedBounce

            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .padding(horizontal = FamWakeSpacing.lg)
                        .verticalScroll(scrollState),
                    verticalArrangement = Arrangement.spacedBy(FamWakeSpacing.lg)
                ) {
                    Spacer(modifier = Modifier.height(FamWakeSpacing.xs))

                    if (isOffline || offlineWriteHint != null) {
                        FamWakeBanner(
                            text = offlineWriteHint?.asString() ?: stringResource(R.string.offline_write_hint),
                            severity = FamWakeBannerSeverity.Warning,
                            isDarkTheme = isDarkTheme,
                            onDismiss = if (offlineWriteHint != null) { { viewModel.clearOfflineWriteHint() } } else null
                        )
                    }

                    errorMessage?.let { error ->
                        FamWakeBanner(
                            text = error.asString(),
                            severity = FamWakeBannerSeverity.Error,
                            isDarkTheme = isDarkTheme,
                            onDismiss = { viewModel.clearError() }
                        )
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            if (it.isNotBlank()) showNameError = false
                        },
                        label = { Text(stringResource(R.string.add_member_name_label)) },
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                        isError = showNameError,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
                    )

                    Text(
                        text = stringResource(R.string.add_member_day_profiles_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        WEEKDAY_KEYS.forEach { day ->
                            val profile = dayProfiles[day]
                            val isSelected = selectedDay == day
                            val isActive = profile?.isActive == true
                            val hasError = profile != null && profile.isActive && validateDayProfile(profile).isNotEmpty()
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedDay = day },
                                modifier = Modifier.weight(1f),
                                label = {
                                    Text(
                                        text = dayLabelShort(day),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            hasError -> MaterialTheme.colorScheme.error
                                            isSelected && isActive -> MaterialTheme.colorScheme.onPrimary
                                            isSelected && !isActive -> MaterialTheme.colorScheme.onSurfaceVariant
                                            isActive -> MaterialTheme.colorScheme.onSurface
                                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                                        },
                                        maxLines = 1
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = when {
                                        hasError -> MaterialTheme.colorScheme.errorContainer
                                        isActive -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                                    },
                                    selectedLabelColor = if (isActive && !hasError)
                                        MaterialTheme.colorScheme.onPrimary
                                    else
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    containerColor = if (isActive)
                                        MaterialTheme.colorScheme.surfaceVariant
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isSelected,
                                    borderColor = when {
                                        hasError -> MaterialTheme.colorScheme.error
                                        isActive -> MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                                    },
                                    selectedBorderColor = when {
                                        hasError -> MaterialTheme.colorScheme.error
                                        isActive -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                    }
                                )
                            )
                        }
                    }

                    // 1-Tap-Schnellauswahl für Werktage / Wochenende / Alle Tage
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FamWakeSpacing.sm)
                    ) {
                        val presets = listOf(
                            "${dayLabelShort(1)}–${dayLabelShort(5)}" to (1..5).toSet(),
                            "${dayLabelShort(6)}–${dayLabelShort(7)}" to (6..7).toSet(),
                            "${dayLabelShort(1)}–${dayLabelShort(7)}" to (1..7).toSet()
                        )
                        presets.forEach { (presetLabel, days) ->
                            val isPresetActive = days.all { dayProfiles[it]?.isActive == true }
                            FilterChip(
                                selected = isPresetActive,
                                onClick = { dayProfiles = togglePresetDays(dayProfiles, days) },
                                label = {
                                    Text(
                                        text = presetLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (activeTooltipKey == viewModel.tooltipKeyWeekdays) {
                        TooltipBubble(
                            visible = true,
                            text = stringResource(R.string.tooltip_weekdays),
                            onDismiss = { viewModel.markTooltipSeen(viewModel.tooltipKeyWeekdays) }
                        )
                    }

                    if (!hasAtLeastOneActiveDay) {
                        FamWakeBanner(
                            text = stringResource(R.string.main_no_active_schedule),
                            severity = FamWakeBannerSeverity.Warning,
                            isDarkTheme = isDarkTheme
                        )
                    }

                    val selectedProfile = dayProfiles[selectedDay] ?: DayProfile()
                    DayProfileCard(
                        dayLabel = dayLabel(selectedDay),
                        profile = selectedProfile,
                        onProfileChange = { updated ->
                            dayProfiles = dayProfiles.toMutableMap().apply { put(selectedDay, updated) }
                        },
                        globalBufferMinutes = globalBufferMinutes,
                        showTooltipWakeWindow = activeTooltipKey == viewModel.tooltipKeyWakeWindow,
                        onDismissTooltipWakeWindow = { viewModel.markTooltipSeen(viewModel.tooltipKeyWakeWindow) },
                        showTooltipBathroom = activeTooltipKey == viewModel.tooltipKeyBathroom,
                        onDismissTooltipBathroom = { viewModel.markTooltipSeen(viewModel.tooltipKeyBathroom) },
                        showTooltipBuffer = activeTooltipKey == viewModel.tooltipKeyBuffer,
                        onDismissTooltipBuffer = { viewModel.markTooltipSeen(viewModel.tooltipKeyBuffer) },
                        onCopyToOtherDays = { showCopyDialog = true }
                    )

                    Spacer(modifier = Modifier.height(FamWakeSpacing.sm))
                }

                AnimatedVisibility(
                    visible = scrollState.canScrollForward,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 88.dp)
                            .graphicsLayer { translationY = scrollHintBounce },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayProfileCard(
    dayLabel: String,
    profile: DayProfile,
    onProfileChange: (DayProfile) -> Unit,
    globalBufferMinutes: Long = 0L,
    showTooltipWakeWindow: Boolean = false,
    onDismissTooltipWakeWindow: () -> Unit = {},
    showTooltipBathroom: Boolean = false,
    onDismissTooltipBathroom: () -> Unit = {},
    showTooltipBuffer: Boolean = false,
    onDismissTooltipBuffer: () -> Unit = {},
    onCopyToOtherDays: () -> Unit = {}
) {
    val context = LocalContext.current
    val isDarkTheme = LocalDarkTheme.current
    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    val formatter = DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a")
    val errors = if (profile.isActive) validateDayProfile(profile) else emptyList()

    FamWakeSectionCard(
        isDarkTheme = isDarkTheme,
        borderColor = if (errors.isNotEmpty()) MaterialTheme.colorScheme.error else null
    ) {
        // Gruppe 1: Header & Modus
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = dayLabel,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.add_member_day_active),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(FamWakeSpacing.sm))
                Switch(
                    checked = profile.isActive,
                    onCheckedChange = { onProfileChange(profile.copy(isActive = it)) }
                )
            }
        }

        AnimatedVisibility(visible = profile.isActive) {
            Column(verticalArrangement = Arrangement.spacedBy(FamWakeSpacing.md)) {
                FamWakeDivider()

                FamWakeToggleRow(
                    title = stringResource(R.string.simple_mode_title),
                    subtitle = stringResource(R.string.simple_mode_desc),
                    checked = profile.isSimpleMode,
                    onCheckedChange = { isSimple ->
                        onProfileChange(
                            profile.copy(
                                isSimpleMode = isSimple,
                                bathroomDurationMinutes = if (isSimple) 0L else 20L,
                                wantsBreakfast = if (isSimple) false else profile.wantsBreakfast,
                                earliestWakeUp = if (isSimple) profile.latestWakeUp else profile.earliestWakeUp,
                                bufferMinutes = if (isSimple) null else profile.bufferMinutes,
                                leaveHomeTime = if (isSimple) null else profile.leaveHomeTime
                            )
                        )
                    }
                )

                FamWakeDivider()

                // Gruppe 2: Weckfenster & Abfahrt
                if (profile.isSimpleMode) {
                    TimePickerRowWithIcon(
                        icon = Icons.Default.AccessAlarm,
                        label = stringResource(R.string.add_member_latest_wake),
                        time = profile.latestWakeUp.toJavaLocalTime(),
                        context = context,
                        formatter = formatter,
                        onTimeSelected = {
                            onProfileChange(
                                profile.copy(
                                    latestWakeUp = it.toKmpLocalTime(),
                                    earliestWakeUp = it.toKmpLocalTime()
                                )
                            )
                        }
                    )
                } else {
                    val latestBeforeEarliestError = profile.latestWakeUp < profile.earliestWakeUp

                    TimePickerRowWithIcon(
                        icon = Icons.Default.AccessAlarm,
                        label = stringResource(R.string.add_member_earliest_wake),
                        time = profile.earliestWakeUp.toJavaLocalTime(),
                        context = context,
                        formatter = formatter,
                        onTimeSelected = { onProfileChange(profile.copy(earliestWakeUp = it.toKmpLocalTime())) }
                    )

                    TimePickerRowWithIcon(
                        icon = Icons.Default.AccessAlarm,
                        label = stringResource(R.string.add_member_latest_wake),
                        time = profile.latestWakeUp.toJavaLocalTime(),
                        context = context,
                        formatter = formatter,
                        onTimeSelected = { onProfileChange(profile.copy(latestWakeUp = it.toKmpLocalTime())) },
                        isError = latestBeforeEarliestError
                    )
                    if (latestBeforeEarliestError) {
                        Text(
                            text = stringResource(R.string.validation_latest_before_earliest),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (showTooltipWakeWindow) {
                        TooltipBubble(
                            visible = true,
                            text = stringResource(R.string.tooltip_wake_window),
                            onDismiss = onDismissTooltipWakeWindow
                        )
                    }

                    val effectiveLeaveTime = profile.leaveHomeTime?.toJavaLocalTime() ?: LocalTime.of(8, 0)
                    val leaveTooEarlyError = errors.contains(R.string.validation_leave_too_early)

                    TimePickerRowWithIcon(
                        icon = Icons.AutoMirrored.Filled.DirectionsRun,
                        label = stringResource(R.string.add_member_leave_home),
                        time = effectiveLeaveTime,
                        context = context,
                        formatter = formatter,
                        onTimeSelected = { onProfileChange(profile.copy(leaveHomeTime = it.toKmpLocalTime())) },
                        isError = leaveTooEarlyError
                    )
                    if (leaveTooEarlyError) {
                        Text(
                            text = stringResource(R.string.validation_leave_too_early),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    FamWakeDivider()

                    // Gruppe 3: Bad, Puffer & Frühstück
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = FamWakeSpacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Bathtub,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(FamWakeSpacing.sm))
                            Text(
                                stringResource(R.string.add_member_bathroom_duration),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        FamWakeStepper(
                            valueText = stringResource(R.string.minutes_suffix, profile.bathroomDurationMinutes.toInt()),
                            canDecrease = profile.bathroomDurationMinutes > 5,
                            canIncrease = profile.bathroomDurationMinutes < 120,
                            decreaseContentDescription = stringResource(R.string.cd_bathroom_decrease),
                            increaseContentDescription = stringResource(R.string.cd_bathroom_increase),
                            onDecrease = {
                                if (profile.bathroomDurationMinutes > 5) {
                                    onProfileChange(profile.copy(bathroomDurationMinutes = profile.bathroomDurationMinutes - 5))
                                }
                            },
                            onIncrease = {
                                if (profile.bathroomDurationMinutes < 120) {
                                    onProfileChange(profile.copy(bathroomDurationMinutes = profile.bathroomDurationMinutes + 5))
                                }
                            }
                        )
                    }

                    if (showTooltipBathroom) {
                        TooltipBubble(
                            visible = true,
                            text = stringResource(R.string.tooltip_bathroom),
                            onDismiss = onDismissTooltipBathroom
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val effectiveValue = profile.bufferMinutes ?: globalBufferMinutes
                        val isOverride = profile.bufferMinutes != null && profile.bufferMinutes != globalBufferMinutes
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).padding(end = FamWakeSpacing.sm)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(FamWakeSpacing.sm))
                            Text(
                                stringResource(R.string.buffer_after_bath),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        FamWakeStepper(
                            valueText = stringResource(R.string.minutes_suffix, effectiveValue.toInt()),
                            canDecrease = effectiveValue > 0,
                            canIncrease = effectiveValue < 15,
                            decreaseContentDescription = stringResource(R.string.cd_buffer_decrease),
                            increaseContentDescription = stringResource(R.string.cd_buffer_increase),
                            isEmphasized = isOverride,
                            isItalic = !isOverride,
                            onDecrease = {
                                val newVal = effectiveValue - 5
                                when {
                                    newVal < 0 -> {}
                                    newVal == globalBufferMinutes -> onProfileChange(profile.copy(bufferMinutes = null))
                                    else -> onProfileChange(profile.copy(bufferMinutes = newVal))
                                }
                            },
                            onIncrease = {
                                val newVal = effectiveValue + 5
                                when {
                                    newVal > 15 -> {}
                                    newVal == globalBufferMinutes -> onProfileChange(profile.copy(bufferMinutes = null))
                                    else -> onProfileChange(profile.copy(bufferMinutes = newVal))
                                }
                            }
                        )
                    }

                    if (showTooltipBuffer) {
                        TooltipBubble(
                            visible = true,
                            text = stringResource(R.string.tooltip_buffer),
                            onDismiss = onDismissTooltipBuffer
                        )
                    }

                    FamWakeToggleRow(
                        title = stringResource(R.string.add_member_wants_breakfast),
                        leadingIcon = Icons.Default.FreeBreakfast,
                        checked = profile.wantsBreakfast,
                        onCheckedChange = { onProfileChange(profile.copy(wantsBreakfast = it)) }
                    )

                    AnimatedVisibility(visible = profile.wantsBreakfast) {
                        val currentBf = profile.breakfastDurationMinutes ?: 30L
                        val bfLabel = stringResource(R.string.member_breakfast_duration)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 26.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                bfLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(end = FamWakeSpacing.sm)
                            )
                            FamWakeStepper(
                                valueText = stringResource(R.string.minutes_suffix, currentBf.toInt()),
                                canDecrease = currentBf > 10,
                                canIncrease = currentBf < 60,
                                decreaseContentDescription = "$bfLabel −",
                                increaseContentDescription = "$bfLabel +",
                                onDecrease = {
                                    if (currentBf > 10) {
                                        onProfileChange(profile.copy(breakfastDurationMinutes = currentBf - 5))
                                    }
                                },
                                onIncrease = {
                                    if (currentBf < 60) {
                                        onProfileChange(profile.copy(breakfastDurationMinutes = currentBf + 5))
                                    }
                                }
                            )
                        }
                    }
                }

                FamWakeDivider()

                OutlinedButton(
                    onClick = onCopyToOtherDays,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.add_member_copy_to_days, dayLabel))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerRowWithIcon(
    icon: ImageVector,
    label: String,
    time: LocalTime,
    context: android.content.Context,
    formatter: DateTimeFormatter,
    onTimeSelected: (LocalTime) -> Unit,
    isError: Boolean = false
) {
    var showPicker by remember { mutableStateOf(false) }
    var useKeyboardInput by remember { mutableStateOf(false) }

    if (showPicker) {
        val pickerState = rememberTimePickerState(
            initialHour = time.hour,
            initialMinute = time.minute,
            is24Hour = android.text.format.DateFormat.is24HourFormat(context)
        )
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { useKeyboardInput = !useKeyboardInput }) {
                        Icon(
                            imageVector = if (useKeyboardInput) Icons.Default.AccessTime else Icons.Default.Keyboard,
                            contentDescription = stringResource(R.string.cd_time_picker),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onTimeSelected(LocalTime.of(pickerState.hour, pickerState.minute))
                    showPicker = false
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (useKeyboardInput) {
                        TimeInput(state = pickerState)
                    } else {
                        TimePicker(state = pickerState)
                    }
                }
            }
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).padding(end = FamWakeSpacing.sm)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(FamWakeSpacing.sm))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
        }
        Surface(
            onClick = { showPicker = true },
            shape = RoundedCornerShape(10.dp),
            color = if (isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
            border = BorderStroke(
                width = 1.dp,
                color = if (isError) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
            ),
            modifier = Modifier.heightIn(min = 42.dp)
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = time.format(formatter),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary,
                    softWrap = false
                )
            }
        }
    }
}

private fun dayNameRes(day: Int): Int = when (day) {
    1 -> R.string.weekday_1; 2 -> R.string.weekday_2; 3 -> R.string.weekday_3
    4 -> R.string.weekday_4; 5 -> R.string.weekday_5; 6 -> R.string.weekday_6
    7 -> R.string.weekday_7; else -> R.string.weekday_1
}

private fun dayShortRes(day: Int): Int = when (day) {
    1 -> R.string.weekday_short_1; 2 -> R.string.weekday_short_2; 3 -> R.string.weekday_short_3
    4 -> R.string.weekday_short_4; 5 -> R.string.weekday_short_5; 6 -> R.string.weekday_short_6
    7 -> R.string.weekday_short_7; else -> R.string.weekday_short_1
}

@Composable
private fun dayLabel(day: Int) = stringResource(dayNameRes(day))

@Composable
private fun dayLabelShort(day: Int) = stringResource(dayShortRes(day))
