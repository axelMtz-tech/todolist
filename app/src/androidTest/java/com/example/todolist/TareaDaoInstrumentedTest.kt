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
        createUser("ana@example.com")
        createUser("luis@example.com")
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
        createUser("ana@example.com")
        createUser("luis@example.com")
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
                descripcion = "",
                groupId = null,
                assigneeIds = ""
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
                descripcion = "Actualizada",
                groupId = null,
                assigneeIds = ""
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
        createUser("ana@example.com")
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
        ).addMigrations(AppDatabase.MIGRATION_4_5, AppDatabase.MIGRATION_5_6).build()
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
            assertTrue(migratedTask.syncPending)
            assertEquals(null, migratedTask.backendTaskId)
            assertEquals("", migratedTask.assigneeIds)
        } finally {
            migratedDatabase.close()
            context.deleteDatabase(databaseName)
        }

    }

    @Test
    fun assignmentChangesAreStoredLocallyAndRemainQueuedForSync() {
        createUser("ana@example.com")
        val taskId = insertTask(
            "Tarea compartida",
            "ana@example.com",
            EstadoTarea.PENDIENTE,
            "Media",
            1
        ).toInt()
        val groupId = "dc6b6ce2-6d3c-4c48-bdf0-ef06b5fa4286"
        val memberId = "41927e60-4db4-4d81-a363-9391163a28e2"

        assertEquals(
            1,
            database.tareaDao().actualizarTarea(
                id = taskId,
                correo = "ana@example.com",
                titulo = "Tarea compartida",
                fechaHora = "2026-11-09",
                completada = false,
                estado = EstadoTarea.PENDIENTE.name,
                prioridad = "Media",
                categoria = "Escuela",
                descripcion = "Con descripción local",
                groupId = groupId,
                assigneeIds = memberId
            )
        )

        val updated = database.tareaDao().buscarPorId(taskId, "ana@example.com")
            ?: throw AssertionError("La tarea debe seguir en Room.")
        assertEquals(groupId, updated.groupId)
        assertEquals(memberId, updated.assigneeIds)
        assertTrue(updated.syncPending)
    }

    @Test
    fun tasksRequireAnExistingOwnerAndAreRemovedWithThatAccount() {
        createUser("ana@example.com")
        try {
            insertTask("Sin usuario", "inexistente@example.com", EstadoTarea.PENDIENTE, "Baja", 1)
            throw AssertionError("La base debe rechazar propietarios inexistentes.")
        } catch (_: SQLiteConstraintException) {
            // Expected: the owner foreign key rejects this row.
        }

        insertTask("Tarea de Ana", "ana@example.com", EstadoTarea.PENDIENTE, "Baja", 1)
        assertEquals(1, database.usuarioDao().eliminarPorCorreo("ana@example.com"))
        assertTrue(
            database.tareaDao().buscarTareas(
                "ana@example.com",
                true,
                null,
                "",
                OrdenTareas.RECIENTES.name
            ).isEmpty()
        )
    }

    @Test
    fun databaseRejectsInvalidTaskFieldsEvenIfRepositoryIsBypassed() {
        createUser("ana@example.com")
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
    fun localAuthenticationStoresOnlyPasswordHashAndChecksCredentials() {
        val repository = AuthRepository(database)
        try {
            var registered: Result<UsuarioEntity>? = null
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
            assertEquals("ana@example.com", user.correo)
            assertFalse(user.contrasenaHash.contains("clave-segura-123"))
            assertFalse(user.contrasenaSalt.contains("clave-segura-123"))

            var authentication: Result<UsuarioEntity?>? = null
            val loginLatch = CountDownLatch(1)
            repository.autenticar("ana@example.com", "clave-segura-123".toCharArray()) {
                authentication = it
                loginLatch.countDown()
            }
            assertTrue(loginLatch.await(10, TimeUnit.SECONDS))
            assertEquals(user.id, authentication?.getOrThrow()?.id)

            var rejected: Result<UsuarioEntity?>? = null
            val rejectedLatch = CountDownLatch(1)
            repository.autenticar("ana@example.com", "incorrecta".toCharArray()) {
                rejected = it
                rejectedLatch.countDown()
            }
            assertTrue(rejectedLatch.await(10, TimeUnit.SECONDS))
            assertEquals(null, rejected?.getOrThrow())
        } finally {
            repository.close()
        }
    }


    private fun createUser(email: String) {
        database.usuarioDao().insertar(
            UsuarioEntity(
                nombre = email.substringBefore("@"),
                correo = email,
                contrasenaSalt = "salt",
                contrasenaHash = "hash"
            )
        )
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
