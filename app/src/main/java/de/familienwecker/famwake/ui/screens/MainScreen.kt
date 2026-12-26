package de.familienwecker.famwake.ui.screens

import androidx.compose.ui.platform.testTag
import com.aptabase.Aptabase
import de.familienwecker.famwake.FamWakeApplication

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import java.time.format.DateTimeFormatter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.draw.alpha
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import de.familienwecker.famwake.R
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.SnoozeConfig
import de.familienwecker.famwake.model.toJavaLocalTime
import de.familienwecker.famwake.ui.components.EmptyState
import de.familienwecker.famwake.ui.components.bounceClick
import de.familienwecker.famwake.ui.theme.LocalDarkTheme
import de.familienwecker.famwake.ui.viewmodel.FamilyViewModel
import de.familienwecker.famwake.ui.viewmodel.*
import de.familienwecker.famwake.util.BatteryUtils
import de.familienwecker.famwake.util.findActivity
import de.familienwecker.famwake.model.FamilySchedule
import de.familienwecker.famwake.ui.components.TooltipBubble
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import de.familienwecker.famwake.ui.theme.*
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: FamilyViewModel,
    onNavigateToAddMember: () -> Unit,
    onNavigateToEditMember: (String) -> Unit,
    onNavigateToSettings: () -> Unit,
    onLogout: () -> Unit,
    onLeaveFamily: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val schedule by viewModel.schedule.collectAsStateWithLifecycle()
    val members by viewModel.members.collectAsStateWithLifecycle()
    val isSyncing by viewModel.isSyncing.collectAsStateWithLifecycle()
    val familyId by viewModel.familyId.collectAsStateWithLifecycle()
    val pendingJoinCode by viewModel.pendingJoinCode.collectAsStateWithLifecycle()
    val currentFamilyName by viewModel.familyName.collectAsStateWithLifecycle()
    val myMemberId by viewModel.myMemberId.collectAsStateWithLifecycle()
    val isAlarmEnabled by viewModel.isAlarmEnabled.collectAsStateWithLifecycle()
    val themePreference by viewModel.themePreference.collectAsStateWithLifecycle()
    val isAwakeTodayLocal by viewModel.isAwakeTodayLocal.collectAsStateWithLifecycle()
    val onboardingCompleted by viewModel.onboardingCompleted.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isOffline by viewModel.isOffline.collectAsStateWithLifecycle()
    val snoozeUntil by viewModel.snoozeUntil.collectAsStateWithLifecycle()
    val snoozeCount by viewModel.snoozeCount.collectAsStateWithLifecycle()
    val tooltipsEnabled by viewModel.tooltipsEnabled.collectAsStateWithLifecycle()
    val tooltipAwakeSeen by viewModel.tooltipAwakeSeen.collectAsStateWithLifecycle()
    val tooltipDragSeen by viewModel.tooltipDragSeen.collectAsStateWithLifecycle()
    val tooltipSwitchSeen by viewModel.tooltipSwitchSeen.collectAsStateWithLifecycle()
    val isJoiningFamily by viewModel.isJoiningFamily.collectAsStateWithLifecycle()
    val pendingPauseIds by viewModel.pendingPauseIds.collectAsStateWithLifecycle()
    val isAutoClaimInProgress by viewModel.isAutoClaimInProgress.collectAsStateWithLifecycle()
    val globalBufferMinutes by viewModel.globalBufferMinutes.collectAsStateWithLifecycle()
    val selectedDayOfWeek by viewModel.selectedDayOfWeek.collectAsStateWithLifecycle()
    val deviceSchedule by viewModel.deviceSchedule.collectAsStateWithLifecycle()

    var showDeleteMemberDialog by remember { mutableStateOf<FamilyMember?>(null) }
    var pendingReorder by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val isExactAlarmPermitted = remember { mutableStateOf(de.familienwecker.famwake.util.AlarmPermissionUtils.hasExactAlarmPermission(context)) }
    val isFullScreenIntentPermitted = remember { mutableStateOf(de.familienwecker.famwake.util.AlarmPermissionUtils.hasFullScreenIntentPermission(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isExactAlarmPermitted.value = de.familienwecker.famwake.util.AlarmPermissionUtils.hasExactAlarmPermission(context)
                isFullScreenIntentPermitted.value = de.familienwecker.famwake.util.AlarmPermissionUtils.hasFullScreenIntentPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(familyId, isSyncing) {
        // Guard: onLeaveFamily nur wenn familyId null UND kein aktiver Sync läuft.
        // Verhindert Race Condition: direkt nach createFamily() ist isSyncing kurz true
        // während familyId noch nicht im StateFlow propagiert ist.
        if (familyId == null && !isSyncing) {
            onLeaveFamily()
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }

    val joiningText = stringResource(R.string.join_loading_text)
    LaunchedEffect(isJoiningFamily) {
        if (isJoiningFamily) {
            snackbarHostState.showSnackbar(
                message = joiningText,
                duration = SnackbarDuration.Indefinite
            )
        } else {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    val infoMessage by viewModel.infoMessage.collectAsStateWithLifecycle()
    LaunchedEffect(infoMessage) {
        infoMessage?.let { msg ->
            snackbarHostState.showSnackbar(
                message = msg.asString(context),
                duration = SnackbarDuration.Short
            )
            viewModel.clearInfo()
        }
    }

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

    var draggedItemId by remember { mutableStateOf<String?>(null) }
    var draggingOffset by remember { mutableStateOf(0f) }
    val is24h = android.text.format.DateFormat.is24HourFormat(context)
    val timeFormatter = remember(is24h) { DateTimeFormatter.ofPattern(if (is24h) "HH:mm" else "h:mm a") }

    // Scroll-Verhalten für TopAppBar: bleibt dezent gepinnt beim Scrollen
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    Box(modifier = Modifier.fillMaxSize().background(backgroundGradient)) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                val memberLimitReached = members.size >= 6
                val currentJoinCode by viewModel.joinCode.collectAsStateWithLifecycle()
                val isAnonymous by viewModel.isAnonymous.collectAsStateWithLifecycle()

                Column(horizontalAlignment = Alignment.End) {
                    // Share-FAB: Familie teilen (nur für eingeloggte User)
                    if (currentJoinCode != null && !isAnonymous) {
                        SmallFloatingActionButton(
                            onClick = {
                                Aptabase.instance.trackEvent("family_invite_shared")
                                val shareText = context.getString(R.string.settings_share_message, currentFamilyName ?: "", currentJoinCode ?: "")
                                val sendIntent = Intent().apply {
                                    action = Intent.ACTION_SEND
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                    type = "text/plain"
                                }
                                context.startActivity(Intent.createChooser(sendIntent, null))
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.settings_share_code))
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Haupt-FAB: Mitglied hinzufügen (bei leerer Familie übernimmt FirstMemberEmptyCard den CTA)
                    if (members.isNotEmpty() && !memberLimitReached) {
                        ExtendedFloatingActionButton(
                            onClick = onNavigateToAddMember,
                            icon = { Icon(Icons.Default.Add, contentDescription = null) },
                            text = { Text(stringResource(R.string.main_add_member_desc)) },
                            expanded = false,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        )
                    }
                }
            },
            topBar = {
                TopAppBar(
                    title = {
                        val appShortName = stringResource(R.string.app_name_short)
                        // M14: Brand-Prefix aus String-Resource statt hardcoded
                        val prefix = stringResource(R.string.app_name_brand_prefix)
                        Text(
                            buildAnnotatedString {
                                val suffix = appShortName.removePrefix(prefix).trim()
                                withStyle(style = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.ExtraBold)) {
                                    append(prefix)
                                }
                                if (suffix.isNotEmpty()) {
                                    withStyle(style = androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Normal)) {
                                        append(" $suffix")
                                    }
                                }
                            }
                        )
                    },
                    actions = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .padding(end = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isOffline) {
                                    Icon(
                                        imageVector = Icons.Default.CloudOff,
                                        contentDescription = stringResource(R.string.cd_offline_indicator),
                                        tint = MaterialTheme.colorScheme.outline,
                                        modifier = Modifier.size(20.dp)
                                    )
                                } else {
                                    this@Row.AnimatedVisibility(
                                        visible = isSyncing,
                                        enter = fadeIn(),
                                        exit = fadeOut()
                                    ) {
                                        val reducedMotion = de.familienwecker.famwake.ui.components.isReducedMotionEnabled()
                                        val syncRotationTransition = rememberInfiniteTransition(label = "syncRotation")
                                        val animatedSyncRotation by syncRotationTransition.animateFloat(
                                            initialValue = 0f,
                                            targetValue = 360f,
                                            animationSpec = infiniteRepeatable(
                                                animation = tween(1000, easing = LinearEasing),
                                                repeatMode = RepeatMode.Restart
                                            ),
                                            label = "syncRotationAngle"
                                        )
                                        val syncRotation = if (reducedMotion) 0f else animatedSyncRotation
                                        Icon(
                                            imageVector = Icons.Default.Sync,
                                            contentDescription = stringResource(R.string.cd_sync_indicator),
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .graphicsLayer { rotationZ = syncRotation }
                                        )
                                    }
                                }
                            }

                        val settingsInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onNavigateToSettings,
                            modifier = Modifier
                                .bounceClick(settingsInteractionSource)
                                .testTag("settings_button"),
                            interactionSource = settingsInteractionSource
                        ) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_title))
                        }
                    }
                },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else Color.Transparent,
                        scrolledContainerColor = if (isDarkTheme) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    )
                )
            },
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
        ) { padding ->
            val lazyListState = androidx.compose.foundation.lazy.rememberLazyListState()


            Box(modifier = Modifier.fillMaxSize()) {
            val itemHeightPx by remember {
                derivedStateOf {
                    lazyListState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key?.toString()?.startsWith("sched_") == true }
                        ?.size?.toFloat() ?: (110f * context.resources.displayMetrics.density)
                }
            }
            
            LazyColumn(
                state = lazyListState,
                userScrollEnabled = draggedItemId == null,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                
                val hasActiveSchedule = members.any { !it.isPaused }
                // Exakter Alarm Warnung (Android 14)
                if (!FamWakeApplication.isScreenshotMode && !isExactAlarmPermitted.value && isAlarmEnabled && hasActiveSchedule && myMemberId != null) {
                    item(key = "exact_alarm_warning") {
                        ExactAlarmWarningBanner(
                            isVisible = true,
                            isDarkTheme = isDarkTheme,
                            onRequestPermission = { de.familienwecker.famwake.util.AlarmPermissionUtils.requestExactAlarmPermission(context) }
                        )
                    }
                }

                // Full Screen Intent Warnung (Android 14+) - wird erst gezeigt, wenn Exact Alarm erlaubt ist
                if (!FamWakeApplication.isScreenshotMode && isExactAlarmPermitted.value && !isFullScreenIntentPermitted.value && isAlarmEnabled && hasActiveSchedule && myMemberId != null) {
                    item(key = "fullscreen_warning") {
                        FullScreenIntentWarningBanner(
                            isVisible = true,
                            isDarkTheme = isDarkTheme,
                            onRequestPermission = { de.familienwecker.famwake.util.AlarmPermissionUtils.requestFullScreenIntentPermission(context) }
                        )
                    }
                }

                // Fehlermeldung (falls vorhanden)
                if (errorMessage != null) {
                    item(key = "error_banner") {
                        ErrorMessageBanner(
                            errorMessage = errorMessage,
                            isDarkTheme = isDarkTheme,
                            onClearError = { viewModel.clearError() },
                            onLeaveFamily = onLeaveFamily
                        )
                    }
                }

                if (members.isEmpty()) {
                    item(key = "first_member_empty_state") {
                        FirstMemberEmptyCard(
                            isDarkTheme = isDarkTheme,
                            onAddMember = onNavigateToAddMember
                        )
                    }
                } else {
                    // 0b. Wecker Ein/Aus Schalter
                    item(key = "alarm_toggle_section") {
                        AlarmToggleSection(
                            viewModel = viewModel,
                            context = context,
                            isDarkTheme = isDarkTheme,
                            isAlarmEnabled = isAlarmEnabled,
                            tooltipsEnabled = tooltipsEnabled,
                            tooltipSwitchSeen = tooltipSwitchSeen,
                            tooltipAwakeSeen = tooltipAwakeSeen,
                            myMemberId = myMemberId,
                            members = members,
                            deviceSchedule = deviceSchedule,
                            isAwakeTodayLocal = isAwakeTodayLocal
                        )
                    }

                    if (snoozeUntil != null && myMemberId != null) {
                        item(key = "snooze_banner") {
                            SnoozeBanner(
                                snoozeUntil = snoozeUntil,
                                snoozeCount = snoozeCount,
                                myMemberId = myMemberId,
                                isDarkTheme = isDarkTheme,
                                timeFormatter = timeFormatter,
                                onCancelSnooze = { myMemberId?.let { viewModel.cancelSnooze(it) } }
                            )
                        }
                    }

                    if (myMemberId == null && !isAutoClaimInProgress) {
                        item(key = "no_profile_warning") {
                            de.familienwecker.famwake.ui.components.FamWakeBanner(
                                title = stringResource(R.string.main_no_profile_warning),
                                text = stringResource(R.string.main_no_profile_warning_desc),
                                severity = de.familienwecker.famwake.ui.components.FamWakeBannerSeverity.Error,
                                isDarkTheme = isDarkTheme,
                                onClick = { onNavigateToSettings() }
                            )
                        }
                    }

                    // Errechneter Wecker-Plan
                    scheduleSection(
                        schedule = schedule,
                        viewModel = viewModel,
                        context = context,
                        isDarkTheme = isDarkTheme,
                        isAlarmEnabled = isAlarmEnabled,
                        myMemberId = myMemberId,
                        tooltipsEnabled = tooltipsEnabled,
                        tooltipDragSeen = tooltipDragSeen,
                        selectedDayOfWeek = selectedDayOfWeek,
                        draggedItemId = draggedItemId,
                        setDraggedItemId = { draggedItemId = it },
                        draggingOffset = draggingOffset,
                        setDraggingOffset = { draggingOffset = it },
                        setPendingReorder = { pendingReorder = it },
                        itemHeightPx = itemHeightPx,
                        timeFormatter = timeFormatter
                    )

                    item(key = "section_divider") {
                        de.familienwecker.famwake.ui.components.FamWakeDivider()
                    }

                    // Liste der Familienmitglieder
                    val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
                    val isScheduleForToday = schedule?.targetDate == null || schedule?.targetDate == today
                    memberSection(
                        members = members,
                        myMemberId = myMemberId,
                        isDarkTheme = isDarkTheme,
                        isAlarmEnabled = isAlarmEnabled,
                        globalBufferMinutes = globalBufferMinutes,
                        pendingPauseIds = pendingPauseIds,
                        isScheduleForToday = isScheduleForToday,
                        viewModel = viewModel,
                        onNavigateToEditMember = onNavigateToEditMember,
                        showDeleteMemberDialog = { showDeleteMemberDialog = it }
                    )
                }
            }

            } // end Box
        }
    }

    if (showDeleteMemberDialog != null) {
        showDeleteMemberDialog?.let { member ->
        AlertDialog(
            onDismissRequest = { showDeleteMemberDialog = null },
            title = { Text(stringResource(R.string.delete_member_title)) },
            text = { Text(stringResource(R.string.delete_member_text, member.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeMember(member.id)
                        showDeleteMemberDialog = null
                    }
                ) {
                    Text(stringResource(R.string.delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteMemberDialog = null }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
        }
    }

    if (pendingReorder != null) {
        pendingReorder?.let { (fromIdx, toIdx) ->
            val targetDate = schedule?.targetDate ?: Clock.System.todayIn(TimeZone.currentSystemDefault())
            val dayOfWeekNum = selectedDayOfWeek ?: targetDate.dayOfWeek.value
            val dayNameRes = when (dayOfWeekNum) {
                1 -> R.string.weekday_1
                2 -> R.string.weekday_2
                3 -> R.string.weekday_3
                4 -> R.string.weekday_4
                5 -> R.string.weekday_5
                6 -> R.string.weekday_6
                7 -> R.string.weekday_7
                else -> R.string.weekday_1
            }
            val dayName = stringResource(dayNameRes)

            val reorderSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { pendingReorder = null },
                sheetState = reorderSheetState
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 32.dp)
                ) {
                    Text(
                        text = stringResource(R.string.reorder_dialog_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.reorder_dialog_message, dayName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            viewModel.moveMemberOrder(fromIdx, toIdx, wholeWeek = false)
                            viewModel.saveMemberOrder()
                            pendingReorder = null
                        },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text(text = stringResource(R.string.reorder_dialog_today, dayName))
                    }
                    FilledTonalButton(
                        onClick = {
                            viewModel.moveMemberOrder(fromIdx, toIdx, wholeWeek = true)
                            viewModel.saveMemberOrder()
                            pendingReorder = null
                        },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp)
                    ) {
                        Text(text = stringResource(R.string.reorder_dialog_week))
                    }
                    TextButton(
                        onClick = { pendingReorder = null },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(text = stringResource(R.string.cancel_button))
                    }
                }
            }
        }
    }

    if (pendingJoinCode != null && familyId != null) {
        var isJoining by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!isJoining) viewModel.clearPendingJoinCode() },
            title = { Text(stringResource(R.string.join_conflict_title)) },
            text = { Text(stringResource(R.string.join_conflict_text, currentFamilyName ?: "---", pendingJoinCode ?: "")) },
            confirmButton = {
                Button(
                    onClick = {
                        if (!isJoining) {
                            isJoining = true
                            viewModel.leaveAndJoinPendingCode { _ ->
                                isJoining = false
                                // Dialog schliesst sich automatisch da pendingJoinCode = null
                            }
                        }
                    },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    enabled = !isJoining,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (isJoining) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text(stringResource(R.string.join_conflict_confirm))
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.clearPendingJoinCode() },
                    enabled = !isJoining
                ) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
}

