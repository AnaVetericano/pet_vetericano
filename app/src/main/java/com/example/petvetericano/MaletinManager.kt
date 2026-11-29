package com.example.petvetericano

import android.content.Context
import android.content.SharedPreferences
import com.example.petvetericano.models.ConsumoOfflineItem
import com.example.petvetericano.models.KitItemResponse
import com.example.petvetericano.models.MedicamentoApiItem
import com.example.petvetericano.models.MedicamentoMaletin
import com.example.petvetericano.models.SincronizarOfflineRequest
import com.example.petvetericano.models.SincronizarOfflineResponse
import com.example.petvetericano.models.SolicitudKitOffline
import com.example.petvetericano.network.RetrofitClient
import com.example.petvetericano.offline.CatalogosCacheManager
import com.example.petvetericano.offline.NetworkUtils
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.math.BigDecimal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Gestor del inventario del Maletín de Medicamentos asignado al veterinario (Kit Móvil).
 * Conecta con el backend Django (/api/inventario/kit/), mantiene la caché offline
 * para trabajo en campo sin conectividad y gestiona la cola de consumos pendientes.
 * Expone un flujo reactivo (StateFlow) para actualización visual instantánea sin recarga manual.
 */
class MaletinManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val gson = Gson()

    private val prefs: SharedPreferences
        get() = getPrefs(appContext)

    private val _medicamentosFlow = MutableStateFlow<List<MedicamentoMaletin>>(emptyList())
    val medicamentosFlow: StateFlow<List<MedicamentoMaletin>> = _medicamentosFlow.asStateFlow()

    init {
        _medicamentosFlow.value = getMedicamentos()
    }

    companion object {
        private const val KEY_MEDICAMENTOS = "MALETIN_MEDICAMENTOS_LIST"
        private const val KEY_ULTIMA_SYNC = "MALETIN_ULTIMA_SINCRONIZACION"
        private const val KEY_CONSUMOS_PENDIENTES = "MALETIN_CONSUMOS_PENDIENTES"
        private const val KEY_SOLICITUDES_OFFLINE_QUEUE = "MALETIN_SOLICITUDES_OFFLINE_QUEUE"
        private const val KEY_MEDS_EN_TRAMITE = "MALETIN_MEDICAMENTOS_EN_TRAMITE"
        private const val KEY_MEDS_TRAMITE_MAP = "MALETIN_MEDICAMENTOS_TRAMITE_MAP"

        @Volatile
        private var instance: MaletinManager? = null

        fun getInstance(context: Context): MaletinManager {
            return instance ?: synchronized(this) {
                instance ?: MaletinManager(context.applicationContext).also { instance = it }
            }
        }

        fun getPrefs(context: Context): SharedPreferences {
            val userId = SharedPreferencesManager(context).getUserId()
            val suffix = if (userId > 0) userId.toString() else "default"
            return context.applicationContext.getSharedPreferences("PetVetericanoMaletinPrefs_$suffix", Context.MODE_PRIVATE)
        }

        fun limpiarCacheUsuario(context: Context, userId: Int? = null) {
            val targetId = userId ?: SharedPreferencesManager(context).getUserId()
            val suffix = if (targetId > 0) targetId.toString() else "default"
            context.applicationContext.getSharedPreferences("PetVetericanoMaletinPrefs_$suffix", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply()
            synchronized(this) {
                instance?._medicamentosFlow?.value = emptyList()
                instance = null
            }
        }
    }

    fun limpiarCacheUsuario(context: Context) {
        limpiarCacheUsuario(context, null)
    }

    fun refrescarCacheLocal() {
        _medicamentosFlow.value = getMedicamentos()
    }

    /**
     * Obtiene la lista actual de medicamentos del maletín desde la caché local.
     */
    fun getMedicamentos(): List<MedicamentoMaletin> {
        val json = prefs.getString(KEY_MEDICAMENTOS, null)
        return if (!json.isNullOrEmpty()) {
            try {
                val type = object : TypeToken<List<MedicamentoMaletin>>() {}.type
                gson.fromJson<List<MedicamentoMaletin>>(json, type) ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    /**
     * Guarda la lista de medicamentos en caché local y notifica a los observadores reactivos.
     */
    fun guardarMedicamentos(lista: List<MedicamentoMaletin>) {
        val json = gson.toJson(lista)
        prefs.edit().putString(KEY_MEDICAMENTOS, json).apply()
        _medicamentosFlow.value = lista
    }

    /**
     * Actualiza las vías de administración y unidades de medida del maletín usando los datos del catálogo.
     */
    fun actualizarViasDesdeCatalogo(listaMeds: List<MedicamentoApiItem>) {
        if (listaMeds.isEmpty()) return
        val actuales = getMedicamentos()
        if (actuales.isEmpty()) return

        val actualizados = actuales.map { med ->
            val medApi = listaMeds.find {
                (it.idReal > 0 && it.idReal == med.idMedicamentoInt) ||
                (it.nombre.isNotBlank() && it.nombre.trim().equals(med.nombre.trim(), ignoreCase = true))
            }
            if (medApi != null && !medApi.viaAdministracion.isNullOrBlank()) {
                val viaNorm = MedicamentoMaletin.normalizarVia(medApi.viaAdministracion)
                val unidad = MedicamentoMaletin.obtenerUnidadMedida(viaNorm, med.nombre, medApi.presentacion)
                val pres = medApi.presentacion?.takeIf { it.isNotBlank() } ?: med.presentacion
                val conc = medApi.concentracion?.takeIf { it.isNotBlank() } ?: med.concentracion
                med.copy(
                    viaRecomendada = viaNorm,
                    unidadMedida = unidad,
                    presentacion = pres,
                    concentracion = conc
                )
            } else {
                med
            }
        }
        guardarMedicamentos(actualizados)
    }

    /**
     * Obtiene un medicamento por su ID.
     */
    fun getMedicamento(id: String): MedicamentoMaletin? {
        return getMedicamentos().find { it.id == id }
    }

    /**
     * Indica si ya hay datos de inventario cacheados.
     */
    fun hayDatosSincronizados(): Boolean {
        return getMedicamentos().isNotEmpty()
    }

    /**
     * Obtiene el timestamp de la última sincronización con el servidor.
     */
    fun getUltimoTimestampSync(): Long {
        return prefs.getLong(KEY_ULTIMA_SYNC, 0L)
    }

    /**
     * Sincroniza el inventario completo del maletín desde el backend (/api/inventario/kit/mi-kit/).
     * Si falla la red pero hay datos en caché, preserva la caché local.
     */
    suspend fun sincronizarDesdeServidor(token: String): Result<List<MedicamentoMaletin>> = withContext(Dispatchers.IO) {
        if (token.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Token de autenticación vacío"))
        }

        try {
            val authHeader = if (token.startsWith("Bearer ")) token else "Bearer $token"

            // Obtener catálogo para enriquecer vías de administración oficiales y unidades
            val catalogoMeds: List<MedicamentoApiItem> = try {
                val respMeds = RetrofitClient.apiService.obtenerMedicamentos(authHeader)
                if (respMeds.isSuccessful && respMeds.body() != null) {
                    val lista = respMeds.body()!!
                    CatalogosCacheManager.guardarMedicamentosCatalogo(appContext, lista)
                    lista
                } else {
                    CatalogosCacheManager.obtenerMedicamentosCatalogo(appContext)
                }
            } catch (_: Exception) {
                CatalogosCacheManager.obtenerMedicamentosCatalogo(appContext)
            }

            val response = RetrofitClient.apiService.obtenerMiKit(authHeader)

            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                val listaTransformada = body.items.map { item ->
                    val medApi = catalogoMeds.find {
                        (it.idReal > 0 && it.idReal == item.idMedicamento) ||
                        (it.nombre.isNotBlank() && it.nombre.trim().equals(item.nombre.trim(), ignoreCase = true))
                    }
                    MedicamentoMaletin.fromKitItem(item, medApi)
                }

                guardarMedicamentos(listaTransformada)
                prefs.edit().putLong(KEY_ULTIMA_SYNC, System.currentTimeMillis()).apply()

                Result.success(listaTransformada)
            } else {
                // Si /mi-kit/ falla por algún motivo, intentar con snapshot-movil/
                val snapshotResp = RetrofitClient.apiService.obtenerSnapshotMovil(authHeader)
                if (snapshotResp.isSuccessful && snapshotResp.body() != null) {
                    val snapshot = snapshotResp.body()!!
                    val existentesMap = getMedicamentos().associateBy { it.idMedicamentoInt }

                    val listaDesdeSnapshot = snapshot.stock.map { stockItem ->
                        val anterior = existentesMap[stockItem.idMedicamento]
                        val medApi = catalogoMeds.find {
                            (it.idReal > 0 && it.idReal == stockItem.idMedicamento) ||
                            (it.nombre.isNotBlank() && it.nombre.trim().equals(stockItem.nombre.trim(), ignoreCase = true))
                        }
                        val viaFinal = MedicamentoMaletin.normalizarVia(
                            medApi?.viaAdministracion?.takeIf { it.isNotBlank() }
                                ?: anterior?.viaRecomendada
                                ?: MedicamentoMaletin.inferirViaPorNombre(stockItem.nombre)
                        )
                        val unidadFinal = MedicamentoMaletin.obtenerUnidadMedida(viaFinal, stockItem.nombre, medApi?.presentacion)

                        MedicamentoMaletin(
                            id = stockItem.idMedicamento.toString(),
                            nombre = stockItem.nombre,
                            concentracion = medApi?.concentracion ?: anterior?.concentracion ?: "",
                            categoria = anterior?.categoria ?: MedicamentoMaletin.categorizarPorNombre(stockItem.nombre),
                            presentacion = medApi?.presentacion ?: anterior?.presentacion ?: if (MedicamentoMaletin.esPresentacionLiquida(viaFinal, stockItem.nombre)) "Presentación líquida" else "Tabletas / Pastillas",
                            unidadMedida = unidadFinal,
                            cantidadDisponible = stockItem.saldoDisponible.toDouble(),
                            cantidadInicial = if ((anterior?.cantidadInicial ?: 0.0) > 0) anterior!!.cantidadInicial else maxOf(stockItem.saldoDisponible.toDouble(), 1.0),
                            lote = anterior?.lote ?: "Lote activo",
                            fechaVencimiento = anterior?.fechaVencimiento ?: "Vigente",
                            viaRecomendada = viaFinal,
                            descripcionUso = medApi?.descripcion ?: anterior?.descripcionUso ?: ""
                        )
                    }

                    guardarMedicamentos(listaDesdeSnapshot)
                    prefs.edit().putLong(KEY_ULTIMA_SYNC, System.currentTimeMillis()).apply()

                    Result.success(listaDesdeSnapshot)
                } else {
                    val code = response.code()
                    val errorStr = response.errorBody()?.string() ?: "Error $code"
                    Result.failure(Exception("Error al consultar el kit ($code): $errorStr"))
                }
            }
        } catch (e: Exception) {
            val locales = getMedicamentos()
            if (locales.isNotEmpty()) {
                // Modo resiliente: falló la red pero podemos continuar con la caché local
                Result.success(locales)
            } else {
                Result.failure(e)
            }
        }
    }

    /**
     * Descuenta una cantidad de existencias de un medicamento en la memoria local.
     * @return true si se pudo descontar, false si no hay suficiente stock disponible.
     */
    fun descontarStock(id: String, cantidad: Double): Boolean {
        if (!cantidad.isFinite() || cantidad <= 0.0) return false
        return descontarStockEnLote(mapOf(id to cantidad.toBigDecimal())) == null
    }

    /**
     * Valida y guarda todos los descuentos juntos. Devuelve el ID que no pudo descontarse,
     * o null si se aplicó el lote completo.
     */
    @Synchronized
    fun descontarStockEnLote(cantidades: Map<String, BigDecimal>): String? {
        if (cantidades.isEmpty()) return null
        val lista = getMedicamentos().toMutableList()
        val indices = lista.indices.associateBy { lista[it].id }
        for ((id, cantidad) in cantidades) {
            val indice = indices[id] ?: return id
            val medicamento = lista[indice]
            val disponible = medicamento.cantidadDisponible.toBigDecimal()
            if (cantidad.signum() <= 0 || cantidad > disponible) return id
            lista[indice] = medicamento.copy(cantidadDisponible = (disponible - cantidad).toDouble())
        }
        guardarMedicamentos(lista)
        return null
    }

    /**
     * Revierte / devuelve una cantidad descontada (si el veterinario remueve el medicamento del acta).
     */
    @Synchronized
    fun devolverStock(id: String, cantidad: Double) {
        if (cantidad <= 0.0) return
        val lista = getMedicamentos().toMutableList()
        val index = lista.indexOfFirst { it.id == id }
        if (index != -1) {
            val med = lista[index]
            val nuevaCantidad = med.cantidadDisponible + cantidad
            lista[index] = med.copy(cantidadDisponible = nuevaCantidad)
            guardarMedicamentos(lista)
        }
    }

    /**
     * Retorna el número de medicamentos con stock disponible (> 0).
     */
    fun getTotalMedicamentosDisponibles(): Int {
        return getMedicamentos().count { it.cantidadDisponible > 0 }
    }

    /**
     * Retorna el total de referencias en el maletín.
     */
    fun getTotalReferencias(): Int {
        return getMedicamentos().size
    }

    /**
     * Retorna la lista de medicamentos que están en nivel crítico o reorden.
     */
    fun getMedicamentosParaReposicion(): List<MedicamentoMaletin> {
        return getMedicamentos().filter {
            it.nivelSemaforo == com.example.petvetericano.models.NivelSemaforoStock.CRITICO ||
                    it.nivelSemaforo == com.example.petvetericano.models.NivelSemaforoStock.REORDEN ||
                    it.nivelSemaforo == com.example.petvetericano.models.NivelSemaforoStock.AGOTADO
        }
    }

    /**
     * Calcula el estado general del maletín para el Dashboard y badges M3.
     */
    fun getEstadoStock(): String {
        val meds = getMedicamentos()
        if (meds.isEmpty()) return "Sin asignación"

        val vencidos = meds.count { it.saldoVencido > 0 }
        val criticos = meds.count { it.esCritico }
        val agotados = meds.count { it.cantidadDisponible <= 0 }
        val bajos = meds.count { it.nivelSemaforo == com.example.petvetericano.models.NivelSemaforoStock.REORDEN }

        return when {
            vencidos > 0 -> "$vencidos vencidos"
            criticos > 0 -> "$criticos en nivel crítico"
            agotados > 0 -> "$agotados agotados"
            bajos > 0 -> "$bajos stock bajo"
            else -> "Stock disponible"
        }
    }

    // =========================================================================
    // COLA DE CONSUMOS PENDIENTES OFFLINE
    // =========================================================================

    fun getConsumosPendientes(): List<ConsumoOfflineItem> {
        val json = prefs.getString(KEY_CONSUMOS_PENDIENTES, null)
        return if (!json.isNullOrEmpty()) {
            try {
                val type = object : TypeToken<List<ConsumoOfflineItem>>() {}.type
                gson.fromJson<List<ConsumoOfflineItem>>(json, type) ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    private fun guardarConsumosPendientes(lista: List<ConsumoOfflineItem>) {
        val json = gson.toJson(lista)
        prefs.edit().putString(KEY_CONSUMOS_PENDIENTES, json).apply()
    }

    fun encolarConsumoPendiente(item: ConsumoOfflineItem) {
        val actuales = getConsumosPendientes().toMutableList()
        // Evita duplicados por client_uuid
        if (actuales.none { it.clientUuid == item.clientUuid }) {
            actuales.add(item)
            guardarConsumosPendientes(actuales)
        }
    }

    /**
     * Sincroniza los consumos acumulados offline con el backend (/api/inventario/kit/sincronizar-offline/).
     */
    suspend fun sincronizarConsumosPendientes(token: String): Result<SincronizarOfflineResponse> = withContext(Dispatchers.IO) {
        val pendientes = getConsumosPendientes()
        if (pendientes.isEmpty()) {
            return@withContext Result.success(SincronizarOfflineResponse())
        }

        try {
            val authHeader = if (token.startsWith("Bearer ")) token else "Bearer $token"
            val response = RetrofitClient.apiService.sincronizarOfflineKit(
                token = authHeader,
                request = SincronizarOfflineRequest(consumos = pendientes)
            )

            if (response.isSuccessful && response.body() != null) {
                // 200 OK: todos aplicados
                guardarConsumosPendientes(emptyList())
                Result.success(response.body()!!)
            } else if (response.code() == 409) {
                // 409 CONFLICTO_STOCK_KIT: según la regla oficial del proyecto, los conflictos
                // ya quedan registrados como RECHAZADO_CONFLICTO en el servidor y NO deben reintentarse.
                // Limpiamos la cola y retornamos el detalle para informar al usuario.
                guardarConsumosPendientes(emptyList())
                val errorBodyStr = response.errorBody()?.string() ?: ""
                val conflictResp = try {
                    gson.fromJson(errorBodyStr, SincronizarOfflineResponse::class.java)
                } catch (_: Exception) {
                    SincronizarOfflineResponse(error = "CONFLICTO_STOCK_KIT")
                }
                Result.success(conflictResp)
            } else {
                val code = response.code()
                Result.failure(Exception("Error al sincronizar consumos ($code)"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // =========================================================================
    // COLA DE SOLICITUDES DE KIT OFFLINE (BANDEJA DE SALIDA)
    // =========================================================================

    fun getSolicitudesOffline(): List<SolicitudKitOffline> {
        val json = prefs.getString(KEY_SOLICITUDES_OFFLINE_QUEUE, null)
        return if (!json.isNullOrEmpty()) {
            try {
                val type = object : TypeToken<List<SolicitudKitOffline>>() {}.type
                gson.fromJson<List<SolicitudKitOffline>>(json, type) ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }
    }

    private fun guardarSolicitudesOffline(lista: List<SolicitudKitOffline>) {
        val json = gson.toJson(lista)
        prefs.edit().putString(KEY_SOLICITUDES_OFFLINE_QUEUE, json).apply()
    }

    fun encolarSolicitudOffline(solicitud: SolicitudKitOffline) {
        val actuales = getSolicitudesOffline().toMutableList()
        if (actuales.none { it.clientUuid == solicitud.clientUuid }) {
            actuales.add(solicitud)
            guardarSolicitudesOffline(actuales)
        }
    }

    fun removerSolicitudOffline(clientUuid: String) {
        val actuales = getSolicitudesOffline().toMutableList()
        actuales.removeAll { it.clientUuid == clientUuid }
        guardarSolicitudesOffline(actuales)
    }

    fun limpiarSolicitudesOffline() {
        guardarSolicitudesOffline(emptyList())
    }

    /**
     * Sincroniza automáticamente las solicitudes acumuladas sin conexión ante Farmacia CBA.
     * Retorna la cantidad de solicitudes radicadas exitosamente en el servidor.
     */
    suspend fun sincronizarSolicitudesOffline(token: String): Int = withContext(Dispatchers.IO) {
        val cola = getSolicitudesOffline()
        if (cola.isEmpty() || token.isBlank()) return@withContext 0

        val authHeader = if (token.startsWith("Bearer ")) token else "Bearer $token"
        var enviadas = 0
        val colaRestante = cola.toMutableList()

        for (item in cola) {
            try {
                val resp = RetrofitClient.apiService.crearSolicitudKit(authHeader, item.toCrearSolicitudKitRequest())
                if (resp.isSuccessful) {
                    enviadas++
                    colaRestante.removeAll { it.clientUuid == item.clientUuid }
                } else {
                    val err = resp.errorBody()?.string() ?: ""
                    // Si ya existe duplicada o conflicto terminal, remover para evitar bucle
                    if (err.contains("SOLICITUD_DUPLICADA") || resp.code() == 400 || resp.code() == 409) {
                        colaRestante.removeAll { it.clientUuid == item.clientUuid }
                    }
                }
            } catch (_: Exception) {
                // Sigue sin red disponible; conservar en cola
                break
            }
        }

        guardarSolicitudesOffline(colaRestante)
        if (enviadas > 0) {
            sincronizarDesdeServidor(token)
        }
        return@withContext enviadas
    }

    // =========================================================================
    // CONTROL ANTI-DUPLICADOS (FÁRMACOS CON SOLICITUD EN TRÁMITE)
    // =========================================================================

    fun getMedicamentosEnTramiteIds(): Set<Int> {
        val json = prefs.getString(KEY_MEDS_EN_TRAMITE, null)
        val guardados = if (!json.isNullOrEmpty()) {
            try {
                val type = object : TypeToken<Set<Int>>() {}.type
                gson.fromJson<Set<Int>>(json, type) ?: emptySet()
            } catch (_: Exception) {
                emptySet()
            }
        } else {
            emptySet()
        }
        // Incluir además los que están en la cola offline local esperando red
        val idsOffline = getSolicitudesOffline().flatMap { sol -> sol.items.map { it.idMedicamento } }.toSet()
        return guardados + idsOffline
    }

    fun guardarMedicamentosEnTramiteIds(ids: Set<Int>) {
        val json = gson.toJson(ids)
        prefs.edit().putString(KEY_MEDS_EN_TRAMITE, json).apply()
    }

    fun getMapaMedicamentosEnTramite(): Map<Int, Pair<Int, Int>> {
        val json = prefs.getString(KEY_MEDS_TRAMITE_MAP, null)
        val guardados = if (!json.isNullOrEmpty()) {
            try {
                val type = object : TypeToken<Map<Int, Pair<Int, Int>>>() {}.type
                gson.fromJson<Map<Int, Pair<Int, Int>>>(json, type) ?: emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
        } else {
            emptyMap()
        }
        val mutable = guardados.toMutableMap()
        for (off in getSolicitudesOffline()) {
            for (item in off.items) {
                if (!mutable.containsKey(item.idMedicamento)) {
                    mutable[item.idMedicamento] = Pair(-1, item.cantidad)
                }
            }
        }
        return mutable
    }

    fun guardarMapaMedicamentosEnTramite(mapa: Map<Int, Pair<Int, Int>>) {
        val json = gson.toJson(mapa)
        prefs.edit().putString(KEY_MEDS_TRAMITE_MAP, json).apply()
    }

    fun registrarMedicamentoEnTramite(idMedicamento: Int, idSolicitud: Int, cantidad: Int) {
        val actualesIds = getMedicamentosEnTramiteIds().toMutableSet()
        actualesIds.add(idMedicamento)
        guardarMedicamentosEnTramiteIds(actualesIds)

        val mapa = getMapaMedicamentosEnTramite().toMutableMap()
        mapa[idMedicamento] = Pair(idSolicitud, cantidad)
        guardarMapaMedicamentosEnTramite(mapa)
    }
}
