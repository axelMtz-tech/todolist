package com.example.todolist.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface TodoApiService {
    @POST("users")
    suspend fun registrar(
        @Body request: RegistroUsuarioRequest
    ): Response<UsuarioApi>

    @GET("users")
    suspend fun obtenerUsuarios(): Response<List<UsuarioApi>>

    @GET("users/{id}")
    suspend fun obtenerUsuario(
        @Path("id") id: String
    ): Response<UsuarioApi>

    @PATCH("users/{id}")
    suspend fun actualizarUsuario(
        @Path("id") id: String,
        @Body request: ActualizarUsuarioRequest
    ): Response<UsuarioApi>

    @DELETE("users/{id}")
    suspend fun eliminarUsuario(
        @Path("id") id: String
    ): Response<Unit>

    @POST("auth/login")
    suspend fun iniciarSesion(
        @Body request: InicioSesionRequest
    ): Response<InicioSesionApiResponse>

    @GET("users/{userId}/tasks")
    suspend fun obtenerTareas(
        @Path("userId") userId: String
    ): Response<List<TareaApi>>

    @POST("tasks")
    suspend fun crearTarea(
        @Body request: CrearTareaRequest
    ): Response<TareaApi>

    @PATCH("tasks/{id}")
    suspend fun actualizarTarea(
        @Path("id") id: String,
        @Body request: ActualizarTareaRequest
    ): Response<TareaApi>

    @DELETE("tasks/{id}")
    suspend fun eliminarTarea(
        @Path("id") id: String
    ): Response<Unit>

    @GET("groups")
    suspend fun obtenerGrupos(): Response<List<GrupoApi>>

    @POST("groups")
    suspend fun crearGrupo(
        @Body request: CrearGrupoRequest
    ): Response<Unit>

    @PATCH("groups/{id}")
    suspend fun actualizarGrupo(
        @Path("id") id: String,
        @Body request: ActualizarGrupoRequest
    ): Response<Unit>

    @DELETE("groups/{id}")
    suspend fun eliminarGrupo(
        @Path("id") id: String
    ): Response<Unit>
}
