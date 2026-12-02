package com.example.petvetericano

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.petvetericano.databinding.ActivityAdopcionBinding
import com.example.petvetericano.models.AdopcionAnimalResponse
import com.example.petvetericano.network.RetrofitClient
import kotlinx.coroutines.launch
import java.text.Normalizer

class Adopcion : AppCompatActivity() {

    enum class FiltroAdopcion {
        TODOS,
        PERROS,
        GATOS,
        MACHO,
        HEMBRA
    }

    companion object {
        internal const val DESCRIPCION_DEFAULT_CBA =
            "Paciente recuperado satisfactoriamente en el Centro de Bienestar Animal (CBA), fuera de peligro y apto para adopción responsable."

        private fun normalizarTexto(texto: String): String {
            val sinAcentos = Normalizer.normalize(texto.trim(), Normalizer.Form.NFD)
                .replace("\\p{Mn}+".toRegex(), "")
            return sinAcentos.lowercase()
        }

        /**
         * Normaliza la URL o Data URI de la imagen del animal (alineado con `normalizarImagen` en la Web):
         * soporta URLs absolutas (Cloudinary/HTTPS), Data URIs (`data:image/...`) y rutas relativas (`/media/...`).
         */
        internal fun normalizarUrlImagenAnimal(
            rawImagen: String?,
            apiBaseUrl: String = RetrofitClient.BASE_URL
        ): String? {
            val u = rawImagen?.trim().orEmpty()
            if (u.isEmpty() || u.equals("null", ignoreCase = true) || u.equals("undefined", ignoreCase = true)) {
                return null
            }
            if (u.startsWith("http://", ignoreCase = true) ||
                u.startsWith("https://", ignoreCase = true) ||
                u.startsWith("data:image", ignoreCase = true)
            ) {
                return u
            }

            val hostBase = apiBaseUrl
                .trim()
                .trimEnd('/')
                .removeSuffix("/api")
                .trimEnd('/')
            if (hostBase.isEmpty()) return u

            return if (u.startsWith("/")) {
                "$hostBase$u"
            } else {
                "$hostBase/media/$u"
            }
        }

        /**
         * Filtra los animales dados de alta / disponibles en `/api/adopciones/` y los transforma al modelo UI.
         */
        internal fun mapearAnimalesDisponibles(
            remotos: List<AdopcionAnimalResponse>,
            apiBaseUrl: String = RetrofitClient.BASE_URL
        ): List<AnimalCompania> {
            return remotos
                .filter { it.esDisponible }
                .sortedByDescending { it.id }
                .map { animal ->
                    val nombreLimpio = animal.nombre?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Animal de compañía CBA"
                    val razaLimpia = animal.raza?.trim()?.takeIf {
                        it.isNotEmpty() && !it.equals("Desconocida", ignoreCase = true)
                    } ?: "Mestizo"
                    val descripcionLimpia = animal.descripcion?.trim()?.takeIf { it.isNotEmpty() }
                        ?: DESCRIPCION_DEFAULT_CBA

                    AnimalCompania(
                        idFicha = "#ADOP-${animal.id.coerceAtLeast(0).toString().padStart(4, '0')}",
                        nombre = nombreLimpio,
                        raza = razaLimpia,
                        descripcion = descripcionLimpia,
                        urlImagen = normalizarUrlImagenAnimal(animal.imagen, apiBaseUrl),
                        urlYoutube = null,
                        idAnimal = animal.id,
                        especie = animal.especie?.trim().orEmpty(),
                        sexo = animal.sexo?.trim().orEmpty(),
                        edad = animal.edad?.trim().orEmpty(),
                        esterilizado = animal.esterilizado == true,
                        vacunado = animal.vacunado == true,
                        yaSolicitado = animal.yaSolicitado == true
                    )
                }
        }

        internal fun filtrarAnimales(
            lista: List<AnimalCompania>,
            consulta: String,
            filtro: FiltroAdopcion
        ): List<AnimalCompania> {
            val q = normalizarTexto(consulta)
            return lista.filter { animal ->
                val especieNorm = normalizarTexto(animal.especie)
                val sexoNorm = normalizarTexto(animal.sexo)
                val coincideFiltro = when (filtro) {
                    FiltroAdopcion.TODOS -> true
                    FiltroAdopcion.PERROS -> especieNorm.contains("canin") || especieNorm.contains("perr")
                    FiltroAdopcion.GATOS -> especieNorm.contains("felin") || especieNorm.contains("gat")
                    FiltroAdopcion.MACHO -> sexoNorm == "m" || sexoNorm.startsWith("macho")
                    FiltroAdopcion.HEMBRA -> sexoNorm == "h" || sexoNorm == "f" || sexoNorm.startsWith("hembra")
                }
                if (!coincideFiltro) return@filter false

                if (q.isEmpty()) return@filter true
                normalizarTexto(animal.nombre).contains(q) ||
                    normalizarTexto(animal.raza).contains(q) ||
                    especieNorm.contains(q) ||
                    normalizarTexto(animal.idFicha).contains(q)
            }
        }
    }

