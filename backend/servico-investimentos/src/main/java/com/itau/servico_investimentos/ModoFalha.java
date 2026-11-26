package com.itau.servico_investimentos;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

// ============================================================================
// RECURSO DE DEMONSTRAÇÃO (Fault Injection / Chaos Engineering)
// ============================================================================
// ATENÇÃO: esta classe NÃO faz parte da lógica de negócio do serviço.
// Ela existe só para a DEMONSTRAÇÃO de resiliência: permite "quebrar" o serviço
// ao vivo, sem reiniciar nada, para mostrar o Circuit Breaker do BFF reagindo.
//
// Em produção este componente não existiria. Mantemos ele isolado numa classe
// separada justamente para deixar claro que é um "interruptor de falha", não
// uma regra do banco.
//
// O QUE É FAULT INJECTION?
// É a prática de injetar falhas controladas num sistema para verificar como ele
// se comporta — a base da "chaos engineering" (popularizada pela Netflix com o
// Chaos Monkey). Em vez de esperar uma falha real de produção, nós a provocamos
// de propósito, num ambiente controlado, para PROVAR que os mecanismos de
// proteção (timeout, retry, circuit breaker) funcionam.
//
// A FALHA EXPIRA SOZINHA — por quê?
// Com a demo no ar, várias pessoas usam o mesmo backend. Se um visitante liga
// "Erro 500" e vai embora, o próximo chegaria com a demo quebrada. Então toda
// falha injetada tem prazo (padrão 60s, propriedade falha.duracao-segundos):
// passado o prazo, o serviço volta ao NORMAL mesmo que ninguém clique em "Normal".
//
// Repare que o estado continua COMPARTILHADO entre visitantes, de propósito:
// o Circuit Breaker protege o sistema inteiro, não a sessão de uma pessoa.
@Component
public class ModoFalha {

    // Os três comportamentos que conseguimos simular:
    // - NORMAL:   serviço responde certo (comportamento real).
    // - ERRO:     serviço responde HTTP 500 -> no BFF vira o fallback SERVICO_FORA.
    // - LENTIDAO: serviço dorme além do timeout do BFF -> no BFF vira o fallback TIMEOUT.
    public enum Modo { NORMAL, ERRO, LENTIDAO }

    // O modo e o instante em que ele expira andam JUNTOS num objeto imutável.
    // PORQUÊ: se fossem dois campos separados, uma thread poderia ler o modo novo
    // com o prazo antigo (ou o contrário) no meio de uma troca. Trocando o objeto
    // inteiro de uma vez, quem lê sempre vê um par coerente.
    // expiraEm == null significa "sem prazo" (é o caso do NORMAL).
    private record Estado(Modo modo, Instant expiraEm) { }

    private static final Estado ESTADO_NORMAL = new Estado(Modo.NORMAL, null);

    // 'volatile' é importante aqui: o estado é alterado por uma thread (a requisição
    // POST /admin/falha/ativar) e LIDO por outra (a requisição GET /investimentos que
    // chega logo em seguida). Sem o volatile, uma thread poderia não "enxergar" a
    // mudança feita pela outra, por causa de cache de CPU. O volatile garante
    // visibilidade imediata entre threads.
    private volatile Estado estado = ESTADO_NORMAL;

    // O relógio é INJETADO (bean Clock) em vez de chamarmos Instant.now() direto.
    // PORQUÊ: no teste trocamos por um relógio que nós mesmos avançamos, e
    // conseguimos testar "passaram 61 segundos" sem esperar 61 segundos de verdade.
    private final Clock relogio;
    private final Duration duracao;

    public ModoFalha(Clock relogio,
                     @Value("${falha.duracao-segundos:60}") long duracaoSegundos) {
        this.relogio = relogio;
        this.duracao = Duration.ofSeconds(duracaoSegundos);
    }

    public void ativar(Modo modo) {
        if (modo == Modo.NORMAL) {
            desativar();
            return;
        }
        // O prazo começa a contar AGORA, a cada ativação.
        this.estado = new Estado(modo, relogio.instant().plus(duracao));
    }

    public void desativar() {
        this.estado = ESTADO_NORMAL;
    }

    public Modo getModo() {
        // A expiração é verificada NA LEITURA, sem @Scheduled nem thread extra:
        // se o prazo já passou, para quem pergunta o serviço já está NORMAL.
        // O efeito é o mesmo de "desligar no tempo certo", com menos peças móveis.
        Estado atual = this.estado;
        return expirou(atual) ? Modo.NORMAL : atual.modo();
    }

    // Quantos segundos faltam para a falha acabar (0 quando está NORMAL).
    // O painel usa isto para mostrar "termina em 42 s".
    public long getSegundosRestantes() {
        Estado atual = this.estado;
        if (atual.expiraEm() == null || expirou(atual)) {
            return 0;
        }
        long milis = Duration.between(relogio.instant(), atual.expiraEm()).toMillis();
        // Arredonda para CIMA: com 0,4 s restantes o painel mostra 1 s, não 0.
        return (milis + 999) / 1000;
    }

    private boolean expirou(Estado e) {
        return e.expiraEm() != null && !relogio.instant().isBefore(e.expiraEm());
    }
}
