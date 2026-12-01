package com.parkingsolvers.smartpark.exportacao.controller

import com.parkingsolvers.smartpark.dashboard.service.PeriodoDashboard
import com.parkingsolvers.smartpark.exportacao.service.ArquivoExportado
import com.parkingsolvers.smartpark.exportacao.service.ExportacaoService
import com.parkingsolvers.smartpark.exportacao.service.FormatoExportacao
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/exportacao")
@PreAuthorize("hasAnyRole('ADMIN','PORTARIA')")
class ExportacaoController(private val service: ExportacaoService) {

    @GetMapping("/movimentacoes")
    fun movimentacoes(
        @RequestParam(defaultValue = "HOJE") periodo: PeriodoDashboard,
        @RequestParam(defaultValue = "csv") formato: String
    ): ResponseEntity<ByteArray> = responder(
        service.exportarMovimentacoes(periodo, FormatoExportacao.fromParam(formato))
    )

    @GetMapping("/visitantes")
    fun visitantes(
        @RequestParam(defaultValue = "HOJE") periodo: PeriodoDashboard,
        @RequestParam(defaultValue = "csv") formato: String
    ): ResponseEntity<ByteArray> = responder(
        service.exportarVisitantes(periodo, FormatoExportacao.fromParam(formato))
    )

    @GetMapping("/ocupacao")
    fun ocupacao(
        @RequestParam(defaultValue = "HOJE") periodo: PeriodoDashboard,
        @RequestParam(defaultValue = "csv") formato: String
    ): ResponseEntity<ByteArray> = responder(
        service.exportarOcupacao(periodo, FormatoExportacao.fromParam(formato))
    )

    private fun responder(arquivo: ArquivoExportado): ResponseEntity<ByteArray> =
        ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, arquivo.contentType)
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"${arquivo.nomeArquivo}\"")
            .body(arquivo.conteudo)
}
