package com.parkingsolvers.smartpark.exportacao

import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.parkingsolvers.smartpark.compartilhado.RelogioNegocio
import com.parkingsolvers.smartpark.compartilhado.Turno
import com.parkingsolvers.smartpark.compartilhado.ValidacaoException
import com.parkingsolvers.smartpark.config.AppVersaoController
import com.parkingsolvers.smartpark.dashboard.model.ConfiguracaoEstacionamento
import com.parkingsolvers.smartpark.dashboard.repository.ConfiguracaoEstacionamentoRepository
import com.parkingsolvers.smartpark.dashboard.service.DashboardService
import com.parkingsolvers.smartpark.dashboard.service.PeriodoDashboard
import com.parkingsolvers.smartpark.exportacao.service.ExportacaoService
import com.parkingsolvers.smartpark.exportacao.service.FormatoExportacao
import com.parkingsolvers.smartpark.movimentacao.model.RegistroMovimentacao
import com.parkingsolvers.smartpark.movimentacao.model.TipoVaga
import com.parkingsolvers.smartpark.movimentacao.repository.MovimentacaoRepository
import com.parkingsolvers.smartpark.servidor.model.Servidor
import com.parkingsolvers.smartpark.servidor.repository.ServidorRepository
import com.parkingsolvers.smartpark.veiculo.model.Veiculo
import com.parkingsolvers.smartpark.veiculo.repository.VeiculoRepository
import com.parkingsolvers.smartpark.visitante.model.Visitante
import com.parkingsolvers.smartpark.visitante.repository.VisitanteRepository
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExportacaoTest {

    private val agora = Instant.parse("2026-03-10T15:00:00Z")
    private val relogio = RelogioNegocio(Clock.fixed(agora, ZoneOffset.UTC), "America/Sao_Paulo")
    private val mapper = jacksonObjectMapper()
        .registerModule(JavaTimeModule())
        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)

    private val movs = mock(MovimentacaoRepository::class.java)
    private val vis = mock(VisitanteRepository::class.java)
    private val veiculos = mock(VeiculoRepository::class.java)
    private val servidores = mock(ServidorRepository::class.java)
    private val config = mock(ConfiguracaoEstacionamentoRepository::class.java)
    private val dashboardService = DashboardService(servidores, veiculos, movs, vis, config, relogio)
    private val exportacaoService = ExportacaoService(movs, vis, veiculos, servidores, dashboardService, relogio, mapper)

    init {
        `when`(config.findById(ConfiguracaoEstacionamento.ID_PADRAO)).thenReturn(Optional.of(ConfiguracaoEstacionamento()))
    }

    @Test
    fun `exporta movimentacoes em csv com BOM, escape de ponto e virgula e coluna esquecido`() {
        val ontem = Instant.parse("2026-03-10T02:00:00Z")
        `when`(movs.findAllByOrderByDataHoraEntradaDesc()).thenReturn(
            listOf(
                RegistroMovimentacao(
                    id = 1L,
                    veiculoId = 7L,
                    placaRegistrada = "ABC1D23",
                    autorizado = true,
                    dataHoraEntrada = ontem,
                    dataHoraSaida = null,
                    turno = Turno.NOITE,
                    tipoVaga = TipoVaga.COMUM,
                    observacao = "Obs; com \"aspas\""
                )
            )
        )
        `when`(veiculos.findAllById(setOf(7L))).thenReturn(
            listOf(Veiculo(id = 7L, servidorId = 1L, placa = "ABC1D23", modelo = "Onix", cor = "Prata"))
        )
        `when`(servidores.findAllById(setOf(1L))).thenReturn(
            listOf(Servidor(id = 1L, nome = "Ana"))
        )

        val arq = exportacaoService.exportarMovimentacoes(PeriodoDashboard.TUDO, FormatoExportacao.CSV)
        val texto = arq.conteudo.toString(StandardCharsets.UTF_8)
        assertTrue(texto.startsWith("\uFEFFid;placa;"))
        assertTrue(texto.contains("ABC1D23"))
        assertTrue(texto.contains(";true;\"Obs; com \"\"aspas\"\"\""))
        assertEquals("smartpark-movimentacoes-tudo.csv", arq.nomeArquivo)
    }

    @Test
    fun `exporta visitantes e ocupacao em json valido e rejeita formato desconhecido`() {
        `when`(vis.findAllByOrderByDataHoraEntradaDesc()).thenReturn(
            listOf(Visitante(id = 2L, nome = "João", placa = "XYZ9876", dataHoraEntrada = agora))
        )
        `when`(movs.findAll()).thenReturn(emptyList())
        `when`(vis.findAll()).thenReturn(listOf(Visitante(id = 2L, nome = "João", placa = "XYZ9876", dataHoraEntrada = agora)))

        val visJson = exportacaoService.exportarVisitantes(PeriodoDashboard.TUDO, FormatoExportacao.JSON)
        val visTree = mapper.readTree(visJson.conteudo)
        assertEquals("visitantes", visTree["tipo"].asText())
        assertEquals(1, visTree["total"].asInt())

        val ocupJson = exportacaoService.exportarOcupacao(PeriodoDashboard.TUDO, FormatoExportacao.JSON)
        val ocupTree = mapper.readTree(ocupJson.conteudo)
        assertEquals("ocupacao", ocupTree["tipo"].asText())
        assertEquals(1, ocupTree["dados"]["visitantesNoCampusAgora"].asInt())

        assertFailsWith<ValidacaoException> { FormatoExportacao.fromParam("xml") }
    }

    @Test
    fun `endpoint de versao retorna metadados do app`() {
        val controller = AppVersaoController(
            versionCode = 2,
            versionName = "2.1",
            downloadUrl = "https://exemplo.com/SmartPark.apk",
            notas = "Atualização",
            obrigatoria = false
        )
        val resp = controller.versao()
        assertEquals(2, resp.versionCode)
        assertEquals("2.1", resp.versionName)
        assertEquals("https://exemplo.com/SmartPark.apk", resp.downloadUrl)
    }
}
