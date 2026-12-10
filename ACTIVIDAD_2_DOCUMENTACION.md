<!-- cover -->
# ACTIVIDAD 2
## Cliente HTTP para TODO List

**Universidad Tecnológica del Norte de Aguascalientes**  
**Asignatura:** Desarrollo de Aplicaciones Móviles  
**Tema:** Cliente HTTP  
**Docente:** Gerardo Martínez Martínez  
**Estudiante:** ____________________________________  
**Grupo:** _________________________________________  
**Fecha:** _________________________________________

<!-- pagebreak -->

# 1. Objetivo

Preparar la aplicación TODO List para comunicarse con un servidor HTTP mediante una API REST. El cliente Android usa Kotlin, Retrofit y Gson para enviar solicitudes, recibir JSON y revisar los códigos de respuesta.

El proyecto Android incluye una capa cliente Retrofit para el backend existente de TODO List. El backend no está incluido en este repositorio. La sección 4 documenta el contrato real conocido y distingue sus limitaciones de seguridad.

# 2. Conceptos solicitados

## 2.1 ¿Qué es la arquitectura cliente-servidor?

Es una forma de dividir el trabajo entre dos partes. El cliente, en este caso la aplicación Android, solicita información o una operación. El servidor recibe la solicitud, valida permisos y datos, consulta o modifica la base de datos y devuelve una respuesta. La aplicación no debe conectarse directamente a la base de datos del servidor.

## 2.2 ¿Qué es HTTP y cuál es su función?

HTTP es un protocolo de comunicación de tipo solicitud-respuesta. El cliente indica un método, una ruta, encabezados y, cuando se necesita, un cuerpo con datos. El servidor responde con un código de estado y, normalmente, un cuerpo con JSON.

## 2.3 ¿Qué diferencias existen entre HTTP y HTTPS?

HTTP transmite los datos sin cifrado de transporte. HTTPS utiliza TLS para cifrar la comunicación y autenticar el servidor. Para enviar contraseñas o tokens se debe usar HTTPS; no se deben enviar credenciales por HTTP en producción.

## 2.4 ¿Qué es una API REST?

Es una interfaz web organizada alrededor de recursos, por ejemplo `users` y `tasks`. Usa métodos HTTP para consultar o modificar esos recursos. En este backend, `GET /users` lista usuarios y `GET /users/{id}/tasks` consulta las tareas asociadas a un usuario.

## 2.5 ¿Qué diferencia existe entre GET, POST, PUT, PATCH y DELETE?

| Método | Uso común | Ejemplo |
|---|---|---|
| `GET` | Consultar un recurso sin modificarlo | `GET /tasks` |
| `POST` | Crear un recurso o iniciar una operación | `POST /tasks` |
| `PUT` | Reemplazar los datos de un recurso existente | `PUT /tasks/15` |
| `PATCH` | Cambiar solo algunos campos | `PATCH /tasks/15` |
| `DELETE` | Eliminar un recurso | `DELETE /tasks/15` |

El backend actual usa `PATCH` para actualizaciones parciales de usuarios y tareas.

## 2.6 ¿Qué es JSON y por qué se utiliza?

JSON es un formato de texto para representar datos con pares de nombre y valor, listas y objetos. Es legible y ampliamente compatible. Gson convierte el JSON recibido a objetos Kotlin y convierte objetos Kotlin a JSON para enviarlos.

Ejemplo:

```json
{
  "id": 15,
  "titulo": "Preparar entrega",
  "completada": false,
  "estado": "PENDIENTE"
}
```

## 2.7 ¿Qué función desempeñan los encabezados HTTP?

Los encabezados transportan metadatos de la solicitud o respuesta. Algunos ejemplos:

- `Content-Type: application/json`: el cuerpo contiene JSON.
- `Accept: application/json`: el cliente espera JSON.
- `Authorization: Bearer <token>`: es un mecanismo común, pero el backend de este proyecto no emite ni utiliza tokens Bearer.

Las contraseñas no deben aparecer en registros. El backend actual no implementa autorización para restringir el acceso a sus rutas.

## 2.8 ¿Qué significan los códigos HTTP 200, 201, 400, 401, 404 y 500?

| Código | Significado | Ejemplo |
|---|---|---|
| `200 OK` | Operación correcta | Consulta o actualización exitosa |
| `201 Created` | Recurso creado | Tarea registrada |
| `400 Bad Request` | Solicitud inválida | Falta un campo requerido |
| `401 Unauthorized` | No hay autenticación válida | Token ausente o vencido |
| `404 Not Found` | No se encontró el recurso | ID de tarea inexistente |
| `500 Internal Server Error` | Error inesperado del servidor | Fallo al procesar una operación |

