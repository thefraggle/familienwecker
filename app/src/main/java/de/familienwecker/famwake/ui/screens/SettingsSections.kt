package de.familienwecker.famwake.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aptabase.Aptabase
import de.familienwecker.famwake.R
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.ui.components.FamWakeDivider
import de.familienwecker.famwake.ui.components.FamWakeNavRow
import de.familienwecker.famwake.ui.components.FamWakeSectionCard
import de.familienwecker.famwake.ui.components.FamWakeSectionHeader
import de.familienwecker.famwake.ui.components.FamWakeSelectField
import de.familienwecker.famwake.ui.components.FamWakeSpacing
import de.familienwecker.famwake.ui.components.FamWakeToggleRow
import de.familienwecker.famwake.ui.components.TooltipBubble
import de.familienwecker.famwake.ui.components.bounceClick
import de.familienwecker.famwake.ui.viewmodel.*
import de.familienwecker.famwake.util.AlarmPermissionUtils
import de.familienwecker.famwake.util.BatteryUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Bereich für Benutzerprofil-Zuordnung und persönliche Alarmeinstellungen (Ton, sanftes Wecken, Abend-Reminder).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsProfileSection(
    viewModel: FamilyViewModel,
    members: List<FamilyMember>,
    myMemberId: String?,
    alarmSoundUri: String?,
    isGentleWakeEnabled: Boolean,
    isEveningReminderEnabled: Boolean,
    tooltipsEnabled: Boolean,
    tooltipAlarmSoundSeen: Boolean,
    isOffline: Boolean,
    isDarkTheme: Boolean,
    context: Context,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState
) {
    var profileMenuExpanded by remember { mutableStateOf(false) }
    var memberToSteal by remember { mutableStateOf<FamilyMember?>(null) }

    val ringtonePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                viewModel.setAlarmSoundUri(uri.toString())
            }
        }
    }

    FamWakeSectionCard(isDarkTheme = isDarkTheme) {
        FamWakeSectionHeader(
            title = stringResource(R.string.settings_profile_title),
            icon = Icons.Default.Person
        )

        Text(
            text = stringResource(R.string.settings_profile_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val selectedMember = members.find { it.id == myMemberId }
        val memberButtonLabel = when {
            members.isEmpty() -> stringResource(R.string.settings_no_members)
            selectedMember != null -> selectedMember.name
            else -> stringResource(R.string.settings_please_select)
        }
        val currentUid = viewModel.currentUserId

        ExposedDropdownMenuBox(
            expanded = profileMenuExpanded,
            onExpandedChange = { wantExpand ->
                if (wantExpand) {
                    if (isOffline) {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.error_profile_claim_offline))
                        }
                    } else if (members.isNotEmpty()) {
                        profileMenuExpanded = true
                    }
                } else {
                    profileMenuExpanded = false
                }
            }
        ) {
            FamWakeSelectField(
                label = stringResource(R.string.settings_profile_title),
                value = memberButtonLabel,
                leadingIcon = Icons.Default.Person,
                enabled = members.isNotEmpty(),
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                onClick = {
                    if (isOffline) {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.error_profile_claim_offline))
                        }
                    } else if (members.isNotEmpty()) {
                        profileMenuExpanded = !profileMenuExpanded
                    }
                }
            )

            ExposedDropdownMenu(
                expanded = profileMenuExpanded,
                onDismissRequest = { profileMenuExpanded = false }
            ) {
                if (myMemberId != null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.settings_no_profile),
                                color = MaterialTheme.colorScheme.error
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.PersonOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            viewModel.setMyMemberId(null) { _: Boolean -> }
                            profileMenuExpanded = false
                        }
                    )
                    FamWakeDivider()
                }

                members.forEach { member ->
                    val isClaimedByOther = member.claimedByUserId != null && member.claimedByUserId != currentUid
                    val isSelected = member.id == myMemberId
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = member.name,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                )
                                if (isClaimedByOther) {
                                    Text(
                                        text = stringResource(R.string.settings_already_claimed),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else null,
                        onClick = {
                            profileMenuExpanded = false
                            if (isClaimedByOther) {
                                memberToSteal = member
                            } else {
                                val errorMsg = context.getString(R.string.error_profile_taken)
                                viewModel.setMyMemberId(member.id) { success: Boolean ->
                                    if (!success) {
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar(errorMsg)
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
            }
        }

        FamWakeDivider()

        val ringtoneName = remember(alarmSoundUri) {
            val currentUri = alarmSoundUri
            if (currentUri != null) {
                RingtoneManager.getRingtone(context, currentUri.toUri())?.getTitle(context)
            } else {
                context.getString(R.string.settings_alarm_default)
            }
        }

        FamWakeSelectField(
            label = stringResource(R.string.settings_alarm_title),
            value = ringtoneName ?: stringResource(R.string.settings_alarm_default),
            leadingIcon = Icons.Default.Notifications,
            onClick = {
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, context.getString(R.string.settings_alarm_picker_title))
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    alarmSoundUri?.let {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, it.toUri())
                    }
                }
                ringtonePickerLauncher.launch(intent)
            }
        )

        if (tooltipsEnabled && !tooltipAlarmSoundSeen) {
            TooltipBubble(
                visible = true,
                text = stringResource(R.string.tooltip_alarm_sound),
                onDismiss = { viewModel.markTooltipSeen(viewModel.tooltipKeyAlarmSound) }
            )
        }

        FamWakeDivider()

        FamWakeToggleRow(
            title = stringResource(R.string.settings_gentle_wake_title),
            subtitle = stringResource(R.string.settings_gentle_wake_desc),
            checked = isGentleWakeEnabled,
            onCheckedChange = { viewModel.setGentleWakeEnabled(it) }
        )

        FamWakeDivider()

        FamWakeToggleRow(
            title = stringResource(R.string.settings_evening_reminder_title),
            subtitle = stringResource(R.string.settings_evening_reminder_desc),
            checked = isEveningReminderEnabled,
            onCheckedChange = { viewModel.setEveningReminderEnabled(it) }
        )
    }

    memberToSteal?.let { member ->
        AlertDialog(
            onDismissRequest = { memberToSteal = null },
            title = { Text(stringResource(R.string.settings_steal_title)) },
            text = { Text(stringResource(R.string.settings_steal_text, member.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setMyMemberId(member.id, force = true) { _: Boolean -> }
                    memberToSteal = null
                }) {
                    Text(
                        stringResource(R.string.settings_steal_confirm),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { memberToSteal = null }) {
                    Text(stringResource(R.string.settings_delete_family_dialog_cancel))
                }
            }
        )
    }
}

