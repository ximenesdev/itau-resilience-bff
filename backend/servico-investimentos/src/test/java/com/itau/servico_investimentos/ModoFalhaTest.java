package com.itau.servico_investimentos;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

// Testes de UNIDADE do ModoFalha: sem Spring, sem HTTP, rodam em milissegundos.
// O segredo é o relógio controlado: avançamos o tempo na mão em vez de esperar.
class ModoFalhaTest {

    private RelogioAjustavel relogio;
    private ModoFalha modoFalha;

    @BeforeEach
    void preparar() {
        relogio = new RelogioAjustavel(Instant.parse("2026-01-01T12:00:00Z"));
        modoFalha = new ModoFalha(relogio, 60);
    }

    @Test
    void comecaNormalESemPrazo() {
        assertThat(modoFalha.getModo()).isEqualTo(ModoFalha.Modo.NORMAL);
        assertThat(modoFalha.getSegundosRestantes()).isZero();
    }

    @Test
    void falhaValeAntesDoPrazo() {
        modoFalha.ativar(ModoFalha.Modo.ERRO);
        relogio.avancar(Duration.ofSeconds(59));

        assertThat(modoFalha.getModo()).isEqualTo(ModoFalha.Modo.ERRO);
        assertThat(modoFalha.getSegundosRestantes()).isEqualTo(1);
    }

    @Test
    void falhaExpiraSozinhaNoPrazo() {
        modoFalha.ativar(ModoFalha.Modo.LENTIDAO);
        relogio.avancar(Duration.ofSeconds(60));

        assertThat(modoFalha.getModo()).isEqualTo(ModoFalha.Modo.NORMAL);
        assertThat(modoFalha.getSegundosRestantes()).isZero();
    }

    @Test
    void reativarReiniciaOPrazo() {
        modoFalha.ativar(ModoFalha.Modo.ERRO);
        relogio.avancar(Duration.ofSeconds(50));
        modoFalha.ativar(ModoFalha.Modo.LENTIDAO);
        relogio.avancar(Duration.ofSeconds(30));

        // 80 s desde a primeira ativação, mas só 30 s desde a segunda.
        assertThat(modoFalha.getModo()).isEqualTo(ModoFalha.Modo.LENTIDAO);
        assertThat(modoFalha.getSegundosRestantes()).isEqualTo(30);
    }

    @Test
    void desativarVoltaAoNormalNaHora() {
        modoFalha.ativar(ModoFalha.Modo.ERRO);
        modoFalha.desativar();

        assertThat(modoFalha.getModo()).isEqualTo(ModoFalha.Modo.NORMAL);
        assertThat(modoFalha.getSegundosRestantes()).isZero();
    }

    @Test
    void segundosRestantesArredondaParaCima() {
        modoFalha.ativar(ModoFalha.Modo.ERRO);
        relogio.avancar(Duration.ofMillis(59_600));

        // Faltam 0,4 s: o painel deve mostrar 1 s, não 0.
        assertThat(modoFalha.getSegundosRestantes()).isEqualTo(1);
    }

    // Relógio de teste: parado num instante que nós mesmos avançamos.
    // Estende java.time.Clock, então o ModoFalha nem sabe que é um teste.
    private static final class RelogioAjustavel extends Clock {
        private Instant agora;

        RelogioAjustavel(Instant inicio) {
            this.agora = inicio;
        }

        void avancar(Duration quanto) {
            agora = agora.plus(quanto);
        }

        @Override
        public Instant instant() {
            return agora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }
}
