package com.example.todolist

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.bottomsheet.BottomSheetDialog
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.io.IOException

class TareasActivity : AppCompatActivity(), SensorEventListener {
    private lateinit var correoUsuario: String
    private lateinit var nombreUsuario: String
    private lateinit var viewModel: TareasViewModel
    private lateinit var contenedorTareas: LinearLayout
    private lateinit var tvProgreso: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvVacio: TextView
    private lateinit var appSettingsRepository: AppSettingsRepository
    private lateinit var btnModoMovimiento: MaterialButton
    private lateinit var tvEstadoMovimiento: TextView
    private lateinit var tvTareaEnfoque: TextView
    private lateinit var sensorManager: SensorManager
    private var accelerometer: Sensor? = null
    private var gyroscope: Sensor? = null
    private var motionSensorsEnabled = false
    private var sensorListenersRegistered = false
    private var accelerometerListening = false
    private var gyroscopeListening = false
    private var lastSensorUiUpdateNanos = 0L
    private var accelerometerReading = "sin lectura"
    private var gyroscopeReading = "sin lectura"
    private var motionFeedback = "Control desactivado."
    private var tareasVisibles: List<TareaEntity> = emptyList()
    private var tareaEnfoqueId: Int? = null
    private val gestureDetector = MotionGestureDetector()
    private var filtroActual: EstadoTarea? = null
    private var mostrandoPapelera = false

    override fun onCreate(savedInstanceState: Bundle?) {
        LocalPreferences.applyTheme(this)
        super.onCreate(savedInstanceState)

        correoUsuario = LocalPreferences.email(this)
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        if (correoUsuario.isBlank()) {
            volverAlLogin()
            return
        }

        setContentView(R.layout.activity_tareas)
        nombreUsuario = LocalPreferences.name(this)
            ?.takeIf { it.isNotBlank() }
            ?: correoUsuario.substringBefore("@").ifBlank { "Usuario" }
        val database = AppDatabase.obtenerBaseDatos(this)
        val applicationContext = applicationContext
        val taskOwnerEmail = correoUsuario
        viewModel = ViewModelProvider(
            this,
            TareasViewModel.Factory(
                TareaRepository(database) {
                    LocalPreferences.backendUserId(applicationContext, taskOwnerEmail)
                }
            )
        )[TareasViewModel::class.java]
        appSettingsRepository = AppSettingsRepository(this)

        contenedorTareas = findViewById(R.id.contenedorTareas)
        tvProgreso = findViewById(R.id.tvProgresoTareas)
        progressBar = findViewById(R.id.progressBarTareas)
        tvVacio = findViewById(R.id.tvListaVacia)
        btnModoMovimiento = findViewById(R.id.btnModoMovimiento)
        tvEstadoMovimiento = findViewById(R.id.tvEstadoMovimiento)
        tvTareaEnfoque = findViewById(R.id.tvTareaEnfoque)
        sensorManager = checkNotNull(getSystemService(SensorManager::class.java)) {
            "El servicio de sensores no está disponible."
        }
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        findViewById<TextView>(R.id.tvSaludoUsuario).text = "Hola, $nombreUsuario 👋"
        findViewById<TextView>(R.id.tvFechaActual).text =
            DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        findViewById<ImageView>(R.id.btnIrAConfiguracion).setOnClickListener {
            startActivity(Intent(this, ConfiguracionActivity::class.java))
        }
        findViewById<FloatingActionButton>(R.id.fabCrearTarea).setOnClickListener {
            mostrarDialogoTarea()
        }
        configurarModoMovimiento()

        configurarFiltros()
        configurarBusquedaYOrden()
        configurarPapelera()
        viewModel.tareas.observe(this) { renderizarTareas(it) }
        viewModel.error.observe(this) { error ->
            if (!error.isNullOrBlank()) {
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                viewModel.limpiarError()
            }
        }
        viewModel.syncStatus.observe(this) { status ->
            val label = when (status.message) {
                "loading" -> getString(R.string.task_sync_loading)
                "success" -> getString(R.string.task_sync_success, status.synchronized)
                "account" -> if (status.pending > 0) {
                    getString(R.string.api_sync_unlinked)
                } else {
                    ""
                }
                "conflict" -> getString(R.string.api_sync_conflict, status.conflicts)
                "network" -> getString(R.string.task_sync_network, status.pending)
                "invalid" -> getString(R.string.task_sync_invalid, status.pending)
                "configuration" -> getString(R.string.api_configuration_error)
                "http" -> getString(R.string.task_sync_http, status.pending)
                else -> if (status.pending > 0) {
                    getString(R.string.api_sync_pending, status.pending)
                } else {
                    ""
                }
            }
            findViewById<TextView>(R.id.tvEstadoSyncTareas).text = label
        }
        lifecycleScope.launch {
            appSettingsRepository.settings.collect { settings ->
                viewModel.definirVisibilidadCompletadas(settings.showCompleted)
            }
        }
        viewModel.iniciar(correoUsuario)
    }

