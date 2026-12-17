package pt.ubi.di.pdm.ecotrack.reminders

import pt.ubi.di.pdm.ecotrack.settings.Settings
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

sealed interface ReminderMessage {
    data class Streak(val days: Int) : ReminderMessage
    data object Simple : ReminderMessage

    /** Já há uma ação hoje: avisa na mesma, sem dizer que o streak está em risco. */
    data object Done : ReminderMessage
}

/** Dias consecutivos com ação, a contar de hoje ou, se hoje ainda não há, de ontem. */
fun currentStreak(actionDays: Set<LocalDate>, today: LocalDate): Int {
    var day = if (today in actionDays) today else today.minusDays(1)
    var n = 0
    while (day in actionDays) {
        n++
        day = day.minusDays(1)
    }
    return n
}

/** Decisão pura do lembrete: null = não notificar. */
fun reminderMessage(
    settings: Settings,
    today: LocalDate,
    permitted: Boolean,
    actionDays: Set<LocalDate>,
): ReminderMessage? {
    if (!settings.notificationsEnabled || !settings.dailyReminder || !permitted) return null
    if (today.dayOfWeek !in settings.reminderDays) return null
    return messageFor(settings, today, actionDays)
}

/** O texto do lembrete de [today], também usado na pré-visualização dos Lembretes. */
fun messageFor(settings: Settings, today: LocalDate, actionDays: Set<LocalDate>): ReminderMessage {
    if (today in actionDays) return ReminderMessage.Done
    val streak = currentStreak(actionDays, today)
    return if (settings.streakAlert && streak > 0) ReminderMessage.Streak(streak) else ReminderMessage.Simple
}

/** Tempo até à próxima ocorrência de hh:mm (hoje se ainda não passou, senão amanhã). */
fun initialDelay(now: ZonedDateTime, hour: Int, minute: Int): Duration {
    var next = now.toLocalDate().atTime(hour, minute).atZone(now.zone)
    if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atTime(hour, minute).atZone(now.zone)
    return Duration.between(now, next)
}
