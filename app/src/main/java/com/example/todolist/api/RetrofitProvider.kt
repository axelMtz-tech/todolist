package com.example.todolist.api

import com.example.todolist.BuildConfig
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import com.google.gson.GsonBuilder
import java.net.URI
import java.net.URISyntaxException

object RetrofitProvider {
    val service: TodoApiService by lazy {
        val baseUrl = validarBaseUrl(BuildConfig.TODO_API_BASE_URL)
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .addConverterFactory(
                GsonConverterFactory.create(GsonBuilder().serializeNulls().create())
            )
            .build()
            .create(TodoApiService::class.java)
    }

    internal fun validarBaseUrl(baseUrl: String): String {
        val normalized = baseUrl.trim()
        require(normalized.isNotEmpty()) {
            "Configura TODO_API_BASE_URL antes de consultar el servidor."
        }
        val uri = try {
            URI(normalized)
        } catch (_: URISyntaxException) {
            throw IllegalArgumentException("La URL base de la API no es válida.")
        }
        val path = uri.path.orEmpty()
        require(
            (uri.scheme.equals("https", ignoreCase = true) ||
                uri.scheme.equals("http", ignoreCase = true)) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        ) {
            "La API requiere una URL HTTP(S) válida sin credenciales embebidas."
        }
        require(path.endsWith('/')) {
            "La URL base de la API debe terminar en /."
        }
        return normalized
    }
}
