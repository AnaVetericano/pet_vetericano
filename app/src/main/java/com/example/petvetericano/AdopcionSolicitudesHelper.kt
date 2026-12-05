package com.example.petvetericano

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.example.petvetericano.models.ErrorAdopcionResponse
import com.example.petvetericano.models.SolicitarAdopcionRequest
import com.example.petvetericano.network.RetrofitClient
import com.example.petvetericano.network.SesionExpiradaManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class ResultadoSolicitudAdopcion {
    data class Enviada(val mensaje: String, val id: Int? = null) : ResultadoSolicitudAdopcion()
    data class YaSolicitado(val mensaje: String) : ResultadoSolicitudAdopcion()
    data class FaltanDatos(
        val mensaje: String,
        val faltantes: List<String> = emptyList()
    ) : ResultadoSolicitudAdopcion()
    data class Bloqueado(val hasta: String, val mensaje: String = "") : ResultadoSolicitudAdopcion()
    data class LimitePendientes(val mensaje: String) : ResultadoSolicitudAdopcion()
    data class LimitePorHora(val mensaje: String) : ResultadoSolicitudAdopcion()
    data class NoDisponible(val mensaje: String) : ResultadoSolicitudAdopcion()
    object SesionExpirada : ResultadoSolicitudAdopcion()
    data class Error(val mensaje: String) : ResultadoSolicitudAdopcion()
}

object AdopcionSolicitudesHelper {

    private const val WHATSAPP_CBA = "573012489098"
    private const val MENSAJE_LIMITE_POR_HORA_DEFAULT =
        "Enviaste muchas solicitudes. Intenta más tarde."
    private const val MENSAJE_ERROR_GENERICO =
        "No se pudo enviar la solicitud. Intenta nuevamente."
    private const val MENSAJE_YA_SOLICITADO_DEFAULT =
        "Ya enviaste una solicitud para esta mascota."
    private const val MENSAJE_FALTAN_DATOS_DEFAULT =
        "Para solicitar una adopción debes completar tu perfil."
    private const val MENSAJE_LIMITE_PENDIENTES_DEFAULT =
        "Alcanzaste el límite de solicitudes pendientes."
    private const val MENSAJE_NO_DISPONIBLE_DEFAULT =
        "Este animal ya no está disponible para adopción."

    private val PATRON_FECHA_ISO_LOCAL =
        Regex("^(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}):(\\d{2})")
    private val gson = Gson()

    internal fun parsearErrorAdopcion(rawBody: String?): ErrorAdopcionResponse? {
        val limpio = rawBody?.trim().orEmpty()
        if (limpio.isEmpty() || !limpio.startsWith("{")) return null
        return try {
            gson.fromJson(limpio, ErrorAdopcionResponse::class.java)
        } catch (_: Exception) {
            null
        }
    }

    internal fun mapearErrorSolicitud(
        httpCode: Int,
        errorBody: String?
    ): ResultadoSolicitudAdopcion {
        if (httpCode == 401) {
            return ResultadoSolicitudAdopcion.SesionExpirada
        }

        val parsed = parsearErrorAdopcion(errorBody)
        val codigo = parsed?.codigo?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val mensaje = parsed?.mensaje?.trim()?.takeIf { it.isNotEmpty() }

        if (httpCode == 429) {
            return ResultadoSolicitudAdopcion.LimitePorHora(
                mensaje ?: MENSAJE_LIMITE_POR_HORA_DEFAULT
            )
        }

        return when (codigo) {
            "ya_solicitado" -> ResultadoSolicitudAdopcion.YaSolicitado(
                mensaje ?: MENSAJE_YA_SOLICITADO_DEFAULT
            )
            "faltan_datos" -> ResultadoSolicitudAdopcion.FaltanDatos(
                mensaje ?: MENSAJE_FALTAN_DATOS_DEFAULT,
                parsed?.faltantes.orEmpty()
            )
            "bloqueado_temporalmente" -> ResultadoSolicitudAdopcion.Bloqueado(
                hasta = parsed?.disponibleDesde?.trim().orEmpty(),
                mensaje = mensaje.orEmpty()
            )
            "limite_pendientes" -> ResultadoSolicitudAdopcion.LimitePendientes(
                mensaje ?: MENSAJE_LIMITE_PENDIENTES_DEFAULT
            )
            "limite_por_hora" -> ResultadoSolicitudAdopcion.LimitePorHora(
                mensaje ?: MENSAJE_LIMITE_POR_HORA_DEFAULT
            )
            "no_disponible" -> ResultadoSolicitudAdopcion.NoDisponible(
                mensaje ?: MENSAJE_NO_DISPONIBLE_DEFAULT
            )
            else -> ResultadoSolicitudAdopcion.Error(
                mensaje ?: MENSAJE_ERROR_GENERICO
            )
        }
    }

