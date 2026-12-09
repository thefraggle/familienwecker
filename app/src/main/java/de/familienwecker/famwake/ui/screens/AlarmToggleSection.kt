package de.familienwecker.famwake.ui.screens

import androidx.compose.ui.platform.testTag

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.familienwecker.famwake.R
import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.FamilySchedule
import de.familienwecker.famwake.model.toJavaLocalTime
import de.familienwecker.famwake.ui.components.TooltipBubble
import de.familienwecker.famwake.ui.components.bounceClick
import de.familienwecker.famwake.ui.viewmodel.FamilyViewModel
import de.familienwecker.famwake.ui.viewmodel.setAlarmEnabled
import de.familienwecker.famwake.ui.viewmodel.checkAndShowReview
import de.familienwecker.famwake.ui.viewmodel.toggleAwakeMember
import de.familienwecker.famwake.util.findActivity

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

@Composable
fun AlarmToggleSection(
    viewModel: FamilyViewModel,
    context: Context,
    isDarkTheme: Boolean,
    isAlarmEnabled: Boolean,
    tooltipsEnabled: Boolean,
    tooltipSwitchSeen: Boolean,
    tooltipAwakeSeen: Boolean,
    myMemberId: String?,
    members: List<FamilyMember>,
    deviceSchedule: FamilySchedule?,
    isAwakeTodayLocal: Boolean
) {
    val haptic = LocalHapticFeedback.current
    val toggleCardColor by animateColorAsState(
        targetValue = if (isDarkTheme) {
            if (isAlarmEnabled) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        } else {
            if (isAlarmEnabled) MaterialTheme.colorScheme.surface
            else MaterialTheme.colorScheme.surfaceVariant
        },
        animationSpec = tween(durationMillis = 300),
        label = "toggleCardColor"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDarkTheme) 0.dp else 2.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        colors = CardDefaults.cardColors(containerColor = toggleCardColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            val vacationUntil by viewModel.vacationUntil.collectAsState()
            val isVacationActive = remember(vacationUntil) {
                if (vacationUntil.isNullOrBlank()) false
                else java.time.LocalDate.now().toString() <= vacationUntil!!
            }

            if (isVacationActive && !vacationUntil.isNullOrBlank()) {
                // Urlaubsmodus aktiv: Elegante, aufgeräumte Einzelkarte ohne widersprüchlichen Schalter
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f, fill = false)
                    ) {
                        Text("🌴", style = MaterialTheme.typography.titleLarge)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.vacation_mode_banner_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.clearVacation()
                        },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    ) {
                        Text(
                            text = stringResource(R.string.vacation_mode_end_button),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
                Spacer(modifier = Modifier.height(10.dp))

                val formattedVac = viewModel.formatVacationDate(vacationUntil)
                Text(
                    text = stringResource(R.string.vacation_mode_last_day_off, formattedVac),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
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
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isAlarmEnabled) stringResource(R.string.main_alarm_enabled) else stringResource(R.string.main_alarm_disabled),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = if (isAlarmEnabled) stringResource(R.string.main_alarm_enabled_desc) else stringResource(R.string.main_alarm_disabled_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Switch(
                        checked = isAlarmEnabled,
                        onCheckedChange = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.setAlarmEnabled(it)
                            context.findActivity()?.let { activity ->
                                viewModel.checkAndShowReview(activity)
                            }
                        },
                        enabled = myMemberId != null,
                        modifier = Modifier.testTag("main_alarm_toggle")
                    )
                }

                if (tooltipsEnabled && !tooltipSwitchSeen && myMemberId != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TooltipBubble(
                        visible = true,
                        text = stringResource(R.string.tooltip_alarm_switch),
                        onDismiss = { viewModel.markTooltipSeen(viewModel.tooltipKeySwitch) },
                        isDark = isDarkTheme
                    )
                }
            }

            val myMember = members.find { it.id == myMemberId }

            // Phase 1: "Ich bin schon wach ☀️" – nur VOR der Weckzeit und wenn noch nicht als wach markiert
            val isAwakeButtonVisible = remember(myMember, isAlarmEnabled, deviceSchedule, isAwakeTodayLocal, isVacationActive) {
                if (myMember == null || !isAlarmEnabled || isAwakeTodayLocal || isVacationActive) return@remember false

                val nowDt = java.time.LocalDateTime.now()
                val todayDate = nowDt.toLocalDate()

                for (offset in 0..6) {
                    val date = todayDate.plusDays(offset.toLong())
                    val dow = date.dayOfWeek.value
                    val profile = myMember.dayProfiles?.get(dow)
                    if (profile != null && profile.isActive) {
                        val myScheduledTime = if (offset == 0) {
                            deviceSchedule?.memberSchedules
                                ?.find { it.member.id == myMemberId }
                                ?.wakeUpTime?.toJavaLocalTime()
                        } else null
                        val alarmTime = myScheduledTime ?: profile.earliestWakeUp.toJavaLocalTime()
                        val targetDt = java.time.LocalDateTime.of(date, alarmTime)

                        if (nowDt < targetDt) {
                            val windowStart = targetDt.minusHours(4)
                            return@remember nowDt >= windowStart && nowDt < targetDt
                        }
                    }
                }
                false
            }

            // Phase 2: "Bad ist frei! 🚿" – NACH dem Aufstehen (entweder vorzeitig via Wach-Button oder ab regulärer Weckzeit bis +120 Min)
            val isBathroomFreeButtonVisible = remember(myMember, isAlarmEnabled, deviceSchedule, isAwakeTodayLocal, isVacationActive) {
                if (myMember == null || !isAlarmEnabled || isVacationActive) return@remember false

                val nowDt = java.time.LocalDateTime.now()
                val todayDate = nowDt.toLocalDate()
                val todayDow = todayDate.dayOfWeek.value
                val todayProfile = myMember.dayProfiles?.get(todayDow)
                if (todayProfile != null && todayProfile.isActive) {
                    val myScheduledTime = deviceSchedule?.memberSchedules
                        ?.find { it.member.id == myMemberId }
                        ?.wakeUpTime?.toJavaLocalTime()
                    val alarmTime = myScheduledTime ?: todayProfile.earliestWakeUp.toJavaLocalTime()
                    val todayAlarmDt = java.time.LocalDateTime.of(todayDate, alarmTime)
                    val windowEnd = todayAlarmDt.plusMinutes(120)

                    if (isAwakeTodayLocal) {
                        // Vorab aufgestanden: Sichtbar ab Klick im Morgenfenster bis 2h nach Weckzeit
                        val windowStart = todayAlarmDt.minusHours(4)
                        return@remember nowDt >= windowStart && nowDt <= windowEnd
                    } else {
                        // Regulär aufgestanden: Sichtbar ab Weckzeit bis 2h danach
                        return@remember nowDt >= todayAlarmDt && nowDt <= windowEnd
                    }
                }
                false
            }

            // Animated Container für Phase 1: "Ich bin schon wach"
            AnimatedVisibility(
                visible = isAwakeButtonVisible,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                if (myMember != null) {
                    Column {
                        Spacer(modifier = Modifier.height(16.dp))
                        val awakeInteractionSource = remember { MutableInteractionSource() }

                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                myMemberId?.let { viewModel.toggleAwakeMember(it) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .bounceClick(awakeInteractionSource),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            interactionSource = awakeInteractionSource,
                            enabled = true,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.WbSunny,
                                contentDescription = stringResource(R.string.cd_awake_button),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.awake_today_desc),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        if (tooltipsEnabled && !tooltipAwakeSeen) {
                            Spacer(modifier = Modifier.height(8.dp))
                            TooltipBubble(
                                visible = true,
                                text = stringResource(R.string.tooltip_awake_button),
                                onDismiss = { viewModel.markTooltipSeen(viewModel.tooltipKeyAwake) },
                                isDark = isDarkTheme
                            )
                        }
                    }
                }
            }

            // Animated Container für Phase 2: "Bad ist frei! 🚿"
            AnimatedVisibility(
                visible = isBathroomFreeButtonVisible,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                if (myMember != null) {
                    Column {
                        val bathroomFreeSending by viewModel.bathroomFreeSending.collectAsState()
                        val bathroomFreeSent by viewModel.bathroomFreeSent.collectAsState()
                        val bathroomInteractionSource = remember { MutableInteractionSource() }

                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.notifyBathroomFree()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .bounceClick(bathroomInteractionSource),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            interactionSource = bathroomInteractionSource,
                            enabled = !bathroomFreeSending && !bathroomFreeSent,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (bathroomFreeSent)
                                    MaterialTheme.colorScheme.tertiaryContainer
                                else
                                    MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = if (bathroomFreeSent)
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                else
                                    MaterialTheme.colorScheme.onSecondaryContainer,
                                disabledContainerColor = if (bathroomFreeSent)
                                    MaterialTheme.colorScheme.tertiaryContainer
                                else
                                    MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = if (bathroomFreeSent)
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                else
                                    MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shower,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = if (bathroomFreeSent)
                                    stringResource(R.string.bathroom_free_success)
                                else
                                    stringResource(R.string.bathroom_free_button),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (bathroomFreeSending) {
                                Spacer(modifier = Modifier.width(12.dp))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