/**
 * System- und Akku-Berechtigungsprüfungen für zuverlässige Alarme.
 */
@Composable
fun SettingsPermissionsSection(
    context: Context,
    isDarkTheme: Boolean
) {
    if (de.familienwecker.famwake.FamWakeApplication.isScreenshotMode) return

    val lifecycleOwnerSettings = LocalLifecycleOwner.current
    val isBatteryOptimized = remember { mutableStateOf(!BatteryUtils.isBatteryOptimizationIgnored(context)) }
    val isExactAlarmPermitted = remember { mutableStateOf(AlarmPermissionUtils.hasExactAlarmPermission(context)) }
    val isFullScreenIntentPermitted = remember { mutableStateOf(AlarmPermissionUtils.hasFullScreenIntentPermission(context)) }

    DisposableEffect(lifecycleOwnerSettings) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isBatteryOptimized.value = !BatteryUtils.isBatteryOptimizationIgnored(context)
                isExactAlarmPermitted.value = AlarmPermissionUtils.hasExactAlarmPermission(context)
                isFullScreenIntentPermitted.value = AlarmPermissionUtils.hasFullScreenIntentPermission(context)
            }
        }
        lifecycleOwnerSettings.lifecycle.addObserver(observer)
        onDispose { lifecycleOwnerSettings.lifecycle.removeObserver(observer) }
    }

    if (isBatteryOptimized.value) {
        PermissionWarningCard(
            title = stringResource(R.string.settings_battery_warning_title),
            body = stringResource(R.string.settings_battery_warning_text),
            buttonLabel = stringResource(R.string.settings_battery_warning_button),
            isDarkTheme = isDarkTheme,
            onAction = { BatteryUtils.requestIgnoreBatteryOptimizations(context) }
        )
    }

    if (!isExactAlarmPermitted.value) {
        PermissionWarningCard(
            title = stringResource(R.string.settings_exact_alarm_warning_title),
            body = stringResource(R.string.settings_exact_alarm_warning_text),
            buttonLabel = stringResource(R.string.settings_exact_alarm_warning_button),
            isDarkTheme = isDarkTheme,
            onAction = { AlarmPermissionUtils.requestExactAlarmPermission(context) }
        )
    }

    if (!isFullScreenIntentPermitted.value) {
        PermissionWarningCard(
            title = stringResource(R.string.permission_fullscreen_title),
            body = stringResource(R.string.permission_fullscreen_message),
            buttonLabel = stringResource(R.string.permission_fullscreen_open),
            isDarkTheme = isDarkTheme,
            onAction = { AlarmPermissionUtils.requestFullScreenIntentPermission(context) }
        )
    }

    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        val notifPermission = Manifest.permission.POST_NOTIFICATIONS
        var notifGranted by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, notifPermission) == PackageManager.PERMISSION_GRANTED)
        }

        val lifecycleOwnerNotif = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwnerNotif) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    notifGranted = ContextCompat.checkSelfPermission(context, notifPermission) == PackageManager.PERMISSION_GRANTED
                }
            }
            lifecycleOwnerNotif.lifecycle.addObserver(observer)
            onDispose { lifecycleOwnerNotif.lifecycle.removeObserver(observer) }
        }

        if (!notifGranted) {
            FamWakeSectionCard(
                isDarkTheme = isDarkTheme,
                borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            ) {
                FamWakeSectionHeader(
                    title = stringResource(R.string.notif_permission_title),
                    icon = Icons.Default.Notifications,
                    iconTint = MaterialTheme.colorScheme.error
                )
                Text(
                    stringResource(R.string.notif_permission_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val notifBtnInteractionSource = remember { MutableInteractionSource() }
                Button(
                    onClick = {
                        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                        }
                        try {
                            context.startActivity(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            runCatching {
                                context.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = android.net.Uri.parse("package:${context.packageName}")
                                })
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp).bounceClick(notifBtnInteractionSource),
                    shape = RoundedCornerShape(12.dp),
                    interactionSource = notifBtnInteractionSource,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.notif_permission_button))
                }
            }
        }
    }
}

