package com.example.todolist.api

import retrofit2.Response

class TodoApiRepository(
    private val service: TodoApiService = RetrofitProvider.service
) {
    suspend fun registrar(request: RegistroUsuarioRequest): Response<UsuarioApi> =
        service.registrar(request)

    suspend fun obtenerUsuarios(): Response<List<UsuarioApi>> =
        service.obtenerUsuarios()

    suspend fun obtenerUsuario(id: String): Response<UsuarioApi> =
        service.obtenerUsuario(id)

    suspend fun actualizarUsuario(
        id: String,
        request: ActualizarUsuarioRequest
    ): Response<UsuarioApi> = service.actualizarUsuario(id, request)

    suspend fun eliminarUsuario(id: String): Response<Unit> =
        service.eliminarUsuario(id)

    suspend fun iniciarSesion(request: InicioSesionRequest): Response<InicioSesionApiResponse> =
        service.iniciarSesion(request)

    suspend fun obtenerTareas(userId: String): Response<List<TareaApi>> =
        service.obtenerTareas(userId)

    suspend fun crearTarea(request: CrearTareaRequest): Response<TareaApi> =
        service.crearTarea(request)

    suspend fun actualizarTarea(
        id: String,
        request: ActualizarTareaRequest
    ): Response<TareaApi> = service.actualizarTarea(id, request)

    suspend fun eliminarTarea(id: String): Response<Unit> =
        service.eliminarTarea(id)

    suspend fun obtenerGrupos(): Response<List<GrupoApi>> =
        service.obtenerGrupos()

    suspend fun crearGrupo(request: CrearGrupoRequest): Response<Unit> =
        service.crearGrupo(request)

    suspend fun actualizarGrupo(
        id: String,
        request: ActualizarGrupoRequest
    ): Response<Unit> = service.actualizarGrupo(id, request)

    suspend fun eliminarGrupo(id: String): Response<Unit> =
        service.eliminarGrupo(id)
}
