package de.familienwecker.famwake.algorithm

import de.familienwecker.famwake.model.FamilyMember
import de.familienwecker.famwake.model.FamilySchedule
import de.familienwecker.famwake.model.ScheduleMessage
import de.familienwecker.famwake.model.ScheduleResult
import de.familienwecker.famwake.util.minusMinutes
import de.familienwecker.famwake.util.plusMinutes
import de.familienwecker.famwake.util.isBefore
import de.familienwecker.famwake.util.isAfter
import kotlinx.datetime.LocalTime

class Scheduler {

    fun calculateIdealSchedule(
        members: List<FamilyMember>,
        breakfastDurationMinutes: Long = 30,
        globalBufferMinutes: Long = 0
    ): FamilySchedule {
        // Limit active members (max 6 per UI constraint)
        val allActiveMembers = members.filter { !it.isPaused }
        val activeMembers = allActiveMembers.take(6)
        // M11: Warnung wenn aktive Mitglieder abgeschnitten werden
        val memberLimitExceeded = allActiveMembers.size > 6

        if (activeMembers.isEmpty()) {
            return FamilySchedule(emptyList(), null, true, ScheduleMessage.NoActiveMembers)
        }

        // 1. Versuche die exakte Reihung ohne Zeit-Verschiebung, mit vollem Puffer
        val initialResult = evaluatePermutation(activeMembers, breakfastDurationMinutes, 0, globalBufferMinutes, includeInvalid = true)
        if (initialResult.isValid) {
            return if (memberLimitExceeded) initialResult.copy(scheduleMessage = ScheduleMessage.MemberLimitExceeded(allActiveMembers.size, 6)) else initialResult
        }

        // 2. Puffer schrittweise reduzieren (5er-Schritte)
        if (globalBufferMinutes > 0) {
            var reducedBuffer = globalBufferMinutes - 5
            while (reducedBuffer >= 0) {
                val bufferResult = evaluatePermutation(activeMembers, breakfastDurationMinutes, 0, reducedBuffer)
                if (bufferResult.isValid) {
                    return bufferResult.copy(scheduleMessage = ScheduleMessage.BufferReduced(globalBufferMinutes, reducedBuffer))
                }
                reducedBuffer -= 5
            }
        }

        // 3. Fallback: Erlaube moderate Zeit-Verschiebungen (5-15 Min) bei festgehaltener Reihung, ohne Puffer
        for (shiftMinutes in 5..15 step 5) {
            val flexibleSchedule = evaluatePermutation(activeMembers, breakfastDurationMinutes, shiftMinutes, 0)
            if (flexibleSchedule.isValid) {
                return flexibleSchedule.copy(scheduleMessage = ScheduleMessage.TimeAdjusted(shiftMinutes))
            }
        }

        // 4. Fallback: Frühstück leicht verkürzen und mit Verschiebungen erneut probieren
        if (breakfastDurationMinutes >= 15) {
            for (reduceBreakfast in 5..10 step 5) {
                val reducedDuration = breakfastDurationMinutes - reduceBreakfast
                val reductionSchedule = evaluatePermutation(activeMembers, reducedDuration, 0, 0)

                if (reductionSchedule.isValid) {
                    return reductionSchedule.copy(scheduleMessage = ScheduleMessage.BreakfastReduced(reduceBreakfast))
                }

                // Kombiniere Frühstücksverkürzung mit Zeit-Verschiebung
                for (shiftMinutes in 5..15 step 5) {
                    val flexibleReductionSchedule = evaluatePermutation(activeMembers, reducedDuration, shiftMinutes, 0)
                    if (flexibleReductionSchedule.isValid) {
                        return flexibleReductionSchedule.copy(scheduleMessage = ScheduleMessage.BreakfastAndTimeAdjusted(reduceBreakfast, shiftMinutes))
                    }
                }
            }
        }

        // 5. Endgültiger Fehlschlag: Best-Effort Plan zurückgeben (vom ersten Versuch)
        return initialResult.copy(
            isValid = false,
            scheduleMessage = extractConflictMessage(initialResult)
        )
    }

    private fun toMinutes(time: LocalTime): Int = time.hour * 60 + time.minute

    private fun fromLinearMinutes(minutes: Int): LocalTime {
        val wrapped = ((minutes % 1440) + 1440) % 1440
        return LocalTime(wrapped / 60, wrapped % 60)
    }

    private fun extractConflictMessage(schedule: FamilySchedule): ScheduleMessage {
        // Findet das erste Mitglied, das den Check gerissen hat (wakeUpTime < earliestWakeUp)
        for (s in schedule.memberSchedules) {
            val earliestMin = toMinutes(s.member.earliestWakeUp)
            var wakeMin = toMinutes(s.wakeUpTime)
            val latestRaw = toMinutes(s.member.latestWakeUp)
            // Bei Nachtschicht-Wrap (latest < earliest, z.B. 22:00..01:00) Zeiten < earliest ggf. dem Folgetag zuordnen,
            // aber nur wenn nicht offensichtlich auf 00:00 geclampt wurde.
            if (latestRaw < earliestMin && wakeMin <= latestRaw) {
                wakeMin += 1440
            }
            if (wakeMin < earliestMin) {
                return ScheduleMessage.MemberConflict(s.member.name)
            }
        }
        return ScheduleMessage.NoValidScheduleFound
    }

