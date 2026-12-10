package com.example.todolist

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.todolist.api.RegistroUsuarioRequest
import com.example.todolist.api.TodoApiRepository
import com.google.android.material.textfield.TextInputEditText
import com.google.gson.JsonParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

class RegistroActivity : AppCompatActivity() {
    private lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        LocalPreferences.applyTheme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_registro)

        val nameField = findViewById<TextInputEditText>(R.id.etNombreRegistro)
        val emailField = findViewById<TextInputEditText>(R.id.etCorreoRegistro)
        val passwordField = findViewById<TextInputEditText>(R.id.etPasswordRegistro)
        val registerButton = findViewById<Button>(R.id.btnCompletarRegistro)
        val backButton = findViewById<TextView>(R.id.tvVolverLogin)
        authRepository = AuthRepository(AppDatabase.obtenerBaseDatos(this))

        registerButton.setOnClickListener {
            val name = nameField.text?.toString().orEmpty()
            val email = emailField.text?.toString().orEmpty()
            val password = passwordField.text?.toString().orEmpty()
            if (name.isBlank() || email.isBlank() || password.isBlank()) {
                Toast.makeText(this, "Por favor completa todos los campos", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            registerButton.isEnabled = false
            authRepository.registrar(name, email, password.toCharArray()) { result ->
                if (isFinishing || isDestroyed) return@registrar
                registerButton.isEnabled = true
                result.onSuccess { user ->
                    LocalPreferences.saveSession(this, user)
                    registerButton.isEnabled = false
                    vincularCuentaServidor(user, password) {
                        if (isFinishing || isDestroyed) return@vincularCuentaServidor
                        registerButton.isEnabled = true
                        Toast.makeText(this, "Cuenta creada correctamente", Toast.LENGTH_SHORT).show()
                        startActivity(Intent(this, TareasActivity::class.java))
                        finish()
                    }
                }.onFailure {
                    Toast.makeText(
                        this,
                        it.message ?: "No se pudo crear la cuenta.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        backButton.setOnClickListener { finish() }
    }

    override fun onDestroy() {
        if (::authRepository.isInitialized) authRepository.close()
        super.onDestroy()
    }

    private fun vincularCuentaServidor(
        user: UsuarioEntity,
        password: String,
        onComplete: () -> Unit
    ) {
        lifecycleScope.launch {
            try {
                val response = TodoApiRepository().registrar(
                    RegistroUsuarioRequest(user.nombre, user.correo, password)
                )
                if (!response.isSuccessful) {
                    response.errorBody()?.close()
                    Toast.makeText(
                        this@RegistroActivity,
                        "Cuenta local creada; no se pudo registrar en el servidor (HTTP ${response.code()}). Puedes vincularla desde Configuración.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                val remoteUser = response.body()
                val backendUserId = remoteUser?.id?.takeIf(String::isNotBlank)
                if (backendUserId == null) {
                    Toast.makeText(
                        this@RegistroActivity,
                        "La cuenta local se creó, pero la respuesta del servidor no fue válida.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@launch
                }
                LocalPreferences.saveBackendUserId(
                    this@RegistroActivity,
                    user.correo,
                    backendUserId
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: IOException) {
                mostrarAvisoVinculacion()
            } catch (error: IllegalArgumentException) {
                mostrarAvisoVinculacion()
            } catch (error: JsonParseException) {
                mostrarAvisoVinculacion()
            } catch (error: IllegalStateException) {
                mostrarAvisoVinculacion()
            } finally {
                if (!isFinishing && !isDestroyed) onComplete()
            }
        }
    }

    private fun mostrarAvisoVinculacion() {
        if (!isFinishing && !isDestroyed) {
            Toast.makeText(
                this,
                "Cuenta local creada; el servidor no está disponible. Puedes vincularla desde Configuración.",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
