##TodoList

-- ¿Qué es y para qué sirve?--

TodoList es una app desarrollada en Android Studio y esta diseñada para resolver una problemática muy común para todos, la organización del tiempo.

La Aplicación Permite:

- Registrar Usuarios
- Iniciar / Cerrar Sesión 
- Crear / Editar / Eliminar Tareas
- Clasificar tareas por Categorías
- Configurar Preferencias 


-- Requisitos Previos de Desarrollo --

1. Version de Android Studio: Rabbit 2 // 2026.2.2



-- Configuración Para Pruebas e Instalación

- Clonar Repositorio en Android Studio: https://github.com/axelMtz-tech/todolist .
- Descargar Archivos Para el Servidor y Seguir los pasos del README.md ubicado en esa carpeta.
- Ingresar a la dirección del servidor según la Ip asignada por la red Ejemplo: http://192.x.x.x:3000/users para asegurar la connexion del servidor.
- Después modifica el archivo en la Linea donde se encuentra la constante para la URL desde donde muestra la Ip (Solamente Cambia la Ip por la que te asigno la red).
- Guarda Cambios

- Después dirigirte al apartado de build, se despliega un pequeño menu selecciona Generate Bundles or APKs y seleccionas APKs, se generara el APK una vez generado te aparece un recuadro o caja de dialogo donde te aparece la palabra locate que si lo presionas te lleva a la ubicación del archivo que puedes enviar a un dispositivo móvil.


-- Arquitectura y Componentes --

1.
Pantallas y Vistas (Capa UI / Activities):
◦
MainActivity: Maneja la pantalla de Inicio de Sesión.
◦
RegistroActivity: Gestiona el flujo de creación de nuevas cuentas.
◦
TareasActivity: Pantalla principal que muestra el listado interactivo, tarjetas de tareas (MaterialCardView), diálogo flotante (BottomSheetDialog) y escucha eventos de los sensores físicos (Acelerómetro, Sensor de Luz y Giroscopio).
◦
ConfiguracionActivity: Ajustes de usuario (modo oscuro, idioma, notificaciones) y diagnóstico de red HTTP.
2.
Lógica de Presentación (ViewModel /  TareasViewModel.kt):
◦
Administra y expone el estado reactivo de la interfaz utilizando LiveData (búsquedas en vivo, filtros por estado, ordenamiento por prioridad/fecha y control de papelera) sin tocar la base de datos ni la red directamente.
3.
Capa de Dominio y Repositorio ( TareaRepository.kt /  AuthRepository.kt):
◦
Implementa la estrategia Offline-First. Coordina de forma transparente las operaciones locales en Room DB con la sincronización en el servidor backend en hilos de fondo (Executors y coroutines), permitiendo que la app funcione con o sin conexión a internet.
4.
Base de Datos Local ( AppDatabase.kt / Room DB v6):
◦
Define la base de datos SQLite local db_todolist, las entidades TareaEntity y UsuarioEntity, las consultas dinámicas en TareaDao (búsquedas, ordenamiento, papelera con eliminada = 1) y los triggers SQL de validación.
5.
Conexión de Red HTTP (com.example.todolist.api):
◦
RetrofitProvider: Instancia el cliente HTTP Retrofit 2 con GsonConverterFactory.
◦
TodoApiService: Define los 6 endpoints REST (GET, POST, PATCH, DELETE para usuarios y tareas).
◦
TodoApiRepository: Encapsula la comunicación de red y traduce respuestas HTTP a excepciones tipadas (ApiHttpException).
◦
ApiModels: Objetos DTO de transferencia de datos de la API.
6.
Preferencias del Usuario ( AppSettingsRepository.kt &  LocalPreferences.kt):
◦
Gestiona el guardado asíncrono del Modo Oscuro, idioma y notificaciones mediante Jetpack PreferencesDataStore y SharedPreferences.



-- Modelo De Datos --

El apartado de Tareas Guarda:
Titulo
Descripción
Estado
Prioridad
Categoría

El Apartado de Usuarios Guarda:
id
Nombre Completo
Correo
Photo URL

-- Sensores Aplicados --
Giroscopio 
Cambio de color claro a oscuro dependiendo la luz del sensor
Eliminación de tareas por agitación.   