/**
 * Urlaubs- und Pausenmodus-Bereich mit nativem Material-3 DatePickerDialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsVacationSection(
    viewModel: FamilyViewModel,
    vacationUntil: String?,
    isDarkTheme: Boolean,
    context: Context
) {
    var showVacationDatePicker by remember { mutableStateOf(false) }

    if (showVacationDatePicker) {
        val todayStartUtcMillis = remember {
            java.time.LocalDate.now()
                .atStartOfDay(java.time.ZoneOffset.UTC)
                .toInstant()
                .toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = todayStartUtcMillis + 86_400_000L,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return utcTimeMillis >= todayStartUtcMillis
                }
            }
        )
        DatePickerDialog(
            onDismissRequest = { showVacationDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val selectedDate = java.time.Instant.ofEpochMilli(millis)
                                .atZone(java.time.ZoneOffset.UTC)
                                .toLocalDate()
                                .toString()
                            viewModel.setVacationUntil(selectedDate)
                        }
                        showVacationDatePicker = false
                    },
                    enabled = datePickerState.selectedDateMillis != null
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showVacationDatePicker = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    FamWakeSectionCard(isDarkTheme = isDarkTheme) {
        if (!vacationUntil.isNullOrBlank()) {
            FamWakeSectionHeader(
                title = stringResource(R.string.vacation_mode_title),
                emoji = "🌴",
                trailing = {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.vacation_mode_active_badge),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            )
            FamWakeDivider()

            val formattedVac = viewModel.formatVacationDate(vacationUntil)
            Text(
                text = stringResource(R.string.vacation_mode_last_day_off, formattedVac),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            val firstAlarm = viewModel.getFirstAlarmDateAfterVacation(vacationUntil)
            val firstAlarmText = if (firstAlarm != null) {
                stringResource(R.string.vacation_mode_first_alarm, firstAlarm)
            } else {
                stringResource(R.string.vacation_mode_no_alarm_after)
            }
            Text(
                text = firstAlarmText,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )

            Button(
                onClick = { viewModel.clearVacation() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            ) {
                Text(
                    stringResource(R.string.vacation_mode_end_button),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        } else {
            FamWakeSectionHeader(
                title = stringResource(R.string.vacation_mode_title),
                emoji = "🌴"
            )
            Text(
                text = stringResource(R.string.vacation_mode_duration_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FamWakeSpacing.sm)
            ) {
                OutlinedButton(
                    onClick = { viewModel.setVacationPreset(7) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.vacation_mode_preset_1week),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { viewModel.setVacationPreset(14) },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.vacation_mode_preset_2weeks),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FamWakeSpacing.sm)
            ) {
                OutlinedButton(
                    onClick = { viewModel.setVacationPresetEndOfMonth() },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.vacation_mode_preset_month_end),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = { showVacationDatePicker = true },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.vacation_mode_select_custom_date),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Familien-Verwaltung (Beitrittscode, Teilen, Verlassen, Löschen).
 */