    private fun parsearFechaHoraLocal(isoDisponibleDesde: String?): Date? {
        val limpio = isoDisponibleDesde?.trim().orEmpty()
        val match = PATRON_FECHA_ISO_LOCAL.find(limpio) ?: return null
        val fechaHora = "${match.groupValues[1]}T${match.groupValues[2]}:${match.groupValues[3]}"
        return try {
            SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).apply {
                isLenient = false
            }.parse(fechaHora)
        } catch (_: Exception) {
            null
        }
    }

    internal fun formatearHoraDisponible(isoDisponibleDesde: String?): String {
        val fecha = parsearFechaHoraLocal(isoDisponibleDesde) ?: return ""
        return SimpleDateFormat("HH:mm", Locale.US).format(fecha)
    }

    internal fun formatearDisponibleDesdeParaMensaje(
        isoDisponibleDesde: String?,
        fechaHoyIso: String? = null
    ): String {
        val fecha = parsearFechaHoraLocal(isoDisponibleDesde) ?: return ""
        val hora = SimpleDateFormat("HH:mm", Locale.US).format(fecha)
        val dia = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(fecha)
        val hoy = fechaHoyIso?.trim()?.takeIf { it.isNotEmpty() }
            ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (dia == hoy) {
            return hora
        }
        val fechaLegible = SimpleDateFormat("d MMM yyyy", Locale.forLanguageTag("es-CO"))
            .format(fecha)
        return "$hora del $fechaLegible"
    }

    suspend fun obtenerIdsSolicitudesPendientes(context: Context): Set<Int> {
        val prefs = SharedPreferencesManager(context)
        val token = prefs.getAccessToken().trim()
            .ifEmpty { RetrofitClient.authToken?.trim().orEmpty() }
        if (token.isEmpty()) return emptySet()
        RetrofitClient.authToken = token

        return try {
            val resp = RetrofitClient.apiService.misSolicitudesAdopcion()
            if (resp.isSuccessful) {
                resp.body().orEmpty()
                    .filter { it.estado?.trim().equals("Pendiente", ignoreCase = true) }
                    .mapNotNull { it.animal?.id?.takeIf { id -> id > 0 } }
                    .toSet()
            } else {
                emptySet()
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun solicitarAdopcionRemota(
        context: Context,
        animal: AnimalCompania
    ): ResultadoSolicitudAdopcion {
        val prefs = SharedPreferencesManager(context)
        val token = prefs.getAccessToken().trim()
            .ifEmpty { RetrofitClient.authToken?.trim().orEmpty() }
        if (token.isEmpty()) {
            return ResultadoSolicitudAdopcion.SesionExpirada
        }
        RetrofitClient.authToken = token

        if (animal.idAnimal <= 0) {
            return ResultadoSolicitudAdopcion.Error(
                context.getString(R.string.adopcion_ux_error_solicitud)
            )
        }

        return try {
            val response = RetrofitClient.apiService.solicitarAdopcion(
                idAnimal = animal.idAnimal,
                request = SolicitarAdopcionRequest()
            )
            if (response.isSuccessful) {
                val body = response.body()
                val msg = body?.mensaje?.trim()?.takeIf { it.isNotEmpty() }
                    ?: context.getString(R.string.adopcion_ux_snackbar_enviada)
                ResultadoSolicitudAdopcion.Enviada(
                    mensaje = msg,
                    id = body?.id ?: body?.idSolicitud
                )
            } else {
                val errorBody = response.errorBody()?.string()
                mapearErrorSolicitud(response.code(), errorBody)
            }
        } catch (_: Exception) {
            ResultadoSolicitudAdopcion.Error(
                context.getString(R.string.adopcion_ux_error_solicitud)
            )
        }
    }

    fun iniciarSolicitud(
        activity: AppCompatActivity,
        animal: AnimalCompania,
        alTerminar: () -> Unit
    ) {
        val prefs = SharedPreferencesManager(activity)
        val token = prefs.getAccessToken().trim()
            .ifEmpty { RetrofitClient.authToken?.trim().orEmpty() }
        if (token.isEmpty()) {
            manejarSesionExpirada(activity)
            alTerminar()
            return
        }
        RetrofitClient.authToken = token

        val dialogoCarga = crearDialogoProgreso(
            activity,
            activity.getString(R.string.adopcion_solicitud_cargando_perfil)
        )
        dialogoCarga.show()

        activity.lifecycleScope.launch {
            val respuesta = try {
                withContext(Dispatchers.IO) {
                    RetrofitClient.apiService.obtenerPerfil()
                }
            } catch (_: Exception) {
                null
            }

            if (dialogoCarga.isShowing) dialogoCarga.dismiss()
            if (activity.isFinishing || activity.isDestroyed) return@launch

            if (respuesta == null) {
                mostrarDialogoAviso(
                    activity,
                    R.string.adopcion_solicitud_aviso_titulo,
                    activity.getString(R.string.adopcion_solicitud_error_perfil)
                )
                alTerminar()
                return@launch
            }

            if (respuesta.code() == 401) {
                manejarSesionExpirada(activity)
                alTerminar()
                return@launch
            }

            val perfil = respuesta.body()
            if (!respuesta.isSuccessful || perfil == null) {
                val err = parsearErrorAdopcion(respuesta.errorBody()?.string())
                val mensaje = err?.mensaje?.trim()?.takeIf { it.isNotEmpty() }
                    ?: activity.getString(R.string.adopcion_solicitud_error_perfil)
                mostrarDialogoAviso(
                    activity,
                    R.string.adopcion_solicitud_aviso_titulo,
                    mensaje
                )
                alTerminar()
                return@launch
            }

            val nombreStr = listOfNotNull(
                perfil.nombre.trim().takeIf { it.isNotEmpty() },
                perfil.apellido?.trim()?.takeIf { it.isNotEmpty() }
            ).joinToString(" ")
            val cedulaStr = perfil.identificacion?.trim().orEmpty()
            val telefonoStr = perfil.telefono?.trim().orEmpty()
            val correoStr = perfil.email.trim()

            mostrarDialogoConfirmacionDatos(
                activity = activity,
                animal = animal,
                nombre = nombreStr,
                cedula = cedulaStr,
                telefono = telefonoStr,
                correo = correoStr,
                alTerminar = alTerminar,
                forzarIncompleto = false
            )
        }
    }

    private fun mostrarDialogoConfirmacionDatos(
        activity: AppCompatActivity,
        animal: AnimalCompania,
        nombre: String,
        cedula: String,
        telefono: String,
        correo: String,
        alTerminar: () -> Unit,
        forzarIncompleto: Boolean
    ) {
        val faltaTexto = activity.getString(R.string.adopcion_solicitud_falta_dato)
        val incompleto = forzarIncompleto ||
            nombre.isEmpty() ||
            cedula.isEmpty() ||
            telefono.isEmpty()

        val textoPie = if (incompleto) {
            activity.getString(R.string.adopcion_solicitud_completar_perfil_texto)
        } else {
            activity.getString(R.string.adopcion_solicitud_confirmar_envio_texto, animal.nombre)
        }

        val mensaje = activity.getString(
            R.string.adopcion_solicitud_confirmar_datos_formato,
            nombre.ifEmpty { faltaTexto },
            cedula.ifEmpty { faltaTexto },
            telefono.ifEmpty { faltaTexto },
            correo.ifEmpty { faltaTexto },
            textoPie
        )

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.adopcion_solicitud_confirmar_titulo)
            .setMessage(mensaje)
            .setCancelable(true)
            .setOnCancelListener { alTerminar() }
            .setNegativeButton(R.string.adopcion_solicitud_btn_cancelar) { dialog, _ ->
                dialog.dismiss()
                alTerminar()
            }

        if (incompleto) {
            builder.setPositiveButton(R.string.adopcion_solicitud_btn_completar) { dialog, _ ->
                dialog.dismiss()
                activity.startActivity(Intent(activity, editar_perfil::class.java))
                alTerminar()
            }
        } else {
            builder.setNeutralButton(R.string.adopcion_solicitud_btn_corregir) { dialog, _ ->
                dialog.dismiss()
                activity.startActivity(Intent(activity, editar_perfil::class.java))
                alTerminar()
            }
            builder.setPositiveButton(R.string.adopcion_solicitud_btn_enviar) { dialog, _ ->
                dialog.dismiss()
                enviarSolicitudYProcesarResultado(
                    activity = activity,
                    animal = animal,
                    nombre = nombre,
                    cedula = cedula,
                    telefono = telefono,
                    correo = correo,
                    alTerminar = alTerminar
                )
            }
        }

        builder.show()
    }

    private fun enviarSolicitudYProcesarResultado(
        activity: AppCompatActivity,
        animal: AnimalCompania,
        nombre: String,
        cedula: String,
        telefono: String,
        correo: String,
        alTerminar: () -> Unit
    ) {
        val dialogoEnvio = crearDialogoProgreso(
            activity,
            activity.getString(R.string.adopcion_solicitud_enviando_dialogo)
        )
        dialogoEnvio.show()

        activity.lifecycleScope.launch {
            val resultado = withContext(Dispatchers.IO) {
                solicitarAdopcionRemota(activity, animal)
            }

            if (dialogoEnvio.isShowing) dialogoEnvio.dismiss()
            if (activity.isFinishing || activity.isDestroyed) return@launch

            when (resultado) {
                is ResultadoSolicitudAdopcion.Enviada -> {
                    val anchor = activity.findViewById<View>(android.R.id.content)
                    if (anchor != null) {
                        mostrarSnackbarConfirmacion(anchor, resultado.mensaje)
                    }
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.YaSolicitado -> {
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_ya_solicitada_titulo,
                        resultado.mensaje
                    )
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.FaltanDatos -> {
                    mostrarDialogoConfirmacionDatos(
                        activity = activity,
                        animal = animal,
                        nombre = nombre,
                        cedula = cedula,
                        telefono = telefono,
                        correo = correo,
                        alTerminar = alTerminar,
                        forzarIncompleto = true
                    )
                }
                is ResultadoSolicitudAdopcion.Bloqueado -> {
                    val textoHasta = formatearDisponibleDesdeParaMensaje(resultado.hasta)
                    val mensaje = if (textoHasta.isNotEmpty()) {
                        activity.getString(
                            R.string.adopcion_solicitud_bloqueada_mensaje,
                            textoHasta
                        )
                    } else {
                        resultado.mensaje.ifBlank {
                            activity.getString(R.string.adopcion_ux_error_solicitud)
                        }
                    }
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_bloqueada_titulo,
                        mensaje
                    )
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.LimitePendientes -> {
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_aviso_titulo,
                        resultado.mensaje
                    )
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.LimitePorHora -> {
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_aviso_titulo,
                        resultado.mensaje
                    )
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.NoDisponible -> {
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_aviso_titulo,
                        resultado.mensaje
                    )
                    alTerminar()
                }
                is ResultadoSolicitudAdopcion.Error -> {
                    mostrarDialogoAviso(
                        activity,
                        R.string.adopcion_solicitud_aviso_titulo,
                        resultado.mensaje
                    )
                    alTerminar()
                }
                ResultadoSolicitudAdopcion.SesionExpirada -> {
                    manejarSesionExpirada(activity)
                    alTerminar()
                }
            }
        }
    }

    private fun crearDialogoProgreso(activity: Activity, mensaje: String): AlertDialog {
        val density = activity.resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val contenedor = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val progreso = ProgressBar(activity).apply {
            isIndeterminate = true
        }
        val texto = TextView(activity).apply {
            text = mensaje
            setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
            textSize = 14f
            setPadding((16 * density).toInt(), 0, 0, 0)
        }
        contenedor.addView(progreso)
        contenedor.addView(texto)

        return MaterialAlertDialogBuilder(activity)
            .setView(contenedor)
            .setCancelable(false)
            .create()
    }

    private fun mostrarDialogoAviso(
        activity: Activity,
        @StringRes tituloRes: Int,
        mensaje: String
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(tituloRes)
            .setMessage(mensaje)
            .setCancelable(true)
            .setPositiveButton(R.string.adopcion_ux_confirmacion_entendido) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    internal fun manejarSesionExpirada(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (SesionExpiradaManager.refreshMuerto != null) return

        val prefs = SharedPreferencesManager(activity)
        val sinCredenciales = prefs.getAccessToken().trim().isEmpty() &&
            prefs.getRefreshToken().trim().isEmpty()

        val mensajeRes = if (sinCredenciales) {
            R.string.adopcion_ux_error_sesion
        } else {
            R.string.adopcion_solicitud_sesion_expirada_mensaje
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sesion_expirada_titulo)
            .setMessage(mensajeRes)
            .setCancelable(true)
            .setNegativeButton(R.string.adopcion_solicitud_btn_cancelar) { dialog, _ ->
                dialog.dismiss()
            }
            .setPositiveButton(R.string.sesion_expirada_boton) { dialog, _ ->
                dialog.dismiss()
                prefs.clearSession()
                RetrofitClient.authToken = null
                val intent = Intent(activity, inicio_sesion::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                activity.startActivity(intent)
                activity.finish()
            }
            .show()
    }

    fun mostrarSnackbarConfirmacion(anchorView: View, mensaje: String) {
        val snackbar = Snackbar.make(anchorView, mensaje, Snackbar.LENGTH_LONG)
        snackbar.setBackgroundTint(
            ContextCompat.getColor(anchorView.context, R.color.radix_grass_solid)
        )
        snackbar.setTextColor(
            ContextCompat.getColor(anchorView.context, R.color.white)
        )
        snackbar.show()
    }

    fun mostrarDetalleAnimal(
        activity: Activity,
        animal: AnimalCompania,
        yaSolicitado: Boolean,
        onSolicitar: (AnimalCompania) -> Unit
    ) {
        val vista = LayoutInflater.from(activity)
            .inflate(R.layout.dialog_detalle_adopcion, null)

        val vpFotos = vista.findViewById<ViewPager2>(R.id.vpFotosDetalle)
        val layoutIndicador = vista.findViewById<LinearLayout>(R.id.layoutIndicadorFotos)
        val dotUno = vista.findViewById<View>(R.id.dotFotoUno)
        val dotDos = vista.findViewById<View>(R.id.dotFotoDos)
        val tvNombre = vista.findViewById<TextView>(R.id.tvDetalleNombre)
        val tvFicha = vista.findViewById<TextView>(R.id.tvDetalleFicha)
        val tvEspecie = vista.findViewById<TextView>(R.id.tvDetalleEspecie)
        val tvRaza = vista.findViewById<TextView>(R.id.tvDetalleRaza)
        val tvSexo = vista.findViewById<TextView>(R.id.tvDetalleSexo)
        val tvEdad = vista.findViewById<TextView>(R.id.tvDetalleEdad)
        val tvDescripcion = vista.findViewById<TextView>(R.id.tvDetalleDescripcion)

        val fotos = animal.imagenes.ifEmpty { listOfNotNull(animal.urlImagen) }
        val fotosVisor: List<String?> = if (fotos.isEmpty()) listOf(null) else fotos
        vpFotos.adapter = DetalleFotosAdapter(fotosVisor)

        if (fotos.size > 1) {
            layoutIndicador.visibility = View.VISIBLE
            actualizarIndicadorFotos(activity, layoutIndicador, dotUno, dotDos, 0, fotos.size)
            vpFotos.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    actualizarIndicadorFotos(
                        activity,
                        layoutIndicador,
                        dotUno,
                        dotDos,
                        position,
                        fotos.size
                    )
                }
            })
        } else {
            layoutIndicador.visibility = View.GONE
        }

        tvNombre.text = animal.nombre
        tvFicha.text = activity.getString(R.string.adopcion_ux_detalle_ficha, animal.idFicha)

        if (animal.especie.isNotBlank()) {
            tvEspecie.text = activity.getString(R.string.adopcion_ux_detalle_especie, animal.especie)
            tvEspecie.visibility = View.VISIBLE
        } else {
            tvEspecie.visibility = View.GONE
        }

        tvRaza.text = activity.getString(R.string.adopcion_ux_detalle_raza, animal.raza)

        if (animal.sexo.isNotBlank()) {
            tvSexo.text = activity.getString(R.string.adopcion_ux_detalle_sexo, animal.sexo)
            tvSexo.visibility = View.VISIBLE
        } else {
            tvSexo.visibility = View.GONE
        }

        if (animal.edad.isNotBlank()) {
            tvEdad.text = activity.getString(R.string.adopcion_ux_detalle_edad, animal.edad)
            tvEdad.visibility = View.VISIBLE
        } else {
            tvEdad.visibility = View.GONE
        }

        tvDescripcion.text = animal.descripcion

        val builder = MaterialAlertDialogBuilder(activity)
            .setView(vista)
            .setCancelable(true)
            .setNegativeButton(R.string.adopcion_ux_detalle_cerrar) { dialog, _ ->
                dialog.dismiss()
            }

        if (yaSolicitado) {
            builder.setPositiveButton(R.string.adopcion_ux_detalle_contactar_cba) { dialog, _ ->
                val texto = Uri.encode(
                    activity.getString(
                        R.string.adopcion_ux_whatsapp_consulta,
                        animal.idFicha,
                        animal.nombre
                    )
                )
                val url = "https://api.whatsapp.com/send?phone=$WHATSAPP_CBA&text=$texto"
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                dialog.dismiss()
            }
        } else {
            builder.setPositiveButton(R.string.adopcion_ux_solicitar) { dialog, _ ->
                dialog.dismiss()
                onSolicitar(animal)
            }
        }

        builder.show()
    }

    private fun actualizarIndicadorFotos(
        context: Context,
        contenedor: LinearLayout,
        dotUno: View,
        dotDos: View,
        posicion: Int,
        total: Int
    ) {
        dotUno.setBackgroundResource(
            if (posicion == 0) R.drawable.bg_dot_foto_activa else R.drawable.bg_dot_foto_inactiva
        )
        dotDos.setBackgroundResource(
            if (posicion == 1) R.drawable.bg_dot_foto_activa else R.drawable.bg_dot_foto_inactiva
        )
        contenedor.contentDescription =
            context.getString(R.string.adopcion_detalle_cd_indicador, posicion + 1, total)
    }

    private class DetalleFotosAdapter(
        private val fotos: List<String?>
    ) : RecyclerView.Adapter<DetalleFotosAdapter.FotoViewHolder>() {

        class FotoViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val imgFoto: ImageView = itemView.findViewById(R.id.imgFotoDetalle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FotoViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_detalle_adopcion_foto, parent, false)
            return FotoViewHolder(view)
        }

        override fun onBindViewHolder(holder: FotoViewHolder, position: Int) {
            AdopcionHeroAdapter.cargarImagenAnimal(holder.imgFoto, fotos[position])
        }

        override fun getItemCount(): Int = fotos.size
    }
}
