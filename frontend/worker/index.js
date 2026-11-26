// =============================================================================
// WORKER DA CLOUDFLARE — a porta de entrada da demo no ar
// =============================================================================
// Este arquivo roda na rede da Cloudflare (não no navegador nem no Codespaces).
// Ele faz DUAS coisas:
//
// 1) Serve o frontend React (os arquivos de dist/). Essa parte fica SEMPRE no
//    ar e é grátis: são só arquivos estáticos.
//
// 2) Repassa as chamadas de API para o BFF, que roda no GitHub Codespaces
//    (endereço na variável BACKEND_URL). É um REVERSE PROXY: o navegador fala
//    com um endereço só (o do Worker) e o Worker fala com o backend.
//
// POR QUE UM PROXY NO MEIO, E NÃO O NAVEGADOR CHAMANDO O CODESPACES DIRETO?
// - Sem CORS: para o navegador, frontend e API têm a MESMA origem.
// - O endereço do backend fica num lugar só (variável do Worker). Se o
//   codespace for recriado e o endereço mudar, troca a variável, sem novo build.
// - O Worker consegue avisar "backend desligado" de um jeito que o frontend
//   entende, em vez de devolver a tela de login do GitHub ou um erro cru.
// =============================================================================

// Quanto esperar o backend antes de desistir. Precisa ser MAIOR que o pior caso
// normal do BFF (timeout de 2 s + retry), senão o Worker cortaria uma resposta
// de fallback legítima que só demorou um pouco.
const TEMPO_LIMITE_MS = 10000

// Só estes caminhos vão para o backend. É a MESMA lista do proxy de dev do
// vite.config.js, e pelo mesmo motivo: "/resiliencia" sozinho é a ROTA do SPA
// (a página Resiliência), não a API. E o /actuator fica de fora DE PROPÓSITO:
// métricas internas não são para o público.
export function ehRotaDaApi(caminho) {
  return caminho === '/dashboard'
    || caminho === '/resiliencia/circuitos'
    || caminho.startsWith('/resiliencia/falha/')
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url)

    // Tudo que não é API é arquivo do frontend (index.html, JS, CSS, imagens).
    // O tratamento de SPA (recarregar /resiliencia abre o app) está no
    // wrangler.jsonc, em assets.not_found_handling.
    if (!ehRotaDaApi(url.pathname)) {
      return env.ASSETS.fetch(request)
    }

    return repassarParaBackend(request, url, env)
  },
}

async function repassarParaBackend(request, url, env) {
  if (!env.BACKEND_URL) {
    return avisoBackend('offline')
  }

  const destino = new URL(url.pathname + url.search, env.BACKEND_URL)

  // Repassamos só os cabeçalhos que a API precisa. Cookies e afins do visitante
  // NÃO seguem para o backend: o Worker não deve vazar nada de quem visita.
  const cabecalhos = new Headers()
  for (const nome of ['accept', 'content-type']) {
    const valor = request.headers.get(nome)
    if (valor) cabecalhos.set(nome, valor)
  }

  let resposta
  try {
    resposta = await fetch(destino, {
      method: request.method,
      headers: cabecalhos,
      body: ['GET', 'HEAD'].includes(request.method) ? undefined : request.body,
      // 'manual': se o GitHub tentar redirecionar (tela de login, porta privada
      // ou codespace desligado), NÃO seguimos. Um redirecionamento aqui já é o
      // sinal de que o backend não está disponível.
      redirect: 'manual',
      signal: AbortSignal.timeout(TEMPO_LIMITE_MS),
    })
  } catch {
    // Falha de rede ou tempo esgotado: para o visitante, o backend está fora.
    return avisoBackend('offline')
  }

  // Redirecionamento = não chegamos no BFF (ver o comentário do 'manual').
  if (resposta.status >= 300 && resposta.status < 400) {
    return avisoBackend('offline')
  }

  // O BFF SEMPRE responde JSON (inclusive os erros do Spring e os fallbacks).
  // Se veio JSON, é o BFF falando: repassa como veio, com o mesmo status.
  const tipo = resposta.headers.get('content-type') || ''
  if (tipo.includes('application/json')) {
    return new Response(resposta.body, {
      status: resposta.status,
      headers: {
        'content-type': tipo,
        // Estado de resiliência muda a cada segundo: nada de cache.
        'cache-control': 'no-store',
      },
    })
  }

  // Não é JSON, então não é o BFF. Um 502/503/504 do gateway do GitHub indica
  // que o codespace está ligado mas o BFF ainda não está ouvindo a porta (está
  // subindo). Qualquer outra coisa tratamos como desligado.
  // REGRA A CONFIRMAR: confira com o curl do passo a passo o que o GitHub
  // devolve com o codespace desligado e subindo, e ajuste aqui se precisar.
  if ([502, 503, 504].includes(resposta.status)) {
    return avisoBackend('ligando')
  }
  return avisoBackend('offline')
}

// Resposta padronizada que o frontend reconhece (ver src/api/estadoBackend.js).
function avisoBackend(estado) {
  return Response.json(
    { backend: estado },
    { status: 503, headers: { 'cache-control': 'no-store' } },
  )
}