@Composable
fun SettingsAccountSection(
    viewModel: FamilyViewModel,
    familyName: String?,
    currentJoinCode: String?,
    members: List<FamilyMember>,
    myMemberId: String?,
    isAnonymous: Boolean,
    isAdmin: Boolean,
    tooltipsEnabled: Boolean,
    tooltipInviteSeen: Boolean,
    isDarkTheme: Boolean,
    context: Context,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onNavigateToLogin: () -> Unit,
    onLeaveFamily: () -> Unit
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showDeleteWarningDialog by remember { mutableStateOf(false) }
    var showLeaveDialog by remember { mutableStateOf(false) }

    FamWakeSectionCard(isDarkTheme = isDarkTheme) {
        FamWakeSectionHeader(
            title = stringResource(R.string.settings_account_title),
            icon = Icons.Default.Groups
        )

        if (isAnonymous) {
            val loginInteractionSource = remember { MutableInteractionSource() }
            Button(
                onClick = onNavigateToLogin,
                modifier = Modifier.fillMaxWidth().height(52.dp).bounceClick(loginInteractionSource),
                shape = RoundedCornerShape(12.dp),
                interactionSource = loginInteractionSource,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Default.PersonAdd, contentDescription = stringResource(R.string.cd_login_button))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_anonymous_login_button))
            }
        }

        currentJoinCode?.let { code ->
            Text(
                text = stringResource(R.string.settings_join_code, familyName ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (isAnonymous) "******" else code,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(vertical = FamWakeSpacing.sm)
            )

            if (tooltipsEnabled && !tooltipInviteSeen) {
                TooltipBubble(
                    visible = true,
                    text = stringResource(R.string.tooltip_invite_code),
                    onDismiss = { viewModel.markTooltipSeen(viewModel.tooltipKeyInvite) },
                    isDark = isDarkTheme
                )
            }

            val shareInteractionSource = remember { MutableInteractionSource() }
            val shareMessage = stringResource(R.string.settings_share_message, familyName ?: "", code)

            Button(
                onClick = {
                    if (isAnonymous) {
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.settings_share_code_locked))
                        }
                    } else {
                        Aptabase.instance.trackEvent("family_invite_shared")
                        val sendIntent = Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, shareMessage)
                            type = "text/plain"
                        }
                        val shareIntent = Intent.createChooser(sendIntent, null)
                        context.startActivity(shareIntent)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .bounceClick(shareInteractionSource),
                interactionSource = shareInteractionSource,
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Groups, contentDescription = stringResource(R.string.cd_share_invite))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.settings_share_code))
            }
        }

        FamWakeDivider()

        FamWakeNavRow(
            title = stringResource(R.string.settings_leave_family),
            leadingIcon = Icons.AutoMirrored.Filled.ExitToApp,
            onClick = { showLeaveDialog = true }
        )

        val canDeleteFamily = isAdmin || members.none { it.id != myMemberId }
        val deleteNotAdminMsg = stringResource(R.string.error_delete_not_admin)
        FamWakeNavRow(
            title = stringResource(R.string.settings_delete_family),
            leadingIcon = Icons.Default.DeleteForever,
            isDestructive = canDeleteFamily,
            onClick = {
                if (canDeleteFamily) {
                    showDeleteDialog = true
                } else {
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(deleteNotAdminMsg)
                    }
                }
            }
        )
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text(stringResource(R.string.settings_leave_family)) },
            text = { Text(stringResource(R.string.settings_leave_family_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        onLeaveFamily()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.settings_leave_family))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.settings_delete_family_dialog_title)) },
            text = { Text(stringResource(R.string.settings_delete_family_dialog_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val hasOtherMembers = members.any { it.id != myMemberId }
                        if (hasOtherMembers) {
                            showDeleteDialog = false
                            showDeleteWarningDialog = true
                        } else {
                            showDeleteDialog = false
                            viewModel.deleteFamily { success: Boolean ->
                                if (success) onLeaveFamily()
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.settings_delete_family_dialog_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.settings_delete_family_dialog_cancel))
                }
            }
        )
    }

    if (showDeleteWarningDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteWarningDialog = false },
            title = { Text(stringResource(R.string.settings_delete_family_warning_title)) },
            text = { Text(stringResource(R.string.settings_delete_family_warning_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteWarningDialog = false
                        viewModel.deleteFamily { success: Boolean ->
                            if (success) onLeaveFamily()
                        }
                    }
                ) {
                    Text(stringResource(R.string.settings_delete_family_warning_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteWarningDialog = false }) {
                    Text(stringResource(R.string.settings_delete_family_dialog_cancel))
                }
            }
        )
    }
}