    private lateinit var binding: ActivityAdopcionBinding
    private lateinit var adapter: AdopcionHeroAdapter
    private var catalogoCompleto: List<AnimalCompania> = emptyList()
    private var filtroActual: FiltroAdopcion = FiltroAdopcion.TODOS
    private var consultaActual: String = ""
    private var primeraCargaEnCurso = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdopcionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val token = SharedPreferencesManager(this).getAccessToken().trim()
        if (token.isNotEmpty()) {
            RetrofitClient.authToken = token
        }

        BottomNavHelper.aplicarInsetSuperior(binding.layoutHeaderAdopciones)
        BottomNavHelper.setupCiudadano(
            this,
            binding.bottomNavCiudadano,
            BottomNavHelper.CiudadanoTab.ADOPCIONES
        ) {
            binding.recyclerViewAnimales.smoothScrollToPosition(0)
        }

        configurarVistas()
        cargarAdopciones(desdeSwipe = false)
    }

    override fun onResume() {
        super.onResume()
        if (!primeraCargaEnCurso) {
            cargarAdopciones(desdeSwipe = false, silencioso = true)
        }
    }

    private fun configurarVistas() {
        adapter = AdopcionHeroAdapter(
            modoCarrusel = false,
            onVerDetalle = { animalSeleccionado, yaSolicitado ->
                AdopcionSolicitudesHelper.mostrarDetalleAnimal(
                    this,
                    animalSeleccionado,
                    yaSolicitado
                ) {
                    solicitarAdopcionDesdeLista(it)
                }
            },
            onSolicitar = { animalSeleccionado ->
                solicitarAdopcionDesdeLista(animalSeleccionado)
            }
        )

        binding.recyclerViewAnimales.layoutManager = LinearLayoutManager(this)
        binding.recyclerViewAnimales.adapter = adapter

        binding.swipeRefreshAdopciones.setColorSchemeColors(
            ContextCompat.getColor(this, R.color.primary)
        )
        binding.swipeRefreshAdopciones.setOnRefreshListener {
            cargarAdopciones(desdeSwipe = true)
        }

        configurarBusquedaYFiltros()
    }

    private fun configurarBusquedaYFiltros() {
        binding.etBuscarAdopcion.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                consultaActual = s?.toString().orEmpty()
                binding.btnLimpiarBusqueda.visibility =
                    if (consultaActual.isEmpty()) View.GONE else View.VISIBLE
                aplicarFiltrosYMostrar()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.btnLimpiarBusqueda.setOnClickListener {
            binding.etBuscarAdopcion.setText("")
        }

        val mapaChips = mapOf(
            FiltroAdopcion.TODOS to binding.chipFiltroTodos,
            FiltroAdopcion.PERROS to binding.chipFiltroPerros,
            FiltroAdopcion.GATOS to binding.chipFiltroGatos,
            FiltroAdopcion.MACHO to binding.chipFiltroMacho,
            FiltroAdopcion.HEMBRA to binding.chipFiltroHembra
        )

        mapaChips.forEach { (filtro, chipView) ->
            chipView.setOnClickListener {
                if (filtroActual != filtro) {
                    filtroActual = filtro
                    actualizarEstilosChips(mapaChips)
                    aplicarFiltrosYMostrar()
                }
            }
        }
        actualizarEstilosChips(mapaChips)
    }

    private fun actualizarEstilosChips(mapaChips: Map<FiltroAdopcion, TextView>) {
        mapaChips.forEach { (filtro, chip) ->
            val activo = filtro == filtroActual
            chip.setBackgroundResource(
                if (activo) R.drawable.bg_chip_filtro_activo else R.drawable.bg_chip_adopcion_neutral
            )
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (activo) R.color.white else R.color.text_secondary
                )
            )
        }
    }

    private fun aplicarFiltrosYMostrar() {
        val filtrados = filtrarAnimales(catalogoCompleto, consultaActual, filtroActual)
        val solicitados = AdopcionSolicitudesHelper.obtenerIdsSolicitados(this)
        adapter.actualizarLista(filtrados, solicitados)

        if (catalogoCompleto.isNotEmpty()) {
            binding.tvContadorAdopciones.text = filtrados.size.toString()
            binding.tvContadorAdopciones.visibility = View.VISIBLE
        } else {
            binding.tvContadorAdopciones.visibility = View.GONE
        }

        if (filtrados.isEmpty()) {
            binding.tvSinAdopciones.setText(
                if (catalogoCompleto.isEmpty()) {
                    R.string.lbl_no_hay_adopciones_disponibles_por
                } else {
                    R.string.adopcion_ux_sin_coincidencias
                }
            )
            binding.tvSinAdopciones.visibility = View.VISIBLE
        } else {
            binding.tvSinAdopciones.visibility = View.GONE
        }
    }

    private fun cargarAdopciones(desdeSwipe: Boolean = false, silencioso: Boolean = false) {
        if (!desdeSwipe && !silencioso && adapter.itemCount == 0) {
            binding.progressBarAdopciones.visibility = View.VISIBLE
        }
        if (!silencioso) {
            binding.tvSinAdopciones.visibility = View.GONE
        }

        lifecycleScope.launch {
            try {
                val response = RetrofitClient.apiService.obtenerAnimalesAdopcion()
                if (isFinishing || isDestroyed) return@launch

                if (response.isSuccessful) {
                    val animalesRemotos = response.body().orEmpty()
                    catalogoCompleto = mapearAnimalesDisponibles(animalesRemotos)
                    aplicarFiltrosYMostrar()
                } else if (!silencioso) {
                    Log.e("API_ADOPCIONES", "Error HTTP: ${response.code()}")
                    Toast.makeText(
                        this@Adopcion,
                        "Error al cargar adopciones (${response.code()})",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (catalogoCompleto.isEmpty()) {
                        binding.tvSinAdopciones.setText(R.string.lbl_no_hay_adopciones_disponibles_por)
                        binding.tvSinAdopciones.visibility = View.VISIBLE
                    }
                }
            } catch (e: Exception) {
                Log.e("API_ADOPCIONES", "Fallo al conectar", e)
                if (!silencioso) {
                    Toast.makeText(
                        this@Adopcion,
                        "Error de conexión. Revisa tu internet.",
                        Toast.LENGTH_LONG
                    ).show()
                    if (catalogoCompleto.isEmpty()) {
                        binding.tvSinAdopciones.setText(R.string.lbl_no_hay_adopciones_disponibles_por)
                        binding.tvSinAdopciones.visibility = View.VISIBLE
                    }
                }
            } finally {
                primeraCargaEnCurso = false
                if (!isFinishing && !isDestroyed) {
                    binding.progressBarAdopciones.visibility = View.GONE
                    binding.swipeRefreshAdopciones.isRefreshing = false
                }
            }
        }
    }

    private fun solicitarAdopcionDesdeLista(animal: AnimalCompania) {
        if (adapter.estaSolicitado(animal)) return
        adapter.marcarEnviando(animal.idAnimal, true)

        lifecycleScope.launch {
            val resultado = AdopcionSolicitudesHelper.solicitarAdopcionRemota(
                this@Adopcion,
                animal
            )
            if (isFinishing || isDestroyed) return@launch

            when (resultado) {
                is ResultadoSolicitudAdopcion.Exito -> {
                    adapter.marcarSolicitado(animal.idAnimal)
                    AdopcionSolicitudesHelper.mostrarSnackbarConfirmacion(
                        binding.root,
                        getString(R.string.adopcion_ux_snackbar_enviada)
                    )
                }
                is ResultadoSolicitudAdopcion.YaSolicitado -> {
                    adapter.marcarSolicitado(animal.idAnimal)
                    AdopcionSolicitudesHelper.mostrarSnackbarConfirmacion(
                        binding.root,
                        resultado.mensaje
                    )
                }
                is ResultadoSolicitudAdopcion.SesionExpirada -> {
                    adapter.marcarEnviando(animal.idAnimal, false)
                    Toast.makeText(
                        this@Adopcion,
                        R.string.adopcion_ux_error_sesion,
                        Toast.LENGTH_LONG
                    ).show()
                }
                is ResultadoSolicitudAdopcion.Error -> {
                    adapter.marcarEnviando(animal.idAnimal, false)
                    Toast.makeText(
                        this@Adopcion,
                        resultado.mensaje,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}

