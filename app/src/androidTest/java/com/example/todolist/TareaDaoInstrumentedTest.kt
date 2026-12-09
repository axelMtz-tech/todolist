package com.example.todolist

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.example.todolist.api.GuardarTareaRequest
import com.example.todolist.api.InicioSesionRequest
import com.example.todolist.api.InicioSesionResponse
import com.example.todolist.api.RegistroUsuarioRequest
import com.example.todolist.api.TareaApi
import com.example.todolist.api.TodoApiRepository
import com.example.todolist.api.TodoApiService
import com.example.todolist.api.UsuarioApi
import retrofit2.Response

@RunWith(AndroidJUnit4::class)
class TareaDaoInstrumentedTest {
    private lateinit var database: AppDatabase

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    AppDatabase.createTaskValidationTriggers(db)
                }
            })
            .build()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun taskQuerySearchAndFiltersAreScopedToTheSignedInUser() {
        insertTask("Diseñar prototipo", "ana@example.com", EstadoTarea.EN_PROGRESO, "Alta", 10)
        insertTask("Leer diseño", "ana@example.com", EstadoTarea.PENDIENTE, "Media", 20)
        insertTask("Diseñar reporte", "luis@example.com", EstadoTarea.PENDIENTE, "Alta", 30)

        val allAnaTasks = database.tareaDao().buscarTareas(
            correo = "ana@example.com",
            mostrarCompletadas = true,
            estado = null,
            busqueda = "",
            orden = OrdenTareas.RECIENTES.name
        )
        assertEquals(listOf("Leer diseño", "Diseñar prototipo"), allAnaTasks.map { it.titulo })

        val onlyInProgress = database.tareaDao().buscarTareas(
            correo = "ana@example.com",
            mostrarCompletadas = true,
            estado = EstadoTarea.EN_PROGRESO.name,
            busqueda = "DISEÑAR",
            orden = OrdenTareas.PRIORIDAD.name
        )
        assertEquals(listOf("Diseñar prototipo"), onlyInProgress.map { it.titulo })
        assertTrue(allAnaTasks.none { it.propietarioEmail == "luis@example.com" })
    }

    @Test
    fun updatesAndDeletesCannotChangeAnotherUsersTasks() {
        val taskId = insertTask(
            "Tarea privada",
            "ana@example.com",
            EstadoTarea.PENDIENTE,
            "Media",
            1
        )

        assertEquals(
            0,
            database.tareaDao().actualizarTarea(
                id = taskId.toInt(),
                correo = "luis@example.com",
                titulo = "Modificada",
                fechaHora = "2026-11-09",
                completada = false,
                estado = EstadoTarea.PENDIENTE.name,
                prioridad = "Media",
                categoria = "Escuela",
                descripcion = ""
            )
        )
        assertEquals(
            1,
            database.tareaDao().actualizarTarea(
                id = taskId.toInt(),
                correo = "ana@example.com",
                titulo = "Tarea privada",
                fechaHora = "2026-11-09",
                completada = false,
                estado = EstadoTarea.PENDIENTE.name,
                prioridad = "Media",
                categoria = "Escuela",
                descripcion = "Actualizada"
            )
        )
        assertEquals(
            "Actualizada",
            database.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES.name
            ).single().descripcion
        )
        assertEquals(0, database.tareaDao().moverAPapelera(taskId.toInt(), "luis@example.com"))
        assertEquals(1, database.tareaDao().moverAPapelera(taskId.toInt(), "ana@example.com"))
        assertEquals(0, database.tareaDao().eliminarDefinitivamente(taskId.toInt(), "luis@example.com"))
        assertEquals(1, database.tareaDao().restaurarTarea(taskId.toInt(), "ana@example.com"))
        assertEquals(1, database.tareaDao().moverAPapelera(taskId.toInt(), "ana@example.com"))
        assertEquals(1, database.tareaDao().eliminarDefinitivamente(taskId.toInt(), "ana@example.com"))
    }

    @Test
    fun taskDescriptionIsStoredSearchedAndDeletedTasksCanBeRestored() {
        val taskId = database.tareaDao().insertarTarea(
            TareaEntity(
                titulo = "Preparar entrega",
                fechaHora = "2026-11-09",
                completada = false,
                estado = EstadoTarea.PENDIENTE.name,
                prioridad = "Media",
                categoria = "Escuela",
                propietarioEmail = "ana@example.com",
                descripcion = "Revisar el informe final"
            )
        ).toInt()

        assertEquals(
            "Revisar el informe final",
            database.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "informe",
                OrdenTareas.RECIENTES.name
            ).single().descripcion
        )
        assertEquals(1, database.tareaDao().moverAPapelera(taskId, "ana@example.com"))
        assertTrue(
            database.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES.name
            ).isEmpty()
        )
        val deletedTask = database.tareaDao().buscarPapelera(
            "ana@example.com",
            "informe",
            OrdenTareas.RECIENTES.name
        ).single()
        assertEquals("Revisar el informe final", deletedTask.descripcion)
        assertEquals(1, database.tareaDao().restaurarTarea(taskId, "ana@example.com"))
        assertEquals(
            taskId,
            database.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES.name
            ).single().id
        )
    }

    @Test
    fun migrationFromVersionFourKeepsTasksAndAddsDefaultDescriptionAndActiveState() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "migration-v4-test.db"
        context.deleteDatabase(databaseName)
        val oldDatabase = SQLiteDatabase.openOrCreateDatabase(
            context.getDatabasePath(databaseName),
            null
        )
        oldDatabase.execSQL(
            """
            CREATE TABLE usuarios (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                nombre TEXT NOT NULL,
                correo TEXT NOT NULL,
                contrasenaSalt TEXT NOT NULL,
                contrasenaHash TEXT NOT NULL
            )
            """.trimIndent()
        )
        oldDatabase.execSQL("CREATE UNIQUE INDEX index_usuarios_correo ON usuarios(correo)")
        oldDatabase.execSQL(
            """
            CREATE TABLE tabla_tareas (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                titulo TEXT NOT NULL,
                fechaHora TEXT NOT NULL,
                completada INTEGER NOT NULL,
                estado TEXT NOT NULL DEFAULT 'PENDIENTE',
                prioridad TEXT NOT NULL,
                categoria TEXT NOT NULL,
                propietarioEmail TEXT,
                createdAt INTEGER NOT NULL DEFAULT 0,
                FOREIGN KEY(propietarioEmail) REFERENCES usuarios(correo) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        oldDatabase.execSQL(
            "CREATE INDEX index_tabla_tareas_propietarioEmail_estado_createdAt " +
                "ON tabla_tareas(propietarioEmail, estado, createdAt)"
        )
        oldDatabase.execSQL(
            """
            INSERT INTO usuarios (nombre, correo, contrasenaSalt, contrasenaHash)
            VALUES ('Ana', 'ana@example.com', 'salt', 'hash')
            """.trimIndent()
        )
        oldDatabase.execSQL(
            """
            INSERT INTO tabla_tareas
                (titulo, fechaHora, completada, estado, prioridad, categoria, propietarioEmail, createdAt)
            VALUES ('Tarea existente', '2026-11-09', 0, 'PENDIENTE', 'Media', 'Escuela',
                    'ana@example.com', 123)
            """.trimIndent()
        )
        oldDatabase.version = 4
        oldDatabase.close()

        val migratedDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseName
        ).addMigrations(AppDatabase.MIGRATION_4_5).build()
        try {
            val migratedTask = migratedDatabase.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES.name
            ).single()
            assertEquals("Tarea existente", migratedTask.titulo)
            assertEquals("", migratedTask.descripcion)
            assertFalse(migratedTask.eliminada)
        } finally {
            migratedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun tasksCanBeCachedWithoutPersistingLocalAccounts() {
        insertTask("Tarea del servidor", "ana@example.com", EstadoTarea.PENDIENTE, "Baja", 1)
        val cachedTasks = database.tareaDao().buscarTareas(
            "ana@example.com",
            true,
            null,
            "",
            OrdenTareas.RECIENTES.name
        )
        assertEquals("Tarea del servidor", cachedTasks.single().titulo)
        val users = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'usuarios'"
        )
        try {
            assertFalse(users.moveToFirst())
        } finally {
            users.close()
        }
    }

    @Test
    fun migrationRemovesLocalAccountsAndPreservesCachedTasks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "db_todolist_migration_test"
        context.deleteDatabase(databaseName)
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.parentFile?.mkdirs()
        val oldDatabase = SQLiteDatabase.openOrCreateDatabase(databaseFile, null)
        oldDatabase.execSQL(
            """
            CREATE TABLE usuarios (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                nombre TEXT NOT NULL,
                correo TEXT NOT NULL,
                contrasenaSalt TEXT NOT NULL,
                contrasenaHash TEXT NOT NULL
            )
            """.trimIndent()
        )
        oldDatabase.execSQL("CREATE UNIQUE INDEX index_usuarios_correo ON usuarios(correo)")
        oldDatabase.execSQL(
            """
            CREATE TABLE tabla_tareas (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                titulo TEXT NOT NULL,
                fechaHora TEXT NOT NULL,
                completada INTEGER NOT NULL,
                estado TEXT NOT NULL DEFAULT 'PENDIENTE',
                prioridad TEXT NOT NULL,
                categoria TEXT NOT NULL,
                propietarioEmail TEXT,
                createdAt INTEGER NOT NULL DEFAULT 0,
                serverId TEXT,
                FOREIGN KEY(propietarioEmail) REFERENCES usuarios(correo) ON UPDATE NO ACTION
                    ON DELETE CASCADE
            )
            """.trimIndent()
        )
        oldDatabase.execSQL(
            "CREATE INDEX index_tabla_tareas_propietarioEmail_estado_createdAt " +
                "ON tabla_tareas(propietarioEmail, estado, createdAt)"
        )
        oldDatabase.execSQL(
            "INSERT INTO usuarios (nombre, correo, contrasenaSalt, contrasenaHash) " +
                "VALUES ('Ana', 'ana@example.com', 'salt', 'hash')"
        )
        oldDatabase.execSQL(
            """
            INSERT INTO tabla_tareas
                (id, titulo, fechaHora, completada, estado, prioridad, categoria,
                 propietarioEmail, createdAt, serverId)
            VALUES
                (7, 'Tarea conservada', '', 0, 'PENDIENTE', 'Media', 'General',
                 'ana@example.com', 123, 'server-task-7')
            """.trimIndent()
        )
        oldDatabase.version = 5
        oldDatabase.close()

        val migratedDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseName
        ).addMigrations(*AppDatabase.migrations())
            .allowMainThreadQueries()
            .build()
        try {
            val task = migratedDatabase.tareaDao().buscarTarea(7, "ana@example.com")
            assertEquals("Tarea conservada", task?.titulo)
            assertEquals("server-task-7", task?.serverId)
            assertEquals(123L, task?.createdAt)
            val users = migratedDatabase.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'usuarios'"
            )
            try {
                assertFalse(users.moveToFirst())
            } finally {
                users.close()
            }
        } finally {
            migratedDatabase.close()
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun databaseRejectsInvalidTaskFieldsEvenIfRepositoryIsBypassed() {
        try {
            database.tareaDao().insertarTarea(
                TareaEntity(
                    titulo = " ",
                    fechaHora = "2026-11-09",
                    completada = false,
                    estado = EstadoTarea.COMPLETADA.name,
                    prioridad = "Urgente",
                    categoria = "Escuela",
                    propietarioEmail = "ana@example.com"
                )
            )
            throw AssertionError("El trigger debe rechazar tareas inválidas.")
        } catch (_: SQLiteConstraintException) {
            // Expected: database constraints also protect writes outside the UI.
        }
    }

    @Test
    fun authenticationUsesServerUserAndLoginContracts() {
        val service = FakeTodoApiService()
        val repository = AuthRepository(TodoApiRepository(service))
        try {
            var registered: Result<UsuarioApi>? = null
            val registerLatch = CountDownLatch(1)
            repository.registrar(
                "Ana Torres",
                " ANA@EXAMPLE.COM ",
                "clave-segura-123".toCharArray()
            ) {
                registered = it
                registerLatch.countDown()
            }
            assertTrue(registerLatch.await(10, TimeUnit.SECONDS))
            val user = registered?.getOrThrow() ?: throw AssertionError("El registro no devolvió usuario.")
            assertEquals("ana@example.com", user.email)
            assertEquals("user-ana", user.id)
            assertEquals("", service.registrationRequest?.photoUrl)
            assertNoLocalUsersTable()

            var authentication: Result<UsuarioApi>? = null
            val loginLatch = CountDownLatch(1)
            repository.autenticar("ana@example.com", "clave-segura-123".toCharArray()) {
                authentication = it
                loginLatch.countDown()
            }
            assertTrue(loginLatch.await(10, TimeUnit.SECONDS))
            assertEquals(user.id, authentication?.getOrThrow()?.id)
            assertEquals("Ana Torres", service.loginRequest?.name)
            assertEquals("clave-segura-123", service.loginRequest?.password)
            assertNoLocalUsersTable()

            service.loginSuccess = false
            var rejected: Result<UsuarioApi>? = null
            val rejectedLatch = CountDownLatch(1)
            repository.autenticar("ana@example.com", "incorrecta".toCharArray()) {
                rejected = it
                rejectedLatch.countDown()
            }
            assertTrue(rejectedLatch.await(10, TimeUnit.SECONDS))
            assertTrue(rejected?.isFailure == true)
        } finally {
            repository.close()
        }
    }

    @Test
    fun taskRepositoryUsesServerCrudAndKeepsLocalOnlyFields() {
        val service = FakeTodoApiService()
        val repository = TareaRepository(database, "user-ana", TodoApiRepository(service))
        val email = "ana@example.com"
        try {
            var created: Result<Unit>? = null
            val createLatch = CountDownLatch(1)
            repository.insertar(
                TareaEntity(
                    titulo = "Entregar proyecto",
                    fechaHora = "2026-11-28",
                    completada = false,
                    prioridad = "Alta",
                    categoria = "Escuela",
                    propietarioEmail = email
                )
            ) {
                created = it
                createLatch.countDown()
            }
            assertTrue(createLatch.await(10, TimeUnit.SECONDS))
            created?.getOrThrow()

            val local = database.tareaDao().tareasDeUsuario(email).single()
            assertEquals("task-1", local.serverId)
            assertEquals("user-ana", service.createdTaskRequest?.userId)
            assertTrue(service.createdTaskRequest?.fechaHora?.matches(
                Regex("""2026-11-28T\d{2}:\d{2}:\d{2}\.\d{3}(?:Z|[+-]\d{2}:\d{2})""")
            ) == true)
            assertEquals(EstadoTarea.PENDIENTE.name, service.createdTaskRequest?.estado)
            assertEquals("Alta", service.createdTaskRequest?.prioridad)
            assertEquals("Escuela", service.createdTaskRequest?.categoria)
            assertEquals("Entregar proyecto", service.serverTasks.single().title)

            var updated: Result<Unit>? = null
            val updateLatch = CountDownLatch(1)
            repository.actualizar(
                local.copy(
                    titulo = "Proyecto entregado",
                    completada = true,
                    estado = EstadoTarea.COMPLETADA.name
                )
            ) {
                updated = it
                updateLatch.countDown()
            }
            assertTrue(updateLatch.await(10, TimeUnit.SECONDS))
            updated?.getOrThrow()
            assertEquals(service.createdTaskRequest?.fechaHora, service.updatedTaskRequest?.fechaHora)
            assertEquals(EstadoTarea.COMPLETADA.name, service.updatedTaskRequest?.estado)
            assertEquals("Alta", service.updatedTaskRequest?.prioridad)
            assertEquals("Escuela", service.updatedTaskRequest?.categoria)

            var synchronized: Result<List<TareaEntity>>? = null
            val syncLatch = CountDownLatch(1)
            repository.sincronizar(email, true, null, "", OrdenTareas.RECIENTES) {
                synchronized = it
                syncLatch.countDown()
            }
            assertTrue(syncLatch.await(10, TimeUnit.SECONDS))
            val syncedTask = synchronized?.getOrThrow()?.single()
            assertEquals("Proyecto entregado", syncedTask?.titulo)
            assertEquals(EstadoTarea.COMPLETADA.name, syncedTask?.estado)
            assertEquals(service.createdTaskRequest?.fechaHora, syncedTask?.fechaHora)
            assertEquals("Alta", syncedTask?.prioridad)
            assertEquals("Escuela", syncedTask?.categoria)

            service.includeTaskMetadata = false
            var legacySynchronized: Result<List<TareaEntity>>? = null
            val legacySyncLatch = CountDownLatch(1)
            repository.sincronizar(email, true, null, "", OrdenTareas.RECIENTES) {
                legacySynchronized = it
                legacySyncLatch.countDown()
            }
            assertTrue(legacySyncLatch.await(10, TimeUnit.SECONDS))
            val legacyTask = legacySynchronized?.getOrThrow()?.single()
            assertEquals(EstadoTarea.COMPLETADA.name, legacyTask?.estado)
            assertEquals(service.createdTaskRequest?.fechaHora, legacyTask?.fechaHora)
            assertEquals("Alta", legacyTask?.prioridad)
            assertEquals("Escuela", legacyTask?.categoria)

            var deleted: Result<Unit>? = null
            val deleteLatch = CountDownLatch(1)
            repository.eliminar(local.id, email) {
                deleted = it
                deleteLatch.countDown()
            }
            assertTrue(deleteLatch.await(10, TimeUnit.SECONDS))
            deleted?.getOrThrow()
            assertTrue(service.serverTasks.isEmpty())
            assertEquals(null, database.tareaDao().buscarTarea(local.id, email))
        } finally {
            repository.close()
        }
    }

    @Test
    fun serverDefaultsAreMappedToValidLocalTaskValues() {
        val service = FakeTodoApiService().apply {
            serverTasks.add(
                TareaApi(
                    id = "task-default",
                    title = "Tarea remota",
                    userId = "user-ana",
                    completed = false,
                    fechaHora = "",
                    estado = EstadoTarea.PENDIENTE.name,
                    prioridad = "MEDIA",
                    categoria = ""
                )
            )
        }
        val repository = TareaRepository(database, "user-ana", TodoApiRepository(service))
        var result: Result<List<TareaEntity>>? = null
        val latch = CountDownLatch(1)
        try {
            repository.sincronizar(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES
            ) {
                result = it
                latch.countDown()
            }
            assertTrue(latch.await(10, TimeUnit.SECONDS))
            val task = result?.getOrThrow()?.single()
            assertEquals("Media", task?.prioridad)
            assertEquals("General", task?.categoria)
            assertEquals("", task?.fechaHora)
            assertEquals(EstadoTarea.PENDIENTE.name, task?.estado)
            assertFalse(task?.completada ?: true)
        } finally {
            repository.close()
        }
    }

    private class FakeTodoApiService : TodoApiService {
        var user = UsuarioApi("user-ana", "Ana Torres", "ana@example.com")
        var loginRequest: InicioSesionRequest? = null
        var loginSuccess = true
        var registrationRequest: RegistroUsuarioRequest? = null
        val serverTasks = mutableListOf<TareaApi>()
        var createdTaskRequest: GuardarTareaRequest? = null
        var updatedTaskRequest: GuardarTareaRequest? = null
        var includeTaskMetadata = true

        override suspend fun registrar(request: RegistroUsuarioRequest): Response<UsuarioApi> {
            registrationRequest = request
            user = UsuarioApi("user-ana", request.name, request.email, request.photoUrl)
            return Response.success(user)
        }

        override suspend fun obtenerUsuarios(): Response<List<UsuarioApi>> =
            Response.success(listOf(user))

        override suspend fun iniciarSesion(
            request: InicioSesionRequest
        ): Response<InicioSesionResponse> {
            loginRequest = request
            return Response.success(InicioSesionResponse(loginSuccess))
        }

        override suspend fun obtenerTareas(userId: String): Response<List<TareaApi>> =
            Response.success(serverTasks.map { task ->
                if (includeTaskMetadata) task else task.copy(
                    fechaHora = null,
                    estado = null,
                    prioridad = null,
                    categoria = null
                )
            })

        override suspend fun crearTarea(request: GuardarTareaRequest): Response<TareaApi> {
            createdTaskRequest = request
            return Response.success(
                TareaApi(
                    id = "task-${serverTasks.size + 1}",
                    title = request.title,
                    userId = request.userId.orEmpty(),
                    description = request.description,
                    completed = request.completed,
                    fechaHora = request.fechaHora,
                    estado = request.estado,
                    prioridad = request.prioridad,
                    categoria = request.categoria
                ).also(serverTasks::add)
            )
        }

        override suspend fun actualizarTarea(
            id: String,
            request: GuardarTareaRequest
        ): Response<TareaApi> {
            val index = serverTasks.indexOfFirst { it.id == id }
            updatedTaskRequest = request
            val updated = serverTasks[index].copy(
                title = request.title,
                completed = request.completed,
                fechaHora = request.fechaHora,
                estado = request.estado,
                prioridad = request.prioridad,
                categoria = request.categoria
            )
            serverTasks[index] = updated
            return Response.success(updated)
        }

        override suspend fun eliminarTarea(id: String): Response<Unit> {
            serverTasks.removeAll { it.id == id }
            return Response.success(Unit)
        }
    }


    private fun assertNoLocalUsersTable() {
        val users = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'usuarios'"
        )
        try {
            assertFalse(users.moveToFirst())
        } finally {
            users.close()
        }
    }

    private fun insertTask(
        title: String,
        owner: String,
        status: EstadoTarea,
        priority: String,
        createdAt: Long
    ): Long = database.tareaDao().insertarTarea(
        TareaEntity(
            titulo = title,
            fechaHora = "2026-11-09",
            completada = status == EstadoTarea.COMPLETADA,
            estado = status.name,
            prioridad = priority,
            categoria = "Escuela",
            propietarioEmail = owner,
            createdAt = createdAt
        )
    )
}