    private fun evaluatePermutation(
        orderedMembers: List<FamilyMember>,
        breakfastDurationMinutes: Long,
        shiftToleranceMinutes: Int = 0,
        globalBufferMinutes: Long = 0,
        includeInvalid: Boolean = false
    ): FamilySchedule {
        // Lineare Minuten ab 00:00 des Wecktags (0..2880), um Mitternachts-Überläufe bei Nachtschichten sauber abzubilden
        fun memberLinearTimes(m: FamilyMember): Triple<Int, Int, Int?> {
            val earliest = toMinutes(m.earliestWakeUp)
            val rawLatest = toMinutes(m.latestWakeUp)
            val latest = if (rawLatest < earliest) rawLatest + 1440 else rawLatest
            val leave = m.leaveHomeTime?.let {
                val lm = toMinutes(it)
                if (lm < earliest) lm + 1440 else lm
            }
            return Triple(earliest, latest, leave)
        }

        val breakfastEaters = orderedMembers.filter { it.wantsBreakfast && !it.isSimpleMode }
        var breakfastStartMin: Int? = null
        var minLeaveForBreakfastEatersMin = 2880

        if (breakfastEaters.isNotEmpty()) {
            for (m in breakfastEaters) {
                val (_, latest, leave) = memberLinearTimes(m)
                val naturalBathEnd = latest + m.bathroomDurationMinutes.coerceAtLeast(0).toInt()
                val effectiveLeave = leave ?: naturalBathEnd
                if (effectiveLeave < minLeaveForBreakfastEatersMin) {
                    minLeaveForBreakfastEatersMin = effectiveLeave
                }
            }
            // Clamp auf >= 0 (verhindert Unterlauf in den Vortag bei sehr frühen Schichten)
            breakfastStartMin = maxOf(0, minLeaveForBreakfastEatersMin - breakfastDurationMinutes.toInt())
        }

        data class LinearSchedule(
            val member: FamilyMember,
            var wakeUpMin: Int,
            var bathroomStartMin: Int,
            var bathroomEndMin: Int,
            val bufferAfter: Long,
            val earliestMin: Int,
            val latestMin: Int,
            val leaveMin: Int?
        )

        val linearSchedules = mutableListOf<LinearSchedule>()
        var currentLatestBathroomEndMin = 2880
        var isValid = true

        for (index in orderedMembers.indices.reversed()) {
            val member = orderedMembers[index]
            val (earliestMin, latestMin, leaveMin) = memberLinearTimes(member)

            if (member.isSimpleMode) {
                linearSchedules.add(
                    LinearSchedule(
                        member = member,
                        wakeUpMin = latestMin,
                        bathroomStartMin = latestMin,
                        bathroomEndMin = latestMin,
                        bufferAfter = 0L,
                        earliestMin = earliestMin,
                        latestMin = latestMin,
                        leaveMin = leaveMin
                    )
                )
                continue
            }

            val allowedLatestMin = minOf(2880, latestMin + shiftToleranceMinutes)
            val allowedEarliestMin = maxOf(0, earliestMin - shiftToleranceMinutes)

            // Fixierte Weckzeit (z.B. durch Snooze oder 0-Minuten-Fenster): earliestWakeUp == latestWakeUp
            val isFixed = member.earliestWakeUp == member.latestWakeUp
            val isMemberSnoozed = member.snoozeUntil != null

            val bathDuration = member.bathroomDurationMinutes.coerceAtLeast(0).toInt()
            var maxAllowedBathroomEndMin = minOf(currentLatestBathroomEndMin, allowedLatestMin + bathDuration)

            if (member.wantsBreakfast && breakfastStartMin != null) {
                val effectiveDuration = (member.breakfastDurationMinutes ?: breakfastDurationMinutes).toInt()
                val memberBreakfastStart = if (effectiveDuration == breakfastDurationMinutes.toInt()) {
                    breakfastStartMin
                } else {
                    val mStart = if (breakfastEaters.isNotEmpty()) minLeaveForBreakfastEatersMin else 8 * 60
                    maxOf(0, mStart - effectiveDuration)
                }
                if (memberBreakfastStart <= maxAllowedBathroomEndMin) {
                    maxAllowedBathroomEndMin = memberBreakfastStart
                }
            }

            if (leaveMin != null && leaveMin < maxAllowedBathroomEndMin) {
                maxAllowedBathroomEndMin = leaveMin
            }

            val wakeUpMin: Int
            val bathroomEndMin: Int
            if (isFixed) {
                wakeUpMin = latestMin
                bathroomEndMin = wakeUpMin + bathDuration
                if (!isMemberSnoozed && bathroomEndMin > maxAllowedBathroomEndMin) {
                    if (!includeInvalid) {
                        return FamilySchedule(emptyList(), null, false, ScheduleMessage.NoValidScheduleFound)
                    }
                    isValid = false
                }
            } else {
                wakeUpMin = maxOf(0, maxAllowedBathroomEndMin - bathDuration)
                bathroomEndMin = maxAllowedBathroomEndMin
            }

            if (!isFixed && wakeUpMin < allowedEarliestMin) {
                if (!includeInvalid) {
                    return FamilySchedule(emptyList(), null, false, ScheduleMessage.NoValidScheduleFound)
                }
                isValid = false
            }

            val effectiveBuffer = if (index < orderedMembers.lastIndex) {
                member.dayProfiles?.values?.firstOrNull()?.bufferMinutes ?: globalBufferMinutes
            } else {
                0L
            }

            val prevBuffer = if (index > 0) {
                var buffer = 0L
                for (p in (index - 1) downTo 0) {
                    val prev = orderedMembers[p]
                    if (!prev.isSimpleMode) {
                        buffer = prev.dayProfiles?.values?.firstOrNull()?.bufferMinutes ?: globalBufferMinutes
                        break
                    }
                }
                buffer
            } else {
                0L
            }

            linearSchedules.add(
                LinearSchedule(
                    member = member,
                    wakeUpMin = wakeUpMin,
                    bathroomStartMin = wakeUpMin,
                    bathroomEndMin = bathroomEndMin,
                    bufferAfter = effectiveBuffer,
                    earliestMin = earliestMin,
                    latestMin = latestMin,
                    leaveMin = leaveMin
                )
            )
            currentLatestBathroomEndMin = maxOf(0, wakeUpMin - prevBuffer.toInt())
        }

        val hasSnoozeActive = orderedMembers.any { !it.isSimpleMode && it.snoozeUntil != null }

        // Vorwärts-Korrektur-Pass
        val forwardLinear = linearSchedules.reversed().toMutableList()
        var lastBathIndex = -1
        for (i in forwardLinear.indices) {
            val next = forwardLinear[i]
            if (next.member.isSimpleMode) continue

            if (lastBathIndex >= 0) {
                val current = forwardLinear[lastBathIndex]
                val requiredNextStart = current.bathroomEndMin + current.bufferAfter.toInt()
                if (next.wakeUpMin < requiredNextStart) {
                    val shiftedWakeUp = requiredNextStart
                    val nextBathDuration = next.member.bathroomDurationMinutes.coerceAtLeast(0).toInt()
                    val shiftedBathroomEnd = shiftedWakeUp + nextBathDuration

                    if (!hasSnoozeActive) {
                        val nextAllowedLatest = minOf(2880, next.latestMin + shiftToleranceMinutes)
                        if (shiftedWakeUp > nextAllowedLatest || (next.leaveMin != null && shiftedBathroomEnd > next.leaveMin)) {
                            isValid = false
                            if (!includeInvalid) {
                                return FamilySchedule(emptyList(), null, false, ScheduleMessage.NoValidScheduleFound)
                            }
                        }
                    }

                    next.wakeUpMin = shiftedWakeUp
                    next.bathroomStartMin = shiftedWakeUp
                    next.bathroomEndMin = shiftedBathroomEnd
                }
            }
            lastBathIndex = i
        }

        // Post-Validation Frühstück
        if (breakfastStartMin != null && isValid && !hasSnoozeActive) {
            for (s in forwardLinear) {
                if (s.member.wantsBreakfast && !s.member.isSimpleMode) {
                    val cutoff = if (s.member.breakfastDurationMinutes != null && s.member.breakfastDurationMinutes != breakfastDurationMinutes) {
                        val mStart = if (breakfastEaters.isNotEmpty()) minLeaveForBreakfastEatersMin else 8 * 60
                        maxOf(0, mStart - s.member.breakfastDurationMinutes.toInt())
                    } else {
                        breakfastStartMin
                    }
                    if (s.bathroomEndMin > cutoff) {
                        isValid = false
                        if (!includeInvalid) return FamilySchedule(emptyList(), null, false, ScheduleMessage.NoValidScheduleFound)
                    }
                }
            }
        }

        if (hasSnoozeActive && !isValid) {
            isValid = true
        }

        val forwardSchedules = forwardLinear.map {
            ScheduleResult(
                member = it.member,
                wakeUpTime = fromLinearMinutes(it.wakeUpMin),
                bathroomStartTime = fromLinearMinutes(it.bathroomStartMin),
                bathroomEndTime = fromLinearMinutes(it.bathroomEndMin),
                bufferAfter = it.bufferAfter
            )
        }

        return FamilySchedule(
            memberSchedules = forwardSchedules,
            breakfastTime = breakfastStartMin?.let(::fromLinearMinutes),
            isValid = isValid,
            scheduleMessage = if (isValid) ScheduleMessage.OptimalPlan else ScheduleMessage.NoValidScheduleFound
        )
    }
}