/**
 * Einstellungen für Anzeige, Sprache, Theme, Tooltips und Push-Nachrichten.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPreferencesSection(
    viewModel: FamilyViewModel,
    currentLanguage: String,
    themePreference: String,
    tooltipsEnabled: Boolean,
    pushNotificationsEnabled: Boolean,
    isDarkTheme: Boolean
) {
    var showLanguagePicker by remember { mutableStateOf(false) }

    val systemLanguageLabel = stringResource(R.string.settings_language_system)
    val languageLabel = when (currentLanguage) {
        "system", "" -> systemLanguageLabel
        "da"  -> "Dansk"
        "de"  -> "Deutsch"
        "en"  -> "English"
        "es"  -> "Español"
        "fr"  -> "Français"
        "it"  -> "Italiano"
        "ja"  -> "日本語"
        "ko"  -> "한국어"
        "nl"  -> "Nederlands"
        "no"  -> "Norsk"
        "pl"  -> "Polski"
        "pt"  -> "Português"
        "ru"  -> "Русский"
        "sv"  -> "Svenska"
        "tr"  -> "Türkçe"
        "uk"  -> "Українська"
        "zh"  -> "简体中文"
        "id"  -> "Bahasa Indonesia"
        "vi"  -> "Tiếng Việt"
        "bn"  -> "বাংলা"
        "mr"  -> "मराठी"
        "hi"  -> "हिन्दी"
        "gsw" -> "Schweizerdeutsch"
        "swg" -> "Schwäbisch"
        "ksh" -> "Ruhrpott"
        else  -> "English"
    }

    FamWakeSectionCard(isDarkTheme = isDarkTheme) {
        FamWakeSectionHeader(
            title = stringResource(R.string.settings_display_title),
            icon = Icons.Default.Tune
        )

        FamWakeSelectField(
            label = stringResource(R.string.settings_language_title),
            value = languageLabel,
            leadingIcon = Icons.Default.Language,
            onClick = { showLanguagePicker = true }
        )

        FamWakeDivider()

        Text(
            text = stringResource(R.string.settings_appearance_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val themeOptions = listOf(
            ThemeOption("light",  Icons.Default.WbSunny,        stringResource(R.string.settings_theme_light)),
            ThemeOption("system", Icons.Default.BrightnessAuto, stringResource(R.string.settings_theme_system)),
            ThemeOption("dark",   Icons.Default.DarkMode,       stringResource(R.string.settings_theme_dark)),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            themeOptions.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = themePreference == option.code ||
                        (option.code == "system" && themePreference != "light" && themePreference != "dark"),
                    onClick = { viewModel.setThemePreference(option.code) },
                    shape = SegmentedButtonDefaults.itemShape(index, themeOptions.size),
                    icon = {},
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = option.description,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
            }
        }

        FamWakeDivider()

        FamWakeToggleRow(
            title = stringResource(R.string.settings_tooltips_title),
            subtitle = stringResource(R.string.settings_tooltips_label),
            leadingIcon = Icons.Default.Lightbulb,
            checked = tooltipsEnabled,
            onCheckedChange = { viewModel.setTooltipsEnabled(it) }
        )
        if (tooltipsEnabled) {
            TextButton(
                onClick = { viewModel.resetAllTooltips() },
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(
                    stringResource(R.string.settings_tooltips_reset),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        FamWakeDivider()

        FamWakeToggleRow(
            title = stringResource(R.string.settings_push_title),
            subtitle = stringResource(R.string.settings_push_label),
            leadingIcon = Icons.Default.NotificationsActive,
            checked = pushNotificationsEnabled,
            onCheckedChange = { viewModel.setPushNotificationsEnabled(it) }
        )
    }

    if (showLanguagePicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLanguagePicker = false },
            sheetState = sheetState
        ) {
            Text(
                text = stringResource(R.string.settings_language_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)
            )

            val mainLanguages = listOf(
                LangEntry("id", "Bahasa Indonesia"),
                LangEntry("da", "Dansk"),
                LangEntry("de", "Deutsch"),
                LangEntry("en", "English"),
                LangEntry("es", "Español"),
                LangEntry("fr", "Français"),
                LangEntry("it", "Italiano"),
                LangEntry("nl", "Nederlands"),
                LangEntry("no", "Norsk"),
                LangEntry("pl", "Polski"),
                LangEntry("pt", "Português"),
                LangEntry("sv", "Svenska"),
                LangEntry("vi", "Tiếng Việt"),
                LangEntry("tr", "Türkçe"),
                LangEntry("ru", "Русский"),
                LangEntry("uk", "Українська"),
                LangEntry("bn", "বাংলা"),
                LangEntry("mr", "मराठी"),
                LangEntry("hi", "हिन्दी"),
                LangEntry("ja", "日本語"),
                LangEntry("zh", "简体中文"),
                LangEntry("ko", "한국어")
            )
            val dialects = listOf(
                LangEntry("gsw", "Schweizerdeutsch"),
                LangEntry("ksh", "Ruhrpott"),
                LangEntry("swg", "Schwäbisch"),
            )
            val knownCodes = (mainLanguages.map { it.code } + dialects.map { it.code }).toSet()

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.8f),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(key = "lang_system") {
                    LanguageSheetRow(
                        label = systemLanguageLabel,
                        isSelected = currentLanguage == "system" || currentLanguage.isEmpty(),
                        onClick = {
                            viewModel.setLanguage("system")
                            showLanguagePicker = false
                        }
                    )
                    FamWakeDivider(modifier = Modifier.padding(horizontal = 20.dp))
                }

                items(mainLanguages, key = { it.code }) { entry ->
                    val isSelected = currentLanguage == entry.code ||
                        (entry.code == "en" && currentLanguage !in knownCodes && currentLanguage != "system" && currentLanguage.isNotEmpty())
                    LanguageSheetRow(
                        label = entry.label,
                        isSelected = isSelected,
                        onClick = {
                            viewModel.setLanguage(entry.code)
                            showLanguagePicker = false
                        }
                    )
                }

                item(key = "lang_dialects_header") {
                    FamWakeDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    Text(
                        text = stringResource(R.string.settings_language_dialects),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }

                items(dialects, key = { it.code }) { entry ->
                    LanguageSheetRow(
                        label = entry.label,
                        isSelected = currentLanguage == entry.code,
                        onClick = {
                            viewModel.setLanguage(entry.code)
                            showLanguagePicker = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguageSheetRow(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/**
 * Spenden-, Hilfs- und Feedback-Optionen.
 */
