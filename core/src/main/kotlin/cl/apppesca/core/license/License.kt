package cl.apppesca.core.license

import cl.apppesca.core.model.LicenseDuration
import cl.apppesca.core.model.LicenseType
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.WaterType
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Licencia de pesca recreativa en el perfil local (RF-7.4, RF-7.5). Sin edad ni datos de discapacidad. */
enum class LicenseStatus { EXENTO, SIN_LICENCIA, VIGENTE, POR_VENCER, VENCIDA }

enum class TripLicenseReminder { NINGUNO, NO_CUBRE, VENCIDA_ESE_DIA, SIN_LICENCIA }

object Licenses {
    /**
     * Vence el día anterior al mismo día del período siguiente (supuesto, por validar en la fuente oficial).
     * Mensual desde el 31 de enero: el mes siguiente se ajusta al último día de febrero.
     */
    fun computeExpiry(purchase: LocalDate, duration: LicenseDuration): LocalDate = when (duration) {
        LicenseDuration.ANUAL -> purchase.plusYears(1)
        LicenseDuration.MENSUAL -> purchase.plusMonths(1)
        LicenseDuration.SEMANAL -> purchase.plusDays(7)
    }.minusDays(1)

    fun coversWater(p: Profile, water: WaterType): Boolean {
        if (p.exempt) return true
        val t = p.licenseType ?: return false
        if (t == LicenseType.AMBAS) return true
        return if (water == WaterType.MAR) t == LicenseType.MARITIMA else t == LicenseType.CONTINENTAL
    }

    fun status(p: Profile, today: LocalDate): LicenseStatus {
        if (p.exempt) return LicenseStatus.EXENTO
        if (p.licenseType == null || p.expiresOn == null) return LicenseStatus.SIN_LICENCIA
        val exp = LocalDate.parse(p.expiresOn)
        if (today.isAfter(exp)) return LicenseStatus.VENCIDA
        val days = ChronoUnit.DAYS.between(today, exp)
        return if (days <= p.remindDaysBefore) LicenseStatus.POR_VENCER else LicenseStatus.VIGENTE
    }

    /** Día en que conviene avisar el vencimiento, o null si no aplica. */
    fun reminderDate(p: Profile): LocalDate? {
        if (p.exempt || p.licenseType == null || p.expiresOn == null) return null
        return LocalDate.parse(p.expiresOn).minusDays(p.remindDaysBefore.toLong())
    }

    /** Recordatorio de licencia para un viaje (RF-7.5). A un usuario exento nunca se le muestra. */
    fun tripReminder(p: Profile, water: WaterType, tripDate: LocalDate): TripLicenseReminder {
        if (p.exempt) return TripLicenseReminder.NINGUNO
        if (p.licenseType == null) return TripLicenseReminder.SIN_LICENCIA
        if (!coversWater(p, water)) return TripLicenseReminder.NO_CUBRE
        if (p.expiresOn != null && tripDate.isAfter(LocalDate.parse(p.expiresOn))) return TripLicenseReminder.VENCIDA_ESE_DIA
        return TripLicenseReminder.NINGUNO
    }
}
