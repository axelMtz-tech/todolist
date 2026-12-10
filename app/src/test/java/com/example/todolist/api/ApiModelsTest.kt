package com.example.todolist.api

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiModelsTest {
    private val gson = Gson()

    @Test
    fun loginUsesNameAndPasswordAndDoesNotExpectAToken() {
        val request = JsonParser.parseString(
            gson.toJson(InicioSesionRequest(name = "Ana", password = "test-password"))
        ).asJsonObject
        val response = gson.fromJson(
            """{"success":true}""",
            InicioSesionApiResponse::class.java
        )

        assertEquals("Ana", request.get("name").asString)
        assertEquals("test-password", request.get("password").asString)
        assertFalse(request.has("email"))
        assertTrue(response.success)
        assertNull(response.access)
    }

    @Test
    fun parsesUuidUserAndBackendTaskFields() {
        val user = gson.fromJson(
            """{            "id":"2d2b564d-3e1a-4675-8a08-03b429fc5be1","name":"Ana","email":"ana@example.test"}""",
            UsuarioApi::class.java
        )
        val task = gson.fromJson(
            """
                {
                  "id":"25c558bc-964b-46de-a4e0-f942fd22bd60",
                  "title":"Preparar entrega",
                  "userId":"2d2b564d-3e1a-4675-8a08-03b429fc5be1",
                  "description":"Revisar el documento",
                  "completed":false,
                  "fechaHora":"2026-12-05T12:00:00Z",
                  "estado":"PENDIENTE",
                  "prioridad":"MEDIA",
                  "categoria":"Escuela",
                  "groupId":null,
                  "assigneeIds":[]
                }
            """.trimIndent(),
            TareaApi::class.java
        )

        assertEquals("2d2b564d-3e1a-4675-8a08-03b429fc5be1", user.id)
        assertEquals("ana@example.test", user.email)
        assertEquals("25c558bc-964b-46de-a4e0-f942fd22bd60", task.id)
        assertEquals("2d2b564d-3e1a-4675-8a08-03b429fc5be1", task.userId)
        assertEquals("Preparar entrega", task.title)
        assertEquals("PENDIENTE", task.estado)
        assertEquals("MEDIA", task.prioridad)
        assertEquals("Escuela", task.categoria)
    }

    @Test
    fun serializesTaskAssignmentsAndParsesUuidGroupsAndMembers() {
        val group = gson.fromJson(
            """
                {
                  "id":"dc6b6ce2-6d3c-4c48-bdf0-ef06b5fa4286",
                  "name":"Diseño",
                  "userId":"2d2b564d-3e1a-4675-8a08-03b429fc5be1",
                  "memberIds":["41927e60-4db4-4d81-a363-9391163a28e2"]
                }
            """.trimIndent(),
            GrupoApi::class.java
        )
        val request = JsonParser.parseString(
            gson.toJson(
                CrearTareaRequest(
                    title = "Revisar entrega",
                    userId = "2d2b564d-3e1a-4675-8a08-03b429fc5be1",
                    groupId = group.id,
                    assigneeIds = group.memberIds
                )
            )
        ).asJsonObject

        assertEquals("dc6b6ce2-6d3c-4c48-bdf0-ef06b5fa4286", group.id)
        assertEquals("Diseño", group.name)
        assertEquals(group.id, request.get("groupId").asString)
        assertEquals(
            "41927e60-4db4-4d81-a363-9391163a28e2",
            request.getAsJsonArray("assigneeIds").single().asString
        )
        assertTrue(request.get("userId").asString.contains("-"))
    }

    @Test
    fun patchSerializationKeepsNullGroupToClearAnExistingAssignment() {
        val request = JsonParser.parseString(
            GsonBuilder().serializeNulls().create().toJson(
                ActualizarTareaRequest(groupId = null, assigneeIds = emptyList())
            )
        ).asJsonObject

        assertTrue(request.has("groupId"))
        assertTrue(request.get("groupId").isJsonNull)
        assertTrue(request.getAsJsonArray("assigneeIds").isEmpty)
    }
}
