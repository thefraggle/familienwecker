package de.familienwecker.famwake.model

import kotlinx.datetime.LocalTime

/**
 * Standard-Wochenplan beim Neuanlegen eines Familienmitglieds:
 * Werktage (Mo–Fr) aktiv, Wochenende (Sa–So) inaktiv.
 */
fun defaultNewMemberDayProfiles(
    earliestWakeUp: LocalTime = LocalTime(6, 0),
    latestWakeUp: LocalTime = LocalTime(7, 30),
    bathroomDurationMinutes: Long = 20L,
    wantsBreakfast: Boolean = true,
    leaveHomeTime: LocalTime? = null,
    breakfastDurationMinutes: Long? = null,
    isSimpleMode: Boolean = false
): Map<Int, DayProfile> = (1..7).associateWith { day ->
    DayProfile(
        isActive = day in 1..5,
        earliestWakeUp = earliestWakeUp,
        latestWakeUp = latestWakeUp,
        bathroomDurationMinutes = bathroomDurationMinutes,
        wantsBreakfast = wantsBreakfast,
        leaveHomeTime = leaveHomeTime,
        breakfastDurationMinutes = breakfastDurationMinutes,
        isSimpleMode = isSimpleMode
    )
}

/**
 * Fallback-Wochenplan für bestehende Legacy-Mitglieder ohne dayProfiles (alle 7 Tage aktiv).
 */
fun defaultLegacyMemberDayProfiles(
    earliestWakeUp: LocalTime = LocalTime(6, 0),
    latestWakeUp: LocalTime = LocalTime(7, 30),
    bathroomDurationMinutes: Long = 20L,
    wantsBreakfast: Boolean = true,
    leaveHomeTime: LocalTime? = null,
    breakfastDurationMinutes: Long? = null,
    isSimpleMode: Boolean = false
): Map<Int, DayProfile> = (1..7).associateWith {
    DayProfile(
        isActive = true,
        earliestWakeUp = earliestWakeUp,
        latestWakeUp = latestWakeUp,
        bathroomDurationMinutes = bathroomDurationMinutes,
        wantsBreakfast = wantsBreakfast,
        leaveHomeTime = leaveHomeTime,
        breakfastDurationMinutes = breakfastDurationMinutes,
        isSimpleMode = isSimpleMode
    )
}

/**
 * Aktiviert alle [targetDays], falls mindestens einer davon inaktiv ist;
 * deaktiviert [targetDays], falls bereits alle aktiv sind.
 * Bereits konfigurierte Zeiten und Dauern bleiben erhalten.
 */
fun togglePresetDays(
    profiles: Map<Int, DayProfile>,
    targetDays: Set<Int>
): Map<Int, DayProfile> {
    val allActive = targetDays.isNotEmpty() && targetDays.all { profiles[it]?.isActive == true }
    val nextState = !allActive
    return (1..7).associateWith { day ->
        val existing = profiles[day] ?: DayProfile(isActive = false)
        if (day in targetDays) existing.copy(isActive = nextState) else existing
    }
}

/**
 * Formatiert aktive Wochentage kompakt (z. B. "Mo–Fr", "Sa–So", "Mo, Mi, Fr").
 * Liefert null, wenn alle 7 Tage deaktiviert sind.
 */
fun formatActiveDaysSummary(
    dayProfiles: Map<Int, DayProfile>?,
    shortDayLabel: (Int) -> String
): String? {
    val activeDays = if (dayProfiles == null) {
        (1..7).toList()
    } else {
        (1..7).filter { dayProfiles[it]?.isActive == true }
    }
    if (activeDays.isEmpty()) return null
    if (activeDays.size == 7) return "${shortDayLabel(1)}–${shortDayLabel(7)}"
    if (activeDays == listOf(6, 7)) return "${shortDayLabel(6)}–${shortDayLabel(7)}"

    val isContiguous = activeDays.zipWithNext().all { (a, b) -> b == a + 1 }
    if (isContiguous && activeDays.size >= 3) {
        return "${shortDayLabel(activeDays.first())}–${shortDayLabel(activeDays.last())}"
    }
    return activeDays.joinToString(", ") { shortDayLabel(it) }
}

/**
 * Liefert das für die Karten-Vorschau maßgebliche [DayProfile] (bevorzugt [preferredDay],
 * sonst erster aktiver Wochentag). Bei Legacy-Profilen (`dayProfiles == null`) wird ein
 * synthetisches aktives Profil aus den Stammfeldern erzeugt.
 */
fun resolveReferenceWakeProfile(
    member: FamilyMember,
    preferredDay: Int
): DayProfile? {
    val profiles = member.dayProfiles
    if (profiles == null) {
        return DayProfile(
            isActive = true,
            earliestWakeUp = member.earliestWakeUp,
            latestWakeUp = member.latestWakeUp,
            bathroomDurationMinutes = member.bathroomDurationMinutes,
            wantsBreakfast = member.wantsBreakfast,
            leaveHomeTime = member.leaveHomeTime,
            breakfastDurationMinutes = member.breakfastDurationMinutes,
            isSimpleMode = member.isSimpleMode
        )
    }
    val preferred = profiles[preferredDay]
    if (preferred != null && preferred.isActive) return preferred
    return (1..7).asSequence()
        .mapNotNull { profiles[it] }
        .firstOrNull { it.isActive }
}

/**
 * Wählt maximal einen noch ungesehenen Tooltip-Key aus einer priorisierten Kandidatenliste.
 */
fun selectActiveTooltipKey(
    tooltipsEnabled: Boolean,
    candidates: List<Pair<String, Boolean>>
): String? {
    if (!tooltipsEnabled) return null
    return candidates.firstOrNull { (_, seen) -> !seen }?.first
}
