package com.example.petvetericano

data class AnimalCompania(
    val idFicha: String,
    val nombre: String,
    val raza: String = "Criollo",
    val descripcion: String,
    val urlImagen: String? = null,
    val imagenes: List<String> = emptyList(),
    val urlYoutube: String? = null,
    val idAnimal: Int = 0,
    val especie: String = "",
    val sexo: String = "",
    val edad: String = "",
    val esterilizado: Boolean = false,
    val vacunado: Boolean = false,
    val yaSolicitado: Boolean = false,
    val sede: String = "Popayán - CBA"
)
