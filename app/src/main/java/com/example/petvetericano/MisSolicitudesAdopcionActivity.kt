package com.example.petvetericano

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.petvetericano.databinding.ActivityMisSolicitudesAdopcionBinding
import com.example.petvetericano.models.MiSolicitudAdopcionResponse
import com.example.petvetericano.network.RetrofitClient
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MisSolicitudesAdopcionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMisSolicitudesAdopcionBinding
    private val adapter by lazy { MisSolicitudesAdopcionAdapter() }
    private var primeraCargaEnCurso = true
    private var cargando = false
    private var itemsActuales: List<MiSolicitudAdopcionResponse> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityMisSolicitudesAdopcionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val token = SharedPreferencesManager(this).getAccessToken().trim()
        if (token.isNotEmpty()) {
            RetrofitClient.authToken = token
        }

        binding.toolbarMisSolicitudes.setNavigationOnClickListener { finish() }
        binding.rvMisSolicitudes.layoutManager = LinearLayoutManager(this)
        binding.rvMisSolicitudes.adapter = adapter
        binding.swipeRefreshMisSolicitudes.setColorSchemeResources(R.color.primary)
        binding.swipeRefreshMisSolicitudes.setOnRefreshListener {
            cargarSolicitudes(desdeSwipe = true, silencioso = false)
        }
        binding.btnReintentarMisSolicitudes.setOnClickListener {
            cargarSolicitudes(desdeSwipe = false, silencioso = false)
        }

        cargarSolicitudes(desdeSwipe = false, silencioso = false)
    }

    override fun onResume() {
        super.onResume()
        if (!primeraCargaEnCurso) {
            cargarSolicitudes(desdeSwipe = false, silencioso = true)
        }
    }

    private fun cargarSolicitudes(desdeSwipe: Boolean, silencioso: Boolean) {
        if (cargando) {
            binding.swipeRefreshMisSolicitudes.isRefreshing = false
            return
        }
        cargando = true

        val prefs = SharedPreferencesManager(this)
        val token = prefs.getAccessToken().trim()
            .ifEmpty { RetrofitClient.authToken?.trim().orEmpty() }
        if (token.isEmpty()) {
            cargando = false
            primeraCargaEnCurso = false
            binding.progressMisSolicitudes.visibility = View.GONE
            binding.swipeRefreshMisSolicitudes.isRefreshing = false
            AdopcionSolicitudesHelper.manejarSesionExpirada(this)
            return
        }
        RetrofitClient.authToken = token

        if (!desdeSwipe && !silencioso && itemsActuales.isEmpty()) {
            binding.progressMisSolicitudes.visibility = View.VISIBLE
        }
        if (!silencioso) {
            binding.layoutEstadoMisSolicitudes.visibility = View.GONE
        }

        lifecycleScope.launch {
            try {
                val resp = RetrofitClient.apiService.misSolicitudesAdopcion()
                if (isFinishing || isDestroyed) return@launch

                if (resp.code() == 401) {
                    AdopcionSolicitudesHelper.manejarSesionExpirada(this@MisSolicitudesAdopcionActivity)
                    return@launch
                }

                if (resp.isSuccessful) {
                    val lista = resp.body().orEmpty()
                    itemsActuales = lista
                    adapter.submitList(lista)
                    if (lista.isEmpty()) {
                        mostrarVacio()
                    } else {
                        binding.layoutEstadoMisSolicitudes.visibility = View.GONE
                        binding.rvMisSolicitudes.visibility = View.VISIBLE
                    }
                } else if (!silencioso) {
                    val err = AdopcionSolicitudesHelper.parsearErrorAdopcion(
                        resp.errorBody()?.string()
                    )
                    mostrarError(err?.mensaje)
                }
            } catch (_: Exception) {
                if (!isFinishing && !isDestroyed && !silencioso) {
                    mostrarError(null)
                }
            } finally {
                cargando = false
                primeraCargaEnCurso = false
                if (!isFinishing && !isDestroyed) {
                    binding.progressMisSolicitudes.visibility = View.GONE
                    binding.swipeRefreshMisSolicitudes.isRefreshing = false
                }
            }
        }
    }

    private fun mostrarVacio() {
        binding.rvMisSolicitudes.visibility = View.GONE
        binding.tvEstadoTituloMisSolicitudes.setText(R.string.adopcion_mis_solicitudes_vacio)
        binding.tvEstadoSubtituloMisSolicitudes.visibility = View.GONE
        binding.btnReintentarMisSolicitudes.visibility = View.GONE
        binding.layoutEstadoMisSolicitudes.visibility = View.VISIBLE
    }

    private fun mostrarError(mensajeBackend: String?) {
        val subtitulo = mensajeBackend?.trim()?.takeIf { it.isNotEmpty() }
            ?: getString(R.string.adopcion_mis_solicitudes_error_mensaje)
        if (itemsActuales.isNotEmpty()) {
            Snackbar.make(binding.root, subtitulo, Snackbar.LENGTH_LONG).show()
            return
        }
        binding.rvMisSolicitudes.visibility = View.GONE
        binding.tvEstadoTituloMisSolicitudes.setText(R.string.adopcion_mis_solicitudes_error_titulo)
        binding.tvEstadoSubtituloMisSolicitudes.text = subtitulo
        binding.tvEstadoSubtituloMisSolicitudes.visibility = View.VISIBLE
        binding.btnReintentarMisSolicitudes.visibility = View.VISIBLE
        binding.layoutEstadoMisSolicitudes.visibility = View.VISIBLE
    }
}
