package cl.apppesca.core.license

import cl.apppesca.core.model.LicenseDuration
import cl.apppesca.core.model.LicenseType
import cl.apppesca.core.model.Profile
import cl.apppesca.core.model.WaterType
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LicenseTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun `vencimiento por duracion`() {
        assertEquals(d("2027-03-09"), Licenses.computeExpiry(d("2026-03-10"), LicenseDuration.ANUAL))
        // supuesto documentado: 31-ene + 1 mes = 28-feb (java.time), menos un día
        assertEquals(d("2026-02-27"), Licenses.computeExpiry(d("2026-01-31"), LicenseDuration.MENSUAL))
        assertEquals(d("2026-03-16"), Licenses.computeExpiry(d("2026-03-10"), LicenseDuration.SEMANAL))
    }

    @Test fun `cobertura por tipo de agua`() {
        assertFalse(Licenses.coversWater(Profile(licenseType = LicenseType.CONTINENTAL), WaterType.MAR))
        assertTrue(Licenses.coversWater(Profile(licenseType = LicenseType.MARITIMA), WaterType.MAR))
        assertTrue(Licenses.coversWater(Profile(licenseType = LicenseType.AMBAS), WaterType.RIO))
        assertTrue(Licenses.coversWater(Profile(exempt = true), WaterType.RIO))
    }

    @Test fun `estados y recordatorio de viaje`() {
        val p = Profile(licenseType = LicenseType.CONTINENTAL, expiresOn = "2026-12-20", remindDaysBefore = 7)
        assertEquals(LicenseStatus.VIGENTE, Licenses.status(p, d("2026-12-01")))
        assertEquals(LicenseStatus.POR_VENCER, Licenses.status(p, d("2026-12-14")))
        assertEquals(LicenseStatus.VENCIDA, Licenses.status(p, d("2026-12-21")))
        assertEquals(TripLicenseReminder.NO_CUBRE, Licenses.tripReminder(p, WaterType.MAR, d("2026-12-15")))
        assertEquals(TripLicenseReminder.VENCIDA_ESE_DIA, Licenses.tripReminder(p, WaterType.LAGO, d("2026-12-22")))
        assertEquals(TripLicenseReminder.NINGUNO, Licenses.tripReminder(p.copy(exempt = true), WaterType.MAR, d("2026-12-22")))
        assertEquals(LicenseStatus.EXENTO, Licenses.status(Profile(exempt = true), d("2026-12-01")))
    }
}
