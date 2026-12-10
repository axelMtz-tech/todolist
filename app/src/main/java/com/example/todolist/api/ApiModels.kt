package com.example.todolist.api

data class UsuarioApi(
    val id: String?,
    val name: String?,
    val email: String?,
    val photoUrl: String? = null
)

data class RegistroUsuarioRequest(
    val name: String,
    val email: String,
    val password: String,
    val photoUrl: String = ""
)

data class InicioSesionRequest(
    val name: String,
    val password: String
)

data class InicioSesionApiResponse(
    val success: Boolean,
    val access: String? = null
)

data class ActualizarUsuarioRequest(
    val name: String? = null,
    val email: String? = null,
    val password: String? = null,
    val photoUrl: String? = null
)

data class TareaApi(
    val id: String?,
    val title: String?,
    val userId: String?,
    val description: String? = null,
    val completed: Boolean? = null,
    val fechaHora: String? = null,
    val estado: String? = null,
    val prioridad: String? = null,
    val categoria: String? = null,
    val groupId: String? = null,
    val assigneeIds: List<String>? = null
)

data class CrearTareaRequest(
    val title: String,
    val userId: String,
    val description: String? = null,
    val completed: Boolean = false,
    val fechaHora: String? = null,
    val estado: String? = null,
    val prioridad: String? = null,
    val categoria: String? = null,
    val groupId: String? = null,
    val assigneeIds: List<String>? = null
)

data class ActualizarTareaRequest(
    val title: String? = null,
    val description: String? = null,
    val completed: Boolean? = null,
    val fechaHora: String? = null,
    val estado: String? = null,
    val prioridad: String? = null,
    val categoria: String? = null,
    val groupId: String? = null,
    val assigneeIds: List<String>? = null
)

data class GrupoApi(
    val id: String?,
    val name: String?,
    val userId: String? = null,
    val memberIds: List<String>? = null,
    val members: List<UsuarioApi>? = null
)

data class CrearGrupoRequest(
    val name: String,
    val userId: String
)

data class ActualizarGrupoRequest(
    val name: String? = null,
    val memberIds: List<String>? = null
)