El cliente debe revisar `isSuccessful` y `code()`; no debe asumir que una solicitud funcionó solo porque Retrofit no lanzó una excepción. En el backend de este proyecto, un rechazo de login puede ser HTTP `200` con `success:false`.

## 2.9 ¿Qué es Retrofit y qué ventajas ofrece?

Retrofit es una biblioteca para Android que transforma una interfaz Kotlin anotada en un cliente HTTP. Las anotaciones (`@GET`, `@POST`, `@Body`, `@Path`) describen las rutas y los parámetros. Un convertidor como Gson procesa el JSON. Las funciones `suspend` permiten invocar la red sin bloquear el hilo principal.

## 2.10 ¿Por qué no realizar peticiones HTTP en el hilo principal?

Una conexión puede tardar por la red o por el servidor. Si bloquea el hilo principal, la interfaz deja de responder y Android puede mostrar un error ANR (Application Not Responding). Las llamadas suspendidas de Retrofit realizan el trabajo de red de forma asíncrona; la pantalla debe llamarlas desde una corrutina ligada a su ciclo de vida.

# 3. Implementación en Android Studio

## Paso 1. Dependencias

El proyecto administra versiones en `gradle/libs.versions.toml`. Se agregaron Retrofit y el convertidor Gson:

```toml
[versions]
retrofit = "2.11.0"
gson = "2.11.0"

[libraries]
retrofit = { group = "com.squareup.retrofit2", name = "retrofit", version.ref = "retrofit" }
retrofit-converter-gson = { group = "com.squareup.retrofit2", name = "converter-gson", version.ref = "retrofit" }
```

En `app/build.gradle.kts`:

```kotlin
dependencies {
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
}
```

Después de modificar dependencias, Android Studio debe sincronizar Gradle.

## Paso 2. Permiso de Internet

En `app/src/main/AndroidManifest.xml`, el permiso se declara antes de `<application>`:

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

Este permiso no muestra una ventana de autorización al usuario. La variante debug permite HTTP para el backend local de pruebas; HTTP no cifra credenciales y debe limitarse a una red de prueba confiable. La variante release no permite tráfico HTTP sin cifrar.

## Paso 3. Modelos de datos

**Archivo:** `app/src/main/java/com/example/todolist/api/ApiModels.kt`

Los modelos reflejan el contrato del backend. Los IDs de usuarios y tareas son UUID representados como `String`. Las credenciales de login usan `{name, password}`; la respuesta `{success}` no es un token ni autoriza las solicitudes posteriores.

```kotlin
package com.example.todolist.api

data class UsuarioApi(
    val id: String,
    val name: String,
    val email: String,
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

data class InicioSesionApiResponse(val success: Boolean, val access: String? = null)

data class TareaApi(
    val id: String,
    val title: String,
    val userId: String,
    val description: String? = null,
    val completed: Boolean? = null,
    val fechaHora: String? = null,
    val estado: String? = null,
    val prioridad: String? = null,
    val categoria: String? = null
)
```

## Paso 4. Interfaz de comunicación

**Archivo:** `app/src/main/java/com/example/todolist/api/TodoApiService.kt`

Las rutas de esta interfaz corresponden al contrato del backend de la sección 4. `Response<T>` permite revisar el código HTTP y el cuerpo recibido.

```kotlin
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

    @POST("auth/login")
    suspend fun iniciarSesion(
        @Body request: InicioSesionRequest
    ): Response<InicioSesionApiResponse>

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
}
```

## Paso 5. Configurar Retrofit

**Archivo:** `app/src/main/java/com/example/todolist/api/RetrofitProvider.kt`

```kotlin
package com.example.todolist.api

import com.example.todolist.BuildConfig
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object RetrofitProvider {
    val service: TodoApiService by lazy {
        val baseUrl = validarBaseUrl(BuildConfig.TODO_API_BASE_URL)
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TodoApiService::class.java)
    }

    internal fun validarBaseUrl(baseUrl: String): String {
        val normalized = baseUrl.trim()
        require(normalized.isNotEmpty())
        val uri = java.net.URI(normalized)
        val path = uri.path.orEmpty()
        require(
            (uri.scheme.equals("http", ignoreCase = true) ||
                uri.scheme.equals("https", ignoreCase = true)) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null &&
                path.endsWith('/')
        )
        return normalized
    }
}
```

La URL se recibe en `BuildConfig.TODO_API_BASE_URL`; se configura con la variable de entorno `TODO_API_BASE_URL` o la propiedad Gradle `-PtodoApiBaseUrl=...`, y debe terminar con `/`. La app mantiene HTTP para el servidor local de pruebas; la variante debug permite cleartext, pero HTTP no cifra credenciales y solo debe usarse en una red confiable. La variante release no permite HTTP.

## Paso 6. Consumir la API

**Archivo:** `app/src/main/java/com/example/todolist/api/TodoApiRepository.kt`

