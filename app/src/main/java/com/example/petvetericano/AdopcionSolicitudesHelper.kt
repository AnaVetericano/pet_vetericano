package com.example.petvetericano

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.core.content.ContextCompat
import com.example.petvetericano.models.SolicitarAdopcionRequest
import com.example.petvetericano.network.RetrofitClient
import com.google.android.material.snackbar.Snackbar

sealed class ResultadoSolicitudAdopcion {
    data class Exito(val mensaje: String) : ResultadoSolicitudAdopcion()
    data class YaSolicitado(val mensaje: String) : ResultadoSolicitudAdopcion()
    object SesionExpirada : ResultadoSolicitudAdopcion()
    data class Error(val mensaje: String) : ResultadoSolicitudAdopcion()
}

object AdopcionSolicitudesHelper {

    private const val PREFS_NAME = "AdopcionSolicitudesPrefs"
    private const val KEY_IDS_PREFIX = "SOLICITUDES_ANIMALES_"
    private const val WHATSAPP_CBA = "573012489098"

    private fun claveUsuario(context: Context): String {
        val userId = SharedPreferencesManager(context).getUserId()
        return "$KEY_IDS_PREFIX$userId"
    }

    fun obtenerIdsSolicitados(context: Context): Set<Int> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getStringSet(claveUsuario(context), emptySet()).orEmpty()
        return raw.mapNotNull { it.toIntOrNull() }.toSet()
    }

    fun marcarSolicitado(context: Context, idAnimal: Int) {
        if (idAnimal <= 0) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val actual = prefs.getStringSet(claveUsuario(context), emptySet()).orEmpty().toMutableSet()
        actual.add(idAnimal.toString())
        prefs.edit().putStringSet(claveUsuario(context), actual).apply()
    }

    suspend fun solicitarAdopcionRemota(
        context: Context,
        animal: AnimalCompania
    ): ResultadoSolicitudAdopcion {
        val prefs = SharedPreferencesManager(context)
        val token = prefs.getAccessToken().trim()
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
            when (response.code()) {
                201, 200 -> {
                    marcarSolicitado(context, animal.idAnimal)
                    val msg = response.body()?.mensaje?.trim()?.takeIf { it.isNotEmpty() }
                        ?: context.getString(R.string.adopcion_ux_snackbar_enviada)
                    ResultadoSolicitudAdopcion.Exito(msg)
                }
                400 -> {
                    val errorBody = response.errorBody()?.string().orEmpty()
                    if (errorBody.contains("ya_solicitado", ignoreCase = true) ||
                        errorBody.contains("Ya enviaste", ignoreCase = true)
                    ) {
                        marcarSolicitado(context, animal.idAnimal)
                        ResultadoSolicitudAdopcion.YaSolicitado(
                            context.getString(R.string.adopcion_ux_ya_solicitada)
                        )
                    } else {
                        ResultadoSolicitudAdopcion.Error(
                            context.getString(R.string.adopcion_ux_error_solicitud)
                        )
                    }
                }
                401 -> ResultadoSolicitudAdopcion.SesionExpirada
                else -> ResultadoSolicitudAdopcion.Error(
                    context.getString(R.string.adopcion_ux_error_solicitud)
                )
            }
        } catch (_: Exception) {
            ResultadoSolicitudAdopcion.Error(
                context.getString(R.string.adopcion_ux_error_solicitud)
            )
        }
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

    fun registrarSolicitudLocal(activity: Activity, animal: AnimalCompania) {
        marcarSolicitado(activity, animal.idAnimal)
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.adopcion_ux_confirmacion_titulo)
            .setMessage(R.string.adopcion_ux_confirmacion_mensaje)
            .setCancelable(true)
            .setPositiveButton(R.string.adopcion_ux_confirmacion_entendido) { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }

    fun mostrarDetalleAnimal(
        activity: Activity,
        animal: AnimalCompania,
        yaSolicitado: Boolean,
        onSolicitar: (AnimalCompania) -> Unit
    ) {
        val lineas = buildList {
            add(activity.getString(R.string.adopcion_ux_detalle_ficha, animal.idFicha))
            if (animal.especie.isNotBlank()) {
                add(activity.getString(R.string.adopcion_ux_detalle_especie, animal.especie))
            }
            add(activity.getString(R.string.adopcion_ux_detalle_raza, animal.raza))
            if (animal.sexo.isNotBlank()) {
                add(activity.getString(R.string.adopcion_ux_detalle_sexo, animal.sexo))
            }
            if (animal.edad.isNotBlank()) {
                add(activity.getString(R.string.adopcion_ux_detalle_edad, animal.edad))
            }
            add("")
            add(animal.descripcion)
        }

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.adopcion_ux_detalle_titulo, animal.nombre))
            .setMessage(lineas.joinToString("\n"))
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
}
