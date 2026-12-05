package com.example.petvetericano.network

import com.example.petvetericano.models.ActualizarPerfilRequest
import com.example.petvetericano.models.AdopcionAnimalResponse
import com.example.petvetericano.models.CompletarDatosGoogleRequest
import com.example.petvetericano.models.ConfirmarCodigoRegistroRequest
import com.example.petvetericano.models.DashboardResponse
import com.example.petvetericano.models.GenericResponse
import com.example.petvetericano.models.GoogleLoginRequest
import com.example.petvetericano.models.IniciarPeticionResponse
import com.example.petvetericano.models.LoginRequest
import com.example.petvetericano.models.LoginResponse
import com.example.petvetericano.models.MiSolicitudAdopcionResponse
import com.example.petvetericano.models.SolicitarCodigoRegistroResponse
import com.example.petvetericano.models.TipoPeticionResponse
import com.example.petvetericano.models.UsuarioPerfilResponse
import com.example.petvetericano.models.confirmarpeticion
import com.example.petvetericano.models.PostularseResponse
import com.example.petvetericano.models.VoluntariadoEventos
import com.example.petvetericano.models.KitMiKitResponse
import com.example.petvetericano.models.SnapshotMovilResponse
import com.example.petvetericano.models.CrearSolicitudKitRequest
import com.example.petvetericano.models.SolicitudKitResponse
import com.example.petvetericano.models.ListadoPaginadoResponse
import com.example.petvetericano.models.SincronizarOfflineRequest
import com.example.petvetericano.models.SincronizarOfflineResponse
import com.example.petvetericano.models.AlertasKitResponse
import com.example.petvetericano.models.DetectarDuplicadosCiudadanoRequest
import com.example.petvetericano.models.DetectarDuplicadosCiudadanoResponse
import com.example.petvetericano.models.DictadoVozResponse
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface ApiService {

    // --- AUTENTICACION Y USUARIOS ---
    @POST("usuarios/login/")
    suspend fun login(@Body request: LoginRequest): Response<LoginResponse>

    @POST("usuarios/google-login/")
    suspend fun loginConGoogle(@Body request: GoogleLoginRequest): Response<LoginResponse>

    // MÉTODO RESTAURADO PARA EL REGISTRO
    @POST("usuarios/register/")
    suspend fun registro(@Body request: Any): Response<RegistroResponse>

    @POST("usuarios/register/solicitar-codigo/")
    suspend fun solicitarCodigoRegistro(@Body request: Any): Response<SolicitarCodigoRegistroResponse>

    @POST("usuarios/register/confirmar-codigo/")
    suspend fun confirmarCodigoRegistro(@Body request: ConfirmarCodigoRegistroRequest): Response<RegistroResponse>

    @POST("usuarios/recuperar-password/")
    suspend fun solicitarRecuperacion(@Body request: Any): Response<GenericResponse>

    @POST("usuarios/confirmar-password/")
    suspend fun confirmarRecuperacion(@Body request: Any): Response<GenericResponse>

    @POST("token/refresh/")
    suspend fun refreshToken(
        @Body request: com.example.petvetericano.models.TokenRefreshRequest
    ): Response<com.example.petvetericano.models.TokenRefreshResponse>

    // --- PERFIL DE USUARIO ---
    @GET("peticiones/perfil/")
    suspend fun obtenerPerfil(): Response<UsuarioPerfilResponse>

    @PATCH("peticiones/perfil/")
    suspend fun actualizarPerfil(@Body request: ActualizarPerfilRequest): Response<UsuarioPerfilResponse>

    @PATCH("peticiones/perfil/")
    suspend fun completarDatosPerfil(@Body request: CompletarDatosGoogleRequest): Response<UsuarioPerfilResponse>

    // --- PETICIONES / REPORTES ---
    @GET("peticiones/tipos/")
    suspend fun obtenerTiposPeticion(): Response<List<TipoPeticionResponse>>

    @POST("peticiones/detectar-duplicados-ciudadano/")
    suspend fun detectarDuplicadosCiudadano(
        @Body request: DetectarDuplicadosCiudadanoRequest
    ): Response<DetectarDuplicadosCiudadanoResponse>

    @POST("peticiones/iniciar/")
    suspend fun enviarPeticion(@Body peticion: confirmarpeticion): Response<IniciarPeticionResponse>

    @PATCH("peticiones/{id}/estado/")
    suspend fun actualizarEstadoPeticion(
        @Header("Authorization") token: String,
        @Path("id") id: Int,
        @Body request: com.example.petvetericano.models.ActualizarEstadoRequest
    ): Response<com.example.petvetericano.models.ActualizarEstadoResponse>

    @GET("peticiones/listar/")
    suspend fun listarPeticiones(
        @Header("Authorization") token: String
    ): Response<List<com.example.petvetericano.models.PeticionListResponse>>

    @GET("peticiones/seguimiento/listar/")
    suspend fun listarSeguimientosVisita(
        @Header("Authorization") token: String,
        @Query("id_peticion") idPeticion: Int? = null,
        @Query("numero_radicado") numeroRadicado: String? = null
    ): Response<List<com.example.petvetericano.models.SeguimientoResumenResponse>>

    @POST("peticiones/seguimiento/crear/")
    suspend fun crearSeguimientoPeticionVisita(
        @Header("Authorization") token: String,
        @Body request: com.example.petvetericano.models.SeguimientoPeticionVisitaRequest
    ): Response<com.example.petvetericano.models.CrearActaResponse>

    // --- DICTADO POR VOZ CON INTELIGENCIA ARTIFICIAL (GEMINI) ---
    @Multipart
    @POST("peticiones/seguimiento/dictado-voz/")
    suspend fun procesarDictadoVoz(
        @Header("Authorization") token: String,
        @Part audio: MultipartBody.Part,
        @Part("form_id") formId: RequestBody? = null,
        @Part("form_version") formVersion: RequestBody? = null
    ): Response<DictadoVozResponse>

    @GET("peticiones/seguimiento/funcionarios/")
    suspend fun obtenerFuncionariosVisita(
        @Header("Authorization") token: String
    ): Response<List<com.example.petvetericano.models.FuncionarioItemResponse>>

    // --- PASO 2: PACIENTES Y CLÍNICA (POST) ---
    @POST("animales/animales/")
    suspend fun registrarAnimal(
        @Header("Authorization") token: String,
        @Body request: com.example.petvetericano.models.AnimalRequest
    ): Response<com.example.petvetericano.models.AnimalResponse>

    @POST("clinica/consultas/")
    suspend fun registrarConsultaClinica(
        @Header("Authorization") token: String,
        @Body request: com.example.petvetericano.models.ConsultaClinicaRequest
    ): Response<com.example.petvetericano.models.ConsultaClinicaResponse>

    @POST("clinica/tratamientos/")
    suspend fun registrarTratamientoClinico(
        @Header("Authorization") token: String,
        @Body request: com.example.petvetericano.models.TratamientoClinicoRequest
    ): Response<com.example.petvetericano.models.TratamientoClinicoResponse>

    // --- PASO 3: PRUEBAS Y CIERRE (POST) ---
    @POST("examenes-clinicos/examenes/")
    suspend fun registrarExamenClinico(
        @Header("Authorization") token: String,
        @Body request: com.example.petvetericano.models.ExamenClinicoRequest
    ): Response<com.example.petvetericano.models.ExamenClinicoResponse>



    // --- ADOPCIONES ---
    @GET("adopciones/")
    suspend fun obtenerAnimalesAdopcion(): Response<List<AdopcionAnimalResponse>>

    @GET("adopciones/solicitudes/mias/")
    suspend fun misSolicitudesAdopcion(): Response<List<MiSolicitudAdopcionResponse>>

    @POST("adopciones/{id}/solicitar/")
    suspend fun solicitarAdopcion(
        @Path("id") idAnimal: Int,
        @Body request: com.example.petvetericano.models.SolicitarAdopcionRequest =
            com.example.petvetericano.models.SolicitarAdopcionRequest()
    ): Response<com.example.petvetericano.models.SolicitarAdopcionResponse>

    // --- OTROS MODULOS ---
    @GET("especies/especies/")
    suspend fun obtenerEspecies(
        @Header("Authorization") token: String? = null
    ): Response<List<com.example.petvetericano.models.EspecieItemResponse>>

    @GET("especies/razas/")
    suspend fun obtenerRazas(
        @Header("Authorization") token: String? = null
    ): Response<List<com.example.petvetericano.models.RazaItemResponse>>

    @GET("examenes-clinicos/catalogo/")
    suspend fun obtenerCatalogoExamenes(
        @Header("Authorization") token: String? = null
    ): Response<List<com.example.petvetericano.models.ExamenCatalogoItemResponse>>

    @GET("medicamentos/")
    suspend fun obtenerMedicamentos(
        @Header("Authorization") token: String? = null
    ): Response<List<com.example.petvetericano.models.MedicamentoApiItem>>

    @GET("medicamentos-catalogo/")
    suspend fun obtenerCatalogoMedicamentos(
        @Header("Authorization") token: String? = null
    ): Response<List<com.example.petvetericano.models.MedicamentoCatalogoItem>>

    @GET("dashboard/")
    suspend fun obtenerDashboard(): Response<DashboardResponse>

    // --- VOLUNTARIADO ---
    @GET("voluntariado/eventos/")
    suspend fun obtenerEventos(
        @Header("Authorization") token: String? = null
    ): Response<List<VoluntariadoEventos>>

    @POST("voluntariado/eventos/{id}/postularse/")
    suspend fun postularse(
        @Header("Authorization") token: String,
        @Path("id") idEvento: Int
    ): Response<PostularseResponse>

    // --- INVENTARIO KIT VETERINARIO ---
    @GET("inventario/kit/mi-kit/")
    suspend fun obtenerMiKit(
        @Header("Authorization") token: String
    ): Response<KitMiKitResponse>

    @GET("inventario/kit/snapshot-movil/")
    suspend fun obtenerSnapshotMovil(
        @Header("Authorization") token: String,
        @Query("id_medicamento") idMedicamento: Int? = null
    ): Response<SnapshotMovilResponse>

    @POST("inventario/kit/solicitudes/")
    suspend fun crearSolicitudKit(
        @Header("Authorization") token: String,
        @Body request: CrearSolicitudKitRequest
    ): Response<SolicitudKitResponse>

    @GET("inventario/kit/solicitudes/")
    suspend fun listarSolicitudesKit(
        @Header("Authorization") token: String,
        @Query("estado") estado: String? = null,
        @Query("tipo") tipo: String? = null
    ): Response<ListadoPaginadoResponse<SolicitudKitResponse>>

    @POST("inventario/kit/solicitudes/{id}/cancelar/")
    suspend fun cancelarSolicitudKit(
        @Header("Authorization") token: String,
        @Path("id") idSolicitud: Int
    ): Response<GenericResponse>

    @POST("inventario/kit/sincronizar-offline/")
    suspend fun sincronizarOfflineKit(
        @Header("Authorization") token: String,
        @Body request: SincronizarOfflineRequest
    ): Response<SincronizarOfflineResponse>

    @GET("inventario/kit/alertas/")
    suspend fun obtenerAlertasKit(
        @Header("Authorization") token: String
    ): Response<AlertasKitResponse>

}

// 📌 MODELO RESTAURADO PARA EL REGISTRO
data class RegistroRequest(
    val email: String?,
    val password: String?,
    val nombre: String?
)

data class RegistroResponse(
    val mensaje: String?,
    val email: String?
)

data class JuridicoResponse(
    val email: String?,
    val nombre: String?
)