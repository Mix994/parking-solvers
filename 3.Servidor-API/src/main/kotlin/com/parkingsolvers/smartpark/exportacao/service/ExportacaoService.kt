package com.parkingsolvers.smartpark.exportacao.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.parkingsolvers.smartpark.compartilhado.RelogioNegocio
import com.parkingsolvers.smartpark.compartilhado.ValidacaoException
import com.parkingsolvers.smartpark.dashboard.service.DashboardService
import com.parkingsolvers.smartpark.dashboard.service.PeriodoDashboard
import com.parkingsolvers.smartpark.movimentacao.dto.toResponse
import com.parkingsolvers.smartpark.movimentacao.repository.MovimentacaoRepository
import com.parkingsolvers.smartpark.servidor.repository.ServidorRepository
import com.parkingsolvers.smartpark.veiculo.repository.VeiculoRepository
import com.parkingsolvers.smartpark.visitante.dto.toResponse
import com.parkingsolvers.smartpark.visitante.repository.VisitanteRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets

enum class FormatoExportacao(val extensao: String, val contentType: String) {
    CSV("csv", "text/csv; charset=UTF-8"),
    JSON("json", "application/json; charset=UTF-8");

    companion object {
        fun fromParam(valor: String): FormatoExportacao =
            entries.firstOrNull { it.name.equals(valor.trim(), ignoreCase = true) }
                ?: throw ValidacaoException(mapOf("formato" to "Formato inválido. Use csv ou json."))
    }
}

data class ArquivoExportado(
    val nomeArquivo: String,
    val contentType: String,
    val conteudo: ByteArray
)

