package com.itau.bff;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// Teste de UNIDADE do status agregado de falhas: o RestTemplate é um mock,
// então nenhum serviço de verdade precisa estar rodando.
class ResilienciaControllerStatusTest {

    private final RestTemplate restTemplate = mock(RestTemplate.class);

    private final ResilienciaController controller = new ResilienciaController(
            CircuitBreakerRegistry.ofDefaults(),
            new EstadoResiliencia(),
            restTemplate,
            "http://saldo", "http://cartao", "http://investimentos");

    @Test
    void mantemOsModosEAcrescentaOsSegundosRestantes() {
        when(restTemplate.getForObject(eq("http://saldo/admin/falha/status"), eq(Map.class)))
                .thenReturn(Map.of("servico", "saldo", "modo", "ERRO", "segundos_restantes", 42));
        when(restTemplate.getForObject(eq("http://cartao/admin/falha/status"), eq(Map.class)))
                .thenReturn(Map.of("servico", "cartao", "modo", "NORMAL", "segundos_restantes", 0));
        // Serviço parado: o RestTemplate lança exceção de conexão.
        when(restTemplate.getForObject(eq("http://investimentos/admin/falha/status"), eq(Map.class)))
                .thenThrow(new ResourceAccessException("conexão recusada"));

        Map<String, Object> status = controller.statusFalhas();

        // Contrato antigo: as chaves de modo continuam iguais.
        assertThat(status).containsEntry("saldo", "ERRO")
                .containsEntry("cartao", "NORMAL")
                .containsEntry("investimentos", "INDISPONIVEL");
        // Campo novo: a contagem regressiva de cada serviço.
        assertThat(status.get("segundosRestantes"))
                .isEqualTo(Map.of("saldo", 42L, "cartao", 0L, "investimentos", 0L));
    }
}
