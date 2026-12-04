package com.example.petvetericano

import android.content.res.ColorStateList
import android.util.Base64
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.example.petvetericano.databinding.ItemAdopcionHeroBinding

class AdopcionHeroAdapter(
    private val modoCarrusel: Boolean,
    private val onVerDetalle: (AnimalCompania, Boolean) -> Unit,
    private val onSolicitar: (AnimalCompania) -> Unit
) : RecyclerView.Adapter<AdopcionHeroAdapter.HeroViewHolder>() {

    private var listaAnimales: List<AnimalCompania> = emptyList()
    private val solicitadosIds = mutableSetOf<Int>()
    private val enviandoIds = mutableSetOf<Int>()

    inner class HeroViewHolder(val binding: ItemAdopcionHeroBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HeroViewHolder {
        val binding = ItemAdopcionHeroBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        val density = parent.resources.displayMetrics.density
        val lp = binding.root.layoutParams as ViewGroup.MarginLayoutParams
        val imgLp = binding.containerImagenAnimal.layoutParams as LinearLayout.LayoutParams
        if (modoCarrusel) {
            val baseWidth = parent.measuredWidth.takeIf { it > 0 }
                ?: parent.resources.displayMetrics.widthPixels
            lp.width = (baseWidth * 0.87f).toInt()
            lp.height = ViewGroup.LayoutParams.MATCH_PARENT
            lp.marginEnd = (12 * density).toInt()
            lp.bottomMargin = 0

            imgLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            imgLp.height = 0
            imgLp.weight = 1f
        } else {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            lp.marginEnd = 0
            lp.bottomMargin = (16 * density).toInt()

            imgLp.width = ViewGroup.LayoutParams.MATCH_PARENT
            imgLp.height = (190 * density).toInt()
            imgLp.weight = 0f
        }
        binding.containerImagenAnimal.layoutParams = imgLp
        binding.root.layoutParams = lp
        return HeroViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HeroViewHolder, position: Int) {
        val animal = listaAnimales[position]
        val context = holder.itemView.context
        val solicitado = estaSolicitado(animal)
        val enviando = animal.idAnimal > 0 && enviandoIds.contains(animal.idAnimal)

        with(holder.binding) {
            tvNombre.text = animal.nombre
            tvSede.text = animal.sede.ifBlank { context.getString(R.string.adopcion_ux_sede_cba) }
            tvChipRaza.text = animal.raza.ifBlank {
                context.getString(R.string.adopcion_ux_chip_disponible)
            }
            tvChipEdad.text = animal.edad.ifBlank {
                context.getString(R.string.adopcion_ux_edad_no_disponible)
            }

            when {
                animal.vacunado -> {
                    tvChipEstadoMedico.setBackgroundResource(R.drawable.bg_chip_adopcion_salud)
                    tvChipEstadoMedico.setTextColor(
                        ContextCompat.getColor(context, R.color.radix_grass_text)
                    )
                    tvChipEstadoMedico.setText(R.string.adopcion_ux_chip_vacunado)
                }
                animal.esterilizado -> {
                    tvChipEstadoMedico.setBackgroundResource(R.drawable.bg_chip_adopcion_salud)
                    tvChipEstadoMedico.setTextColor(
                        ContextCompat.getColor(context, R.color.radix_grass_text)
                    )
                    tvChipEstadoMedico.setText(R.string.adopcion_ux_chip_esterilizado)
                }
                else -> {
                    tvChipEstadoMedico.setBackgroundResource(R.drawable.bg_chip_adopcion_neutral)
                    tvChipEstadoMedico.setTextColor(
                        ContextCompat.getColor(context, R.color.text_secondary)
                    )
                    tvChipEstadoMedico.setText(R.string.adopcion_ux_estado_medico_control)
                }
            }

            cargarImagenAnimal(imgAnimal, animal.urlImagen)

            val abrirDetalle = View.OnClickListener {
                onVerDetalle(animal, estaSolicitado(animal))
            }
            containerImagenAnimal.setOnClickListener(abrirDetalle)
            layoutIdentificacion.setOnClickListener(abrirDetalle)

            when {
                solicitado -> {
                    btnSolicitarAdopcion.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.radix_grass_solid)
                    )
                    btnSolicitarAdopcion.setIconResource(R.drawable.ic_check)
                    btnSolicitarAdopcion.setText(R.string.adopcion_ux_solicitud_enviada)
                    btnSolicitarAdopcion.isEnabled = false
                    btnSolicitarAdopcion.alpha = 1f
                    btnSolicitarAdopcion.setOnClickListener(null)
                }
                enviando -> {
                    btnSolicitarAdopcion.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.button_primary_bg)
                    )
                    btnSolicitarAdopcion.icon = null
                    btnSolicitarAdopcion.setText(R.string.adopcion_ux_enviando)
                    btnSolicitarAdopcion.isEnabled = false
                    btnSolicitarAdopcion.alpha = 0.78f
                    btnSolicitarAdopcion.setOnClickListener(null)
                }
                else -> {
                    btnSolicitarAdopcion.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.button_primary_bg)
                    )
                    btnSolicitarAdopcion.icon = null
                    btnSolicitarAdopcion.setText(R.string.adopcion_ux_solicitar)
                    btnSolicitarAdopcion.isEnabled = true
                    btnSolicitarAdopcion.alpha = 1f
                    btnSolicitarAdopcion.setOnClickListener {
                        onSolicitar(animal)
                    }
                }
            }
        }
    }

    override fun getItemCount(): Int = listaAnimales.size

    fun estaSolicitado(animal: AnimalCompania): Boolean {
        return animal.yaSolicitado || (animal.idAnimal > 0 && solicitadosIds.contains(animal.idAnimal))
    }

    fun actualizarLista(nuevaLista: List<AnimalCompania>, solicitadosPersistidos: Set<Int>) {
        listaAnimales = nuevaLista
        solicitadosIds.clear()
        solicitadosIds.addAll(solicitadosPersistidos)
        nuevaLista.forEach { animal ->
            if (animal.yaSolicitado && animal.idAnimal > 0) {
                solicitadosIds.add(animal.idAnimal)
            }
        }
        notifyDataSetChanged()
    }

    fun marcarEnviando(idAnimal: Int, enviando: Boolean) {
        if (idAnimal <= 0) return
        if (enviando) {
            enviandoIds.add(idAnimal)
        } else {
            enviandoIds.remove(idAnimal)
        }
        notificarPorId(idAnimal)
    }

    fun marcarSolicitado(idAnimal: Int) {
        if (idAnimal <= 0) return
        enviandoIds.remove(idAnimal)
        solicitadosIds.add(idAnimal)
        notificarPorId(idAnimal)
    }

    private fun notificarPorId(idAnimal: Int) {
        val index = listaAnimales.indexOfFirst { it.idAnimal == idAnimal }
        if (index >= 0) {
            notifyItemChanged(index)
        }
    }

    companion object {
        /** Carga la foto del animal (URL o Data URI) con el marcador gris de "sin foto". Compartido con el carrusel compacto. */
        internal fun cargarImagenAnimal(imageView: ImageView, rawUrl: String?) {
            val context = imageView.context
            val valor = rawUrl?.trim().orEmpty()
            if (valor.isEmpty()) {
                try {
                    Glide.with(context).clear(imageView)
                } catch (_: Exception) {
                }
                imageView.setImageResource(R.drawable.ic_adopcion_sin_foto)
                return
            }

            try {
                if (valor.startsWith("data:image", ignoreCase = true)) {
                    val base64Part = valor.substringAfter("base64,", "")
                    if (base64Part.isNotEmpty()) {
                        val bytes = Base64.decode(base64Part, Base64.DEFAULT)
                        Glide.with(context)
                            .load(bytes)
                            .placeholder(R.drawable.ic_adopcion_sin_foto)
                            .error(R.drawable.ic_adopcion_sin_foto)
                            .centerCrop()
                            .into(imageView)
                        return
                    }
                }

                Glide.with(context)
                    .load(valor)
                    .placeholder(R.drawable.ic_adopcion_sin_foto)
                    .error(R.drawable.ic_adopcion_sin_foto)
                    .centerCrop()
                    .into(imageView)
            } catch (_: Exception) {
                imageView.setImageResource(R.drawable.ic_adopcion_sin_foto)
            }
        }
    }
}
