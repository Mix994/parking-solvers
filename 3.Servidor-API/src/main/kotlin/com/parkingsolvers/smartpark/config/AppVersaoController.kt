package com.parkingsolvers.smartpark.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

data class VersaoAppResponse(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val notas: String,
    val obrigatoria: Boolean = false
)

@RestController
class AppVersaoController(
    @Value("\${smartpark.app.version-code:2}") private val versionCode: Int,
    @Value("\${smartpark.app.version-name:2.1}") private val versionName: String,
    @Value(
        "\${smartpark.app.download-url:https://raw.githubusercontent.com/Mix994/parking-solvers/feat/api-spring-boot/5.Implanta%C3%A7%C3%A3o/SmartPark-v2.0-aws.apk}"
    ) private val downloadUrl: String,
    @Value(
        "\${smartpark.app.notas:Bloqueio por lotação máxima, alerta de veículos esquecidos, exportação CSV/JSON e atualização pelo próprio app.}"
    ) private val notas: String,
    @Value("\${smartpark.app.obrigatoria:false}") private val obrigatoria: Boolean
) {
    @GetMapping("/app/versao")
    fun versao(): VersaoAppResponse = VersaoAppResponse(
        versionCode = versionCode,
        versionName = versionName,
        downloadUrl = downloadUrl,
        notas = notas,
        obrigatoria = obrigatoria
    )
}
