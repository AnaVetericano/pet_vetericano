package com.example.petvetericano

import android.Manifest
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import com.example.petvetericano.offline.AvisoNotificacionesHelper
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.viewpager2.widget.ViewPager2
import com.example.petvetericano.databinding.ActivityBienvenidaBinding
import com.example.petvetericano.models.VoluntariadoEventos
import com.example.petvetericano.network.RetrofitClient
import com.example.petvetericano.notificaciones.ContadorNotificacionesEnVivo
import com.example.petvetericano.notificaciones.NotificacionesActivity
import com.example.petvetericano.notificaciones.NotificacionesRepository
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class bienvenida : AppCompatActivity() {

    private lateinit var binding: ActivityBienvenidaBinding
    private var avisoNotificacionesEvaluado = false

    private val requestNotificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val eventosCarouselAdapter by lazy {
        EventosCarouselAdapter(emptyList()) { evento -> confirmarPostulacionCarrusel(evento) }
    }

    private val adopcionesHomeAdapter by lazy {
        AdopcionHeroAdapter(
            modoCarrusel = true,
            onVerDetalle = { animal, yaSolicitado ->
                AdopcionSolicitudesHelper.mostrarDetalleAnimal(this, animal, yaSolicitado) {
                    solicitarAdopcionDesdeHome(it)
                }
            },
            onSolicitar = { animal ->
                solicitarAdopcionDesdeHome(animal)
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityBienvenidaBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BottomNavHelper.aplicarInsetSuperior(binding.layoutHeader)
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
                configurarCarrusel()
                configurarCarruselAdopciones()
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
            configurarCarrusel()
            configurarCarruselAdopciones()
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
            cargarAdopcionesHome(silencioso = true)
            cargarEventosParaCarrusel()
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

    // ---------------- CARRUSEL DE ADOPCIONES ----------------

    private fun configurarCarruselAdopciones() {
        if (binding.rvAdopcionesHome.adapter != null) return
        binding.rvAdopcionesHome.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvAdopcionesHome.adapter = adopcionesHomeAdapter
        if (binding.rvAdopcionesHome.onFlingListener == null) {
            PagerSnapHelper().attachToRecyclerView(binding.rvAdopcionesHome)
        }
    }

    private fun cargarAdopcionesHome(silencioso: Boolean = false) {
        if (!silencioso && adopcionesHomeAdapter.itemCount == 0) {
            binding.progressAdopcionesHome.visibility = View.VISIBLE
            binding.cardSinAdopcionesHome.visibility = View.GONE
        }

        lifecycleScope.launch {
            try {
                val respuesta = RetrofitClient.apiService.obtenerAnimalesAdopcion()
                if (isFinishing || isDestroyed) return@launch

                if (respuesta.isSuccessful) {
                    val disponibles = Adopcion.mapearAnimalesDisponibles(
                        respuesta.body().orEmpty()
                    ).take(8)
                    val solicitados = AdopcionSolicitudesHelper.obtenerIdsSolicitados(this@bienvenida)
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
                if (!isFinishing && !isDestroyed) {
                    binding.progressAdopcionesHome.visibility = View.GONE
                }
            }
        }
    }

    private fun solicitarAdopcionDesdeHome(animal: AnimalCompania) {
        if (adopcionesHomeAdapter.estaSolicitado(animal)) return
        adopcionesHomeAdapter.marcarEnviando(animal.idAnimal, true)

        lifecycleScope.launch {
            val resultado = AdopcionSolicitudesHelper.solicitarAdopcionRemota(
                this@bienvenida,
                animal
            )
            if (isFinishing || isDestroyed) return@launch

            when (resultado) {
                is ResultadoSolicitudAdopcion.Exito -> {
                    adopcionesHomeAdapter.marcarSolicitado(animal.idAnimal)
                    AdopcionSolicitudesHelper.mostrarSnackbarConfirmacion(
                        binding.root,
                        getString(R.string.adopcion_ux_snackbar_enviada)
                    )
                }
                is ResultadoSolicitudAdopcion.YaSolicitado -> {
                    adopcionesHomeAdapter.marcarSolicitado(animal.idAnimal)
                    AdopcionSolicitudesHelper.mostrarSnackbarConfirmacion(
                        binding.root,
                        resultado.mensaje
                    )
                }
                is ResultadoSolicitudAdopcion.SesionExpirada -> {
                    adopcionesHomeAdapter.marcarEnviando(animal.idAnimal, false)
                    Toast.makeText(
                        this@bienvenida,
                        R.string.adopcion_ux_error_sesion,
                        Toast.LENGTH_LONG
                    ).show()
                }
                is ResultadoSolicitudAdopcion.Error -> {
                    adopcionesHomeAdapter.marcarEnviando(animal.idAnimal, false)
                    Toast.makeText(
                        this@bienvenida,
                        resultado.mensaje,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // ---------------- CARRUSEL DE EVENTOS ----------------

    private fun configurarCarrusel() {
        binding.eventosViewPager.adapter = eventosCarouselAdapter
        binding.eventosViewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                actualizarPuntos(position)
            }
        })
    }

    private fun cargarEventosParaCarrusel() {
        lifecycleScope.launch {
            try {
                val respuesta = RetrofitClient.apiService.obtenerEventos(
                    "Bearer ${SharedPreferencesManager(this@bienvenida).getAccessToken()}"
                )
                val eventos: List<VoluntariadoEventos>? = respuesta.body()
                if (respuesta.isSuccessful && !eventos.isNullOrEmpty()) {
                    eventosCarouselAdapter.actualizarLista(eventos)
                    crearPuntos(eventos.size)
                    binding.tvTituloEventos.visibility = View.VISIBLE
                    binding.eventosCarouselContainer.visibility = View.VISIBLE
                } else {
                    binding.tvTituloEventos.visibility = View.GONE
                    binding.eventosCarouselContainer.visibility = View.GONE
                }
            } catch (e: Exception) {
                binding.tvTituloEventos.visibility = View.GONE
                binding.eventosCarouselContainer.visibility = View.GONE
            }
        }
    }

    private fun crearPuntos(cantidad: Int) {
        binding.dotsContainer.removeAllViews()
        val size = (8 * resources.displayMetrics.density).toInt()
        val margin = (3 * resources.displayMetrics.density).toInt()
        for (i in 0 until cantidad) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = margin
                    marginEnd = margin
                }
            }
            binding.dotsContainer.addView(dot)
        }
        actualizarPuntos(binding.eventosViewPager.currentItem)
    }

    private fun actualizarPuntos(posicion: Int) {
        for (i in 0 until binding.dotsContainer.childCount) {
            binding.dotsContainer.getChildAt(i).setBackgroundResource(
                if (i == posicion) R.drawable.circle_blue else R.drawable.circle_gray
            )
        }
    }

    private fun confirmarPostulacionCarrusel(evento: VoluntariadoEventos) {
        val titulo = evento.titulo.replace("\"", "").trim()
        AlertDialog.Builder(this)
            .setTitle("¿Confirmar postulación?")
            .setMessage("Te postularás a \"$titulo\" con los datos de tu cuenta. El equipo te contactará.")
            .setNegativeButton("Cancelar") { d, _ -> d.dismiss() }
            .setPositiveButton("Confirmar") { d, _ ->
                d.dismiss()
                postularseDesdeCarrusel(evento)
            }
            .show()
    }

    private fun evaluarAvisoNotificaciones(savedInstanceState: Bundle?) {
        if (savedInstanceState == null && !avisoNotificacionesEvaluado) {
            avisoNotificacionesEvaluado = true
            AvisoNotificacionesHelper.mostrarAvisoSiCorresponde(this) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun postularseDesdeCarrusel(evento: VoluntariadoEventos) {
        val token = SharedPreferencesManager(this).getAccessToken()
        if (token.isEmpty()) {
            Toast.makeText(this, "Debes iniciar sesión para postularte.", Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            try {
                val respuesta = RetrofitClient.apiService.postularse("Bearer $token", evento.id)
                val msg = when (respuesta.code()) {
                    201 -> respuesta.body()?.mensaje ?: "¡Te has postulado exitosamente!"
                    400 -> "Ya te encuentras postulado a esta jornada."
                    401 -> "Sesión expirada. Inicia sesión nuevamente."
                    else -> "Error al postularse (${respuesta.code()})."
                }
                Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this@bienvenida, "Error de conexión. Revisa tu internet.", Toast.LENGTH_LONG).show()
            }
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
