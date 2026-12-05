package com.example.petvetericano

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.petvetericano.databinding.ItemMiSolicitudAdopcionBinding
import com.example.petvetericano.models.MiSolicitudAdopcionResponse
import com.example.petvetericano.models.NotificacionesMapper
import java.util.Locale

class MisSolicitudesAdopcionAdapter :
    ListAdapter<MiSolicitudAdopcionResponse, MisSolicitudesAdopcionAdapter.ViewHolder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMiSolicitudAdopcionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(
        private val binding: ItemMiSolicitudAdopcionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MiSolicitudAdopcionResponse) {
            val context = binding.root.context
            val urlImagen = Adopcion.normalizarUrlImagenAnimal(item.animal?.imagen)
            AdopcionHeroAdapter.cargarImagenAnimal(binding.imgAnimalSolicitud, urlImagen)

            binding.tvNombreAnimalSolicitud.text = item.animal?.nombre?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: context.getString(R.string.adopcion_mis_solicitudes_animal_sin_nombre)

            val fechaRaw = item.fechaSolicitud?.trim().orEmpty()
            val fechaFormateada = NotificacionesMapper.formatearFecha(fechaRaw)
            if (fechaFormateada.isNotEmpty()) {
                binding.tvFechaSolicitud.text =
                    context.getString(R.string.adopcion_mis_solicitudes_fecha_envio, fechaFormateada)
                binding.tvFechaSolicitud.visibility = View.VISIBLE
            } else {
                binding.tvFechaSolicitud.visibility = View.GONE
            }

            val estadoNorm = item.estado?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val (bgColorRes, textColorRes, textoFallbackRes) = when (estadoNorm) {
                "pendiente" -> Triple(
                    R.color.badge_asignada_bg,
                    R.color.badge_asignada_text,
                    R.string.adopcion_mis_solicitudes_estado_pendiente
                )
                "rechazada" -> Triple(
                    R.color.radix_tomato_bg,
                    R.color.radix_tomato_text,
                    R.string.adopcion_mis_solicitudes_estado_rechazada
                )
                else -> Triple(
                    R.color.chip_bg_neutral,
                    R.color.text_secondary,
                    R.string.adopcion_mis_solicitudes_estado_cerrada
                )
            }

            binding.tvEstadoSolicitudChip.text = item.mensajeEstado?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: context.getString(textoFallbackRes)
            ViewCompat.setBackgroundTintList(
                binding.tvEstadoSolicitudChip,
                ColorStateList.valueOf(ContextCompat.getColor(context, bgColorRes))
            )
            binding.tvEstadoSolicitudChip.setTextColor(ContextCompat.getColor(context, textColorRes))

            val textoHasta = if (estadoNorm == "rechazada") {
                AdopcionSolicitudesHelper.formatearDisponibleDesdeParaMensaje(item.disponibleDesde)
            } else {
                ""
            }
            if (textoHasta.isNotEmpty()) {
                binding.tvDisponibleDesdeSolicitud.text = context.getString(
                    R.string.adopcion_mis_solicitudes_reintento_despues,
                    textoHasta
                )
                binding.tvDisponibleDesdeSolicitud.visibility = View.VISIBLE
            } else {
                binding.tvDisponibleDesdeSolicitud.visibility = View.GONE
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<MiSolicitudAdopcionResponse>() {
        override fun areItemsTheSame(
            oldItem: MiSolicitudAdopcionResponse,
            newItem: MiSolicitudAdopcionResponse
        ): Boolean = oldItem.id == newItem.id

        override fun areContentsTheSame(
            oldItem: MiSolicitudAdopcionResponse,
            newItem: MiSolicitudAdopcionResponse
        ): Boolean = oldItem == newItem
    }
}
