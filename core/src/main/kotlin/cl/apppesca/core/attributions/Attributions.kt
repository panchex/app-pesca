package cl.apppesca.core.attributions

/** Pantalla de atribuciones y licencias (RF-11.4) y avisos de la sección 11 del documento. */
data class Attribution(val id: String, val name: String, val use: String, val license: String, val text: String, val url: String)

object Attributions {
    val sources: List<Attribution> = listOf(
        Attribution("open-meteo", "Open-Meteo", "Viento y oleaje (pronóstico e histórico)", "CC BY 4.0",
            "Datos meteorológicos de Open-Meteo.com", "https://open-meteo.com/"),
        Attribution("uhslc", "University of Hawaii Sea Level Center", "Serie de nivel del mar para ajustar constantes de marea",
            "Uso libre con cita",
            "Caldwell, P. C., M. A. Merrifield, P. R. Thompson (2015). Sea level measured by tide gauges from global oceans — the Joint Archive for Sea Level holdings. NOAA NCEI. doi:10.7289/V5V40S7W",
            "https://uhslc.soest.hawaii.edu/"),
        Attribution("osm", "OpenStreetMap", "Mapa base y candidatos de spots", "ODbL 1.0",
            "© colaboradores de OpenStreetMap", "https://www.openstreetmap.org/copyright"),
        Attribution("openfreemap", "OpenFreeMap", "Mapa en línea y mapas descargados por región y provincia", "Uso libre (OpenMapTiles: BSD-3 y CC-BY 4.0; datos ODbL)",
            "OpenFreeMap © OpenMapTiles · Datos de OpenStreetMap", "https://openfreemap.org/"),
        Attribution("sernapesca", "Sernapesca", "Normativa de pesca recreativa (espejo resumido, con fecha)", "Información pública",
            "Fuente: Servicio Nacional de Pesca y Acuicultura. Verifica siempre la norma vigente en el sitio oficial.", "https://www.sernapesca.cl/"),
        Attribution("utide", "UTide", "Método de análisis y predicción armónica (portado a Kotlin)", "MIT",
            "Codiga, D. L. (2011). Unified Tidal Analysis and Prediction Using the UTide Matlab Functions.", "https://github.com/wesleybowman/UTide"),
        Attribution("suncalc", "SunCalc", "Cálculo de sol y luna (portado a Kotlin)", "BSD-2-Clause",
            "© Vladimir Agafonkin", "https://github.com/mourner/suncalc"),
    )

    /** Avisos fijos de la sección 11. La app los muestra en la primera apertura y en Ajustes. */
    val notices: List<String> = listOf(
        "No es un servicio de rescate ni garantiza que una alerta de emergencia llegue.",
        "No es ayuda a la navegación. La marea es una predicción con precisión estimada por spot.",
        "No reemplaza la norma vigente de Sernapesca. La muestra con su fecha: verifica la norma vigente.",
        "Verifica el acceso: algunos caminos son predio privado o cierran en temporada.",
    )
}
