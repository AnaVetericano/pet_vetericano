package com.example.petvetericano

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.petvetericano.databinding.ActivityAdopcionBinding
import com.example.petvetericano.models.AdopcionAnimalResponse
import com.example.petvetericano.network.RetrofitClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
        private const val SEDE_DEFAULT_CBA = "Popayán - CBA"
        private val VALORES_VACUNA_VACIOS = setOf(
            "", "no", "ninguna", "ninguno", "n/a", "na", "sin vacunas", "sin registro", "-"
        )
        private val TOKENS_ESTERILIZADO = listOf(
            "esteril", "castrad", "ovariohisterect", "orquiect"
        )
        private val TOKENS_ESPECIE_PERRO = listOf(
            "perr", "canin", "beagle", "labrador", "pitbull", "pastor", "golden", "husky",
            "poodle", "chihuahua", "schnauzer", "bulldog", "rottweiler", "boxer", "pug",
            "cocker", "yorkshire", "shih", "pinscher", "pincher", "dalmata", "terrier", "salchicha"
        )
        private val TOKENS_ESPECIE_GATO = listOf(
            "gat", "felin", "siames", "persa", "angora", "bengal", "carey",
            "calico", "atigrad", "sphynx", "esfinge", "michi"
        )
        private val PATRON_EDAD = Regex("\\b(\\d{1,2})\\s*(anos?|mes(?:es)?)\\b")
        private val PATRON_SEXO_MACHO = Regex("\\b(macho|masculino)\\b")
        private val PATRON_SEXO_HEMBRA = Regex("\\b(hembra|femenino)\\b")

        private fun normalizarTexto(texto: String): String {
            val sinAcentos = Normalizer.normalize(texto.trim(), Normalizer.Form.NFD)
                .replace("\\p{Mn}+".toRegex(), "")
            return sinAcentos.lowercase()
        }

        private fun tieneVacunasRegistradas(raw: String?): Boolean {
            val norm = normalizarTexto(raw.orEmpty())
            return norm !in VALORES_VACUNA_VACIOS
        }

        private fun indicaEsterilizado(raw: String?): Boolean {
            val norm = normalizarTexto(raw.orEmpty())
            if (norm.isEmpty()) return false
            return TOKENS_ESTERILIZADO.any { norm.contains(it) }
        }

        private fun extraerEdadDesdeTexto(texto: String): String {
            val match = PATRON_EDAD.find(normalizarTexto(texto)) ?: return ""
            val cantidad = match.groupValues[1].toIntOrNull() ?: return ""
            val unidad = match.groupValues[2]
            return if (unidad.startsWith("mes")) {
                if (cantidad == 1) "1 mes" else "$cantidad meses"
            } else {
                if (cantidad == 1) "1 año" else "$cantidad años"
            }
        }

        private fun inferirEspecieDesdeTexto(raza: String, descripcion: String): String {
            val fuente = normalizarTexto("$raza $descripcion")
            if (TOKENS_ESPECIE_PERRO.any { fuente.contains(it) }) return "Canino"
            if (TOKENS_ESPECIE_GATO.any { fuente.contains(it) }) return "Felino"
            return ""
        }

        private fun inferirSexoDesdeTexto(descripcion: String): String {
            val fuente = normalizarTexto(descripcion)
            if (PATRON_SEXO_MACHO.containsMatchIn(fuente)) return "Macho"
            if (PATRON_SEXO_HEMBRA.containsMatchIn(fuente)) return "Hembra"
            return ""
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
                    val hc = animal.historiaClinica
                    val ev = animal.evaluacionMedica
                    val nombreLimpio = animal.nombre?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Animal de compañía CBA"
                    val razaLimpia = animal.raza?.trim()?.takeIf {
                        it.isNotEmpty() && !it.equals("Desconocida", ignoreCase = true)
                    } ?: "Mestizo"
                    val descripcionLimpia = animal.descripcion?.trim()?.takeIf { it.isNotEmpty() }
                        ?: DESCRIPCION_DEFAULT_CBA

                    val especieResuelta = sequenceOf(animal.especie, hc?.especie, ev?.especie)
                        .mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                        .firstOrNull()
                        ?: inferirEspecieDesdeTexto(razaLimpia, descripcionLimpia)

                    val sexoResuelto = sequenceOf(animal.sexo, hc?.sexo, ev?.sexo)
                        .mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                        .firstOrNull()
                        ?: inferirSexoDesdeTexto(descripcionLimpia)

                    val edadResuelta = sequenceOf(animal.edad, hc?.edad, ev?.edad)
                        .mapNotNull { it?.trim()?.takeIf { v -> v.isNotEmpty() } }
                        .firstOrNull()
                        ?: extraerEdadDesdeTexto(descripcionLimpia)

                    val vacunadoResuelto = animal.vacunado == true ||
                        hc?.vacunado == true ||
                        ev?.vacunado == true ||
                        tieneVacunasRegistradas(animal.vacunas) ||
                        tieneVacunasRegistradas(hc?.vacunas) ||
                        tieneVacunasRegistradas(ev?.vacunas) ||
                        normalizarTexto(descripcionLimpia).contains("vacunad")

                    val esterilizadoResuelto = animal.esterilizado == true ||
                        hc?.esterilizado == true ||
                        ev?.esterilizado == true ||
                        indicaEsterilizado(animal.estadoReproductivo) ||
                        indicaEsterilizado(hc?.estadoReproductivo) ||
                        indicaEsterilizado(ev?.estadoReproductivo) ||
                        indicaEsterilizado(descripcionLimpia)

                    val sedeResuelta = animal.sede?.trim()?.takeIf { it.isNotEmpty() }
                        ?: SEDE_DEFAULT_CBA

                    val imagenPrincipal = normalizarUrlImagenAnimal(animal.imagen, apiBaseUrl)
                    val imagenesNormalizadas = animal.imagenes.orEmpty()
                        .mapNotNull { url ->
                            normalizarUrlImagenAnimal(url, apiBaseUrl)
                                ?.takeIf { it.isNotBlank() }
                        }
                        .distinct()
                        .take(2)
                        .ifEmpty { listOfNotNull(imagenPrincipal) }

                    AnimalCompania(
                        idFicha = "#ADOP-${animal.id.coerceAtLeast(0).toString().padStart(4, '0')}",
                        nombre = nombreLimpio,
                        raza = razaLimpia,
                        descripcion = descripcionLimpia,
                        urlImagen = imagenPrincipal ?: imagenesNormalizadas.firstOrNull(),
                        imagenes = imagenesNormalizadas,
                        urlYoutube = null,
                        idAnimal = animal.id,
                        especie = especieResuelta,
                        sexo = sexoResuelto,
                        edad = edadResuelta,
                        esterilizado = esterilizadoResuelto,
                        vacunado = vacunadoResuelto,
                        yaSolicitado = animal.yaSolicitado == true,
                        sede = sedeResuelta
                    )
                }
        }

        internal fun filtrarAnimales(
            lista: List<AnimalCompania>,
            consulta: String,
            filtro: FiltroAdopcion = FiltroAdopcion.TODOS
        ): List<AnimalCompania> {
            val q = normalizarTexto(consulta)
            return lista.filter { animal ->
                val especieNorm = normalizarTexto(animal.especie)
                val sexoNorm = normalizarTexto(animal.sexo)
                val coincideFiltro = when (filtro) {
                    FiltroAdopcion.TODOS -> true
                    FiltroAdopcion.PERROS -> especieNorm.contains("perr") || especieNorm.contains("canin")
                    FiltroAdopcion.GATOS -> especieNorm.contains("gat") || especieNorm.contains("felin")
                    FiltroAdopcion.MACHO -> sexoNorm == "m" || sexoNorm.contains("macho") || sexoNorm.contains("masculino")
                    FiltroAdopcion.HEMBRA -> sexoNorm == "h" || sexoNorm == "f" || sexoNorm.contains("hembra") || sexoNorm.contains("femenino")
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
    private var idsSolicitudesPendientes: Set<Int> = emptySet()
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

        binding.btnMisSolicitudes.setOnClickListener {
            startActivity(Intent(this, MisSolicitudesAdopcionActivity::class.java))
        }

        configurarBuscador()
    }

    private fun configurarBuscador() {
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
    }

    private fun aplicarFiltrosYMostrar() {
        val filtrados = filtrarAnimales(catalogoCompleto, consultaActual)
        adapter.actualizarLista(filtrados, idsSolicitudesPendientes)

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
                val (response, pendientes) = coroutineScope {
                    val adopcionesDeferred = async {
                        RetrofitClient.apiService.obtenerAnimalesAdopcion()
                    }
                    val pendientesDeferred = async {
                        AdopcionSolicitudesHelper.obtenerIdsSolicitudesPendientes(this@Adopcion)
                    }
                    Pair(adopcionesDeferred.await(), pendientesDeferred.await())
                }
                if (isFinishing || isDestroyed) return@launch

                idsSolicitudesPendientes = pendientes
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
        AdopcionSolicitudesHelper.iniciarSolicitud(this, animal) {
            cargarAdopciones(desdeSwipe = false, silencioso = true)
        }
    }
}

