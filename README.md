# Lista de tareas (Android)

Aplicación Android en Kotlin para administrar tareas y preferencias. La interfaz se implementa con Activities y layouts XML; las tareas y cuentas locales usan Room, las preferencias usan Preferences DataStore y el proyecto incluye un cliente Retrofit/Gson.

## Funciones

- Registro e inicio de sesión local, y tareas asociadas a la cuenta.
- CRUD local de tareas con descripción opcional (hasta 500 caracteres), validación de título, prioridad, categoría y estados pendiente, en progreso y completada.
- Papelera local: eliminar mueve una tarea a estado restaurable; desde la papelera se puede restaurar o eliminar definitivamente.
- Búsqueda, filtros, orden, barra de progreso y opción para ocultar tareas completadas.
- Preferencias persistentes: tema, idioma, notificaciones y visibilidad de tareas completadas.
- **Control por movimiento** en la pantalla de tareas: al activarlo, el acelerómetro detecta una sacudida para enfocar aleatoriamente una tarea pendiente visible; el giroscopio detecta una rotación rápida para recorrer las tareas pendientes visibles. La tarea enfocada se resalta y no cambia su estado automáticamente. El panel muestra lecturas de ambos sensores y su disponibilidad. Si falta uno, la acción del otro sensor sigue disponible; si faltan ambos, la función informa que no puede activarse. No requiere permisos. Las lecturas se detienen al salir de la pantalla.

## Estructura principal

- `TareasActivity.kt`, `TareasViewModel.kt`, `TareaRepository.kt`: presentación, filtros y operaciones de tareas.
- `AppDatabase.kt`, `TareaValidator.kt`: persistencia Room y validación.
- `AppSettingsRepository.kt`, `ConfiguracionActivity.kt`: preferencias persistentes y configuración.
- `api/`: modelos, servicio Retrofit y repositorio HTTP.
- `MotionGestureDetector.kt`: umbrales y enfriamiento de gestos, aislados para pruebas unitarias.

## Descripción y papelera de tareas

Cada tarea puede incluir una descripción opcional de hasta 500 caracteres, que se conserva en Room y aparece en su tarjeta. Eliminar una tarea la marca en la papelera en lugar de borrar la fila; desde **Abrir papelera** se puede restaurar o confirmar su eliminación permanente. La papelera y las tareas activas siguen asociadas a la cuenta local. Las migraciones Room 4→5 y 5→6 conservan las tareas existentes, añaden la descripción/papelera y preparan el estado de sincronización, respectivamente.

## Compilar y probar

En Windows, desde la raíz del proyecto:

```powershell
$env:TODO_API_BASE_URL = "http://<host-de-pruebas>:3000/"
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat connectedDebugAndroidTest
```

La prueba instrumentada requiere un dispositivo o emulador conectado. El APK de depuración se genera en `app/build/outputs/apk/debug/app-debug.apk`. Instalarlo y probar el control con un teléfono físico permite verificar los sensores reales; un emulador puede no proporcionar ambas lecturas.

## API y persistencia local

Room es la fuente de las tareas locales y caché de escritura; Preferences DataStore conserva ajustes. Al crear, editar, mover a papelera, restaurar o eliminar definitivamente, el cambio local se guarda primero. Las tareas se envían después con `POST/PATCH/DELETE /tasks`; si no hay red, la respuesta es inesperada o hay HTTP 409, Room conserva el cambio pendiente y lo reintenta al abrir Tareas, al modificar una tarea o desde **Configuración > Tareas > Reintentar sincronización pendiente**. La papelera no existe en el contrato remoto: mover una tarea a papelera la elimina remotamente y restaurarla crea otra tarea remota; los borrados permanentes pendientes quedan en una cola local hasta confirmarse.

Para vincular la cuenta, el registro intenta `POST /users`; también se puede verificar manualmente desde Configuración: busca el usuario por `GET /users`, envía `POST /auth/login` con `{name,password}` y consulta `GET /users/{id}/tasks`. Tras el login correcto, conserva solo el UUID del usuario remoto (nunca contraseña ni token), y el botón de reintento sincroniza las operaciones Room pendientes. En el editor de tareas se pueden seleccionar grupos y miembros remotos; Configuración permite listar y crear grupos.

Los IDs de usuario y tarea del backend son UUID en forma de String. El login responde `{success:boolean}` y puede incluir `access`, pero no se emite ni utiliza un token de autorización. `GET /users` y las rutas de tareas no están protegidas por el backend: el login solo verifica credenciales y no restringe el acceso posterior. No uses este servidor en producción ni en redes no confiables.

La URL no se incluye en el repositorio. Antes de compilar, configura la URL base del backend (debe terminar en `/`) mediante `TODO_API_BASE_URL` o `-PtodoApiBaseUrl=...`. La variante `debug` permite HTTP para el servidor local de pruebas; HTTP expone la contraseña sin cifrado y debe usarse solo en una red confiable. No se fuerza HTTPS en LAN debug. La variante `release` no permite HTTP. El backend no está incluido aquí.

## Evidencia pendiente para la entrega

La compilación y las pruebas unitarias se pueden ejecutar con los comandos anteriores. La consulta en vivo requiere una URL configurada y una cuenta del backend; este repositorio Android no incluye el servicio Node/Express/Prisma, y el backend no implementa autorización/token. La instalación y demostración de acelerómetro/giroscopio requieren un dispositivo físico; deben comprobarse y documentarse manualmente. También deben reunirse por separado las evidencias del APK instalado y de los requisitos de colaboración de Git (ramas, commits y PR por integrante); no se certifican desde este repositorio.