// ─── Private Composables ──────────────────────────────────────────────────────

@Composable
private fun ExactAlarmWarningBanner(
    isVisible: Boolean,
    isDarkTheme: Boolean,
    onRequestPermission: () -> Unit
) {
    if (!isVisible) return
    val cardColor = if (isDarkTheme) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                    else MaterialTheme.colorScheme.errorContainer
    val textColor = MaterialTheme.colorScheme.onErrorContainer
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onRequestPermission() },
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, textColor.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = textColor, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.main_exact_alarm_banner),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun FullScreenIntentWarningBanner(
    isVisible: Boolean,
    isDarkTheme: Boolean,
    onRequestPermission: () -> Unit
) {
    if (!isVisible) return
    val cardColor = if (isDarkTheme) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f)
                    else MaterialTheme.colorScheme.errorContainer
    val textColor = MaterialTheme.colorScheme.onErrorContainer
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onRequestPermission() },
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, textColor.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = textColor, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.permission_fullscreen_title) + " - " + stringResource(R.string.permission_fullscreen_message),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun ErrorMessageBanner(
    errorMessage: de.familienwecker.famwake.ui.util.UiText?,
    isDarkTheme: Boolean,
    onClearError: () -> Unit,
    onLeaveFamily: () -> Unit
) {
    errorMessage?.let { error ->
        val errorString = error.asString()
        val isFamilyDeleted = errorString.contains(stringResource(R.string.error_family_not_found))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
            colors = CardDefaults.cardColors(
                containerColor = if (isDarkTheme) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                                 else MaterialTheme.colorScheme.errorContainer
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "⚠️",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Text(
                            text = errorString,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    IconButton(
                        onClick = onClearError,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.close_desc),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (isFamilyDeleted) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = onLeaveFamily,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_leave_family))
                    }
                }
            }
        }
    }
}

