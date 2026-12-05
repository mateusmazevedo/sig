import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { VitePWA } from 'vite-plugin-pwa'
import { loadEnv } from 'vite'
import { defineConfig } from 'vitest/config'

/**
 * "Painel de Bolso": a unica parte do app que abre offline.
 *
 * Estrategia StaleWhileRevalidate: o service worker responde NA HORA com o ultimo dado em cache
 * (abre mesmo sem sinal) e, em paralelo, busca o dado novo e atualiza o cache. Quando o dado
 * mudou, o SW avisa a pagina pelo BroadcastChannel "sig-api-updates" (veja usePainelDeBolso.ts)
 * e a tela se atualiza sozinha.
 *
 * Somente 3 rotas de AGREGADOS sao cacheadas (nada nominal: LGPD). A allowlist precisa ficar em
 * sincronia com src/services/painelService.ts. O cache e apagado no logout (authStore).
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  return {
    plugins: [
      vue(),
      VitePWA({
        registerType: 'autoUpdate',
        injectRegister: false, // o registro e feito em main.ts (virtual:pwa-register)
        // gera os icones PNG/maskable a partir de public/logo.svg; os links de favicon ficam no index.html
        pwaAssets: { config: true, includeHtmlHeadLinks: false },
        manifest: {
          name: 'SIG - Sistema de Inteligência Gerencial',
          short_name: 'SIG',
          description: 'Painel de bolso do gestor municipal',
          lang: 'pt-BR',
          start_url: '/',
          scope: '/',
          display: 'standalone',
          orientation: 'portrait',
          background_color: '#f8fafc',
          theme_color: '#1e3a5f', // o <meta theme-color> acompanha o tema do municipio em tempo de execucao
        },
        workbox: {
          globPatterns: ['**/*.{js,css,html,svg,png,ico,woff2}'],
          navigateFallback: '/index.html',
          navigateFallbackDenylist: [/^\/api\//],
          cleanupOutdatedCaches: true,
          clientsClaim: true,
          skipWaiting: true,
          runtimeCaching: [
            {
              // regex (e nao funcao): o conteudo e serializado para dentro do service worker
              urlPattern: /\/api\/v1\/(contratos\/alertas|dashboard\/resumo|executivo\/lrf|tenant\/tema|escalonamento\/resumo)$/,
              handler: 'StaleWhileRevalidate',
              method: 'GET',
              options: {
                cacheName: 'sig-painel-de-bolso',
                expiration: { maxEntries: 20, maxAgeSeconds: 60 * 60 * 24 * 7 },
                cacheableResponse: { statuses: [200] }, // nunca guarda 401/403/5xx
                broadcastUpdate: { channelName: 'sig-api-updates', options: {} },
              },
            },
          ],
        },
        devOptions: { enabled: false },
      }),
    ],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: {
      proxy: {
        '/api': { target: env.VITE_DEV_API_PROXY ?? 'http://localhost:8080', changeOrigin: true },
      },
    },
    test: {
      environment: 'node',
      include: ['src/**/*.test.ts'],
    },
  }
})

