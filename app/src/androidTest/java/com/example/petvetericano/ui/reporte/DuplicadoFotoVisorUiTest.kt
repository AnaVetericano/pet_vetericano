package com.example.petvetericano.ui.reporte

import android.app.Dialog
import android.graphics.Matrix
import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.petvetericano.R
import com.example.petvetericano.auth.AuthUiTestHelper
import com.example.petvetericano.inicio_sesion
import com.example.petvetericano.models.DetectarDuplicadosCiudadanoResponse
import com.google.gson.GsonBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class DuplicadoFotoVisorUiTest {

    private val gson = GsonBuilder().serializeNulls().create()

    @Test
    fun alertaDuplicado_muestraFotoRealYAbreVisorConZoom() {
        val urlBlurReal =
            "https://res.cloudinary.com/aefeig5y/image/upload/e_blur_faces/c_limit,w_1280,h_1280,q_auto,f_auto/v1796243092/fsp6h0464awlrb8klhkn.jpg"
        val rawJson = """
            {
                "advertencia_duplicado": true,
                "posible_duplicado": true,
                "total_candidatos": 2,
                "mensaje": "Se encontraron reportes similares.",
                "posibles_duplicados": [
                    {
                        "coincidencia_texto": false,
                        "coincidencia_gps": true,
                        "cercania": "muy_cerca",
                        "similitud": "no_disponible",
                        "foto": "https://res.cloudinary.com/demo/image/upload/no_autorizada.jpg",
                        "tiene_fotografia": false,
                        "coincidencia_imagen": true,
                        "porcentaje_similitud_visual": 88.0,
                        "similitud_visual": "alta"
                    },
                    {
                        "coincidencia_texto": false,
                        "coincidencia_gps": true,
                        "cercania": "muy_cerca",
                        "similitud": "no_disponible",
                        "foto": "$urlBlurReal",
                        "tiene_fotografia": true,
                        "coincidencia_imagen": true,
                        "porcentaje_similitud_visual": 85.4,
                        "similitud_visual": "alta",
                        "metodo_imagen": "dinov2_small",
                        "es_certeza_identidad": false
                    }
                ]
            }
        """.trimIndent()

        val response = gson.fromJson(rawJson, DetectarDuplicadosCiudadanoResponse::class.java)
        val alerta = DuplicadoCiudadanoPolicy.extraerAlertaVisual(response)
        assertNotNull(alerta)
        assertEquals(urlBlurReal, alerta!!.fotoAutorizadaUrl)

        ActivityScenario.launch(inicio_sesion::class.java).use { scenario ->
            val dialogRef = AtomicReference<AlertDialog>()
            scenario.onActivity { activity ->
                dialogRef.set(
                    DialogoDuplicadoCiudadanoHelper.mostrar(
                        context = activity,
                        alerta = alerta,
                        onCancelarNuevoEnvio = {},
                        onContinuarEnvio = {}
                    )
                )
            }

            AuthUiTestHelper.esperarHasta(15_000L) {
                var cargada = false
                scenario.onActivity {
                    val d = dialogRef.get() ?: return@onActivity
                    val card = d.findViewById<View>(R.id.cardFotoAutorizada)
                    val iv = d.findViewById<ImageView>(R.id.ivFotoAutorizada)
                    val pb = d.findViewById<ProgressBar>(R.id.pbCargandoFotoPreview)
                    val err = d.findViewById<TextView>(R.id.tvErrorFotoPreview)
                    cargada = card?.visibility == View.VISIBLE &&
                        iv?.drawable != null &&
                        (iv.drawable?.intrinsicWidth ?: 0) > 0 &&
                        pb?.visibility == View.GONE &&
                        err?.visibility == View.GONE
                }
                cargada
            }

            // Tocar la tarjeta de fotografia para abrir visor completo y probar zoom
            scenario.onActivity {
                val d = dialogRef.get()!!
                d.findViewById<View>(R.id.cardFotoAutorizada)!!.performClick()
            }

            var scaleInicial = 0f
            var scaleZoom = 0f
            AuthUiTestHelper.esperarHasta(15_000L) {
                var cargadaVisor = false
                scenario.onActivity {
                    val v = DialogoDuplicadoCiudadanoHelper.ultimoVisorDialog ?: return@onActivity
                    if (!v.isShowing) return@onActivity
                    val ivVisor = v.findViewById<ZoomableImageView>(R.id.ivFotoVisor)
                    val pb = v.findViewById<ProgressBar>(R.id.pbCargandoFoto)
                    val err = v.findViewById<View>(R.id.layoutErrorCarga)
                    if (ivVisor != null && ivVisor.drawable != null && ivVisor.width > 0 &&
                        pb?.visibility == View.GONE && err?.visibility == View.GONE
                    ) {
                        val vals = FloatArray(9)
                        ivVisor.imageMatrix.getValues(vals)
                        scaleInicial = vals[Matrix.MSCALE_X]
                        cargadaVisor = scaleInicial > 0f
                    }
                }
                cargadaVisor
            }

            // Simular doble toque sobre el centro de ZoomableImageView y verificar aumento de escala
            scenario.onActivity {
                val v = DialogoDuplicadoCiudadanoHelper.ultimoVisorDialog!!
                val ivVisor = v.findViewById<ZoomableImageView>(R.id.ivFotoVisor)!!
                val cx = ivVisor.width / 2f
                val cy = ivVisor.height / 2f
                val now = android.os.SystemClock.uptimeMillis()
                fun dispatch(action: Int, dt: Long) {
                    val ev = android.view.MotionEvent.obtain(now, now + dt, action, cx, cy, 0)
                    ivVisor.dispatchTouchEvent(ev)
                    ev.recycle()
                }
                dispatch(android.view.MotionEvent.ACTION_DOWN, 0)
                dispatch(android.view.MotionEvent.ACTION_UP, 20)
                dispatch(android.view.MotionEvent.ACTION_DOWN, 60)
                dispatch(android.view.MotionEvent.ACTION_UP, 80)

                val vals = FloatArray(9)
                ivVisor.imageMatrix.getValues(vals)
                scaleZoom = vals[Matrix.MSCALE_X]
            }

            assertTrue("El zoom debe aumentar la escala ($scaleZoom > $scaleInicial)", scaleZoom > scaleInicial * 1.5f)

            scenario.onActivity {
                dialogRef.get()?.dismiss()
            }
        }
    }

    @Test
    fun alertaDuplicado_sinAutorizacion_ocultaFotoYMantieneAvisoPrivacidad() {
        val rawJson = """
            {
                "advertencia_duplicado": true,
                "posible_duplicado": true,
                "total_candidatos": 1,
                "mensaje": "Se encontraron reportes similares.",
                "posibles_duplicados": [
                    {
                        "coincidencia_texto": false,
                        "coincidencia_gps": true,
                        "cercania": "cerca",
                        "similitud": "no_disponible",
                        "foto": null,
                        "tiene_fotografia": false
                    }
                ]
            }
        """.trimIndent()

        val response = gson.fromJson(rawJson, DetectarDuplicadosCiudadanoResponse::class.java)
        val alerta = DuplicadoCiudadanoPolicy.extraerAlertaVisual(response)!!

        ActivityScenario.launch(inicio_sesion::class.java).use { scenario ->
            val dialogRef = AtomicReference<AlertDialog>()
            scenario.onActivity { activity ->
                dialogRef.set(
                    DialogoDuplicadoCiudadanoHelper.mostrar(
                        context = activity,
                        alerta = alerta,
                        onCancelarNuevoEnvio = {},
                        onContinuarEnvio = {}
                    )
                )
            }

            scenario.onActivity {
                val d = dialogRef.get()!!
                assertEquals(View.GONE, d.findViewById<View>(R.id.cardFotoAutorizada)!!.visibility)
                assertEquals(View.VISIBLE, d.findViewById<View>(R.id.layoutFotoPrivada)!!.visibility)
                d.dismiss()
            }
        }
    }
}
