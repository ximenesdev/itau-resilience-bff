// ============================================================================
// O BACKEND ESTÁ LIGADO? (demo sob demanda)
// ============================================================================
// No ar, o backend roda no GitHub Codespaces e só fica ligado quando alguém
// liga o codespace. Quando ele está desligado (ou subindo), o Worker da
// Cloudflare que fica na frente responde HTTP 503 com um JSON próprio:
//   { "backend": "offline" }  -> codespace desligado
//   { "backend": "ligando" }  -> codespace ligado, mas o BFF ainda não respondeu
//
// Esta função centraliza a leitura desse aviso para as duas páginas (Painel e
// Resiliência) decidirem a mesma coisa do mesmo jeito. Qualquer outro erro
// (ex.: o BFF caiu rodando local) continua sendo tratado como erro comum.

// De quanto em quanto tempo tentamos de novo enquanto o backend está fora.
// Bem mais devagar que o polling normal: não adianta martelar um backend
// desligado, e cada tentativa é uma requisição a mais no Worker.
export const INTERVALO_BACKEND_FORA = 15000

// Recebe o erro do axios e devolve 'offline', 'ligando' ou null (erro comum).
export function estadoDoBackend(erro) {
  const resposta = erro?.response
  const estado = resposta?.data?.backend
  if (resposta?.status === 503 && (estado === 'offline' || estado === 'ligando')) {
    return estado
  }
  return null
}

// Textos exibidos para cada estado, num lugar só.
export const AVISO_BACKEND = {
  offline: {
    titulo: 'Demo desligada para economizar',
    texto: 'O backend roda sob demanda e está desligado agora. Esta tela tenta de novo a cada 15 s.',
  },
  ligando: {
    titulo: 'Backend ligando…',
    texto: 'Os 4 serviços estão subindo. A tela atualiza sozinha quando eles responderem.',
  },
}