@Composable
fun SettingsSupportSection(
    isDarkTheme: Boolean,
    context: Context,
    onStartOnboarding: () -> Unit,
    onNavigateToFeedback: () -> Unit,
    onOpenDonationDialog: () -> Unit
) {
    FamWakeSectionCard(
        isDarkTheme = isDarkTheme,
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
    ) {
        FamWakeSectionHeader(
            title = stringResource(R.string.settings_support_title),
            icon = Icons.Default.Favorite
        )
        Text(
            stringResource(R.string.settings_support_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        val donateInteractionSource = remember { MutableInteractionSource() }
        Button(
            onClick = onOpenDonationDialog,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .bounceClick(donateInteractionSource),
            interactionSource = donateInteractionSource,
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Favorite, contentDescription = stringResource(R.string.cd_donate_button))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.settings_support_donate))
        }
    }

    FamWakeSectionCard(isDarkTheme = isDarkTheme) {
        FamWakeSectionHeader(
            title = stringResource(R.string.settings_help_feedback_title),
            icon = Icons.Default.Description
        )

        val tourTitle = stringResource(R.string.settings_start_onboarding)
            .removePrefix("🎓")
            .trim()
        FamWakeNavRow(
            title = tourTitle,
            leadingIcon = Icons.Default.School,
            onClick = onStartOnboarding
        )

        FamWakeNavRow(
            title = stringResource(R.string.settings_feedback_button),
            leadingIcon = Icons.Default.RateReview,
            onClick = onNavigateToFeedback
        )

        FamWakeNavRow(
            title = stringResource(R.string.settings_support_button),
            leadingIcon = Icons.Default.Email,
            isExternal = true,
            onClick = {
                val subject = Uri.encode("Feedback: FamWake App")
                val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = "mailto:hey@goork.de?subject=$subject".toUri()
                }
                try {
                    context.startActivity(intent)
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(context, context.getString(R.string.error_no_app_found), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/**
 * Abmelde- und In-App Konto-Lösch-Bereich (1:1 Parität mit iOS).
 */
@Composable
fun SettingsLogoutSection(
    isDarkTheme: Boolean,
    onLogout: () -> Unit,
    onDeleteAccount: () -> Unit
) {
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var isDeletingAccount by remember { mutableStateOf(false) }

    FamWakeSectionCard(
        isDarkTheme = isDarkTheme,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.3f)
    ) {
        FamWakeNavRow(
            title = stringResource(R.string.settings_logout),
            leadingIcon = Icons.AutoMirrored.Filled.Logout,
            isDestructive = true,
            enabled = !isDeletingAccount,
            onClick = { showLogoutDialog = true }
        )

        FamWakeNavRow(
            title = stringResource(R.string.settings_delete_account),
            leadingIcon = Icons.Default.PersonRemove,
            isDestructive = true,
            enabled = !isDeletingAccount,
            onClick = { showDeleteAccountDialog = true }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(stringResource(R.string.settings_logout)) },
            text = { Text(stringResource(R.string.settings_logout_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        onLogout()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.settings_logout))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { if (!isDeletingAccount) showDeleteAccountDialog = false },
            title = { Text(stringResource(R.string.settings_delete_account)) },
            text = { Text(stringResource(R.string.settings_delete_account_message)) },
            confirmButton = {
                TextButton(
                    enabled = !isDeletingAccount,
                    onClick = {
                        isDeletingAccount = true
                        showDeleteAccountDialog = false
                        onDeleteAccount()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.settings_delete_account))
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isDeletingAccount,
                    onClick = { showDeleteAccountDialog = false }
                ) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }
}
