package com.example.petvetericano

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.petvetericano.databinding.ItemAdopcionCompactaBinding

/**
 * Cuadrícula 2x2 del Inicio ciudadano (adopciones más recientes): tarjetas compactas con el mismo
 * estado de solicitud que las tarjetas grandes de la pestaña Adopciones.
 */
class AdopcionCompactaAdapter(
    private val onVerDetalle: (AnimalCompania, Boolean) -> Unit,
    private val onSolicitar: (AnimalCompania) -> Unit
) : RecyclerView.Adapter<AdopcionCompactaAdapter.CompactaViewHolder>() {

    private var listaAnimales: List<AnimalCompania> = emptyList()
    private val solicitadosIds = mutableSetOf<Int>()

    inner class CompactaViewHolder(val binding: ItemAdopcionCompactaBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CompactaViewHolder {
        val binding = ItemAdopcionCompactaBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return CompactaViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CompactaViewHolder, position: Int) {
        val animal = listaAnimales[position]
        val context = holder.itemView.context
        val solicitado = estaSolicitado(animal)

        with(holder.binding) {
            tvNombre.text = animal.nombre
            val raza = animal.raza.ifBlank { context.getString(R.string.adopcion_ux_chip_disponible) }
            val edad = animal.edad.ifBlank { context.getString(R.string.adopcion_ux_edad_no_disponible) }
            tvDetalle.text = context.getString(R.string.adopcion_ux_detalle_compacto, raza, edad)

            AdopcionHeroAdapter.cargarImagenAnimal(imgAnimal, animal.urlImagen)

            root.setOnClickListener { onVerDetalle(animal, estaSolicitado(animal)) }

            if (solicitado) {
                btnSolicitarAdopcion.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.radix_grass_solid)
                )
                btnSolicitarAdopcion.setIconResource(R.drawable.ic_check)
                btnSolicitarAdopcion.setText(R.string.adopcion_ux_solicitud_enviada)
                btnSolicitarAdopcion.isEnabled = false
                btnSolicitarAdopcion.setOnClickListener(null)
            } else {
                btnSolicitarAdopcion.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.button_primary_bg)
                )
                btnSolicitarAdopcion.icon = null
                btnSolicitarAdopcion.setText(R.string.adopcion_ux_solicitar)
                btnSolicitarAdopcion.isEnabled = true
                btnSolicitarAdopcion.setOnClickListener { onSolicitar(animal) }
            }
        }
    }

    override fun getItemCount(): Int = listaAnimales.size

    fun estaSolicitado(animal: AnimalCompania): Boolean =
        animal.yaSolicitado || (animal.idAnimal > 0 && solicitadosIds.contains(animal.idAnimal))

    fun actualizarLista(nuevaLista: List<AnimalCompania>, solicitadosPersistidos: Set<Int>) {
        listaAnimales = nuevaLista
        solicitadosIds.clear()
        solicitadosIds.addAll(solicitadosPersistidos)
        notifyDataSetChanged()
    }

    fun marcarSolicitado(idAnimal: Int) {
        if (idAnimal <= 0) return
        solicitadosIds.add(idAnimal)
        val index = listaAnimales.indexOfFirst { it.idAnimal == idAnimal }
        if (index >= 0) notifyItemChanged(index)
    }
}
