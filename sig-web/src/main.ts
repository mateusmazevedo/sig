import { createPinia } from 'pinia'
import { registerSW } from 'virtual:pwa-register'
import { createApp } from 'vue'
import App from '@/App.vue'
import { router } from '@/router'
import { useNotificationStore } from '@/stores/notificationStore'
import '@/style.css'

async function iniciar() {
  const app = createApp(App)
  app.use(createPinia())

  // Modo demonstracao (npm run dev:mock): sessao e API falsas. Esse ramo some do build de producao.
  if (import.meta.env.MODE === 'mock') {
    const { instalarMocks } = await import('@/mocks')
    instalarMocks()
  }

  app.use(router)
  app.mount('#app')

  registerSW({
    immediate: true,
    onOfflineReady: () => useNotificationStore().info('O painel já abre mesmo sem internet.', 'Pronto para uso offline'),
  })
}

void iniciar()
