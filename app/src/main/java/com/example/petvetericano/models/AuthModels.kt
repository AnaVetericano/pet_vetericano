package com.example.petvetericano.models

import com.google.gson.annotations.SerializedName

// --- Login ---
data class LoginRequest(
    val email: String,
    val password: String
)

data class GoogleLoginRequest(
    @SerializedName("id_token") val idToken: String,
    val email: String? = null,
    val nombre: String? = null,
    val apellido: String? = null
)

data class CompletarDatosGoogleRequest(
    val identificacion: String,
    val telefono: String
)

data class PeticionPendiente(
    val id_peticion: Int = 0,
    val titulo: String,
    val paciente: String,
    val estado: String,
    val tipoEstado: TipoEstado
)

data class ActualizarEstadoRequest(
    val estado: String,
    val observacion: String? = null
)

data class ActualizarEstadoResponse(
    val mensaje: String,
    val id_peticion: Int? = null,
    val estado: String? = null
)

enum class TipoEstado {
    URGENTE, EN_PROCESO, ASIGNADA, TRANSFERIDA
}

data class LoginResponse(
    val mensaje: String,
    val email: String,
    @SerializedName("id_usuario") val idUsuario: Int,
    @SerializedName("id_rol") val idRol: Int,
    val nombre: String?,
    val apellido: String?,
    val tokens: TokenData,
    @SerializedName("es_nuevo_usuario") val esNuevoUsuario: Boolean? = false,
    @SerializedName("foto_perfil") val fotoPerfil: String? = null,
    val foto: String? = null,
    val telefono: String? = null,
    @SerializedName("matricula_profesional") val matriculaProfesional: String? = null
)

data class TokenData(
    val refresh: String,
    val access: String
)

data class TokenRefreshRequest(
    val refresh: String
)

data class TokenRefreshResponse(
    val access: String,
    val refresh: String? = null
)

// --- Registro (Actualizado con teléfono y verificación OTP) ---
data class RegisterRequest(
    val email: String,
    val identificacion: String,
    val password: String,
    val nombre: String,
    val apellido: String,
    val telefono: String
)

data class ConfirmarCodigoRegistroRequest(
    val email: String,
    val codigo: String
)

data class SolicitarCodigoRegistroResponse(
    val mensaje: String?,
    val email: String?,
    @SerializedName("cooldown_segundos") val cooldownSegundos: Int? = 60,
    @SerializedName("expira_en_segundos") val expiraEnSegundos: Int? = 600,
    val error: String? = null,
    val detail: String? = null
)

// --- Recuperar Contraseña ---
data class RecuperarPasswordRequest(
    val email: String
)

data class ConfirmarPasswordRequest(
    val email: String,
    val codigo: String,
    @SerializedName("nueva_password") val nuevaPassword: String
)

// --- Respuestas genéricas ---
data class GenericResponse(
    val mensaje: String?,
    val error: String?,
    val detail: String?
)

data class DashboardResponse(
    val id_usuario: Int,
    val nombre: String,
    val apellido: String,
    val email: String,
    val telefono: String? = null,
    @SerializedName("foto_perfil") val fotoPerfil: String? = null,
    val nombre_rol: String
)

data class VoluntariadoEventos(
    val id: Int,
    val titulo: String,
    val descripcion: String,
    val imagen: String? = null,
    val fecha: String
)

data class PostularseResponse(
    val mensaje: String?,
    val id_postulacion: Int?,
    val evento: Int?,
    val estado: String?
)

// --- Perfil de Usuario ---
data class UsuarioPerfilResponse(
    @SerializedName("id_usuario") val idUsuario: Int?,
    val email: String,
    val nombre: String,
    val apellido: String?,
    val identificacion: String?,
    val telefono: String? = null,
    @SerializedName("matricula_profesional") val matriculaProfesional: String? = null,
    @SerializedName("foto_perfil") val fotoPerfil: String? = null
)

// --- Peticiones / Reportes ---
data class confirmarpeticion(
    val id_tipo: Int,
    val id_estado: Int,
    val responsable: Int,
    val descripcion: String,
    val prioridad: String?,
    val direccion: String,
    val latitud: Double,
    val longitud: Double,
    val foto : String?,
    val fotos: List<String>? = null,
    val fotos_autorizadas_duplicados: List<String>? = null
)

data class DetectarDuplicadosCiudadanoRequest(
    val descripcion: String? = null,
    val latitud: Double? = null,
    val longitud: Double? = null,
    
    val foto: String? = null,
    val fotos: List<String>? = null
)

data class CandidatoDuplicadoCiudadano(
    val coincidencia_texto: Boolean = false,
    val coincidencia_gps: Boolean = false,
    val cercania: String? = null,
    val similitud: String? = null,
    val foto: String? = null,
    val tiene_fotografia: Boolean = false,
    val coincidencia_imagen: Boolean? = null,
    val porcentaje_similitud_visual: Double? = null,
    val similitud_visual: String? = null,
    val metodo_imagen: String? = null,
    val es_certeza_identidad: Boolean? = null,
    val tipo_metrica_visual: String? = null,
    val advertencia_metrica_visual: String? = null
)

data class DetectarDuplicadosCiudadanoResponse(
    val advertencia_duplicado: Boolean = false,
    val posible_duplicado: Boolean = false,
    val total_candidatos: Int = 0,
    val mensaje: String? = null,
    val posibles_duplicados: List<CandidatoDuplicadoCiudadano> = emptyList()
)

