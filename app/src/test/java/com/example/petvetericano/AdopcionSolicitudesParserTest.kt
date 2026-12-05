package com.example.petvetericano

import com.example.petvetericano.models.NotificacionItem
import com.example.petvetericano.models.NotificacionesMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdopcionSolicitudesParserTest {

    @Test
    fun parsearErrorAdopcion_interpretaCamposCompletosYIgnoraInvalidos() {
        val json = """
            {
                "codigo": "faltan_datos",
                "mensaje": "Completa tu perfil antes de solicitar.",
                "faltantes": ["cedula", "telefono"],
                "disponible_desde": "2026-12-05T16:45:00"
            }
        """.trimIndent()

        val parsed = AdopcionSolicitudesHelper.parsearErrorAdopcion(json)
        assertNotNull(parsed)
        assertEquals("faltan_datos", parsed?.codigo)
        assertEquals("Completa tu perfil antes de solicitar.", parsed?.mensaje)
        assertEquals(listOf("cedula", "telefono"), parsed?.faltantes)
        assertEquals("2026-12-05T16:45:00", parsed?.disponibleDesde)

        assertNull(AdopcionSolicitudesHelper.parsearErrorAdopcion(null))
        assertNull(AdopcionSolicitudesHelper.parsearErrorAdopcion("   "))
        assertNull(AdopcionSolicitudesHelper.parsearErrorAdopcion("<html>502</html>"))
    }

    @Test
    fun mapearErrorSolicitud_mapeaCadaCodigoAlResultadoEsperado() {
        assertEquals(
            ResultadoSolicitudAdopcion.SesionExpirada,
            AdopcionSolicitudesHelper.mapearErrorSolicitud(401, """{"codigo":"token_invalido","mensaje":"No autenticado"}""")
        )

        val yaSolicitado = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            400,
            """{"codigo":"ya_solicitado","mensaje":"Ya tienes una solicitud pendiente para Luna."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.YaSolicitado("Ya tienes una solicitud pendiente para Luna."),
            yaSolicitado
        )

        val faltanDatos = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            400,
            """{"codigo":"faltan_datos","mensaje":"Falta tu cédula.","faltantes":["cedula"]}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.FaltanDatos("Falta tu cédula.", listOf("cedula")),
            faltanDatos
        )

        val bloqueado = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            400,
            """{"codigo":"bloqueado_temporalmente","mensaje":"Debes esperar.","disponible_desde":"2026-12-05T18:30:00"}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.Bloqueado(hasta = "2026-12-05T18:30:00", mensaje = "Debes esperar."),
            bloqueado
        )

        val limitePendientes = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            400,
            """{"codigo":"limite_pendientes","mensaje":"Ya tienes 3 solicitudes pendientes."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.LimitePendientes("Ya tienes 3 solicitudes pendientes."),
            limitePendientes
        )

        val noDisponible = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            400,
            """{"codigo":"no_disponible","mensaje":"Este animal ya fue adoptado."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.NoDisponible("Este animal ya fue adoptado."),
            noDisponible
        )

        val limitePorHoraConCodigo = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            429,
            """{"codigo":"limite_por_hora","mensaje":"Límite por hora alcanzado."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.LimitePorHora("Límite por hora alcanzado."),
            limitePorHoraConCodigo
        )

        val limitePorHoraGenerico = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            429,
            """{"detail":"Request was throttled. Expected available in 60 seconds."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.LimitePorHora("Enviaste muchas solicitudes. Intenta más tarde."),
            limitePorHoraGenerico
        )

        val otroError = AdopcionSolicitudesHelper.mapearErrorSolicitud(
            500,
            """{"codigo":"interno","mensaje":"Fallo inesperado en servidor."}"""
        )
        assertEquals(
            ResultadoSolicitudAdopcion.Error("Fallo inesperado en servidor."),
            otroError
        )
    }

    @Test
    fun formatearHoraDisponible_convierteIsoLocalAHhmmYManejaInvalidos() {
        assertEquals(
            "14:30",
            AdopcionSolicitudesHelper.formatearHoraDisponible("2026-12-05T14:30:00")
        )
        assertEquals(
            "08:05",
            AdopcionSolicitudesHelper.formatearHoraDisponible("2026-12-05T08:05:45.123456")
        )
        assertEquals(
            "09:15",
            AdopcionSolicitudesHelper.formatearHoraDisponible("2026-12-05 09:15:00")
        )
        assertEquals("", AdopcionSolicitudesHelper.formatearHoraDisponible(null))
        assertEquals("", AdopcionSolicitudesHelper.formatearHoraDisponible(""))
        assertEquals("", AdopcionSolicitudesHelper.formatearHoraDisponible("2026-13-40T25:99:00"))
    }

    @Test
    fun formatearDisponibleDesdeParaMensaje_incluyeFechaSoloSiEsOtroDia() {
        assertEquals(
            "14:30",
            AdopcionSolicitudesHelper.formatearDisponibleDesdeParaMensaje(
                isoDisponibleDesde = "2026-12-05T14:30:00",
                fechaHoyIso = "2026-12-05"
            )
        )

        val otroDia = AdopcionSolicitudesHelper.formatearDisponibleDesdeParaMensaje(
            isoDisponibleDesde = "2026-12-06T09:15:00",
            fechaHoyIso = "2026-12-05"
        )
        assertTrue(otroDia.startsWith("09:15 del "))
        assertTrue(otroDia.contains("2026"))
    }

    @Test
    fun notificacionesMapper_detectaNotificacionesDeAdopcion() {
        assertTrue(
            NotificacionesMapper.esNotificacionAdopcionSolicitudes(
                NotificacionItem(eventType = "adopcion.solicitud_rechazada", modulo = "adopciones")
            )
        )
        assertTrue(
            NotificacionesMapper.esNotificacionAdopcionSolicitudes(
                NotificacionItem(eventType = "adopcion.publicacion_cerrada", modulo = "adopciones")
            )
        )
        assertTrue(
            NotificacionesMapper.esNotificacionAdopcionSolicitudes(
                NotificacionItem(eventType = "otro.evento", modulo = "adopciones")
            )
        )
        assertFalse(
            NotificacionesMapper.esNotificacionAdopcionSolicitudes(
                NotificacionItem(eventType = "peticion.asignada", modulo = "peticiones")
            )
        )
    }
}
