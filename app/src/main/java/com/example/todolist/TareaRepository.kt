package com.example.todolist

import android.os.Handler
import android.os.Looper
import com.example.todolist.api.GuardarTareaRequest
import com.example.todolist.api.TodoApiRepository
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class TareaRepository(
    private val database: AppDatabase,
    private val serverUserId: String = "",
    private val apiRepository: TodoApiRepository = TodoApiRepository()
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun buscar(
        correo: String,
        mostrarCompletadas: Boolean,
        mostrarPapelera: Boolean,
        estado: EstadoTarea?,
        query: String,
        orden: OrdenTareas,
        callback: (Result<List<TareaEntity>>) -> Unit
    ) {
        executor.execute {
            val result = captureResult {
                if (mostrarPapelera) {
                    database.tareaDao().buscarPapelera(correo, query.trim(), orden.name)
                } else {
                    database.tareaDao().buscarTareas(
                        correo,
                        mostrarCompletadas,
                        estado?.name,
                        query.trim(),
                        orden.name
                    )
                }
            }
            mainHandler.post { callback(result) }
        }
    }

    fun sincronizar(
        correo: String,
        mostrarCompletadas: Boolean,
        estado: EstadoTarea?,
        query: String,
        orden: OrdenTareas,
        callback: (Result<List<TareaEntity>>) -> Unit
    ) {
        executor.execute {
            val result = captureResult {
                if (serverUserId.isNotBlank()) {
                    // 1. Subir tareas locales no sincronizadas
                    val unSyncedLocal = database.tareaDao().tareasDeUsuario(correo)
                    for (local in unSyncedLocal) {
                        if (local.serverId.isNullOrBlank() && !local.eliminada) {
                            val request = GuardarTareaRequest(
                                title = local.titulo.trim(),
                                userId = serverUserId,
                                description = local.descripcion.trim().takeIf { it.isNotBlank() },
                                completed = local.completada || local.estado == EstadoTarea.COMPLETADA.name,
                                fechaHora = toIsoString(local.fechaHora),
                                estado = local.estado,
                                prioridad = local.prioridad,
                                categoria = local.categoria.trim()
                            )
                            val created = runCatching { runBlocking { apiRepository.crearTarea(request) } }.getOrNull()
                            if (created != null) {
                                database.tareaDao().actualizarTarea(
                                    id = local.id,
                                    correo = correo,
                                    titulo = local.titulo,
                                    fechaHora = local.fechaHora,
                                    completada = local.completada,
                                    estado = local.estado,
                                    prioridad = local.prioridad,
                                    categoria = local.categoria,
                                    descripcion = local.descripcion,
                                    serverId = created.id
                                )
                            }
                        }
                    }

                    // 2. Descargar y fusionar tareas del servidor
                    val remoteTasks = runBlocking { apiRepository.obtenerTareas(serverUserId) }
                    for (remote in remoteTasks) {
                        val estadoStr = if (remote.estado != null) mapEstado(remote.estado, remote.completed) else null
                        val prioridadStr = if (remote.prioridad != null) mapPrioridad(remote.prioridad) else null
                        val categoriaStr = if (remote.categoria != null) mapCategoria(remote.categoria) else null
                        val existing = database.tareaDao().buscarPorServerId(correo, remote.id)
                        if (existing != null) {
                            val finalEstado = estadoStr ?: (if (remote.completed != null) (if (remote.completed) EstadoTarea.COMPLETADA.name else EstadoTarea.PENDIENTE.name) else existing.estado)
                            val finalCompletada = finalEstado == EstadoTarea.COMPLETADA.name
                            database.tareaDao().actualizarTarea(
                                id = existing.id,
                                correo = correo,
                                titulo = remote.title,
                                fechaHora = remote.fechaHora ?: existing.fechaHora,
                                completada = finalCompletada,
                                estado = finalEstado,
                                prioridad = prioridadStr ?: existing.prioridad,
                                categoria = categoriaStr ?: existing.categoria,
                                descripcion = remote.description ?: existing.descripcion,
                                serverId = remote.id
                            )
                        } else {
                            val finalEstado = estadoStr ?: mapEstado(remote.estado, remote.completed)
                            val finalCompletada = finalEstado == EstadoTarea.COMPLETADA.name
                            database.tareaDao().insertarTarea(
                                TareaEntity(
                                    titulo = remote.title,
                                    fechaHora = remote.fechaHora ?: "",
                                    completada = finalCompletada,
                                    estado = finalEstado,
                                    prioridad = prioridadStr ?: "Media",
                                    categoria = categoriaStr ?: "General",
                                    propietarioEmail = correo,
                                    descripcion = remote.description ?: "",
                                    serverId = remote.id
                                )
                            )
                        }
                    }
                }
                database.tareaDao().buscarTareas(
                    correo,
                    mostrarCompletadas,
                    estado?.name,
                    query.trim(),
                    orden.name
                )
            }
            mainHandler.post { callback(result) }
        }
    }

    fun insertar(tarea: TareaEntity, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                TareaValidator.validar(tarea)
                val serverId = if (serverUserId.isNotBlank()) {
                    val request = GuardarTareaRequest(
                        title = tarea.titulo.trim(),
                        userId = serverUserId,
                        description = tarea.descripcion.trim().takeIf { it.isNotBlank() },
                        completed = tarea.completada || tarea.estado == EstadoTarea.COMPLETADA.name,
                        fechaHora = toIsoString(tarea.fechaHora),
                        estado = tarea.estado,
                        prioridad = tarea.prioridad,
                        categoria = tarea.categoria.trim()
                    )
                    runCatching { runBlocking { apiRepository.crearTarea(request) } }.getOrNull()?.id
                } else null
                database.tareaDao().insertarTarea(tarea.copy(serverId = serverId))
                Unit
            }
            mainHandler.post { callback(result) }
        }
    }

    fun actualizar(tarea: TareaEntity, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                TareaValidator.validar(tarea)
                val correo = requireNotNull(tarea.propietarioEmail)
                val localTask = database.tareaDao().buscarTarea(tarea.id, correo)
                var serverId = tarea.serverId ?: localTask?.serverId
                if (serverUserId.isNotBlank()) {
                    val request = GuardarTareaRequest(
                        title = tarea.titulo.trim(),
                        userId = serverUserId,
                        description = tarea.descripcion.trim().takeIf { it.isNotBlank() },
                        completed = tarea.completada || tarea.estado == EstadoTarea.COMPLETADA.name,
                        fechaHora = toIsoString(tarea.fechaHora),
                        estado = tarea.estado,
                        prioridad = tarea.prioridad,
                        categoria = tarea.categoria.trim()
                    )
                    if (!serverId.isNullOrBlank()) {
                        runCatching { runBlocking { apiRepository.actualizarTarea(serverId, request) } }
                    } else {
                        val created = runCatching { runBlocking { apiRepository.crearTarea(request) } }.getOrNull()
                        if (created != null) {
                            serverId = created.id
                        }
                    }
                }
                check(database.tareaDao().actualizarTarea(
                    id = tarea.id,
                    correo = correo,
                    titulo = tarea.titulo.trim(),
                    fechaHora = tarea.fechaHora,
                    completada = tarea.estado == EstadoTarea.COMPLETADA.name,
                    estado = tarea.estado,
                    prioridad = tarea.prioridad,
                    categoria = tarea.categoria.trim(),
                    descripcion = tarea.descripcion.trim(),
                    serverId = serverId
                ) == 1) { "La tarea ya no existe o no pertenece a esta cuenta." }
                Unit
            }
            mainHandler.post { callback(result) }
        }
    }

    fun eliminar(id: Int, correo: String, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                val localTask = database.tareaDao().buscarTarea(id, correo)
                if (serverUserId.isNotBlank() && localTask?.serverId != null) {
                    runCatching { runBlocking { apiRepository.eliminarTarea(localTask.serverId) } }
                }
                check(database.tareaDao().moverAPapelera(id, correo) == 1) {
                    "La tarea ya no existe o no pertenece a esta cuenta."
                }
                Unit
            }
            mainHandler.post { callback(result) }
        }
    }

    fun restaurar(id: Int, correo: String, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                check(database.tareaDao().restaurarTarea(id, correo) == 1) {
                    "La tarea ya no está en la papelera o no pertenece a esta cuenta."
                }
                Unit
            }
            mainHandler.post { callback(result) }
        }
    }

    fun eliminarDefinitivamente(id: Int, correo: String, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                val localTask = database.tareaDao().buscarTarea(id, correo)
                if (serverUserId.isNotBlank() && localTask?.serverId != null) {
                    runCatching { runBlocking { apiRepository.eliminarTarea(localTask.serverId) } }
                }
                check(database.tareaDao().eliminarDefinitivamente(id, correo) == 1) {
                    "La tarea ya no está en la papelera o no pertenece a esta cuenta."
                }
                Unit
            }
            mainHandler.post { callback(result) }
        }
    }

    fun close() {
        executor.shutdown()
    }

    private fun mapPrioridad(prioridad: String?): String = when (prioridad?.trim()?.uppercase(Locale.ROOT)) {
        "ALTA" -> "Alta"
        "MEDIA" -> "Media"
        "BAJA" -> "Baja"
        else -> when (prioridad?.trim()) {
            "Alta" -> "Alta"
            "Media" -> "Media"
            "Baja" -> "Baja"
            else -> "Media"
        }
    }

    private fun mapCategoria(categoria: String?): String =
        categoria?.trim()?.takeIf { it.isNotBlank() } ?: "General"

    private fun mapEstado(estado: String?, completed: Boolean?): String {
        val normalized = estado?.trim()?.uppercase(Locale.ROOT)
        return when (normalized) {
            EstadoTarea.PENDIENTE.name -> EstadoTarea.PENDIENTE.name
            EstadoTarea.EN_PROGRESO.name -> EstadoTarea.EN_PROGRESO.name
            EstadoTarea.COMPLETADA.name -> EstadoTarea.COMPLETADA.name
            else -> if (completed == true) EstadoTarea.COMPLETADA.name else EstadoTarea.PENDIENTE.name
        }
    }

    private fun toIsoString(fechaHora: String): String {
        val trimmed = fechaHora.trim()
        if (trimmed.isBlank()) return ""
        if (trimmed.matches(Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?(Z|[+-]\d{2}:\d{2})?"""))) {
            return trimmed
        }
        if (trimmed.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) {
            return "${trimmed}T00:00:00.000Z"
        }
        return runCatching {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            sdf.format(java.util.Date())
        }.getOrDefault("")
    }
}
