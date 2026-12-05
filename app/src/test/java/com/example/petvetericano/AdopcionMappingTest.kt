package com.example.petvetericano

import com.example.petvetericano.models.AdopcionAnimalResponse
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdopcionMappingTest {

    private val gson = Gson()

    @Test
    fun adopcionResponse_interpretaContratoRealDeDjangoConEstadoDisponibleYFiltraNoDisponibles() {
        val jsonBackend = """
            [
                {
                    "id": 12,
                    "nombre": "Luna",
                    "raza": "Criollo",
                    "descripcion": "Paciente dada de alta desde Historia Clínica CBA.",
                    "imagen": "https://res.cloudinary.com/demo/image/upload/luna.jpg",
                    "estado": "Disponible",
                    "fecha": "2026-11-25"
                },
                {
                    "id": 9,
                    "nombre": "Rocky",
                    "raza": "Pitbull",
                    "descripcion": "En hospitalización CBA",
                    "imagen": "",
                    "estado": "No Disponible",
                    "fecha": "2026-11-20"
                },
                {
                    "id": 18,
                    "nombre": "Max",
                    "raza": "Desconocida",
                    "descripcion": "",
                    "imagen": "/media/animales/max.jpg",
                    "estado": "Disponible",
                    "fecha": "2026-11-25"
                }
            ]
        """.trimIndent()

        val listType = object : TypeToken<List<AdopcionAnimalResponse>>() {}.type
        val remotos: List<AdopcionAnimalResponse> = gson.fromJson(jsonBackend, listType)
        assertEquals(3, remotos.size)
        assertTrue(remotos[0].esDisponible)
        assertFalse(remotos[1].esDisponible)
        assertTrue(remotos[2].esDisponible)

        val mapeados = Adopcion.mapearAnimalesDisponibles(
            remotos,
            apiBaseUrl = "https://backendvetericano-production.up.railway.app/api/"
        )

        assertEquals(2, mapeados.size)
        // Ordenados del más reciente (id mayor) al más antiguo
        assertEquals("#ADOP-0018", mapeados[0].idFicha)
        assertEquals("Max", mapeados[0].nombre)
        assertEquals("Mestizo", mapeados[0].raza)
        assertEquals(Adopcion.DESCRIPCION_DEFAULT_CBA, mapeados[0].descripcion)
        assertEquals(
            "https://backendvetericano-production.up.railway.app/media/animales/max.jpg",
            mapeados[0].urlImagen
        )

        assertEquals("#ADOP-0012", mapeados[1].idFicha)
        assertEquals("Luna", mapeados[1].nombre)
        assertEquals("Criollo", mapeados[1].raza)
        assertEquals("https://res.cloudinary.com/demo/image/upload/luna.jpg", mapeados[1].urlImagen)
    }

    @Test
    fun normalizarUrlImagenAnimal_soportaCloudinaryRutasRelativasDataUriYVacios() {
        val base = "https://backendvetericano-production.up.railway.app/api/"
        assertNull(Adopcion.normalizarUrlImagenAnimal(null, base))
        assertNull(Adopcion.normalizarUrlImagenAnimal("   ", base))
        assertNull(Adopcion.normalizarUrlImagenAnimal("null", base))
        assertNull(Adopcion.normalizarUrlImagenAnimal("undefined", base))

        assertEquals(
            "https://res.cloudinary.com/vet/foto.jpg",
            Adopcion.normalizarUrlImagenAnimal("https://res.cloudinary.com/vet/foto.jpg", base)
        )
        assertEquals(
            "data:image/jpeg;base64,/9j/4AAQSkZJRg==",
            Adopcion.normalizarUrlImagenAnimal("data:image/jpeg;base64,/9j/4AAQSkZJRg==", base)
        )
        assertEquals(
            "https://backendvetericano-production.up.railway.app/media/Coco.jpeg",
            Adopcion.normalizarUrlImagenAnimal("/media/Coco.jpeg", base)
        )
        assertEquals(
            "https://backendvetericano-production.up.railway.app/media/Coco.jpeg",
            Adopcion.normalizarUrlImagenAnimal("Coco.jpeg", base)
        )
    }

    @Test
    fun adopcionResponse_mantieneRetrocompatibilidadConBooleanos() {
        val conBool = AdopcionAnimalResponse(id = 4, nombre = "Michi", disponible = true)
        assertTrue(conBool.esDisponible)

        val conDisponibleAdopcion = AdopcionAnimalResponse(
            id = 5,
            nombre = "Toby",
            disponibleAdopcion = true
        )
        assertTrue(conDisponibleAdopcion.esDisponible)
    }

    @Test
    fun adopcionResponse_mapeaCamposEnriquecidosYFiltradoFunciona() {
        val jsonBackend = """
            [
                {
                    "id": 31,
                    "nombre": "Bruno",
                    "raza": "Labrador",
                    "descripcion": "Muy sociable.",
                    "imagen": "",
                    "estado": "Disponible",
                    "fecha": "2026-12-01",
                    "especie": "Canino",
                    "sexo": "Macho",
                    "edad": "2 años",
                    "esterilizado": true,
                    "vacunado": true,
                    "ya_solicitado": true
                },
                {
                    "id": 30,
                    "nombre": "Luna",
                    "raza": "Atigrada",
                    "descripcion": "Cariñosa.",
                    "imagen": "",
                    "estado": "Disponible",
                    "fecha": "2026-12-01",
                    "especie": "Felino",
                    "sexo": "Hembra",
                    "edad": "8 meses",
                    "esterilizado": false,
                    "vacunado": true,
                    "ya_solicitado": false
                }
            ]
        """.trimIndent()

        val listType = object : TypeToken<List<AdopcionAnimalResponse>>() {}.type
        val remotos: List<AdopcionAnimalResponse> = gson.fromJson(jsonBackend, listType)
        val mapeados = Adopcion.mapearAnimalesDisponibles(remotos)

        assertEquals(2, mapeados.size)
        val bruno = mapeados[0]
        assertEquals(31, bruno.idAnimal)
        assertEquals("Canino", bruno.especie)
        assertEquals("Macho", bruno.sexo)
        assertEquals("2 años", bruno.edad)
        assertTrue(bruno.esterilizado)
        assertTrue(bruno.vacunado)
        assertTrue(bruno.yaSolicitado)

        assertEquals(2, Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.TODOS).size)
        assertEquals(listOf("Bruno"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.PERROS).map { it.nombre })
        assertEquals(listOf("Luna"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.GATOS).map { it.nombre })
        assertEquals(listOf("Bruno"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.MACHO).map { it.nombre })
        assertEquals(listOf("Luna"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.HEMBRA).map { it.nombre })
        assertEquals(listOf("Luna"), Adopcion.filtrarAnimales(mapeados, "atigrad", Adopcion.FiltroAdopcion.TODOS).map { it.nombre })
    }

    @Test
    fun adopcionResponse_extraeHistoriaClinicaYVariantesDeEspecieSexoYSede() {
        val jsonBackend = """
            [
                {
                    "id": 45,
                    "nombre": "Coco",
                    "raza": "Siamés",
                    "descripcion": "Gata hembra de 1 año recuperada.",
                    "imagen": "",
                    "estado": "Disponible",
                    "fecha": "2026-12-02",
                    "historia_clinica": {
                        "especie": "Felína",
                        "sexo": "F",
                        "edad": "1 año",
                        "vacunas": "Triple felina",
                        "estado_reproductivo": "Esterilizada"
                    }
                },
                {
                    "id": 44,
                    "nombre": "Toby",
                    "raza": "Beagle",
                    "descripcion": "Perro macho de 3 años.",
                    "imagen": "",
                    "estado": "Disponible",
                    "fecha": "2026-12-02",
                    "evaluacion_medica": {
                        "especie": "Perro",
                        "sexo": "Masculino",
                        "edad": "3 años",
                        "vacunado": true,
                        "esterilizado": false
                    }
                },
                {
                    "id": 43,
                    "nombre": "Milo",
                    "raza": "Labrador",
                    "descripcion": "Cachorro macho de 6 meses vacunado.",
                    "imagen": "",
                    "estado": "Disponible",
                    "fecha": "2026-12-02"
                }
            ]
        """.trimIndent()

        val listType = object : TypeToken<List<AdopcionAnimalResponse>>() {}.type
        val remotos: List<AdopcionAnimalResponse> = gson.fromJson(jsonBackend, listType)
        val mapeados = Adopcion.mapearAnimalesDisponibles(remotos)

        assertEquals(3, mapeados.size)

        val coco = mapeados[0]
        assertEquals("Popayán - CBA", coco.sede)
        assertEquals("1 año", coco.edad)
        assertTrue(coco.vacunado)
        assertTrue(coco.esterilizado)

        val milo = mapeados[2]
        assertEquals("Canino", milo.especie)
        assertEquals("Macho", milo.sexo)
        assertEquals("6 meses", milo.edad)
        assertTrue(milo.vacunado)

        assertEquals(listOf("Toby", "Milo"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.PERROS).map { it.nombre })
        assertEquals(listOf("Coco"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.GATOS).map { it.nombre })
        assertEquals(listOf("Toby", "Milo"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.MACHO).map { it.nombre })
        assertEquals(listOf("Coco"), Adopcion.filtrarAnimales(mapeados, "", Adopcion.FiltroAdopcion.HEMBRA).map { it.nombre })
    }

    @Test
    fun adopcionResponse_mapeaImagenesNormalizadasMaxDosYRespaldoEnImagen() {
        val base = "https://backendvetericano-production.up.railway.app/api/"
        val jsonBackend = """
            [
                {
                    "id": 60,
                    "nombre": "Nala",
                    "raza": "Mestizo",
                    "descripcion": "Dos fotos y una extra ignorada.",
                    "imagen": "/media/nala_1.jpg",
                    "imagenes": ["   ", "/media/nala_1.jpg", "https://cdn.example.com/nala_2.jpg", "https://cdn.example.com/nala_3.jpg"],
                    "estado": "Disponible",
                    "publicacion_id": 105
                },
                {
                    "id": 59,
                    "nombre": "Simba",
                    "raza": "Criollo",
                    "descripcion": "Solo imagen principal.",
                    "imagen": "simba.jpg",
                    "imagenes": [],
                    "estado": "Disponible",
                    "publicacion_id": 104
                },
                {
                    "id": 58,
                    "nombre": "Kira",
                    "raza": "Criollo",
                    "descripcion": "Sin fotos.",
                    "imagen": "",
                    "imagenes": [" ", "null"],
                    "estado": "Disponible"
                }
            ]
        """.trimIndent()

        val listType = object : TypeToken<List<AdopcionAnimalResponse>>() {}.type
        val remotos: List<AdopcionAnimalResponse> = gson.fromJson(jsonBackend, listType)
        assertEquals(105, remotos[0].publicacionId)
        assertEquals(104, remotos[1].publicacionId)
        assertNull(remotos[2].publicacionId)

        val mapeados = Adopcion.mapearAnimalesDisponibles(remotos, apiBaseUrl = base)
        assertEquals(3, mapeados.size)

        val nala = mapeados[0]
        assertEquals(
            listOf(
                "https://backendvetericano-production.up.railway.app/media/nala_1.jpg",
                "https://cdn.example.com/nala_2.jpg"
            ),
            nala.imagenes
        )

        val simba = mapeados[1]
        assertEquals(
            listOf("https://backendvetericano-production.up.railway.app/media/simba.jpg"),
            simba.imagenes
        )

        val kira = mapeados[2]
        assertTrue(kira.imagenes.isEmpty())
    }
}