Este repositorio centraliza las llamadas del contrato actual. No construye encabezados Bearer porque el servidor no ofrece autorización por token:

```kotlin
package com.example.todolist.api

import retrofit2.Response

class TodoApiRepository(
    private val service: TodoApiService = RetrofitProvider.service
) {
    suspend fun registrar(request: RegistroUsuarioRequest): Response<UsuarioApi> =
        service.registrar(request)

    suspend fun obtenerUsuarios(): Response<List<UsuarioApi>> =
        service.obtenerUsuarios()

    suspend fun iniciarSesion(request: InicioSesionRequest): Response<InicioSesionApiResponse> =
        service.iniciarSesion(request)

    suspend fun obtenerTareas(userId: String): Response<List<TareaApi>> =
        service.obtenerTareas(userId)
}
```

La acción de Configuración normaliza el correo (`trim` y minúsculas), busca el usuario por `GET /users`, envía `POST /auth/login` con el `name` encontrado y la contraseña, y solo si `success` es `true` consulta `GET /users/{id}/tasks`. La respuesta se revisa antes de mostrarse; los estados HTTP, credenciales incorrectas, lista vacía y fallos de conexión tienen mensajes distintos. El objeto `access`, si aparece, no se interpreta ni se guarda como token.

```kotlin
import java.io.IOException

lifecycleScope.launch {
    val usersResponse = todoApiRepository.obtenerUsuarios()
    if (!usersResponse.isSuccessful) {
        mostrarError("HTTP ${usersResponse.code()}")
        return@launch
    }
    val user = usersResponse.body()
        ?.firstOrNull { it.email.trim().equals(correo.trim(), ignoreCase = true) }
        ?: return@launch
    val login = todoApiRepository.iniciarSesion(
        InicioSesionRequest(name = user.name, password = password)
    )
    if (!login.isSuccessful || login.body()?.success != true) return@launch
    val response = todoApiRepository.obtenerTareas(user.id)
    if (!response.isSuccessful) {
        val detail = response.errorBody()?.string()
        mostrarError("HTTP ${response.code()}: ${detail ?: "Error del servidor"}")
        return@launch
    }

    val tareas = response.body()
        ?: throw IOException("El servidor respondió sin una lista de tareas.")
    mostrarTareas(tareas)
}
```

La consulta de tareas sigue siendo de solo lectura, pero el login exitoso vincula el UUID remoto con la cuenta local (sin guardar contraseña ni token). El registro local intenta `POST /users`; si el backend no está disponible, la cuenta local se conserva y puede vincularse después desde Configuración. El CRUD de tareas continúa escribiendo primero en Room y sincroniza de forma asíncrona con el backend.

# 4. Contrato conocido del backend

Este contrato se contrastó con la documentación del backend Node/Express/Prisma existente. El servidor no está dentro de este repositorio Android; la app usa los nombres y rutas siguientes.

## 4.1 Consideraciones generales

- Los IDs de usuario y tarea son UUID en forma de `String`.
- Las solicitudes y respuestas usan JSON.
- El backend no implementa autenticación/autorización para proteger las rutas. `GET /users` expone la lista de usuarios, y conocer un ID permite consultar/modificar recursos sin token.
- `POST /auth/login` solo comprueba `{name,password}` y devuelve `{success:boolean}`. Puede incluir `access`, pero no es un token de autorización y Android no lo utiliza.
- El servidor local conocido usa HTTP. La variante debug de Android permite HTTP para esta integración local; HTTP no cifra credenciales, así que úsalo solo en una red de pruebas confiable. La variante release no permite cleartext.
- El servidor guarda la contraseña con hash, pero eso no cifra su transmisión por HTTP.

## 4.2 Usuarios y login

| Método | Ruta | Respuesta |
|---|---|---|
| `POST` | `/users` | `201` con `{id,name,email,photoUrl}` |
| `GET` | `/users` | `200` con la lista de usuarios |
| `GET` | `/users/{id}` | `200` con el usuario o `404` |
| `PATCH` | `/users/{id}` | `200` con el usuario actualizado |
| `DELETE` | `/users/{id}` | `204` |
| `POST` | `/auth/login` | `200` con `{success:true|false}` |

Registro usa `{name,email,password,photoUrl}`; `photoUrl` puede ser `""`. Para el login, Android obtiene el usuario por email y envía el `name` del usuario:

```json
{
  "name": "Ana",
  "password": "contraseña"
}
```

Respuesta válida:

```json
{ "success": true }
```

Una respuesta HTTP `200` con `success:false` representa credenciales rechazadas; no se espera un token.

## 4.3 Tareas

| Método | Ruta | Respuesta |
|---|---|---|
| `GET` | `/users/{id}/tasks` | `200` con tareas del usuario (propias, asignadas o de sus grupos) |
| `POST` | `/tasks` | `201` con la tarea creada |
| `PATCH` | `/tasks/{id}` | `200` con la tarea actualizada |
| `DELETE` | `/tasks/{id}` | `204` |

