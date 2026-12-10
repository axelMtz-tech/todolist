package com.example.todolist

import android.os.Handler
import android.os.Looper
import com.example.todolist.api.ActualizarTareaRequest
import com.example.todolist.api.CrearTareaRequest
import com.example.todolist.api.RetrofitProvider
import com.example.todolist.api.TodoApiRepository
import com.google.gson.JsonParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class SyncSummary(
    val synchronized: Int,
    val pending: Int,
    val conflicts: Int,
    val message: String
)

class TareaRepository(
    private val database: AppDatabase,
    private val backendUserId: () -> String? = { null }
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val api by lazy { TodoApiRepository() }
    @Volatile
    private var syncStatusListener: (SyncSummary) -> Unit = {}

    fun setSyncStatusListener(listener: (SyncSummary) -> Unit) {
        syncStatusListener = listener
    }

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

    fun insertar(tarea: TareaEntity, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                TareaValidator.validar(tarea)
                database.tareaDao().insertarTarea(tarea)
                Unit
            }
            mainHandler.post {
                callback(result)
                result.onSuccess { iniciarReintento(tarea.propietarioEmail.orEmpty()) }
            }
        }
    }

    fun actualizar(tarea: TareaEntity, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                TareaValidator.validar(tarea)
                val owner = requireNotNull(tarea.propietarioEmail)
                check(database.tareaDao().actualizarTarea(
                    id = tarea.id,
                    correo = owner,
                    titulo = tarea.titulo.trim(),
                    fechaHora = tarea.fechaHora,
                    completada = tarea.estado == EstadoTarea.COMPLETADA.name,
                    estado = tarea.estado,
                    prioridad = tarea.prioridad,
                    categoria = tarea.categoria.trim(),
                    descripcion = tarea.descripcion.trim(),
                    groupId = tarea.groupId,
                    assigneeIds = tarea.assigneeIds
                ) == 1) { "La tarea ya no existe o no pertenece a esta cuenta." }
                Unit
            }
            mainHandler.post {
                callback(result)
                result.onSuccess {
                    iniciarReintento(tarea.propietarioEmail.orEmpty())
                }
            }
        }
    }

    fun eliminar(id: Int, correo: String, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                check(database.tareaDao().moverAPapelera(id, correo) == 1) {
                    "La tarea ya no existe o no pertenece a esta cuenta."
                }
                Unit
            }
            mainHandler.post {
                callback(result)
                result.onSuccess { iniciarReintento(correo) }
            }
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
            mainHandler.post {
                callback(result)
                result.onSuccess { iniciarReintento(correo) }
            }
        }
    }

    fun eliminarDefinitivamente(id: Int, correo: String, callback: (Result<Unit>) -> Unit) {
        executor.execute {
            val result = captureResult {
                database.runInTransaction {
                    val task = database.tareaDao().buscarPorId(id, correo)
                    check(task != null && task.eliminada) {
                        "La tarea ya no está en la papelera o no pertenece a esta cuenta."
                    }
                    task.backendTaskId?.let {
                        database.tareaDao().insertarEliminacionPendiente(
                            TareaEliminacionPendiente(it, correo)
                        )
                    }
                    check(database.tareaDao().eliminarDefinitivamente(id, correo) == 1) {
                        "No se pudo eliminar la tarea local."
                    }
                }
                Unit
            }
            mainHandler.post {
                callback(result)
                result.onSuccess { iniciarReintento(correo) }
            }
        }
    }

    fun reintentarSincronizacion(
        correo: String,
        callback: (SyncSummary) -> Unit
    ) {
        syncScope.launch {
            val summary = sincronizar(correo)
            mainHandler.post {
                syncStatusListener(summary)
                callback(summary)
            }
        }
    }

    fun close() {
        executor.shutdown()
        syncScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    private fun iniciarReintento(correo: String) {
        if (correo.isNotBlank()) {
            syncScope.launch { sincronizar(correo) }
        }
    }

    private suspend fun sincronizar(correo: String): SyncSummary = syncMutex.withLock {
        val remoteUserId = backendUserId()
            ?: return@withLock SyncSummary(0, contarPendientes(correo), 0, "account")
                .also(::emitSyncStatus)
        var synchronized = 0
        var conflicts = 0
        var failures = 0
        var failureMessage = "pending"
        emitSyncStatus(SyncSummary(0, contarPendientes(correo), 0, "loading"))

        try {
            for (deletion in database.tareaDao().obtenerEliminacionesPendientes(correo)) {
                val response = api.eliminarTarea(deletion.backendTaskId)
                if (response.isSuccessful || response.code() == 404) {
                    database.tareaDao().eliminarEliminacionPendiente(
                        deletion.backendTaskId,
                        correo
                    )
                    synchronized++
                } else {
                    failures++
                    if (response.code() == 409) {
                        conflicts++
                        failureMessage = "conflict"
                    } else {
                        failureMessage = "http"
                    }
                    response.errorBody()?.close()
                }
            }

            val pendingTasks = database.tareaDao().buscarPendientes(correo)
            for (task in pendingTasks) {
                try {
                    val responseTask = if (task.eliminada) {
                        val backendId = task.backendTaskId
                        if (backendId == null) {
                            database.tareaDao().actualizarEstadoSync(
                                task.id, correo, null, false, null
                            )
                            synchronized++
                            continue
                        }
                        val response = api.eliminarTarea(backendId)
                        if (response.isSuccessful || response.code() == 404) {
                            database.tareaDao().actualizarEstadoSync(
                                task.id, correo, null, false, null
                            )
                            synchronized++
                        } else {
                            guardarError(task, correo, "HTTP ${response.code()}", response.code() == 409)
                            failures++
                            if (response.code() == 409) {
                                conflicts++
                                failureMessage = "conflict"
                            } else {
                                failureMessage = "http"
                            }
                            response.errorBody()?.close()
                        }
                        continue
                    } else {
                        val payload = task.toApiRequest(remoteUserId)
                        if (task.backendTaskId == null) {
                            val response = api.crearTarea(payload)
                            if (!response.isSuccessful) {
                                guardarError(task, correo, "HTTP ${response.code()}", response.code() == 409)
                                failures++
                                if (response.code() == 409) {
                                    conflicts++
                                    failureMessage = "conflict"
                                } else {
                                    failureMessage = "http"
                                }
                                response.errorBody()?.close()
                                continue
                            }
                            response.body()
                        } else {
                            val response = api.actualizarTarea(
                                task.backendTaskId,
                                task.toApiPatch()
                            )
                            if (!response.isSuccessful) {
                                guardarError(task, correo, "HTTP ${response.code()}", response.code() == 409)
                                failures++
                                if (response.code() == 409) {
                                    conflicts++
                                    failureMessage = "conflict"
                                } else {
                                    failureMessage = "http"
                                }
                                response.errorBody()?.close()
                                continue
                            }
                            response.body()
                        }
                    }

                    if (responseTask?.id.isNullOrBlank()) {
                        guardarError(task, correo, "respuesta inesperada", false)
                        failures++
                        failureMessage = "invalid"
                    } else {
                        database.tareaDao().actualizarEstadoSync(
                            task.id, correo, requireNotNull(responseTask?.id), false, null
                        )
                        synchronized++
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IOException) {
                    guardarError(task, correo, "sin conexión", false)
                    failures++
                    failureMessage = "network"
                } catch (error: JsonParseException) {
                    guardarError(task, correo, "respuesta inesperada", false)
                    failures++
                    failureMessage = "invalid"
                } catch (error: IllegalStateException) {
                    guardarError(task, correo, "respuesta inesperada", false)
                    failures++
                    failureMessage = "invalid"
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IllegalStateException) {
            marcarErrorPendientes(correo, "configuración de API")
            failures++
            failureMessage = "configuration"
        } catch (error: IllegalArgumentException) {
            marcarErrorPendientes(correo, "configuración de API")
            failures++
            failureMessage = "configuration"
        } catch (error: IOException) {
            marcarErrorPendientes(correo, "sin conexión")
            failures++
            failureMessage = "network"
        } catch (error: JsonParseException) {
            marcarErrorPendientes(correo, "respuesta inesperada")
            failures++
            failureMessage = "invalid"
        }

        val pending = contarPendientes(correo)
        val message = when {
            pending == 0 -> "success"
            conflicts > 0 -> "conflict"
            failures > 0 -> failureMessage
            else -> "pending"
        }
        SyncSummary(synchronized, pending, conflicts, message).also(::emitSyncStatus)
    }

    private fun emitSyncStatus(summary: SyncSummary) {
        mainHandler.post { syncStatusListener(summary) }
    }

    private fun guardarError(
        task: TareaEntity,
        correo: String,
        message: String,
        conflict: Boolean
    ) {
        database.tareaDao().actualizarEstadoSync(
            task.id,
            correo,
            task.backendTaskId,
            true,
            if (conflict) "Conflicto HTTP 409" else message
        )
    }

    private fun marcarErrorPendientes(correo: String, message: String) {
        database.tareaDao().buscarPendientes(correo).forEach { task ->
            guardarError(task, correo, message, false)
        }
    }

    private fun contarPendientes(correo: String): Int =
        database.tareaDao().buscarPendientes(correo).size +
            database.tareaDao().obtenerEliminacionesPendientes(correo).size

    private fun TareaEntity.toApiRequest(userId: String) = CrearTareaRequest(
        title = titulo,
        userId = userId,
        description = descripcion,
        completed = completada,
        fechaHora = fechaHora,
        estado = estado,
        prioridad = prioridad.uppercase(Locale.ROOT),
        categoria = categoria,
        groupId = groupId,
        assigneeIds = assigneeIds.toUuidList()
    )

    private fun TareaEntity.toApiPatch() = ActualizarTareaRequest(
        title = titulo,
        description = descripcion,
        completed = completada,
        fechaHora = fechaHora,
        estado = estado,
        prioridad = prioridad.uppercase(Locale.ROOT),
        categoria = categoria,
        groupId = groupId,
        assigneeIds = assigneeIds.toUuidList()
    )

    private fun String.toUuidList(): List<String> =
        split(',').map(String::trim).filter(String::isNotEmpty)
}
