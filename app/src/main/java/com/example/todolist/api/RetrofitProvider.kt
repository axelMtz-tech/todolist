package com.example.todolist.api

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

object RetrofitProvider {
    private const val BASE_URL = "http://192.168.137.201:3000/"

    fun validarBaseUrl(url: String): String {
        val trimmed = url.trim()
        require(trimmed.isNotBlank()) { "La URL no puede estar vacía." }
        require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            "La URL debe comenzar con http:// o https://."
        }
        require(trimmed.endsWith("/")) {
            "La URL debe terminar con una barra '/'."
        }
        require(!trimmed.substringAfter("://").substringBefore("/").contains("@")) {
            "La URL no debe incluir credenciales de usuario."
        }
        return trimmed
    }

    val service: TodoApiService by lazy {
        Retrofit.Builder()
            .baseUrl(validarBaseUrl(BASE_URL))
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TodoApiService::class.java)
    }
}
