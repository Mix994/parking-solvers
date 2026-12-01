package com.parkingsolvers.smartpark.movimentacao.service

import com.parkingsolvers.smartpark.compartilhado.ConflitoException
import com.parkingsolvers.smartpark.dashboard.model.ConfiguracaoEstacionamento
import com.parkingsolvers.smartpark.movimentacao.model.TipoVaga
import com.parkingsolvers.smartpark.movimentacao.repository.MovimentacaoRepository
import com.parkingsolvers.smartpark.visitante.repository.VisitanteRepository

/** Valida os limites de lotação geral, vagas exclusivas e carregamento elétrico sob lock de configuração. */
object ControleLotacao {

    val TIPOS_EXCLUSIVOS: List<TipoVaga> = TipoVaga.entries.filter { it.exclusiva }

    fun validarDisponibilidade(
        configuracao: ConfiguracaoEstacionamento,
        tipoVaga: TipoVaga,
        movimentacaoRepository: MovimentacaoRepository,
        visitanteRepository: VisitanteRepository
    ) {
        val ocupadasTotal = movimentacaoRepository.countByDataHoraSaidaIsNull() +
            visitanteRepository.countByDataHoraSaidaIsNull()
        if (ocupadasTotal >= configuracao.capacidadeTotal) {
            throw ConflitoException(
                "Estacionamento lotado ($ocupadasTotal/${configuracao.capacidadeTotal} vagas ocupadas)."
            )
        }

        if (tipoVaga.exclusiva) {
            val ocupadasExclusivas = movimentacaoRepository.countByTipoVagaInAndDataHoraSaidaIsNull(TIPOS_EXCLUSIVOS) +
                visitanteRepository.countByTipoVagaInAndDataHoraSaidaIsNull(TIPOS_EXCLUSIVOS)
            if (ocupadasExclusivas >= configuracao.capacidadeExclusivas) {
                throw ConflitoException(
                    "Todas as ${configuracao.capacidadeExclusivas} vagas exclusivas estão ocupadas no momento."
                )
            }
        }

        if (tipoVaga == TipoVaga.CARREGAMENTO_ELETRICO) {
            val capacidade = configuracao.capacidadeCarregamentoEletrico
            val ocupadasEletricas = movimentacaoRepository.countByTipoVagaAndDataHoraSaidaIsNull(TipoVaga.CARREGAMENTO_ELETRICO) +
                visitanteRepository.countByTipoVagaAndDataHoraSaidaIsNull(TipoVaga.CARREGAMENTO_ELETRICO)
            if (ocupadasEletricas >= capacidade) {
                throw ConflitoException(
                    "Todas as $capacidade vagas de carregamento elétrico estão ocupadas no momento."
                )
            }
        }
    }
}
