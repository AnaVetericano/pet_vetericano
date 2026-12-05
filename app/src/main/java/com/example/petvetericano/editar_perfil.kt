package com.example.petvetericano

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.example.petvetericano.auth.AuthValidators
import com.example.petvetericano.databinding.ActivityEditarPerfilBinding
import com.example.petvetericano.facial.FacialProfileHelper
import com.example.petvetericano.facial.ReconocimientoFacialActivity
import com.example.petvetericano.models.ActualizarPerfilRequest
import com.example.petvetericano.network.RetrofitClient
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class editar_perfil : AppCompatActivity() {

    companion object {
        const val MIN_LENGTH_NOMBRE = 2
        const val MAX_LENGTH_NOMBRE = 50
        const val MIN_LENGTH_APELLIDO = 2
        const val MAX_LENGTH_APELLIDO = 50
        const val MAX_LENGTH_TELEFONO = 10
        const val MAX_LENGTH_IDENTIFICACION = 20
        const val MAX_LENGTH_EMAIL = 100

        private val REGEX_LETRAS_ESPACIOS = Regex("^[a-zA-ZáéíóúÁÉÍÓÚñÑüÜ\\s]+$")
    }

    private lateinit var binding: ActivityEditarPerfilBinding
    private lateinit var prefs: SharedPreferencesManager

    // Estado original para dirty-check + foto pendiente de guardar.
    private var nombreOriginal = ""
    private var apellidoOriginal = ""
    private var telefonoOriginal = ""
    private var identificacionOriginal = ""
    private var fotoOriginal = ""
    private var cargandoInicial = true
    private var fotoPendienteUri: Uri? = null
    private var fotoEliminada = false
    private var guardando = false

    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { previsualizarFotoSeleccionada(it) }
    }

    private val enrolarFacialLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            actualizarEstadoFacialUi()
            if (result.resultCode == RESULT_OK) {
                val msg = result.data?.getStringExtra(ReconocimientoFacialActivity.EXTRA_RESULTADO_MENSAJE)
                    ?: getString(R.string.facial_enrolado_ok)
                Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityEditarPerfilBinding.inflate(layoutInflater)
        setContentView(binding.root)

        BottomNavHelper.aplicarInsetSuperior(binding.toolbarPerfil)

        prefs = SharedPreferencesManager(this)

        configurarFiltrosDeCampos()
        setupDarkMode()
        setupReconocimientoFacial()
        cargarDatosPerfil()
        sincronizarConApi()
        setupMenuListeners()

        BottomNavHelper.setupCiudadano(
            activity = this,
            binding = binding.bottomNavCiudadano,
            activeTab = BottomNavHelper.CiudadanoTab.PERFIL,
            onBeforeNavigate = { proceed ->
                if (hayCambiosSinGuardar() && !guardando) {
                    mostrarConfirmacionDescartar(
                        onDescartar = {
                            descartarCambios()
                            proceed()
                        }
                    )
                } else {
                    proceed()
                }
            },
            onReselectCurrent = {
                binding.scrollPerfil.smoothScrollTo(0, 0)
            }
        )
    }

    override fun onResume() {
        super.onResume()
        actualizarEstadoFacialUi()
        if (!hayCambiosSinGuardar() && !guardando) {
            cargarDatosPerfil()
            sincronizarConApi()
        }
    }

    private fun setupReconocimientoFacial() {
        actualizarEstadoFacialUi()
        binding.cardReconocimientoFacial.setOnClickListener {
            FacialProfileHelper.manejarClickConfiguracionFacial(
                activity = this,
                enrolarLauncher = enrolarFacialLauncher,
                onEstadoActualizado = { mensaje ->
                    actualizarEstadoFacialUi()
                    if (!mensaje.isNullOrBlank()) {
                        Snackbar.make(binding.root, mensaje, Snackbar.LENGTH_LONG).show()
                    }
                }
            )
        }
    }

    private fun actualizarEstadoFacialUi() {
        binding.tvEstadoFacial.text = FacialProfileHelper.textoEstadoPerfil(this, prefs.getUserId())
    }

    /**
     * Configura filtros estrictos de longitud y tipo de carácter para todos los campos.
     * Nombre y Apellido comparten exactamente la misma lógica y límite (50 caracteres).
     */
    private fun configurarFiltrosDeCampos() {
        val filtroSoloLetras = InputFilter { source, start, end, _, _, _ ->
            val sb = StringBuilder()
            for (i in start until end) {
                val c = source[i]
                if (c.isLetter() || c == ' ') {
                    sb.append(c)
                }
            }
            if (sb.length == end - start) null else sb.toString()
        }

        val filtroSoloDigitos = InputFilter { source, start, end, _, _, _ ->
            val sb = StringBuilder()
            for (i in start until end) {
                val c = source[i]
                if (c.isDigit()) {
                    sb.append(c)
                }
            }
            if (sb.length == end - start) null else sb.toString()
        }

        binding.etName.filters = arrayOf(filtroSoloLetras, InputFilter.LengthFilter(MAX_LENGTH_NOMBRE))
        binding.etLastName.filters = arrayOf(filtroSoloLetras, InputFilter.LengthFilter(MAX_LENGTH_APELLIDO))
        binding.etPhone.filters = arrayOf(filtroSoloDigitos, InputFilter.LengthFilter(MAX_LENGTH_TELEFONO))
        binding.etIdentificacion.filters = arrayOf(filtroSoloDigitos, InputFilter.LengthFilter(MAX_LENGTH_IDENTIFICACION))
        binding.etEmail.filters = arrayOf(InputFilter.LengthFilter(MAX_LENGTH_EMAIL))

        binding.tilEmail.isEnabled = false
        binding.etEmail.isEnabled = false
        binding.etEmail.isFocusable = false
        binding.etEmail.isClickable = false
        binding.etEmail.isCursorVisible = false
    }

    private fun normalizarTextoPersona(valor: String, maxLength: Int): String {
        return valor.trim().replace("\\s+".toRegex(), " ").take(maxLength)
    }

    private fun normalizarTelefono(valor: String): String {
        val soloDigitos = valor.filter { it.isDigit() }
        val sinIndicativo = if (soloDigitos.length > MAX_LENGTH_TELEFONO && soloDigitos.startsWith("57")) {
            soloDigitos.removePrefix("57")
        } else {
            soloDigitos
        }
        return sinIndicativo.take(MAX_LENGTH_TELEFONO)
    }

    private fun normalizarIdentificacion(valor: String): String {
        return valor.filter { it.isDigit() }.take(MAX_LENGTH_IDENTIFICACION)
    }

    private fun cargarDatosPerfil() {
        var nombre = normalizarTextoPersona(prefs.getUserName(), MAX_LENGTH_NOMBRE)
        var apellido = normalizarTextoPersona(prefs.getUserLastName(), MAX_LENGTH_APELLIDO)
        val email = prefs.getUserEmail().trim().take(MAX_LENGTH_EMAIL)
        val telefono = normalizarTelefono(prefs.getUserPhone())
        val identificacion = normalizarIdentificacion(prefs.getUserIdentification())
        val rutaFoto = prefs.getProfileImagePath().trim()

        if (apellido.isEmpty() && nombre.contains(" ")) {
            val partes = nombre.split("\\s+".toRegex(), limit = 2)
            nombre = normalizarTextoPersona(partes[0], MAX_LENGTH_NOMBRE)
            apellido = normalizarTextoPersona(partes.getOrElse(1) { "" }, MAX_LENGTH_APELLIDO)
            if (nombre.isNotEmpty()) {
                prefs.saveUserData(nombre, email, telefono)
            }
            if (apellido.isNotEmpty()) {
                prefs.saveUserLastName(apellido)
            }
        } else if (apellido.isNotEmpty() && nombre.endsWith(apellido, ignoreCase = true) && nombre.length > apellido.length) {
            nombre = normalizarTextoPersona(nombre.substring(0, nombre.length - apellido.length), MAX_LENGTH_NOMBRE)
            if (nombre.isNotEmpty()) {
                prefs.saveUserData(nombre, email, telefono)
            }
        }

        cargandoInicial = true
        binding.etName.setText(nombre)
        binding.etLastName.setText(apellido)
        binding.etPhone.setText(telefono)
        binding.etIdentificacion.setText(identificacion)
        if (email.isNotEmpty()) {
            binding.etEmail.setText(email)
        }

        nombreOriginal = nombre
        apellidoOriginal = apellido
        telefonoOriginal = telefono
        identificacionOriginal = identificacion
        fotoOriginal = rutaFoto

        binding.tilName.error = null
        binding.tilLastName.error = null
        binding.tilPhone.error = null
        binding.tilIdentificacion.error = null
        cargandoInicial = false
        actualizarEstadoBotones()

        // Mostrar foto previsualizada si hay una pendiente; si fue eliminada, mostrar la por defecto; de lo contrario la guardada
        val uriPendiente = fotoPendienteUri
        if (uriPendiente != null) {
            ProfilePhotoHelper.previsualizarUri(this, binding.ivProfile, uriPendiente)
        } else if (fotoEliminada) {
            ProfilePhotoHelper.cargarFotoPerfil(this, binding.ivProfile, "")
        } else {
            ProfilePhotoHelper.cargarFotoPerfil(this, binding.ivProfile, fotoOriginal)
        }

        actualizarEncabezadoUsuario(nombre, apellido, email)
    }

    private fun actualizarEncabezadoUsuario(nombre: String, apellido: String, email: String) {
        val nombreCompleto = if (apellido.isNotEmpty() && !nombre.contains(apellido, ignoreCase = true)) {
            "$nombre $apellido"
        } else {
            nombre
        }
        binding.tvProfileUserName.text = nombreCompleto.ifEmpty { "Mi cuenta" }
        if (email.isNotEmpty()) {
            binding.tvProfileUserEmail.text = email
            binding.tvProfileUserEmail.visibility = View.VISIBLE
        } else {
            binding.tvProfileUserEmail.visibility = View.GONE
        }
    }

    private fun sincronizarConApi() {
        val token = prefs.getAccessToken().ifEmpty { RetrofitClient.authToken ?: "" }
        if (token.isEmpty()) return

        RetrofitClient.authToken = token
        lifecycleScope.launch {
            try {
                val respuesta = RetrofitClient.apiService.obtenerPerfil()
                if (respuesta.isSuccessful) {
                    val perfil = respuesta.body() ?: return@launch
                    val teniaCambios = hayCambiosSinGuardar()

                    val remotoNombre = normalizarTextoPersona(perfil.nombre ?: "", MAX_LENGTH_NOMBRE)
                    val remotoApellido = normalizarTextoPersona(perfil.apellido ?: "", MAX_LENGTH_APELLIDO)
                    val remotoEmail = (perfil.email ?: "").trim().take(MAX_LENGTH_EMAIL)
                    val remotoTelefono = normalizarTelefono(perfil.telefono ?: "")
                    val remotaIdentificacion = normalizarIdentificacion(perfil.identificacion ?: "")
                    val remotaFoto = perfil.fotoPerfil?.trim() ?: ""

                    if (remotoNombre.isNotEmpty()) {
                        prefs.saveUserData(
                            remotoNombre,
                            remotoEmail.ifEmpty { prefs.getUserEmail() },
                            remotoTelefono.ifEmpty { prefs.getUserPhone() }
                        )
                    }
                    if (remotoApellido.isNotEmpty()) {
                        prefs.saveUserLastName(remotoApellido)
                    }
                    if (remotaIdentificacion.isNotEmpty()) {
                        prefs.saveUserIdentification(remotaIdentificacion)
                    }
                    prefs.saveProfileImagePath(remotaFoto)
                    fotoOriginal = remotaFoto

                    if (!teniaCambios && !guardando) {
                        cargarDatosPerfil()
                    }
                }
            } catch (e: Exception) {
                Log.d("EditarPerfil", "No se pudo sincronizar perfil remoto: ${e.message}")
            }
        }
    }

    private fun tieneFotoVisible(): Boolean {
        return fotoPendienteUri != null || (!fotoEliminada && fotoOriginal.isNotEmpty())
    }

    private fun previsualizarFotoSeleccionada(uri: Uri) {
        fotoPendienteUri = uri
        fotoEliminada = false
        ProfilePhotoHelper.previsualizarUri(this, binding.ivProfile, uri)
        actualizarEstadoBotones()
        Snackbar.make(
            binding.root,
            "Vista previa lista. Presiona \"Guardar Cambios\" para confirmar.",
            Snackbar.LENGTH_SHORT
        ).show()
    }

    private fun eliminarFoto() {
        fotoPendienteUri = null
        fotoEliminada = true
        ProfilePhotoHelper.cargarFotoPerfil(this, binding.ivProfile, "")
        actualizarEstadoBotones()
        Snackbar.make(
            binding.root,
            "Foto eliminada. Se mostrará la imagen por defecto.",
            Snackbar.LENGTH_SHORT
        ).show()
    }

    private fun hayCambiosSinGuardar(): Boolean {
        if (cargandoInicial) return false
        val actualNombre = normalizarTextoPersona(binding.etName.text?.toString() ?: "", MAX_LENGTH_NOMBRE)
        val actualApellido = normalizarTextoPersona(binding.etLastName.text?.toString() ?: "", MAX_LENGTH_APELLIDO)
        val actualTelefono = normalizarTelefono(binding.etPhone.text?.toString() ?: "")
        val actualIdentificacion = normalizarIdentificacion(binding.etIdentificacion.text?.toString() ?: "")
        val cambioFoto = fotoPendienteUri != null || (fotoEliminada && fotoOriginal.isNotEmpty())
        return actualNombre != nombreOriginal ||
                actualApellido != apellidoOriginal ||
                actualTelefono != telefonoOriginal ||
                actualIdentificacion != identificacionOriginal ||
                cambioFoto
    }

    private fun actualizarEstadoBotones() {
        if (guardando) {
            binding.btnGuardarPerfil.isEnabled = false
            binding.btnGuardarPerfil.text = "Guardando…"
            binding.btnDescartarPerfil.visibility = View.GONE
            binding.bannerCambiosPendientes.visibility = View.GONE
            return
        }
        val hayCambios = hayCambiosSinGuardar()
        binding.btnGuardarPerfil.isEnabled = hayCambios
        binding.btnGuardarPerfil.text = "Guardar Cambios"
        binding.btnDescartarPerfil.visibility = if (hayCambios) View.VISIBLE else View.GONE
        binding.bannerCambiosPendientes.visibility = if (!guardando && hayCambios) View.VISIBLE else View.GONE
    }

    private fun descartarCambios() {
        cargandoInicial = true
        binding.etName.setText(nombreOriginal)
        binding.etLastName.setText(apellidoOriginal)
        binding.etPhone.setText(telefonoOriginal)
        binding.etIdentificacion.setText(identificacionOriginal)
        binding.tilName.error = null
        binding.tilLastName.error = null
        binding.tilPhone.error = null
        binding.tilIdentificacion.error = null
        fotoPendienteUri = null
        fotoEliminada = false
        ProfilePhotoHelper.cargarFotoPerfil(this, binding.ivProfile, fotoOriginal)
        cargandoInicial = false
        actualizarEstadoBotones()
        Snackbar.make(binding.root, "Cambios descartados", Snackbar.LENGTH_SHORT).show()
    }

    private fun mostrarConfirmacionDescartar(onDescartar: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Descartar cambios?")
            .setMessage("Tienes cambios sin guardar. Se perderán si sales.")
            .setNegativeButton("Seguir editando") { dialog, _ -> dialog.dismiss() }
            .setPositiveButton("Descartar") { dialog, _ ->
                dialog.dismiss()
                if (onDescartar != null) onDescartar() else descartarCambios()
            }
            .show()
    }

    private fun mostrarConfirmacionGuardar() {
        val nuevoNombre = normalizarTextoPersona(binding.etName.text?.toString() ?: "", MAX_LENGTH_NOMBRE)
        val nuevoApellido = normalizarTextoPersona(binding.etLastName.text?.toString() ?: "", MAX_LENGTH_APELLIDO)
        val nuevoTelefono = normalizarTelefono(binding.etPhone.text?.toString() ?: "")
        val nuevaIdentificacion = normalizarIdentificacion(binding.etIdentificacion.text?.toString() ?: "")

        if (!validarCampos(nuevoNombre, nuevoApellido, nuevoTelefono, nuevaIdentificacion)) return
        if (!hayCambiosSinGuardar()) return

        val cambios = mutableListOf<CambioPerfilItem>()
        if (nuevoNombre != nombreOriginal) {
            cambios.add(CambioPerfilItem("Nombre", nombreOriginal, nuevoNombre))
        }
        if (nuevoApellido != apellidoOriginal) {
            cambios.add(CambioPerfilItem("Apellido", apellidoOriginal, nuevoApellido))
        }
        if (nuevoTelefono != telefonoOriginal) {
            cambios.add(CambioPerfilItem("Teléfono", telefonoOriginal, nuevoTelefono))
        }
        if (nuevaIdentificacion != identificacionOriginal) {
            cambios.add(CambioPerfilItem(getString(R.string.perfil_campo_cedula), identificacionOriginal, nuevaIdentificacion))
        }
        if (fotoPendienteUri != null) {
            val estadoFotoAnterior = if (fotoOriginal.isNotEmpty()) "Foto actual" else "Sin foto"
            cambios.add(CambioPerfilItem("Foto de perfil", estadoFotoAnterior, "Nueva imagen seleccionada"))
        } else if (fotoEliminada && fotoOriginal.isNotEmpty()) {
            cambios.add(CambioPerfilItem("Foto de perfil", "Foto actual", "Eliminar (usar imagen por defecto)"))
        }

        ProfilePhotoHelper.mostrarDialogoGuardarCambiosMD3(
            activity = this,
            cambios = cambios,
            onConfirmarGuardar = {
                ejecutarGuardado(nuevoNombre, nuevoApellido, nuevoTelefono, nuevaIdentificacion)
            }
        )
    }

    /**
     * Valida Nombre y Apellido aplicando exactamente la misma lógica de negocio a ambos.
     */
    private fun validarCampoNombreOApellido(
        valor: String,
        til: TextInputLayout,
        etiqueta: String,
        minLength: Int,
        maxLength: Int
    ): Boolean {
        return when {
            valor.isEmpty() -> {
                til.error = "Ingresa tu $etiqueta"
                false
            }
            valor.length < minLength -> {
                til.error = "El $etiqueta debe tener al menos $minLength caracteres"
                false
            }
            valor.length > maxLength -> {
                til.error = "El $etiqueta no puede superar los $maxLength caracteres"
                false
            }
            !REGEX_LETRAS_ESPACIOS.matches(valor) -> {
                til.error = "El $etiqueta solo debe contener letras y espacios"
                false
            }
            else -> {
                til.error = null
                true
            }
        }
    }

    private fun validarCampos(
        nuevoNombre: String,
        nuevoApellido: String,
        nuevoTelefono: String,
        nuevaIdentificacion: String
    ): Boolean {
        val nombreValido = validarCampoNombreOApellido(
            valor = nuevoNombre,
            til = binding.tilName,
            etiqueta = "nombre",
            minLength = MIN_LENGTH_NOMBRE,
            maxLength = MAX_LENGTH_NOMBRE
        )

        val apellidoValido = validarCampoNombreOApellido(
            valor = nuevoApellido,
            til = binding.tilLastName,
            etiqueta = "apellido",
            minLength = MIN_LENGTH_APELLIDO,
            maxLength = MAX_LENGTH_APELLIDO
        )

        val telefonoValido = when {
            nuevoTelefono.isEmpty() -> {
                binding.tilPhone.error = "Ingresa tu número de teléfono"
                false
            }
            nuevoTelefono.length != MAX_LENGTH_TELEFONO || !nuevoTelefono.all { it.isDigit() } -> {
                binding.tilPhone.error = "El teléfono debe tener exactamente $MAX_LENGTH_TELEFONO dígitos"
                false
            }
            else -> {
                binding.tilPhone.error = null
                true
            }
        }

        val identificacionValida = if (!AuthValidators.esIdentificacionValida(nuevaIdentificacion)) {
            binding.tilIdentificacion.error = getString(R.string.perfil_error_cedula_invalida)
            false
        } else {
            binding.tilIdentificacion.error = null
            true
        }

        return nombreValido && apellidoValido && telefonoValido && identificacionValida
    }

    private fun guardarCambiosYVolver() {
        mostrarConfirmacionGuardar()
    }

    private fun ejecutarGuardado(
        nuevoNombre: String,
        nuevoApellido: String,
        nuevoTelefono: String,
        nuevaIdentificacion: String
    ) {
        guardando = true
        actualizarEstadoBotones()

        lifecycleScope.launch {
            try {
                val token = prefs.getAccessToken()
                if (token.isNotEmpty()) {
                    RetrofitClient.authToken = token
                }

                val uriParaSubir = fotoPendienteUri
                val fotoBase64 = if (uriParaSubir != null) {
                    withContext(Dispatchers.IO) {
                        ProfilePhotoHelper.uriABase64DataUri(this@editar_perfil, uriParaSubir)
                    }
                } else {
                    null
                }

                if (uriParaSubir != null && fotoBase64 == null) {
                    guardando = false
                    actualizarEstadoBotones()
                    Snackbar.make(binding.root, "No se pudo procesar la imagen seleccionada", Snackbar.LENGTH_LONG).show()
                    return@launch
                }

                val fotoParaEnviar = when {
                    uriParaSubir != null -> fotoBase64
                    fotoEliminada -> ""
                    else -> fotoOriginal.takeIf { it.isNotEmpty() }
                }

                val request = ActualizarPerfilRequest(
                    nombre = nuevoNombre,
                    apellido = nuevoApellido,
                    email = prefs.getUserEmail().take(MAX_LENGTH_EMAIL),
                    telefono = nuevoTelefono,
                    identificacion = nuevaIdentificacion,
                    fotoPerfil = fotoParaEnviar
                )

                val respuesta = RetrofitClient.apiService.actualizarPerfil(request)

                if (respuesta.isSuccessful) {
                    val body = respuesta.body()
                    val nombreGuardado = normalizarTextoPersona(
                        body?.nombre?.takeIf { it.isNotBlank() } ?: nuevoNombre,
                        MAX_LENGTH_NOMBRE
                    )
                    val apellidoGuardado = normalizarTextoPersona(
                        body?.apellido?.takeIf { it.isNotBlank() } ?: nuevoApellido,
                        MAX_LENGTH_APELLIDO
                    )
                    val telefonoGuardado = normalizarTelefono(
                        body?.telefono?.takeIf { it.isNotBlank() } ?: nuevoTelefono
                    )
                    val identificacionGuardada = normalizarIdentificacion(
                        body?.identificacion?.takeIf { it.isNotBlank() } ?: nuevaIdentificacion
                    )

                    prefs.saveUserData(nombreGuardado, prefs.getUserEmail(), telefonoGuardado)
                    prefs.saveUserLastName(apellidoGuardado)
                    prefs.saveUserIdentification(identificacionGuardada)

                    if (fotoEliminada) {
                        prefs.saveProfileImagePath("")
                        fotoOriginal = ""
                    } else if (uriParaSubir != null || !body?.fotoPerfil.isNullOrEmpty()) {
                        val nuevaFotoRemota = body?.fotoPerfil?.trim()?.takeIf { it.isNotEmpty() }
                            ?: fotoBase64
                            ?: fotoOriginal
                        prefs.saveProfileImagePath(nuevaFotoRemota)
                        fotoOriginal = nuevaFotoRemota
                    }

                    nombreOriginal = nombreGuardado
                    apellidoOriginal = apellidoGuardado
                    telefonoOriginal = telefonoGuardado
                    identificacionOriginal = identificacionGuardada
                    fotoPendienteUri = null
                    fotoEliminada = false
                    guardando = false
                    actualizarEstadoBotones()
                    actualizarEncabezadoUsuario(
                        nombreGuardado,
                        apellidoGuardado,
                        prefs.getUserEmail().trim().take(MAX_LENGTH_EMAIL)
                    )
                    ProfilePhotoHelper.cargarFotoPerfil(this@editar_perfil, binding.ivProfile, fotoOriginal)
                    Snackbar.make(binding.root, "Perfil actualizado", Snackbar.LENGTH_SHORT).show()
                    binding.root.postDelayed({ irAMenuInicial() }, 900)
                } else {
                    Log.e("API_ERROR", "Error HTTP: ${respuesta.code()}")
                    val errorBody = try {
                        respuesta.errorBody()?.string()
                    } catch (_: Exception) {
                        null
                    }
                    val errorParsed = AuthValidators.parsearErrorRegistroHttp(respuesta.code(), errorBody)
                    val msgCedula = errorParsed.errorDocumento ?: errorParsed.mensajeGeneral.takeIf { msg ->
                        val lower = msg.lowercase()
                        lower.contains("cédula") ||
                            lower.contains("cedula") ||
                            lower.contains("identificacion") ||
                            lower.contains("identificación") ||
                            lower.contains("documento")
                    }
                    guardando = false
                    actualizarEstadoBotones()
                    if (!msgCedula.isNullOrBlank()) {
                        binding.tilIdentificacion.error = msgCedula
                        binding.etIdentificacion.requestFocus()
                        Snackbar.make(binding.root, msgCedula, Snackbar.LENGTH_LONG).show()
                    } else {
                        Snackbar.make(binding.root, getString(R.string.perfil_error_guardar), Snackbar.LENGTH_LONG)
                            .setAction(getString(R.string.perfil_btn_reintentar)) { mostrarConfirmacionGuardar() }
                            .show()
                    }
                }

            } catch (e: Exception) {
                Log.e("API_ERROR", "Error de red: ${e.message}")
                guardando = false
                actualizarEstadoBotones()
                Snackbar.make(binding.root, "Sin conexión. No se guardó", Snackbar.LENGTH_LONG)
                    .setAction("Reintentar") { mostrarConfirmacionGuardar() }
                    .show()
            }
        }
    }

    private fun irAMenuInicial() {
        val intent = Intent(this, bienvenida::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        startActivity(intent)
        finish()
    }

    private fun setupDarkMode() {
        val sharedPreferences = getSharedPreferences("ThemePrefs", MODE_PRIVATE)
        val isDarkMode = sharedPreferences.getBoolean("isDarkMode", false)

        binding.switchDarkMode.isChecked = isDarkMode

        binding.switchDarkMode.setOnCheckedChangeListener { _, isChecked ->
            sharedPreferences.edit().putBoolean("isDarkMode", isChecked).apply()

            if (isChecked) {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            } else {
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
            }
        }
    }

    private fun setupMenuListeners() {
        binding.btnCamera.setOnClickListener {
            ProfilePhotoHelper.mostrarMenuOpcionesFoto(
                context = this,
                anchorView = binding.btnCamera,
                tieneFoto = tieneFotoVisible(),
                onCambiarFoto = { pickImageLauncher.launch("image/*") },
                onEliminarFoto = { eliminarFoto() }
            )
        }

        binding.ivProfile.setOnClickListener {
            binding.btnCamera.performClick()
        }

        binding.etName.doOnTextChanged { _, _, _, _ ->
            binding.tilName.error = null
            if (!cargandoInicial) actualizarEstadoBotones()
        }
        binding.etLastName.doOnTextChanged { _, _, _, _ ->
            binding.tilLastName.error = null
            if (!cargandoInicial) actualizarEstadoBotones()
        }
        binding.etPhone.doOnTextChanged { _, _, _, _ ->
            binding.tilPhone.error = null
            if (!cargandoInicial) actualizarEstadoBotones()
        }
        binding.etIdentificacion.doOnTextChanged { _, _, _, _ ->
            binding.tilIdentificacion.error = null
            if (!cargandoInicial) actualizarEstadoBotones()
        }

        binding.etIdentificacion.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                guardarCambiosYVolver()
                true
            } else false
        }

        binding.btnGuardarPerfil.setOnClickListener {
            guardarCambiosYVolver()
        }

        binding.btnDescartarPerfil.setOnClickListener {
            mostrarConfirmacionDescartar()
        }

        binding.btnLogout.setOnClickListener {
            if (hayCambiosSinGuardar()) {
                mostrarConfirmacionDescartar(
                    onDescartar = { mostrarConfirmacionCerrarSesion() }
                )
            } else {
                mostrarConfirmacionCerrarSesion()
            }
        }
    }

    private fun mostrarConfirmacionCerrarSesion() {
        ProfilePhotoHelper.mostrarDialogoCerrarSesionMD3(
            activity = this,
            emailUsuario = prefs.getUserEmail(),
            esVeterinario = false,
            onConfirmarCerrarSesion = { cerrarSesion() }
        )
    }

    private fun cerrarSesion() {
        lifecycleScope.launch {
            GoogleAuthHelper.cerrarSesionGoogle(this@editar_perfil)
            prefs.clearSession()
            RetrofitClient.authToken = null

            val intent = Intent(this@editar_perfil, inicio_sesion::class.java).apply {
                putExtra("LOGOUT_MSG", "Has cerrado sesión correctamente. ¡Hasta pronto!")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
            startActivity(intent)
            finish()
        }
    }
}
