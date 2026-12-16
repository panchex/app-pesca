package cl.apppesca.core.trips

import cl.apppesca.core.config.AppConfig
import cl.apppesca.core.model.TripCompanion
import cl.apppesca.core.model.Expense
import cl.apppesca.core.model.Relation
import cl.apppesca.core.model.Shift
import cl.apppesca.core.model.Trip
import cl.apppesca.core.spots.ValidationException
import cl.apppesca.core.time.ChileTime
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Viajes locales (RF-8): aviso 24 a 36 h antes, acompañantes por apodo y gastos propios. */
class TripPlanner(private val cfg: AppConfig.Trips = AppConfig.Trips(), private val time: ChileTime = ChileTime()) {
    private val hour = 3_600_000L
    private val minute = 60_000L

    private fun quiet(ms: Long): Boolean {
        val h = time.localHour(ms)
        return if (cfg.quietHoursStart > cfg.quietHoursEnd) h >= cfg.quietHoursStart || h < cfg.quietHoursEnd
        else h >= cfg.quietHoursStart && h < cfg.quietHoursEnd
    }

    /**
     * Hora del aviso previo dentro de [salida − máx, salida − mín] horas, lo más cerca del punto medio
     * (30 h) y fuera de horas de silencio, en pasos de 30 minutos. Si faltan menos de "mín" horas,
     * avisa en 1 minuto. Devuelve null si el viaje ya pasó.
     */
    fun reminderTime(departure: Long, now: Long): Long? {
        if (departure <= now) return null
        val earliest = departure - cfg.reminderMaxHoursBefore * hour
        val latest = departure - cfg.reminderMinHoursBefore * hour
        if (latest <= now) return now + minute
        val target = departure - ((cfg.reminderMinHoursBefore + cfg.reminderMaxHoursBefore) / 2.0 * hour).roundToLong()
        val start = max(earliest, now + minute)
        var best: Long? = null
        var ms = start
        while (ms <= latest) {
            if (!quiet(ms) && (best == null || abs(ms - target) < abs(best - target))) best = ms
            ms += 30 * minute
        }
        return best ?: max(start, min(target, latest))
    }

    /** Turno propuesto según la hora local de salida. */
    fun suggestShift(departure: Long): Shift {
        val h = time.localHour(departure)
        return when (h) {
            in 5..11 -> Shift.DIA
            in 12..18 -> Shift.TARDE
            else -> Shift.NOCHE
        }
    }
}

object TripRules {
    fun companion(id: String, nickname: String, relation: Relation): TripCompanion {
        val n = nickname.trim()
        if (n.isEmpty()) throw ValidationException("nickname", "trips_error_apodo")
        return TripCompanion(id, n.take(40), relation)
    }

    fun addExpense(trip: Trip, id: String, amountClp: Double, note: String): Trip {
        if (!amountClp.isFinite() || amountClp <= 0) throw ValidationException("amount", "trips_error_monto")
        return trip.copy(expenses = trip.expenses + Expense(id, amountClp.roundToLong(), note.trim().take(80)))
    }

    fun total(trip: Trip): Long = trip.expenses.sumOf { it.amountClp }

    /**
     * Punto de encuentro: la hora de juntarse no puede ser después de la salida ni más de 12 h antes.
     * Sin hora de encuentro, se guarda solo el lugar.
     */
    fun meeting(departure: Long, meetTime: Long?, meetPlace: String?): Pair<Long?, String?> {
        if (meetTime != null && (meetTime > departure || departure - meetTime > 12 * 3_600_000L)) {
            throw ValidationException("meetTime", "trips_error_encuentro")
        }
        return meetTime to meetPlace?.trim()?.ifEmpty { null }?.take(120)
    }
}