    override fun onResume() {
        super.onResume()
        if (motionSensorsEnabled) registrarSensoresMovimiento()
        if (::viewModel.isInitialized) {
            viewModel.refrescar()
        }
    }

    override fun onPause() {
        desregistrarSensoresMovimiento()
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!motionSensorsEnabled) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                accelerometerReading = String.format(
                    Locale.getDefault(),
                    "%.1f, %.1f, %.1f m/s²",
                    x,
                    y,
                    z
                )
                if (gestureDetector.detectShake(x, y, z, event.timestamp / 1_000_000L)) {
                    seleccionarTareaAleatoria()
                }
            }
            Sensor.TYPE_GYROSCOPE -> {
                gyroscopeReading = String.format(
                    Locale.getDefault(),
                    "%.1f, %.1f, %.1f rad/s",
                    x,
                    y,
                    z
                )
                if (gestureDetector.detectRotation(x, y, z, event.timestamp / 1_000_000L)) {
                    recorrerTareasPendientes()
                }
            }
        }

        if (event.timestamp - lastSensorUiUpdateNanos >= 250_000_000L) {
            lastSensorUiUpdateNanos = event.timestamp
            actualizarEstadoMovimiento()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun volverAlLogin() {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }
        )
        finish()
    }

    private fun configurarModoMovimiento() {
        btnModoMovimiento.setOnClickListener {
            if (motionSensorsEnabled) {
                motionSensorsEnabled = false
                desregistrarSensoresMovimiento()
                motionFeedback = "Control desactivado."
                btnModoMovimiento.setText(R.string.motion_enable)
            } else {
                if (accelerometer == null && gyroscope == null) {
                    motionFeedback = "Este dispositivo no tiene acelerómetro ni giroscopio."
                    actualizarEstadoMovimiento()
                    return@setOnClickListener
                }
                motionSensorsEnabled = true
                btnModoMovimiento.setText(R.string.motion_disable)
                registrarSensoresMovimiento()
            }
            actualizarEstadoMovimiento()
        }
        actualizarEstadoMovimiento()
    }

    private fun registrarSensoresMovimiento() {
        if (sensorListenersRegistered || !motionSensorsEnabled) return
        accelerometerListening = accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        } ?: false
        gyroscopeListening = gyroscope?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        } ?: false
        sensorListenersRegistered = accelerometerListening || gyroscopeListening
        if (!sensorListenersRegistered) {
            motionSensorsEnabled = false
            btnModoMovimiento.setText(R.string.motion_enable)
            motionFeedback = "No fue posible iniciar los sensores disponibles."
        } else {
            val unavailable = buildList {
                if (!accelerometerListening) add("acelerómetro")
                if (!gyroscopeListening) add("giroscopio")
            }
            motionFeedback = if (unavailable.isEmpty()) {
                "Activo: sacude para elegir una tarea y gira el teléfono para recorrer pendientes."
            } else {
                "Activo con disponibilidad parcial; no disponible: ${unavailable.joinToString()}."
            }
        }
        actualizarEstadoMovimiento()
    }

    private fun desregistrarSensoresMovimiento() {
        if (sensorListenersRegistered) {
            sensorManager.unregisterListener(this)
            sensorListenersRegistered = false
        }
        accelerometerListening = false
        gyroscopeListening = false
    }

    private fun seleccionarTareaAleatoria() {
        val pendientes = tareasVisibles.filter { it.estado == EstadoTarea.PENDIENTE.name }
        val siguiente = if (pendientes.size > 1) {
            pendientes.filter { it.id != tareaEnfoqueId }.randomOrNull()
        } else {
            pendientes.firstOrNull()
        }
        if (siguiente == null) {
            motionFeedback = "Sacudida detectada; no hay tareas pendientes visibles."
            actualizarEstadoMovimiento()
            return
        }
        tareaEnfoqueId = siguiente.id
        motionFeedback = "Sacudida detectada: tarea seleccionada al azar."
        renderizarTareas(tareasVisibles)
        actualizarEstadoMovimiento()
    }

    private fun recorrerTareasPendientes() {
        val pendientes = tareasVisibles.filter { it.estado == EstadoTarea.PENDIENTE.name }
        if (pendientes.isEmpty()) {
            motionFeedback = "Giro detectado; no hay tareas pendientes visibles."
            actualizarEstadoMovimiento()
            return
        }
        val currentIndex = pendientes.indexOfFirst { it.id == tareaEnfoqueId }
        val next = pendientes[(currentIndex + 1) % pendientes.size]
        tareaEnfoqueId = next.id
        motionFeedback = "Giro detectado: tarea pendiente siguiente."
        renderizarTareas(tareasVisibles)
        actualizarEstadoMovimiento()
    }

    private fun actualizarEstadoMovimiento() {
        if (!::tvEstadoMovimiento.isInitialized) return
        val unavailable = buildList {
            if ((motionSensorsEnabled && !accelerometerListening) ||
                (!motionSensorsEnabled && accelerometer == null)
            ) {
                add("acelerómetro")
            }
            if ((motionSensorsEnabled && !gyroscopeListening) ||
                (!motionSensorsEnabled && gyroscope == null)
            ) {
                add("giroscopio")
            }
        }
        val availability = when {
            unavailable.isEmpty() -> "Acelerómetro y giroscopio disponibles."
            unavailable.size == 2 -> "No hay sensores de movimiento disponibles."
            else -> "No disponible: ${unavailable.joinToString()}."
        }
        tvEstadoMovimiento.text = buildString {
            append(motionFeedback)
            append('\n')
            append(availability)
            append("\nAcelerómetro: ")
            append(if (motionSensorsEnabled) accelerometerReading else "desactivado")
            append("\nGiroscopio: ")
            append(if (motionSensorsEnabled) gyroscopeReading else "desactivado")
        }
        actualizarTareaEnfoque()
    }

    private fun actualizarTareaEnfoque() {
        val task = tareasVisibles.firstOrNull { it.id == tareaEnfoqueId }
        tvTareaEnfoque.text = task?.let { "Tarea en enfoque: ${it.titulo}" }
            ?: "Tarea en enfoque: ninguna"
    }

    private fun configurarFiltros() {
        val opciones = listOf(
            Triple(R.id.btnFiltroTodas, null, "Todas"),
            Triple(R.id.btnFiltroPendientes, EstadoTarea.PENDIENTE, "Pendientes"),
            Triple(R.id.btnFiltroEnProgreso, EstadoTarea.EN_PROGRESO, "En progreso"),
            Triple(R.id.btnFiltroCompletadas, EstadoTarea.COMPLETADA, "Completadas")
        )
        opciones.forEach { (id, estado, _) ->
            findViewById<MaterialButton>(id).setOnClickListener {
                filtroActual = estado
                opciones.forEach { (buttonId, buttonState, _) ->
                    val button = findViewById<MaterialButton>(buttonId)
                    val selected = buttonState == filtroActual
                    button.backgroundTintList = ColorStateList.valueOf(
                        Color.parseColor(if (selected) "#4F46E5" else "#E2E8F0")
                    )
                    button.setTextColor(Color.parseColor(if (selected) "#FFFFFF" else "#334155"))
                }
                viewModel.filtrarPor(filtroActual)
            }
        }
    }

    private fun configurarBusquedaYOrden() {
        val search = findViewById<TextInputEditText>(R.id.etBuscarTareas)
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                viewModel.buscar(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        val options = listOf("Más recientes", "Prioridad", "Título")
        val adapter = android.widget.ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            options
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        findViewById<android.widget.Spinner>(R.id.spOrdenTareas).apply {
            this.adapter = adapter
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    viewModel.ordenarPor(
                        when (position) {
                            1 -> OrdenTareas.PRIORIDAD
                            2 -> OrdenTareas.TITULO
                            else -> OrdenTareas.RECIENTES
                        }
                    )
                }
            }
        }
    }

    private fun configurarPapelera() {
        findViewById<MaterialButton>(R.id.btnPapeleraTareas).setOnClickListener {
            mostrandoPapelera = !mostrandoPapelera
            findViewById<MaterialButton>(R.id.btnPapeleraTareas).setText(
                if (mostrandoPapelera) R.string.task_trash_close else R.string.task_trash_open
            )
            findViewById<View>(R.id.contenedorFiltrosTareas).visibility =
                if (mostrandoPapelera) View.GONE else View.VISIBLE
            findViewById<View>(R.id.spOrdenTareas).visibility =
                if (mostrandoPapelera) View.GONE else View.VISIBLE
            findViewById<FloatingActionButton>(R.id.fabCrearTarea).visibility =
                if (mostrandoPapelera) View.GONE else View.VISIBLE
            viewModel.definirPapelera(mostrandoPapelera)
        }
    }

    private fun renderizarTareas(tareas: List<TareaEntity>) {
        tareasVisibles = tareas
        if (tareas.none { it.id == tareaEnfoqueId }) tareaEnfoqueId = null
        contenedorTareas.removeAllViews()
        tvVacio.visibility = if (tareas.isEmpty()) View.VISIBLE else View.GONE
        tvVacio.text = if (mostrandoPapelera) {
            getString(R.string.task_trash_empty)
        } else if (filtroActual == null) {
            "No se encontraron tareas. Pulsa + para crear una."
        } else {
            "No hay tareas en este estado."
        }
        tareas.forEach { tarea -> contenedorTareas.addView(crearTarjetaTarea(tarea)) }

        val completadas = tareas.count { it.estado == EstadoTarea.COMPLETADA.name }
        tvProgreso.text = if (mostrandoPapelera) {
            "En papelera: ${tareas.size} tareas"
        } else {
            "Progreso: $completadas/${tareas.size} tareas visibles"
        }
        progressBar.max = tareas.size.coerceAtLeast(1)
        progressBar.progress = if (mostrandoPapelera) 0 else completadas
        if (::tvTareaEnfoque.isInitialized) actualizarTareaEnfoque()
    }

    private fun crearTarjetaTarea(tarea: TareaEntity): View {
        val card = MaterialCardView(this).apply {
            radius = dp(12).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(getColor(R.color.card_background))
            if (tarea.id == tareaEnfoqueId) {
                strokeWidth = dp(2)
                strokeColor = Color.rgb(79, 70, 229)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                if (!mostrandoPapelera) mostrarDialogoTarea(tarea)
            }
            setOnLongClickListener {
                if (mostrandoPapelera) {
                    false
                } else {
                    confirmarEliminacion(tarea)
                    true
                }
            }
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val status = MaterialButton(this).apply {
            text = etiquetaEstado(tarea.estado)
            textSize = 10f
            minWidth = 0
            setPadding(dp(8), dp(2), dp(8), dp(2))
            backgroundTintList = ColorStateList.valueOf(colorEstado(tarea.estado))
            setTextColor(Color.WHITE)
            contentDescription = "Cambiar estado de ${tarea.titulo}"
            setOnClickListener { seleccionarEstado(tarea) }
        }
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = TextView(this).apply {
            text = tarea.titulo
            textSize = 16f
            setTextColor(getColor(R.color.text_primary))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, 0, 0)
        }
        textColumn.addView(title)
        if (!mostrandoPapelera) row.addView(status)
        row.addView(textColumn)
        val description = TextView(this).apply {
            text = tarea.descripcion
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            visibility = if (tarea.descripcion.isBlank()) View.GONE else View.VISIBLE
        }
        textColumn.addView(description)
        content.addView(row)
        if (mostrandoPapelera) {
            actions.addView(taskAction("Restaurar") { restaurarTarea(tarea) })
            actions.addView(taskAction("Eliminar") {
                confirmarEliminacionDefinitiva(tarea)
            })
        } else {
            actions.addView(taskAction("Editar", textColor = Color.WHITE) {
                mostrarDialogoTarea(tarea)
            })
            actions.addView(taskAction("Eliminar", textColor = Color.WHITE) {
                confirmarEliminacion(tarea)
            })
        }
        content.addView(actions)
        card.addView(content)
        return card
    }

    private fun taskAction(
        text: String,
        textColor: Int = Color.rgb(79, 70, 229),
        onClick: () -> Unit
    ) = MaterialButton(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 10f
        minWidth = 0
        minHeight = dp(32)
        insetTop = 0
        insetBottom = 0
        setPadding(dp(5), 0, dp(5), 0)
        setTextColor(textColor)
        setOnClickListener { onClick() }
    }

    private fun seleccionarEstado(tarea: TareaEntity) {
        val estados = EstadoTarea.entries
        AlertDialog.Builder(this)
            .setTitle("Estado de la tarea")
            .setItems(estados.map { etiquetaEstado(it.name) }.toTypedArray()) { _, position ->
                guardarTarea(tarea.copy(
                    estado = estados[position].name,
                    completada = estados[position] == EstadoTarea.COMPLETADA
                ))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun mostrarDialogoTarea(tarea: TareaEntity? = null) {
        val dialog = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.dialog_crear_tarea, null)
        dialog.setContentView(view)
        view.findViewById<TextView>(R.id.tvTituloDialogoTarea).text =
            if (tarea == null) "Crear Nueva Tarea" else "Editar Tarea"
        val titleField = view.findViewById<TextInputEditText>(R.id.etTituloTarea)
        titleField.setText(tarea?.titulo.orEmpty())
        val descriptionField = view.findViewById<TextInputEditText>(R.id.etDescripcionTarea)
        descriptionField.setText(tarea?.descripcion.orEmpty())

        var priority = tarea?.prioridad ?: "Alta"
        var category = tarea?.categoria ?: "Escuela"
        var status = tarea?.estado?.let { value ->
            EstadoTarea.entries.firstOrNull { it.name == value }
        } ?: EstadoTarea.PENDIENTE
        var selectedGroupId = tarea?.groupId
        var selectedAssigneeIds = tarea?.assigneeIds.orEmpty()
            .split(',')
            .filter(String::isNotBlank)

        val groupButton = view.findViewById<MaterialButton>(R.id.btnAsignarGrupo)
        val membersButton = view.findViewById<MaterialButton>(R.id.btnAsignarMiembros)
        fun renderAssignments() {
            groupButton.text = if (selectedGroupId == null) "Grupo: ninguno" else "Grupo asignado"
            membersButton.text = "Miembros asignados: ${selectedAssigneeIds.size}"
        }
        groupButton.setOnClickListener {
            elegirGrupo(groupButton, selectedGroupId) { selectedGroupId = it; renderAssignments() }
        }
        membersButton.setOnClickListener {
            elegirMiembros(membersButton, selectedAssigneeIds) {
                selectedAssigneeIds = it
                renderAssignments()
            }
        }
        renderAssignments()

        val priorities = listOf(
            view.findViewById<MaterialButton>(R.id.btnPrioridadAlta) to "Alta",
            view.findViewById<MaterialButton>(R.id.btnPrioridadMedia) to "Media",
            view.findViewById<MaterialButton>(R.id.btnPrioridadBaja) to "Baja"
        )
        val categories = listOf(
            view.findViewById<MaterialButton>(R.id.btnCatEscuela) to "Escuela",
            view.findViewById<MaterialButton>(R.id.btnCatTrabajo) to "Trabajo",
            view.findViewById<MaterialButton>(R.id.btnCatPersonal) to "Personal"
        )
        val statuses = listOf(
            view.findViewById<MaterialButton>(R.id.btnEstadoPendiente) to EstadoTarea.PENDIENTE,
            view.findViewById<MaterialButton>(R.id.btnEstadoProgreso) to EstadoTarea.EN_PROGRESO,
            view.findViewById<MaterialButton>(R.id.btnEstadoCompletada) to EstadoTarea.COMPLETADA
        )
        fun <T> markSelection(buttons: List<Pair<MaterialButton, T>>, selected: T) {
            buttons.forEach { (button, value) -> button.alpha = if (value == selected) 1f else 0.55f }
        }
        fun renderSelections() {
            markSelection(priorities, priority)
            markSelection(categories, category)
            markSelection(statuses, status)
        }
        priorities.forEach { (button, value) ->
            button.setOnClickListener { priority = value; renderSelections() }
        }
        categories.forEach { (button, value) ->
            button.setOnClickListener { category = value; renderSelections() }
        }
        statuses.forEach { (button, value) ->
            button.setOnClickListener { status = value; renderSelections() }
        }
        renderSelections()

        view.findViewById<MaterialButton>(R.id.btnGuardarTareaDB).apply {
            text = if (tarea == null) "GUARDAR TAREA" else "GUARDAR CAMBIOS"
            setOnClickListener {
                val title = titleField.text?.toString()?.trim().orEmpty()
                if (title.isBlank()) {
                    titleField.error = "Escribe el nombre de la tarea"
                    return@setOnClickListener
                }
                if (title.length > 120) {
                    titleField.error = "El título no puede superar 120 caracteres"
                    return@setOnClickListener
                }
                val description = descriptionField.text?.toString()?.trim().orEmpty()
                if (description.length > 500) {
                    descriptionField.error = "La descripción no puede superar 500 caracteres"
                    return@setOnClickListener
                }
                val savedTask = TareaEntity(
                    id = tarea?.id ?: 0,
                    titulo = title,
                    fechaHora = tarea?.fechaHora ?: DateFormat.getDateTimeInstance(
                        DateFormat.SHORT,
                        DateFormat.SHORT
                    ).format(Date()),
                    completada = status == EstadoTarea.COMPLETADA,
                    estado = status.name,
                    prioridad = priority,
                    categoria = category,
                    propietarioEmail = correoUsuario,
                    createdAt = tarea?.createdAt ?: System.currentTimeMillis(),
                    descripcion = description,
                    backendTaskId = tarea?.backendTaskId,
                    groupId = selectedGroupId,
                    assigneeIds = selectedAssigneeIds.joinToString(","),
                    syncPending = true
                )
                if (tarea == null) {
                    viewModel.crear(savedTask) { result ->
                        completarGuardado(result, dialog, "Tarea creada")
                    }
                } else {
                    viewModel.editar(savedTask) { result ->
                        completarGuardado(result, dialog, "Tarea actualizada")
                    }
                }
                isEnabled = false
            }
        }
        dialog.show()
    }

    private fun elegirGrupo(
        button: MaterialButton,
        selectedId: String?,
        onSelected: (String?) -> Unit
    ) {
        if (LocalPreferences.backendUserId(this, correoUsuario) == null) {
            Toast.makeText(
                this,
                "Vincula primero tu cuenta del servidor en Configuración.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        button.isEnabled = false
        lifecycleScope.launch {
            try {
                val response = com.example.todolist.api.TodoApiRepository().obtenerGrupos()
                if (!response.isSuccessful) {
                    response.errorBody()?.close()
                    mostrarError(IllegalStateException("No se pudieron cargar los grupos (HTTP ${response.code()})."))
                    return@launch
                }
                val groups = response.body()
                if (groups == null || groups.any { it.id.isNullOrBlank() || it.name.isNullOrBlank() }) {
                    mostrarError(IllegalStateException("El servidor devolvió una respuesta de grupos inesperada."))
                    return@launch
                }
                val labels = listOf("Sin grupo") + groups.map { it.name.orEmpty() }
                val selectedIndex = selectedId?.let { id ->
                    groups.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(1)
                } ?: 0
                AlertDialog.Builder(this@TareasActivity)
                    .setTitle("Asignar grupo")
                    .setSingleChoiceItems(labels.toTypedArray(), selectedIndex) { dialog, index ->
                        onSelected(if (index == 0) null else groups[index - 1].id)
                        dialog.dismiss()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                mostrarError(error)
            } catch (error: IllegalArgumentException) {
                mostrarError(error)
            } catch (error: com.google.gson.JsonParseException) {
                mostrarError(IllegalStateException("El servidor devolvió una respuesta de grupos inesperada.", error))
            } catch (error: IllegalStateException) {
                mostrarError(IllegalStateException("El servidor devolvió una respuesta de grupos inesperada.", error))
            } finally {
                button.isEnabled = true
            }
        }
    }

    private fun elegirMiembros(
        button: MaterialButton,
        selectedIds: List<String>,
        onSelected: (List<String>) -> Unit
    ) {
        if (LocalPreferences.backendUserId(this, correoUsuario) == null) {
            Toast.makeText(
                this,
                "Vincula primero tu cuenta del servidor en Configuración.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        button.isEnabled = false
        lifecycleScope.launch {
            try {
                val response = com.example.todolist.api.TodoApiRepository().obtenerUsuarios()
                if (!response.isSuccessful) {
                    response.errorBody()?.close()
                    mostrarError(IllegalStateException("No se pudieron cargar los miembros (HTTP ${response.code()})."))
                    return@launch
                }
                val users = response.body()
                if (users == null || users.any {
                        it.id.isNullOrBlank() || it.name.isNullOrBlank() || it.email.isNullOrBlank()
                    }
                ) {
                    mostrarError(IllegalStateException("El servidor devolvió una respuesta de miembros inesperada."))
                    return@launch
                }
                val checked = BooleanArray(users.size) { users[it].id in selectedIds }
                AlertDialog.Builder(this@TareasActivity)
                    .setTitle("Asignar miembros")
                    .setMultiChoiceItems(
                        users.map { "${it.name.orEmpty()} (${it.email.orEmpty()})" }.toTypedArray(),
                        checked
                    ) { _, index, isChecked ->
                        checked[index] = isChecked
                    }
                    .setPositiveButton("Guardar") { _, _ ->
                        onSelected(
                            users.indices.filter { checked[it] }
                                .mapNotNull { users[it].id }
                        )
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                mostrarError(error)
            } catch (error: IllegalArgumentException) {
                mostrarError(error)
            } catch (error: com.google.gson.JsonParseException) {
                mostrarError(IllegalStateException("El servidor devolvió una respuesta de miembros inesperada.", error))
            } catch (error: IllegalStateException) {
                mostrarError(IllegalStateException("El servidor devolvió una respuesta de miembros inesperada.", error))
            } finally {
                button.isEnabled = true
            }
        }
    }

    private fun guardarTarea(tarea: TareaEntity) {
        viewModel.editar(tarea) { result ->
            result.onSuccess { viewModel.refrescar() }
                .onFailure { mostrarError(it) }
        }
    }

    private fun completarGuardado(
        result: Result<Unit>,
        dialog: BottomSheetDialog,
        successMessage: String
    ) {
        result.onSuccess {
            dialog.dismiss()
            viewModel.refrescar()
            Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show()
        }.onFailure {
            dialog.findViewById<MaterialButton>(R.id.btnGuardarTareaDB)?.isEnabled = true
            mostrarError(it)
        }
    }

    private fun confirmarEliminacion(tarea: TareaEntity) {
        AlertDialog.Builder(this)
            .setTitle("Mover a papelera")
            .setMessage("¿Quieres mover “${tarea.titulo}” a la papelera? Podrás restaurarla después.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Mover") { _, _ ->
                viewModel.eliminar(tarea.id) { result ->
                    result.onSuccess {
                        viewModel.refrescar()
                        Toast.makeText(this, "Tarea movida a la papelera", Toast.LENGTH_SHORT).show()
                    }.onFailure { mostrarError(it) }
                }
            }
            .show()
    }

    private fun restaurarTarea(tarea: TareaEntity) {
        viewModel.restaurar(tarea.id) { result ->
            result.onSuccess {
                viewModel.refrescar()
                Toast.makeText(this, "Tarea restaurada", Toast.LENGTH_SHORT).show()
            }.onFailure { mostrarError(it) }
        }
    }

    private fun confirmarEliminacionDefinitiva(tarea: TareaEntity) {
        AlertDialog.Builder(this)
            .setTitle("Eliminar definitivamente")
            .setMessage("“${tarea.titulo}” se eliminará permanentemente y no podrá restaurarse.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                viewModel.eliminarDefinitivamente(tarea.id) { result ->
                    result.onSuccess {
                        viewModel.refrescar()
                        Toast.makeText(this, "Tarea eliminada definitivamente", Toast.LENGTH_SHORT).show()
                    }.onFailure { mostrarError(it) }
                }
            }
            .show()
    }

    private fun mostrarError(error: Throwable) {
        Toast.makeText(
            this,
            error.message ?: "No se pudo completar la operación.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun etiquetaEstado(estado: String): String = when (estado) {
        EstadoTarea.EN_PROGRESO.name -> "En progreso"
        EstadoTarea.COMPLETADA.name -> "Completada"
        else -> "Pendiente"
    }

    private fun colorEstado(estado: String): Int = when (estado) {
        EstadoTarea.EN_PROGRESO.name -> Color.rgb(245, 158, 11)
        EstadoTarea.COMPLETADA.name -> Color.rgb(34, 139, 94)
        else -> Color.rgb(79, 70, 229)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
