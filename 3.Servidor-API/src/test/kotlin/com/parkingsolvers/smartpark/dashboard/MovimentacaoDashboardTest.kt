package com.parkingsolvers.smartpark.dashboard

import com.parkingsolvers.smartpark.auth.model.PerfilUsuario
import com.parkingsolvers.smartpark.auth.model.UsuarioSessao
import com.parkingsolvers.smartpark.compartilhado.ConflitoException
import com.parkingsolvers.smartpark.compartilhado.RegraDeNegocioException
import com.parkingsolvers.smartpark.compartilhado.RelogioNegocio
import com.parkingsolvers.smartpark.compartilhado.Turno
import com.parkingsolvers.smartpark.compartilhado.ValidacaoException
import com.parkingsolvers.smartpark.dashboard.dto.ConfiguracaoRequest
import com.parkingsolvers.smartpark.dashboard.model.ConfiguracaoEstacionamento
import com.parkingsolvers.smartpark.dashboard.repository.ConfiguracaoEstacionamentoRepository
import com.parkingsolvers.smartpark.dashboard.service.CalculadoraOcupacao
import com.parkingsolvers.smartpark.dashboard.service.DashboardService
import com.parkingsolvers.smartpark.dashboard.service.PeriodoDashboard
import com.parkingsolvers.smartpark.eventos.PublicadorEventosTempoReal
import com.parkingsolvers.smartpark.eventos.TipoEventoTempoReal
import com.parkingsolvers.smartpark.movimentacao.dto.EntradaRequest
import com.parkingsolvers.smartpark.movimentacao.model.RegistroMovimentacao
import com.parkingsolvers.smartpark.movimentacao.model.TipoVaga
import com.parkingsolvers.smartpark.movimentacao.repository.MovimentacaoRepository
import com.parkingsolvers.smartpark.movimentacao.service.MovimentacaoService
import com.parkingsolvers.smartpark.servidor.model.Servidor
import com.parkingsolvers.smartpark.servidor.repository.ServidorRepository
import com.parkingsolvers.smartpark.veiculo.model.Veiculo
import com.parkingsolvers.smartpark.veiculo.repository.VeiculoRepository
import com.parkingsolvers.smartpark.veiculo.service.VeiculoService
import com.parkingsolvers.smartpark.visitante.model.Visitante
import com.parkingsolvers.smartpark.visitante.repository.VisitanteRepository
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.security.access.AccessDeniedException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Optional
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MovimentacaoDashboardTest {

    private val agora = Instant.parse("2026-03-10T15:00:00Z") // 12h em São Paulo, TARDE
    private val relogio = RelogioNegocio(Clock.fixed(agora, ZoneOffset.UTC), "America/Sao_Paulo")
    private val sp = ZoneId.of("America/Sao_Paulo")

    private val movs = mock(MovimentacaoRepository::class.java)
    private val veiculos = mock(VeiculoRepository::class.java)
    private val servidores = mock(ServidorRepository::class.java)
    private val visitantes = mock(VisitanteRepository::class.java)
    private val config = mock(ConfiguracaoEstacionamentoRepository::class.java)
    private val veiculoService = VeiculoService(veiculos, servidores, relogio)
    private val service = MovimentacaoService(movs, veiculos, servidores, visitantes, config, veiculoService, relogio)

    init {
        `when`(config.buscarComLock()).thenReturn(ConfiguracaoEstacionamento())
        `when`(movs.save(any(RegistroMovimentacao::class.java))).thenAnswer { it.arguments[0] }
        `when`(servidores.findById(1L)).thenReturn(Optional.of(Servidor(id = 1, nome = "Ana", ativo = true)))
        `when`(veiculos.findByPlaca("ABC1234")).thenReturn(Veiculo(id = 7, servidorId = 1, placa = "ABC1234", modelo = "Gol", cor = "Prata"))
        `when`(veiculos.findById(7L)).thenReturn(Optional.of(Veiculo(id = 7, servidorId = 1, placa = "ABC1234", modelo = "Gol", cor = "Prata")))
        `when`(veiculos.findAllById(setOf(7L))).thenReturn(listOf(Veiculo(id = 7, servidorId = 1, placa = "ABC1234", modelo = "Gol", cor = "Prata")))
        `when`(servidores.findAllById(setOf(1L))).thenReturn(listOf(Servidor(id = 1, nome = "Ana")))
    }

    @Test
    fun `entrada autorizada vincula veiculo e define turno`() {
        val r = service.registrarEntrada(EntradaRequest("abc-1234"))
        assertEquals(true, r.autorizado)
        assertEquals(7L, r.veiculoId)
        assertEquals("Ana", r.servidorNome)
        assertEquals("Gol • Prata", r.modeloCor)
        assertEquals(Turno.TARDE, r.turno)
    }

    @Test
    fun `placa nao cadastrada e sempre bloqueada sem entrada excepcional`() {
        assertFailsWith<RegraDeNegocioException> { service.registrarEntrada(EntradaRequest("XYZ9876")) }
    }

    @Test
    fun `placa ja dentro gera conflito e saida so uma vez`() {
        `when`(movs.findFirstByPlacaRegistradaAndDataHoraSaidaIsNull("ABC1234")).thenReturn(RegistroMovimentacao())
        assertFailsWith<ConflitoException> { service.registrarEntrada(EntradaRequest("ABC1234")) }

        val reg = RegistroMovimentacao(id = 3, placaRegistrada = "ABC1234", dataHoraEntrada = agora.minusSeconds(60))
        `when`(movs.findById(3L)).thenReturn(Optional.of(reg))
        assertEquals(agora, service.registrarSaida(3).dataHoraSaida)
        assertFailsWith<ConflitoException> { service.registrarSaida(3) }
    }

    @Test
    fun `vaga eletrica lotada considera visitantes`() {
        val tipo = TipoVaga.CARREGAMENTO_ELETRICO
        `when`(movs.countByTipoVagaAndDataHoraSaidaIsNull(tipo)).thenReturn(1)
        `when`(visitantes.countByTipoVagaAndDataHoraSaidaIsNull(tipo)).thenReturn(1)
        assertFailsWith<ConflitoException> { service.registrarEntrada(EntradaRequest("ABC1234", tipo)) }
    }

    @Test
    fun `calculadora de ocupacao`() {
        val calc = CalculadoraOcupacao(sp)
        val cfg = ConfiguracaoEstacionamento(capacidadeTotal = 10, capacidadeExclusivas = 2, capacidadeCarregamentoEletrico = 2)
        val movimentacoes = listOf(
            RegistroMovimentacao(1, 7, "AAA1111", true, agora, null, Turno.TARDE, TipoVaga.COMUM),
            RegistroMovimentacao(2, 7, "BBB2222", true, agora, null, Turno.TARDE, TipoVaga.EXCLUSIVA_PCD),
            RegistroMovimentacao(3, 7, "CCC3333", true, agora.minusSeconds(86400), agora, Turno.MANHA, TipoVaga.COMUM)
        )
        val vis = listOf(Visitante(id = 1, tipoVaga = TipoVaga.CARREGAMENTO_ELETRICO, turno = Turno.TARDE, dataHoraEntrada = agora))
        val r = calc.calcular(emptyList(), emptyList(), movimentacoes, vis, cfg, agora, null)

        assertEquals(3, r.veiculosNoCampusAgora)
        assertEquals(1, r.visitantesNoCampusAgora)
        assertEquals(1, r.vagasExclusivasOcupadasAgora)
        assertEquals(1, r.vagasEletricasOcupadasAgora)
        assertEquals(0.3, r.percentualOcupacaoAtual, 1e-9)
        assertEquals(4, r.totalEntradasPeriodo)
        assertEquals(2, r.diasComMovimento)
        assertEquals(7, r.vagasLivresAgora)
        assertEquals(1, r.vagasComunsOcupadasAgora)
    }

    @Test
    fun `periodo hoje comeca a meia-noite do fuso do campus`() {
        // 15:00Z = 12:00 SP -> meia-noite SP = 03:00Z
        assertEquals(Instant.parse("2026-03-10T03:00:00Z"), PeriodoDashboard.HOJE.inicio(agora, sp))
        assertEquals(Instant.parse("2026-03-04T03:00:00Z"), PeriodoDashboard.ULTIMOS_7_DIAS.inicio(agora, sp))
        assertEquals(null, PeriodoDashboard.TUDO.inicio(agora, sp))
    }

    @Test
    fun `configuracao valida soma de vagas`() {
        val dashboard = DashboardService(servidores, veiculos, movs, visitantes, config, relogio)
        assertFailsWith<ValidacaoException> { dashboard.atualizarConfiguracao(ConfiguracaoRequest(0, 0, 0)) }
        assertFailsWith<ValidacaoException> { dashboard.atualizarConfiguracao(ConfiguracaoRequest(10, 8, 3)) }
        `when`(config.save(any(ConfiguracaoEstacionamento::class.java))).thenAnswer { it.arguments[0] }
        assertEquals(20, dashboard.atualizarConfiguracao(ConfiguracaoRequest(20, 5, 2)).capacidadeTotal)
    }

    @Test
    fun `servidor simula entrada e saida do proprio veiculo e lista minhas abertas`() {
        val sessaoServidor = UsuarioSessao(10L, "Ana", "SP1", PerfilUsuario.SERVIDOR, servidorId = 1L)
        val entrada = service.registrarEntrada(EntradaRequest("ABC-1234", TipoVaga.EXCLUSIVA_PCD), sessaoServidor)
        assertEquals(true, entrada.autorizado)
        assertEquals(TipoVaga.EXCLUSIVA_PCD, entrada.tipoVaga)
        assertEquals("Estacionamento simulado pelo servidor", entrada.observacao)

        val reg = RegistroMovimentacao(
            id = 55L, veiculoId = 7L, placaRegistrada = "ABC1234",
            autorizado = true, dataHoraEntrada = agora, tipoVaga = TipoVaga.EXCLUSIVA_PCD,
            observacao = "Estacionamento simulado pelo servidor"
        )
        `when`(veiculos.findByServidorId(1L)).thenReturn(listOf(Veiculo(id = 7, servidorId = 1, placa = "ABC1234", modelo = "Gol", cor = "Prata")))
        `when`(movs.findByVeiculoIdInAndDataHoraSaidaIsNullOrderByDataHoraEntradaDesc(listOf(7L))).thenReturn(listOf(reg))

        val abertas = service.minhasAbertas(sessaoServidor)
        assertEquals(1, abertas.size)
        assertEquals(55L, abertas.first().id)

        `when`(movs.findById(55L)).thenReturn(Optional.of(reg))
        val saida = service.registrarSaida(55L, sessaoServidor)
        assertEquals(agora, saida.dataHoraSaida)
    }

    @Test
    fun `servidor nao pode simular entrada ou saida de veiculo alheio nem burlar autorizacao`() {
        val sessaoOutro = UsuarioSessao(11L, "Outro", "SP2", PerfilUsuario.SERVIDOR, servidorId = 2L)
        assertFailsWith<AccessDeniedException> {
            service.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.COMUM), sessaoOutro)
        }
        assertFailsWith<AccessDeniedException> {
            service.registrarEntrada(EntradaRequest("ZZZ9999", TipoVaga.COMUM), sessaoOutro)
        }

        val regOutro = RegistroMovimentacao(id = 77L, veiculoId = 7L, placaRegistrada = "ABC1234", dataHoraEntrada = agora)
        `when`(movs.findById(77L)).thenReturn(Optional.of(regOutro))
        assertFailsWith<AccessDeniedException> {
            service.registrarSaida(77L, sessaoOutro)
        }

        val sessaoDono = UsuarioSessao(10L, "Ana", "SP1", PerfilUsuario.SERVIDOR, servidorId = 1L)
        `when`(veiculos.findByPlaca("INA1234")).thenReturn(
            Veiculo(id = 8, servidorId = 1, placa = "INA1234", modelo = "Uno", cor = "Branco", ativo = false)
        )
        assertFailsWith<RegraDeNegocioException> {
            service.registrarEntrada(EntradaRequest("INA1234", TipoVaga.COMUM), sessaoDono)
        }
    }

    @Test
    fun `publica eventos em tempo real ao simular entrada e registrar saida`() {
        val publicados = mutableListOf<Triple<TipoEventoTempoReal, String?, Boolean>>()
        val publicador = object : PublicadorEventosTempoReal {
            override fun publicar(
                tipo: TipoEventoTempoReal,
                placa: String?,
                modeloCor: String?,
                responsavel: String?,
                tipoVaga: String?,
                tipoVagaLabel: String?,
                origemUsuarioId: Long?,
                origemPerfil: String?,
                simulacaoServidor: Boolean
            ) {
                publicados.add(Triple(tipo, placa, simulacaoServidor))
            }
        }
        val srvComEventos = MovimentacaoService(movs, veiculos, servidores, visitantes, config, veiculoService, relogio, publicador)
        val sessaoServidor = UsuarioSessao(10L, "Ana", "SP1", PerfilUsuario.SERVIDOR, servidorId = 1L)

        srvComEventos.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.EXCLUSIVA_IDOSO), sessaoServidor)
        val reg = RegistroMovimentacao(id = 88L, veiculoId = 7L, placaRegistrada = "ABC1234", dataHoraEntrada = agora)
        `when`(movs.findById(88L)).thenReturn(Optional.of(reg))
        srvComEventos.registrarSaida(88L, sessaoServidor)

        assertEquals(
            listOf<Triple<TipoEventoTempoReal, String?, Boolean>>(
                Triple(TipoEventoTempoReal.MOVIMENTACAO_ENTRADA, "ABC1234", true),
                Triple(TipoEventoTempoReal.MOVIMENTACAO_SAIDA, "ABC1234", true)
            ),
            publicados
        )
    }

    @Test
    fun `bloqueia entrada quando lotacao total atinge 100 por cento somando visitantes`() {
        `when`(movs.countByDataHoraSaidaIsNull()).thenReturn(45)
        `when`(visitantes.countByDataHoraSaidaIsNull()).thenReturn(15)
        assertFailsWith<ConflitoException> { service.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.COMUM)) }
    }

    @Test
    fun `bloqueia entrada quando vagas exclusivas atingem limite somando visitantes`() {
        val exclusivas = listOf(TipoVaga.EXCLUSIVA_PCD, TipoVaga.EXCLUSIVA_IDOSO, TipoVaga.EXCLUSIVA_OFICIAL)
        `when`(movs.countByTipoVagaInAndDataHoraSaidaIsNull(exclusivas)).thenReturn(7)
        `when`(visitantes.countByTipoVagaInAndDataHoraSaidaIsNull(exclusivas)).thenReturn(3)
        assertFailsWith<ConflitoException> {
            service.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.EXCLUSIVA_PCD))
        }
        assertFailsWith<ConflitoException> {
            service.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.EXCLUSIVA_IDOSO))
        }
        assertFailsWith<ConflitoException> {
            service.registrarEntrada(EntradaRequest("ABC1234", TipoVaga.EXCLUSIVA_OFICIAL))
        }
    }

    @Test
    fun `sinaliza veiculo esquecido apenas apos virar o dia no fuso do campus`() {
        val entradaOntemSp = Instant.parse("2026-03-10T02:30:00Z") // 09/03 23:30 em SP (dia anterior ao agora=10/03 12:00 SP)
        val entradaHojeSp = Instant.parse("2026-03-10T04:00:00Z")  // 10/03 01:00 em SP (mesmo dia)

        val ontemAberta = RegistroMovimentacao(1, 7, "ABC1234", true, entradaOntemSp, null, Turno.NOITE, TipoVaga.COMUM)
        val hojeAberta = RegistroMovimentacao(2, 7, "ABC1234", true, entradaHojeSp, null, Turno.NOITE, TipoVaga.COMUM)
        val ontemFechada = RegistroMovimentacao(3, 7, "ABC1234", true, entradaOntemSp, agora, Turno.NOITE, TipoVaga.COMUM)
        `when`(movs.findByDataHoraSaidaIsNullOrderByDataHoraEntradaDesc()).thenReturn(listOf(ontemAberta, hojeAberta))
        `when`(movs.findAllByOrderByDataHoraEntradaDesc()).thenReturn(listOf(ontemAberta, hojeAberta, ontemFechada))

        val abertas = service.noEstacionamento()
        assertEquals(true, abertas[0].esquecido)
        assertEquals(false, abertas[1].esquecido)

        val hist = service.historico()
        assertEquals(true, hist[0].esquecido)
        assertEquals(false, hist[1].esquecido)
        assertEquals(false, hist[2].esquecido)

        val calc = CalculadoraOcupacao(sp)
        val visOntem = Visitante(id = 9, dataHoraEntrada = entradaOntemSp, dataHoraSaida = null)
        val visHoje = Visitante(id = 10, dataHoraEntrada = entradaHojeSp, dataHoraSaida = null)
        val dash = calc.calcular(
            emptyList(),
            emptyList(),
            listOf(ontemAberta, hojeAberta, ontemFechada),
            listOf(visOntem, visHoje),
            ConfiguracaoEstacionamento(),
            agora,
            null
        )
        assertEquals(2, dash.veiculosEsquecidosAgora)
    }
}
