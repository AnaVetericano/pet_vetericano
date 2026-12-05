package com.example.petvetericano

import android.Manifest
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import com.example.petvetericano.offline.AvisoNotificacionesHelper
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.petvetericano.databinding.ActivityBienvenidaBinding
import com.example.petvetericano.network.RetrofitClient
import com.example.petvetericano.notificaciones.ContadorNotificacionesEnVivo
import com.example.petvetericano.notificaciones.NotificacionesActivity
import com.example.petvetericano.notificaciones.NotificacionesRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

class bienvenida : AppCompatActivity() {

    private companion object {
        /** Solo las 4 adopciones más recientes (cuadrícula 2x2); el resto se ve en "Ver todos". */
        const val MAX_ADOPCIONES_HOME = 4
    }

    private lateinit var binding: ActivityBienvenidaBinding
    private var avisoNotificacionesEvaluado = false
    private var adopcionesHomeCargadas = false

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val adopcionesHomeAdapter by lazy {
        AdopcionCompactaAdapter(
            onVerDetalle = { animal, yaSolicitado ->
                AdopcionSolicitudesHelper.mostrarDetalleAnimal(this, animal, yaSolicitado) {
                    solicitarAdopcionDesdeHome(it)
                }
            },
            onSolicitar = { animal -> solicitarAdopcionDesdeHome(animal) }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBienvenidaBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BottomNavHelper.aplicarInsetSuperior(binding.layoutHeader)
        configurarSombraEncabezado()
        configurarBotonModoOscuro()
        configurarBotonNotificaciones()

        // Usamos la misma clase que en el login para leer el token (soportando refresh token tras reinicio)
        val prefs = SharedPreferencesManager(this)
        val token = prefs.getAccessToken().trim()
        val refreshToken = prefs.getRefreshToken().trim()

        if (token.isNotEmpty() || refreshToken.isNotEmpty()) {
            if (token.isNotEmpty()) {
                RetrofitClient.authToken = token
            }
            BottomNavHelper.setupCiudadano(
                this,
                binding.bottomNavCiudadano,
                BottomNavHelper.CiudadanoTab.INICIO
            ) {
                binding.scrollBienvenida.smoothScrollTo(0, 0)
            }
            if (token.isEmpty() && refreshToken.isNotEmpty()) {
                refrescarAccesoYContinuar(prefs, refreshToken, savedInstanceState)
            } else {
                cargarDashboard()
                actualizarBadgeNotificaciones()
                ContadorNotificacionesEnVivo.observar(this) { actualizarBadgeNotificaciones() }
                configurarEventos()
                configurarAdopcionesRecientes()
                cargarAdopcionesHome()
                evaluarAvisoNotificaciones(savedInstanceState)
            }
        } else {
            // Si no hay token ni refresh token, redirigimos al login
            val intent = Intent(this, inicio_sesion::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finish()
        }
    }

    private fun refrescarAccesoYContinuar(
        prefs: SharedPreferencesManager,
        refreshToken: String,
        savedInstanceState: Bundle?
    ) {
        lifecycleScope.launch {
            val nuevoAccess = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val req = com.example.petvetericano.models.TokenRefreshRequest(refresh = refreshToken)
                    val resp = RetrofitClient.apiService.refreshToken(req)
                    if (resp.isSuccessful) {
                        val body = resp.body()
                        val acc = body?.access?.trim().orEmpty()
                        val ref = body?.refresh?.trim().orEmpty()
                        if (acc.isNotEmpty()) {
                            prefs.saveAccessToken(acc)
                            if (ref.isNotEmpty()) {
                                prefs.saveRefreshToken(ref)
                            }
                            RetrofitClient.authToken = acc
                            acc
                        } else {
                            null
                        }
                    } else if (resp.code() == 400 || resp.code() == 401) {
                        ""
                    } else {
                        null
                    }
                } catch (_: Exception) {
                    null
                }
            }

            if (isFinishing || isDestroyed) return@launch

            if (nuevoAccess == "") {
                prefs.clearSession()
                RetrofitClient.authToken = null
                val intent = Intent(this@bienvenida, inicio_sesion::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
                return@launch
            }

            cargarDashboard()
            actualizarBadgeNotificaciones()
            ContadorNotificacionesEnVivo.observar(this@bienvenida) { actualizarBadgeNotificaciones() }
            configurarEventos()
            configurarAdopcionesRecientes()
            cargarAdopcionesHome()
            evaluarAvisoNotificaciones(savedInstanceState)
        }
    }

    override fun onResume() {
        super.onResume()
        actualizarIconoModoOscuro()
        // Al regresar de editar perfil, refrescamos los datos para mostrar el nombre actualizado
        val prefs = SharedPreferencesManager(this)
        val token = prefs.getAccessToken()
        if (token.isNotEmpty()) {
            RetrofitClient.authToken = token
            cargarDashboard()
            actualizarBadgeNotificaciones()
            // Refresca disponibilidad y solicitudes hechas desde la pestaña Adopciones
            if (adopcionesHomeCargadas) cargarAdopcionesHome(silencioso = true)
        }
    }

    private fun configurarEventos() {
        binding.cardReportarPeticion.setOnClickListener {
            val intent = Intent(this, reportar_peticion::class.java)
            startActivity(intent)
        }
        binding.btnVerTodasAdopciones.setOnClickListener {
            BottomNavHelper.navegarACiudadano(this, BottomNavHelper.CiudadanoTab.ADOPCIONES)
        }
    }

    // ---------------- ADOPCIONES RECIENTES (CUADRÍCULA 2x2) ----------------

    private fun configurarAdopcionesRecientes() {
        if (binding.rvAdopcionesHome.adapter != null) return
        // Cuadrícula fija: sin scroll lateral; el scroll vertical lo maneja la pantalla.
        binding.rvAdopcionesHome.layoutManager =
            GridLayoutManager(this, 2, RecyclerView.VERTICAL, false)
        binding.rvAdopcionesHome.isNestedScrollingEnabled = false
        binding.rvAdopcionesHome.adapter = adopcionesHomeAdapter
    }

    private fun cargarAdopcionesHome(silencioso: Boolean = false) {
        if (!silencioso && adopcionesHomeAdapter.itemCount == 0) {
            binding.progressAdopcionesHome.visibility = View.VISIBLE
            binding.cardSinAdopcionesHome.visibility = View.GONE
        }

        lifecycleScope.launch {
            try {
                val (respuesta, solicitados) = coroutineScope {
                    val adopcionesDeferred = async {
                        RetrofitClient.apiService.obtenerAnimalesAdopcion()
                    }
                    val pendientesDeferred = async {
                        AdopcionSolicitudesHelper.obtenerIdsSolicitudesPendientes(this@bienvenida)
                    }
                    Pair(adopcionesDeferred.await(), pendientesDeferred.await())
                }
                if (isFinishing || isDestroyed) return@launch

                if (respuesta.isSuccessful) {
                    val disponibles = Adopcion.mapearAnimalesDisponibles(
                        respuesta.body().orEmpty()
                    ).take(MAX_ADOPCIONES_HOME)
                    adopcionesHomeAdapter.actualizarLista(disponibles, solicitados)
                    binding.cardSinAdopcionesHome.visibility =
                        if (disponibles.isEmpty()) View.VISIBLE else View.GONE
                } else if (!silencioso && adopcionesHomeAdapter.itemCount == 0) {
                    binding.cardSinAdopcionesHome.visibility = View.VISIBLE
                }
            } catch (e: Exception) {
                Log.e("API_ADOPCIONES_HOME", "Error al cargar adopciones en inicio", e)
                if (!silencioso && adopcionesHomeAdapter.itemCount == 0) {
                    binding.cardSinAdopcionesHome.visibility = View.VISIBLE
                }
            } finally {
                adopcionesHomeCargadas = true
                if (!isFinishing && !isDestroyed) {
                    binding.progressAdopcionesHome.visibility = View.GONE
                }
            }
        }
    }

    private fun solicitarAdopcionDesdeHome(animal: AnimalCompania) {
        if (adopcionesHomeAdapter.estaSolicitado(animal)) return
        AdopcionSolicitudesHelper.iniciarSolicitud(this, animal) {
            cargarAdopcionesHome(silencioso = true)
        }
    }

    private fun cargarDashboard() {
        val prefs = SharedPreferencesManager(this)
        // Carga inmediata del nombre guardado en caché local para que no parpadee
        val nombreLocal = prefs.getUserName().trim()
        if (nombreLocal.isNotEmpty()) {
            binding.tvSaludo.text = "Hola, $nombreLocal"
        }
        binding.tvRolCiudadano.setText(R.string.dashboard_ux_rol_ciudadano)

        lifecycleScope.launch {
            try {
                // Llamada limpia sin parámetros, el AuthInterceptor inyecta el token automáticamente
                val response = RetrofitClient.apiService.obtenerDashboard()

                if (response.isSuccessful) {
                    val datos = response.body()

                    if (datos != null) {
                        binding.tvMensajeBienvenida.text = "¡Gracias por ayudar!"

                        val soloNombre = datos.nombre.trim()
                        val soloApellido = datos.apellido.trim()

                        // Mostramos exactamente el nombre del usuario en el saludo
                        val saludo = if (soloApellido.isNotEmpty()) "$soloNombre $soloApellido" else soloNombre
                        if (saludo.isNotEmpty()) {
                            binding.tvSaludo.text = "Hola, $saludo"
                        }
                        binding.tvRolCiudadano.setText(R.string.dashboard_ux_rol_ciudadano)
                        // Guardamos nombre y apellido POR SEPARADO (fix: antes quedaba
                        // "nombre apellido" todo junto en USER_NAME y el perfil salia descuadrado).
                        if (soloNombre.isNotEmpty()) {
                            prefs.saveUserData(
                                name = soloNombre,
                                email = datos.email,
                                phone = datos.telefono?.takeIf { it.isNotBlank() } ?: prefs.getUserPhone()
                            )
                        }
                        if (soloApellido.isNotEmpty()) {
                            prefs.saveUserLastName(soloApellido)
                        }
                        prefs.saveProfileImagePath(datos.fotoPerfil ?: "")
                    }
                } else {
                    Toast.makeText(this@bienvenida, "Error al cargar el dashboard", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this@bienvenida, "Error de conexión: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun evaluarAvisoNotificaciones(savedInstanceState: Bundle?) {
        if (savedInstanceState == null && !avisoNotificacionesEvaluado) {
            avisoNotificacionesEvaluado = true
            AvisoNotificacionesHelper.mostrarAvisoSiCorresponde(this) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    /** Sombra sutil + línea bajo el encabezado solo cuando el contenido pasa por debajo al hacer scroll. */
    private fun configurarSombraEncabezado() {
        val elevacion = 3f * resources.displayMetrics.density
        var elevado = false
        binding.scrollBienvenida.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            val debeElevar = scrollY > 0
            if (debeElevar == elevado) return@setOnScrollChangeListener
            elevado = debeElevar
            binding.layoutHeader.animate()
                .translationZ(if (debeElevar) elevacion else 0f)
                .setDuration(150)
                .start()
            binding.dividerHeader.animate()
                .alpha(if (debeElevar) 1f else 0f)
                .setDuration(150)
                .start()
        }
    }

    private fun configurarBotonModoOscuro() {
        actualizarIconoModoOscuro()
        binding.btnThemeToggle.setOnClickListener {
            val sharedPreferences = getSharedPreferences("ThemePrefs", MODE_PRIVATE)
            val nuevoModo = !sharedPreferences.getBoolean("isDarkMode", false)
            sharedPreferences.edit().putBoolean("isDarkMode", nuevoModo).apply()

            if (nuevoModo) {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            } else {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            }
        }
    }

    private fun actualizarIconoModoOscuro() {
        val sharedPreferences = getSharedPreferences("ThemePrefs", MODE_PRIVATE)
        val isDarkMode = sharedPreferences.getBoolean("isDarkMode", false)
        binding.btnThemeToggle.setImageResource(
            if (isDarkMode) R.drawable.baseline_light_mode_24 else R.drawable.baseline_dark_mode_24
        )
    }

    private fun configurarBotonNotificaciones() {
        binding.btnNotificaciones.setOnClickListener {
            startActivity(Intent(this, NotificacionesActivity::class.java))
        }
    }

    private fun actualizarBadgeNotificaciones() {
        lifecycleScope.launch {
            val res = NotificacionesRepository.obtenerContador(this@bienvenida)
            if (isFinishing || isDestroyed) return@launch
            // Si el servidor no responde se conserva el último valor (no se inventa un 0).
            val noLeidas = res.getOrNull()?.noLeidas ?: return@launch
            if (noLeidas > 0) {
                binding.tvNotifBadge.visibility = View.VISIBLE
                binding.tvNotifBadge.text = if (noLeidas > 99) "99+" else noLeidas.toString()
            } else {
                binding.tvNotifBadge.visibility = View.GONE
            }
        }
    }
}