// Declaración única para actualizar perfil
data class ActualizarPerfilRequest(
    val nombre: String,
    val apellido: String,
    val email: String,
    val telefono: String,
    @SerializedName("identificacion") val identificacion: String? = null,
    @SerializedName("matricula_profesional") val matriculaProfesional: String? = null,
    @SerializedName("foto_perfil") val fotoPerfil: String? = null
)

data class TipoPeticionModel(
    val id_tipo: Int,
    val nombre: String,
    val descripcion: String,
    val activo: Boolean
)

data class TipoPeticionResponse(
    val id_tipo: Int,
    val nombre: String,
    val descripcion: String?
)

data class IniciarPeticionRequest(
    val id_tipo: Int
)

data class IniciarPeticionResponse(
    val mensaje: String?,
    val id_peticion: Int?,
    val numero_radicado: String? = null,
    val id_tipo: Int? = null,
    val id_ubicacion: Int? = null,
    val foto: String? = null,
    val fotos: List<String>? = null,
    val total_fotos: Int? = null
)

// --- Otros Módulos ---
data class JuridicoResponse(
    val email: String,
    val nombre: String?
)

// --- Adopciones ---
data class HistoriaClinicaResumenResponse(
    val especie: String? = null,
    val sexo: String? = null,
    val edad: String? = null,
    val vacunado: Boolean? = null,
    val vacunas: String? = null,
    val esterilizado: Boolean? = null,
    @SerializedName("estado_reproductivo") val estadoReproductivo: String? = null,
    val diagnostico: String? = null
)

data class AdopcionAnimalResponse(
    val id: Int = 0,
    val nombre: String? = null,
    val raza: String? = null,
    val descripcion: String? = null,
    val imagen: String? = null,
    val imagenes: List<String>? = null,
    val estado: String? = null,
    val disponible: Boolean? = null,
    @SerializedName("disponible_adopcion") val disponibleAdopcion: Boolean? = null,
    val fecha: String? = null,
    @SerializedName("fecha_creacion") val fechaCreacion: String? = null,
    @SerializedName("publicacion_id") val publicacionId: Int? = null,
    val sede: String? = null,
    val especie: String? = null,
    val sexo: String? = null,
    val edad: String? = null,
    val esterilizado: Boolean? = null,
    val vacunado: Boolean? = null,
    val vacunas: String? = null,
    @SerializedName("estado_reproductivo") val estadoReproductivo: String? = null,
    val diagnostico: String? = null,
    @SerializedName("historia_clinica") val historiaClinica: HistoriaClinicaResumenResponse? = null,
    @SerializedName("evaluacion_medica") val evaluacionMedica: HistoriaClinicaResumenResponse? = null,
    @SerializedName("ya_solicitado") val yaSolicitado: Boolean? = null
) {
    /**
     * Compatible tanto con el contrato real de `/api/adopciones/` (`estado = "Disponible"`)
     * enviado al salir de Historia Clínica Web como con banderas booleanas directas.
     */
    val esDisponible: Boolean
        get() {
            if (disponible != null) return disponible
            if (disponibleAdopcion != null) return disponibleAdopcion
            val estadoNorm = estado?.trim()?.lowercase() ?: return false
            return estadoNorm == "disponible" ||
                estadoNorm == "disponible para adopción" ||
                estadoNorm == "disponible para adopcion" ||
                estadoNorm == "apto para adopción" ||
                estadoNorm == "apto para adopcion"
        }
}

data class SolicitarAdopcionRequest(
    val mensaje: String? = null
)

data class SolicitarAdopcionResponse(
    val codigo: String? = null,
    val mensaje: String? = null,
    val id: Int? = null,
    @SerializedName("id_solicitud") val idSolicitud: Int? = null,
    val animal: Int? = null,
    @SerializedName("ya_solicitado") val yaSolicitado: Boolean? = null
)

data class ErrorAdopcionResponse(
    val codigo: String? = null,
    val mensaje: String? = null,
    val faltantes: List<String>? = null,
    @SerializedName("disponible_desde") val disponibleDesde: String? = null
)

data class MiSolicitudAdopcionResponse(
    val id: Int = 0,
    val estado: String? = null,
    @SerializedName("mensaje_estado") val mensajeEstado: String? = null,
    @SerializedName("fecha_solicitud") val fechaSolicitud: String? = null,
    @SerializedName("fecha_respuesta") val fechaRespuesta: String? = null,
    @SerializedName("disponible_desde") val disponibleDesde: String? = null,
    val animal: Animal? = null
) {
    data class Animal(
        val id: Int = 0,
        val nombre: String? = null,
        val imagen: String? = null
    )
}

// peticion
data class Petition(
    val code: String,
    val title: String,
    val location: String,
    val time: String,
    val status: String,
    val priorityType: Int
)

data class PeticionListResponse(
    val id_peticion: Int,
    val numero_radicado: String?,
    val tipo: String?,
    val estado: String?,
    val descripcion: String?,
    val prioridad: String?,
    val fecha: String?,
    val fecha_asignacion: String?,
    val asignado_a_nombre: String?,
    val asignado_a_apellido: String?,
    val ubicacion_direccion: String?,
    val ubicacion_latitud: String?,
    val ubicacion_longitud: String?,
    val foto: String?,
    val tiene_acta: Boolean? = false,
    val id_seguimiento: Int? = null
)