@Service
@Transactional(readOnly = true)
class ExportacaoService(
    private val movimentacaoRepository: MovimentacaoRepository,
    private val visitanteRepository: VisitanteRepository,
    private val veiculoRepository: VeiculoRepository,
    private val servidorRepository: ServidorRepository,
    private val dashboardService: DashboardService,
    private val relogio: RelogioNegocio,
    private val objectMapper: ObjectMapper
) {

    fun exportarMovimentacoes(periodo: PeriodoDashboard, formato: FormatoExportacao): ArquivoExportado {
        val agora = relogio.agora()
        val inicio = periodo.inicio(agora, relogio.zone)
        val registros = if (inicio == null) {
            movimentacaoRepository.findAllByOrderByDataHoraEntradaDesc()
        } else {
            movimentacaoRepository.findByDataHoraEntradaGreaterThanEqualOrDataHoraSaidaIsNull(inicio)
                .filter { !it.dataHoraEntrada.isBefore(inicio) }
                .sortedByDescending { it.dataHoraEntrada }
        }
        val veiculos = veiculoRepository.findAllById(registros.mapNotNull { it.veiculoId }.toSet()).associateBy { it.id }
        val servidores = servidorRepository.findAllById(veiculos.values.map { it.servidorId }.toSet()).associateBy { it.id }
        val dados = registros.map { r ->
            val v = r.veiculoId?.let(veiculos::get)
            r.toResponse(
                veiculo = v,
                servidor = v?.let { servidores[it.servidorId] },
                esquecido = RelogioNegocio.estaEsquecido(r.dataHoraEntrada, r.dataHoraSaida, agora, relogio.zone)
            )
        }

        val bytes = when (formato) {
            FormatoExportacao.CSV -> gerarCsv(
                cabecalho = listOf(
                    "id", "placa", "modelo_cor", "servidor", "autorizado",
                    "tipo_vaga", "turno", "entrada", "saida", "em_aberto", "esquecido", "observacao"
                ),
                linhas = dados.map { m ->
                    listOf(
                        m.id.toString(),
                        m.placa,
                        m.modeloCor,
                        m.servidorNome,
                        m.autorizado.toString(),
                        m.tipoVaga.name,
                        m.turno.name,
                        relogio.formatar(m.dataHoraEntrada),
                        m.dataHoraSaida?.let { relogio.formatar(it) } ?: "",
                        m.emAberto.toString(),
                        m.esquecido.toString(),
                        m.observacao
                    )
                }
            )
            FormatoExportacao.JSON -> gerarJson(
                mapOf(
                    "geradoEm" to relogio.formatar(agora),
                    "periodo" to periodo.name,
                    "tipo" to "movimentacoes",
                    "total" to dados.size,
                    "dados" to dados
                )
            )
        }

        return ArquivoExportado(
            nomeArquivo = "smartpark-movimentacoes-${periodo.name.lowercase()}.${formato.extensao}",
            contentType = formato.contentType,
            conteudo = bytes
        )
    }

    fun exportarVisitantes(periodo: PeriodoDashboard, formato: FormatoExportacao): ArquivoExportado {
        val agora = relogio.agora()
        val inicio = periodo.inicio(agora, relogio.zone)
        val registros = if (inicio == null) {
            visitanteRepository.findAllByOrderByDataHoraEntradaDesc()
        } else {
            visitanteRepository.findByDataHoraEntradaGreaterThanEqualOrDataHoraSaidaIsNull(inicio)
                .filter { !it.dataHoraEntrada.isBefore(inicio) }
                .sortedByDescending { it.dataHoraEntrada }
        }
        val dados = registros.map { v ->
            v.toResponse(RelogioNegocio.estaEsquecido(v.dataHoraEntrada, v.dataHoraSaida, agora, relogio.zone))
        }

        val bytes = when (formato) {
            FormatoExportacao.CSV -> gerarCsv(
                cabecalho = listOf(
                    "id", "nome", "documento", "instituicao_origem", "telefone", "placa",
                    "modelo_veiculo", "cor_veiculo", "setor_destino", "motivo_visita",
                    "tipo_vaga", "turno", "registrado_por", "entrada", "saida",
                    "no_campus", "esquecido", "observacao"
                ),
                linhas = dados.map { v ->
                    listOf(
                        v.id.toString(),
                        v.nome,
                        v.documento,
                        v.instituicaoOrigem,
                        v.telefone,
                        v.placa,
                        v.modeloVeiculo,
                        v.corVeiculo,
                        v.setorDestino,
                        v.motivoVisita,
                        v.tipoVaga.name,
                        v.turno.name,
                        v.registradoPor,
                        relogio.formatar(v.dataHoraEntrada),
                        v.dataHoraSaida?.let { relogio.formatar(it) } ?: "",
                        v.noCampus.toString(),
                        v.esquecido.toString(),
                        v.observacao
                    )
                }
            )
            FormatoExportacao.JSON -> gerarJson(
                mapOf(
                    "geradoEm" to relogio.formatar(agora),
                    "periodo" to periodo.name,
                    "tipo" to "visitantes",
                    "total" to dados.size,
                    "dados" to dados
                )
            )
        }

        return ArquivoExportado(
            nomeArquivo = "smartpark-visitantes-${periodo.name.lowercase()}.${formato.extensao}",
            contentType = formato.contentType,
            conteudo = bytes
        )
    }

    fun exportarOcupacao(periodo: PeriodoDashboard, formato: FormatoExportacao): ArquivoExportado {
        val agora = relogio.agora()
        val dash = dashboardService.ocupacao(periodo)

        val bytes = when (formato) {
            FormatoExportacao.CSV -> {
                val linhas = buildList {
                    add(listOf("resumo", "capacidade_total", dash.capacidadeTotal.toString(), ""))
                    add(listOf("resumo", "capacidade_exclusivas", dash.capacidadeExclusivas.toString(), ""))
                    add(listOf("resumo", "capacidade_eletricas", dash.capacidadeCarregamentoEletrico.toString(), ""))
                    add(listOf("resumo", "veiculos_no_campus_agora", dash.veiculosNoCampusAgora.toString(), ""))
                    add(listOf("resumo", "visitantes_no_campus_agora", dash.visitantesNoCampusAgora.toString(), ""))
                    add(listOf("resumo", "vagas_exclusivas_ocupadas_agora", dash.vagasExclusivasOcupadasAgora.toString(), ""))
                    add(listOf("resumo", "vagas_eletricas_ocupadas_agora", dash.vagasEletricasOcupadasAgora.toString(), ""))
                    add(listOf("resumo", "veiculos_esquecidos_agora", dash.veiculosEsquecidosAgora.toString(), ""))
                    add(listOf("resumo", "total_servidores_ativos", dash.totalServidoresAtivos.toString(), ""))
                    add(listOf("resumo", "total_veiculos_ativos", dash.totalVeiculosAtivos.toString(), ""))
                    add(listOf("resumo", "total_temporarios_vigentes", dash.totalTemporariosVigentes.toString(), ""))
                    add(listOf("resumo", "total_entradas_periodo", dash.totalEntradasPeriodo.toString(), ""))
                    add(listOf("resumo", "total_visitantes_periodo", dash.totalVisitantesPeriodo.toString(), ""))
                    dash.ocupacaoPorTurno.forEach { t ->
                        add(
                            listOf(
                                "turno",
                                t.turno.name,
                                t.totalEntradas.toString(),
                                "estacionados=${t.atualmenteEstacionados};media=${"%.2f".format(t.mediaDiariaEntradas)}"
                            )
                        )
                    }
                    dash.usoPorTipoVaga.forEach { u ->
                        add(
                            listOf(
                                "tipo_vaga",
                                u.tipoVaga.name,
                                u.ocupadasAgora.toString(),
                                "totalPeriodo=${u.totalRegistros}"
                            )
                        )
                    }
                }
                gerarCsv(cabecalho = listOf("secao", "indicador", "valor", "detalhe"), linhas = linhas)
            }
            FormatoExportacao.JSON -> gerarJson(
                mapOf(
                    "geradoEm" to relogio.formatar(agora),
                    "periodo" to periodo.name,
                    "tipo" to "ocupacao",
                    "dados" to dash
                )
            )
        }

        return ArquivoExportado(
            nomeArquivo = "smartpark-ocupacao-${periodo.name.lowercase()}.${formato.extensao}",
            contentType = formato.contentType,
            conteudo = bytes
        )
    }

    private fun gerarCsv(cabecalho: List<String>, linhas: List<List<String>>): ByteArray {
        val sb = StringBuilder("\uFEFF")
        sb.append(cabecalho.joinToString(";") { escaparCsv(it) }).append("\r\n")
        linhas.forEach { linha ->
            sb.append(linha.joinToString(";") { escaparCsv(it) }).append("\r\n")
        }
        return sb.toString().toByteArray(StandardCharsets.UTF_8)
    }

    private fun escaparCsv(valor: String): String {
        val precisaAspas = valor.contains(';') || valor.contains('"') || valor.contains('\n') || valor.contains('\r')
        if (!precisaAspas) return valor
        return "\"${valor.replace("\"", "\"\"")}\""
    }

    private fun gerarJson(payload: Any): ByteArray =
        objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(payload)
}