El cuerpo de creación requiere `title` y `userId`; opcionalmente admite `description`, `completed`, `groupId`, `assigneeIds`, `fechaHora`, `estado`, `prioridad` y `categoria`. `PATCH` acepta campos editables parciales. La respuesta de tarea incluye `id`, `title`, `description`, `completed`, `fechaHora`, `estado`, `prioridad`, `categoria`, `userId`, `groupId` y `assigneeIds`.

Ejemplo abreviado:

```json
{
  "id": "uuid-de-tarea",
  "title": "Preparar entrega",
  "userId": "uuid-de-usuario",
  "completed": false,
  "fechaHora": "",
  "estado": "PENDIENTE",
  "prioridad": "MEDIA",
  "categoria": ""
}
```

Estados aceptados: `PENDIENTE`, `EN_PROGRESO`, `COMPLETADA`; `completed` debe coincidir con `COMPLETADA`. `fechaHora` admite vacío o fecha ISO; la prioridad es una etiqueta no vacía, con `MEDIA` por defecto. Los campos extendidos permiten conservar los datos de las tareas de la app.

## 4.4 Grupos y asignaciones

| Método | Ruta | Uso |
|---|---|---|
| `GET` | `/groups` | Listar grupos |
| `POST` | `/groups` | Crear un grupo con `{name,userId}` |
| `PATCH` | `/groups/{id}` | Actualizar campos del grupo |
| `DELETE` | `/groups/{id}` | Eliminar un grupo |

Los IDs de grupo, miembro y asignación son UUID representados como `String`. Android interpreta los grupos con `id`, `name` y, si están presentes, `memberIds` o `members`. El panel de Configuración permite listar/crear grupos; el editor de tareas permite seleccionar un `groupId` y varios `assigneeIds`, que se envían en POST/PATCH de tareas. No se asume una ruta de membresía separada porque el contrato disponible no especifica una.

## 4.5 Caché, reintentos y papelera

Room es la fuente local. Cada operación de tarea actualiza primero Room y deja `syncPending` hasta que el servidor responda con éxito; los errores de red, cuerpos inesperados y conflictos HTTP 409 se muestran como estado y conservan la tarea para reintento desde Configuración o al volver a abrir Tareas. La cola de borrados definitivos conserva el UUID remoto aunque la fila local se haya eliminado. Los HTTP 404 al borrar se consideran ya eliminados.

El backend no define estado de papelera: al mover una tarea a la papelera se usa `DELETE /tasks/{id}`; al restaurarla, si ese borrado ya se confirmó, se crea una nueva tarea remota con `POST /tasks`. La descripción, prioridad, categoría, estado y asignaciones locales se conservan.

**Límite de seguridad:** el login no otorga autorización; el servidor no valida propiedad de las tareas con una sesión. El verificador Android usa el login solo para validar credenciales y luego consulta por UUID. No debe interpretarse como protección de datos ni desplegarse como una API privada/segura.

# 5. Cómo ejecutar y probar

1. Abrir el proyecto Android y configurar `TODO_API_BASE_URL` con la URL base HTTP local del backend (terminada en `/`); no incluir credenciales en la URL.
2. Ejecutar `testDebugUnitTest` y compilar `assembleDebug`.
3. En **Configuración > Tareas**, elegir **Verificar API y consultar tareas** e ingresar el correo y la contraseña de una cuenta registrada en el backend.
4. La app normaliza el correo, busca el usuario por `GET /users`, envía `POST /auth/login` con `{name,password}` y, si `success` es `true`, consulta `GET /users/{id}/tasks` y vincula el UUID remoto a la cuenta local. Muestra carga, errores HTTP/red, rechazo de credenciales, lista vacía o títulos/estados de tareas.
5. Desde **Configuración > Tareas**, se pueden reintentar operaciones pendientes y listar/crear grupos. En el editor de tareas, los grupos y usuarios remotos se pueden asignar a una tarea.

La URL configurada y una cuenta válida del backend son necesarias para obtener éxito. El backend no forma parte de este repositorio Android; sin esos recursos se pueden verificar compilación, pruebas unitarias y manejo de respuestas, pero no una respuesta HTTP real.

# 6. Estado y limitación del proyecto

La aplicación usa Room para las cuentas y tareas locales; Retrofit conecta el CRUD visible con el backend usando sincronización local-first y reintentos. La contraseña solo se transmite en registro/login y no se conserva; el `access` opcional no se utiliza como token. Los grupos se listan/crean desde Configuración y se asignan con `groupId`/`assigneeIds` al guardar tareas. El backend tampoco protege las rutas con autenticación/token.