@Composable
private fun SnoozeBanner(
    snoozeUntil: java.time.LocalDateTime?,
    snoozeCount: Int,
    myMemberId: String?,
    isDarkTheme: Boolean,
    timeFormatter: java.time.format.DateTimeFormatter,
    onCancelSnooze: () -> Unit
) {
    AnimatedVisibility(
        visible = snoozeUntil != null && myMemberId != null,
        enter = androidx.compose.animation.expandVertically() + fadeIn(),
        exit = androidx.compose.animation.shrinkVertically() + fadeOut()
    ) {
        snoozeUntil?.let { snoozeTime ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                shape = MaterialTheme.shapes.extraLarge,
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.1f)),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDarkTheme) de.familienwecker.famwake.ui.theme.OnlineGreenDark
                                     else de.familienwecker.famwake.ui.theme.OnlineGreenLight
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.Snooze, contentDescription = stringResource(R.string.cd_snooze_icon),
                            tint = if (isDarkTheme) de.familienwecker.famwake.ui.theme.OnlineIconDark
                                   else de.familienwecker.famwake.ui.theme.OnlineIconLight,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "${stringResource(R.string.main_snooze_active, snoozeTime.toLocalTime().format(timeFormatter))} ($snoozeCount/${SnoozeConfig.MAX_SNOOZE_COUNT})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isDarkTheme) de.familienwecker.famwake.ui.theme.OnlineGreenLight
                                    else de.familienwecker.famwake.ui.theme.OnlineTextLight
                        )
                    }
                    TextButton(
                        onClick = onCancelSnooze,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = if (isDarkTheme) de.familienwecker.famwake.ui.theme.OnlineIconDark
                                           else de.familienwecker.famwake.ui.theme.OnlineIconLight
                        )
                    ) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_snooze_cancel), modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.cancel_button), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun FirstMemberEmptyCard(
    isDarkTheme: Boolean,
    onAddMember: () -> Unit
) {
    de.familienwecker.famwake.ui.components.FamWakeSectionCard(
        isDarkTheme = isDarkTheme,
        contentSpacing = de.familienwecker.famwake.ui.components.FamWakeSpacing.lg
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val composition by rememberLottieComposition(
                spec = LottieCompositionSpec.RawRes(R.raw.family)
            )
            LottieAnimation(
                composition = composition,
                iterations = if (de.familienwecker.famwake.ui.components.isReducedMotionEnabled()) 1 else LottieConstants.IterateForever,
                modifier = Modifier.size(188.dp)
            )
            Text(
                text = stringResource(R.string.empty_members_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.empty_members_description),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val addInteractionSource = remember { MutableInteractionSource() }
            Button(
                onClick = onAddMember,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .bounceClick(addInteractionSource),
                interactionSource = addInteractionSource,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.main_add_member_desc),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun UnclaimedWarningBanner(memberName: String, isDarkTheme: Boolean) {
    val cardColor = if (isDarkTheme) de.familienwecker.famwake.ui.theme.SnoozeAmberDark
                    else de.familienwecker.famwake.ui.theme.SnoozeAmberLight
    val textColor = if (isDarkTheme) de.familienwecker.famwake.ui.theme.SnoozeTextDark
                    else de.familienwecker.famwake.ui.theme.SnoozeTextLight
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, textColor.copy(alpha = 0.4f)),
        colors = CardDefaults.cardColors(containerColor = cardColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "⚠️ " + stringResource(R.string.main_unclaimed_first_title, memberName),
                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, color = textColor
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.main_unclaimed_first_desc, memberName),
                style = MaterialTheme.typography.bodySmall, color = textColor.copy(alpha = 0.85f)
            )
        }
    }
}


