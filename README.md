# Itaú Resilience BFF

Demonstração prática de **resiliência em microsserviços**: um Super App bancário que
continua **parcialmente funcional** quando uma dependência falha, em vez de cair por
inteiro. O padrão **BFF (Backend for Frontend)** centraliza a orquestração e a
resiliência (**Circuit Breaker + Retry + Timeout**, via Resilience4j) num só lugar.

[![CI](https://github.com/ximenesdev/itau-resilience-bff/actions/workflows/ci.yml/badge.svg)](https://github.com/ximenesdev/itau-resilience-bff/actions/workflows/ci.yml)
![Java](https://img.shields.io/badge/Java-25-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.0.6-6DB33F)
![Resilience4j](https://img.shields.io/badge/Resilience4j-2.4.0-1f6feb)
![React](https://img.shields.io/badge/React-19-61DAFB)
![Vite](https://img.shields.io/badge/Vite-8-646CFF)
![License](https://img.shields.io/badge/License-MIT-yellow)

[![Open in GitHub Codespaces](https://github.com/codespaces/badge.svg)](https://codespaces.new/ximenesdev/itau-resilience-bff)

**Ver ao vivo:** `https://resilience-bff.<sua-conta>.workers.dev` *(link entra aqui depois do primeiro deploy)*.
O backend liga sob demanda: se a tela disser "Demo desligada para economizar", é porque o
codespace está parado. Veja [Como a demo fica no ar de graça](#-como-a-demo-fica-no-ar-de-graça).

> **Aviso:** projeto **educacional/de portfólio**, **sem qualquer afiliação** com o
> Itaú Unibanco S.A. A marca "Itaú" e o laranja são usados apenas como cenário visual
> de estudo. Nenhum dado é real. Veja o [Disclaimer](#-disclaimer).

---

## 📑 Índice
- [Visão geral](#-visão-geral)
- [Arquitetura](#-arquitetura)
- [Stack](#-stack)
- [Destaque técnico: o Retry que estava "morto"](#-destaque-técnico-o-retry-que-estava-morto)
- [Quick start](#-quick-start)
- [Como a demo fica no ar de graça](#-como-a-demo-fica-no-ar-de-graça)
- [Endpoints do BFF](#-endpoints-do-bff)
- [Estrutura do repositório](#-estrutura-do-repositório)
- [Documentação](#-documentação)
- [Disclaimer](#-disclaimer)
- [Licença](#-licença)

---

## 🎯 Visão geral

![Painel do cliente com o serviço de saldo isolado em contingência, enquanto cartão e investimentos seguem normais](docs/img/dashboard.png)

*Painel do cliente — o serviço de saldo caiu e o disjuntor o **isolou**: aquele card exibe dados de contingência, enquanto cartão e investimentos seguem normais (2/3 serviços operacionais). É a degradação graciosa na prática.*

![Console de resiliência com o circuit breaker do saldo em OPEN (vermelho) e os demais em CLOSED](docs/img/resiliencia.png)

*Console de resiliência — o circuit breaker do saldo em `OPEN` (isolado) e os demais em `CLOSED`, com injeção de falha controlada e o estado dos circuitos atualizando em tempo real.*

O frontend consome **um único endpoint** do BFF (`/dashboard`), que por baixo chama
**três serviços de domínio** (saldo, cartão e investimentos) em paralelo. Cada chamada
é protegida por Circuit Breaker, Retry e Timeout. Se um serviço cai ou fica lento, o
BFF devolve um **fallback** para aquele pedaço e o restante do painel continua vivo — o
usuário nunca vê a tela inteira quebrar por causa de uma dependência.

A tela **Resiliência** permite **injetar falhas ao vivo** (erro 500 ou lentidão) e ver o
circuito abrir (`OPEN`), bloquear chamadas, e depois se recuperar (`HALF_OPEN` → `CLOSED`).

## 🏗 Arquitetura

```mermaid
flowchart LR
    subgraph Cliente
        FE["Frontend<br/>React + Vite · :5173"]
    end
    subgraph BFFLayer["Camada BFF"]
        BFF["BFF · Spring Boot · :8083<br/>Circuit Breaker · Retry · Timeout"]
    end
    subgraph Dominio["Serviços de domínio"]
        S1["servico-saldo<br/>:8080"]
        S2["servico-cartao<br/>:8081"]
        S3["servico-investimentos<br/>:8082"]
    end

    FE -->|"REST /dashboard"| BFF
    BFF -->|"REST protegido"| S1
    BFF -->|"REST protegido"| S2
    BFF -->|"REST protegido"| S3
```

| Serviço                  | Porta | Papel                                             |
| ------------------------ | ----- | ------------------------------------------------- |
| `servico-saldo`          | 8080  | Serviço de domínio — saldo da conta               |
| `servico-cartao`         | 8081  | Serviço de domínio — fatura do cartão             |
| `servico-investimentos`  | 8082  | Serviço de domínio — carteira de investimentos    |
| `bff`                    | 8083  | Agrega os 3 e aplica os padrões de resiliência    |
| `frontend`               | 5173  | SPA React (Vite) — painel de operações            |

## 🧰 Stack

| Camada       | Tecnologia                                             |
| ------------ | ------------------------------------------------------ |
| Linguagem    | Java 25                                                |
| Framework    | Spring Boot 4.0.6 (Spring Framework 7)                 |
| Resiliência  | Resilience4j 2.4.0 (`resilience4j-spring-boot4`)       |
| Build        | Gradle (multi-módulo) + wrapper                        |
| Observabilidade | Spring Boot Actuator                               |
| Frontend     | React 19 · Vite 8 · React Router 7 · Axios · Framer Motion |
| Containers   | Docker (multi-stage) + Docker Compose                  |

## 🔬 Destaque técnico: o Retry que estava "morto"

Durante a validação, descobri que o `maxAttempts: 2` do Retry **não tinha efeito nenhum**
— era configuração morta. A causa está na **ordem dos aspectos** AOP do Resilience4j.

Por padrão, o Retry é o aspecto **mais externo**:

```
Retry ( CircuitBreaker ( TimeLimiter ( chamada ) ) )   ❌
```

Como o **fallback vive no `@CircuitBreaker`**, o CB engole a falha e devolve o fallback
como **resultado de sucesso**. O Retry, por estar **por fora**, só enxerga "sucesso" e
**nunca tenta de novo**. Provei isso lendo as métricas do próprio Retry:
`successfulCallsWithoutRetryAttempt = 1` (1 sucesso, 0 retentativas) — mesmo com o
serviço falhando.

A correção foi **inverter a ordem** para o Circuit Breaker ser o mais externo:

```
CircuitBreaker ( Retry ( TimeLimiter ( chamada ) ) )   ✅
```

feita via *aspect order* no `application.yml` (no Spring, **menor número = mais externo**):

```yaml
circuitbreaker: { circuitBreakerAspectOrder: 1 }   # mais externo (guarda o fallback)
retry:          { retryAspectOrder: 2 }            # no meio → vê a falha crua e re-tenta
timelimiter:    { timeLimiterAspectOrder: 3 }      # mais interno → timeout por tentativa
```

Ganhos: o Retry passa a ver a **falha crua** e realmente re-tenta; o disjuntor conta
**requisições lógicas** (uma falha após esgotar retries = 1 falha no CB, sem distorção);
e cada tentativa tem seu próprio timeout. Há **teste automatizado** provando que o Retry
refaz a chamada e que o CB registra só 1 falha por requisição.

## 🚀 Quick start

### Pré-requisitos
- **JDK 25** (o wrapper do Gradle cuida da versão do Gradle)
- **Node.js 22.12+** e npm (para o frontend; o Vite aceita 20.19+, mas o Wrangler, usado no deploy, exige 22.12+)
- **Docker** + **Docker Compose** (opcional — só para o caminho containerizado)

### Opção A — Docker (backend em containers)
Na raiz do projeto:
```bash
docker compose up --build
```
Sobe os 4 serviços backend na ordem correta (os 3 de domínio primeiro; o BFF só quando
eles estão saudáveis). Depois, o frontend em outro terminal:
```bash
cd frontend
npm install
npm run dev
```
Detalhes e troubleshooting em [`docs/COMO-RODAR-DOCKER.md`](docs/COMO-RODAR-DOCKER.md).

### Opção B — Local (sem Docker)
Um terminal para cada serviço backend (Linux/macOS; no Windows use `gradlew.bat`):
```bash
./gradlew :backend:servico-saldo:bootRun
./gradlew :backend:servico-cartao:bootRun
./gradlew :backend:servico-investimentos:bootRun
./gradlew :backend:bff:bootRun
```
E o frontend:
```bash
cd frontend && npm install && npm run dev
```
O app abre em `http://localhost:5173` e conversa com o BFF em `localhost:8083`.

## ☁️ Como a demo fica no ar de graça

Sem domínio próprio, sem cartão e sem servidor ligado 24 h:

```mermaid
flowchart LR
    U["Navegador"] --> W["Cloudflare Worker<br/>resilience-bff.*.workers.dev"]
    W -- "arquivos do React" --> A[("build do Vite")]
    W -- "/dashboard · /resiliencia/*" --> C["GitHub Codespaces<br/>docker compose (BFF + 3 serviços)"]
```

- **Frontend sempre no ar:** um Worker da Cloudflare (plano grátis) serve o build do Vite
  e repassa só as rotas da API para o backend. O navegador fala com uma origem só, então
  o BFF não precisa liberar CORS.
- **Backend sob demanda:** o mesmo `compose.yml` roda num GitHub Codespace. O
  `.devcontainer/` sobe os 4 serviços sozinho a cada início, e o codespace para sozinho
  depois de um tempo sem uso. A cota grátis da conta pessoal cobre a demo com folga.
- **Sem tela quebrada:** com o codespace parado, o Worker responde `503 {"backend":"offline"}`
  e o painel mostra "Demo desligada para economizar", tentando de novo a cada 15 s.
- **Ninguém deixa a demo quebrada:** a falha injetada expira sozinha em 60 s, e a tela de
  Resiliência mostra a contagem regressiva.

### Roteiro de 30 segundos
1. Abra o site e veja os 3 cards normais no painel.
2. Na tela **Resiliência**, injete **erro** no serviço de saldo.
3. Volte ao painel algumas vezes: o card de saldo entra em contingência e o disjuntor
   abre (`OPEN`), enquanto cartão e investimentos seguem normais.
4. Espere a contagem chegar a zero: a falha some e o circuito volta a `CLOSED`.

### Rodar o Worker na sua máquina
Com o backend de pé em `localhost:8083`:
```bash
cd frontend
npm install
npm run preview:worker   # build do Vite + wrangler dev em http://localhost:8787
```
Para publicar: `npx wrangler login` e depois `npm run deploy`, com a variável
`BACKEND_URL` apontando para o endereço público da porta 8083 do codespace.

## 🔌 Endpoints do BFF

| Método | Rota                                        | Descrição                                    |
| ------ | ------------------------------------------- | -------------------------------------------- |
| `GET`  | `/dashboard`                                | Dados agregados (saldo + cartão + investimentos) |
| `GET`  | `/resiliencia/circuitos`                    | Estado de cada Circuit Breaker               |
| `POST` | `/resiliencia/falha/{servico}/ativar`       | Injeta falha (`?modo=erro` ou `?modo=lentidao`), que expira sozinha em 60 s |
| `POST` | `/resiliencia/falha/{servico}/desativar`    | Remove a falha injetada                      |
| `GET`  | `/resiliencia/falha/status`                 | Modo de cada serviço e `segundosRestantes` até a falha expirar |
| `GET`  | `/actuator/health` · `/actuator/circuitbreakers` | Saúde e estado dos disjuntores (Actuator) |

## 📂 Estrutura do repositório

```
.
├── backend/
│   ├── bff/                     # Backend for Frontend (orquestra + resiliência)
│   ├── servico-saldo/           # Serviço de domínio
│   ├── servico-cartao/          # Serviço de domínio
│   └── servico-investimentos/   # Serviço de domínio
├── .devcontainer/               # Codespace que sobe o compose sozinho
├── frontend/                    # SPA React + Vite (+ worker/ e wrangler.jsonc da Cloudflare)
├── docker/Dockerfile            # Dockerfile multi-stage reutilizável
├── compose.yml                  # Orquestração dos 4 serviços backend
├── build.gradle · settings.gradle   # Build Gradle multi-módulo
└── docs/                        # Guias: Docker e demonstração de resiliência
```

## 📚 Documentação
- [`docs/COMO-RODAR-DOCKER.md`](docs/COMO-RODAR-DOCKER.md) — subir tudo com Docker Compose
- [`docs/DEMO.md`](docs/DEMO.md) — reproduzir a demonstração de resiliência ao vivo
- [`frontend/README.md`](frontend/README.md) — detalhes do módulo de frontend

## ⚖️ Disclaimer

Este é um **projeto educacional e de portfólio**, criado para estudo de padrões de
resiliência em sistemas distribuídos. **Não possui qualquer afiliação, patrocínio ou
endosso do Itaú Unibanco S.A.** As referências visuais à marca "Itaú" servem apenas como
cenário realista de estudo; todos os dados exibidos são fictícios. Todas as marcas
pertencem aos seus respectivos donos.

## 📜 Licença

Distribuído sob a licença **MIT**. Veja [`LICENSE`](LICENSE).
