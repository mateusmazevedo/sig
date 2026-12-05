import type { Config } from 'tailwindcss'

/**
 * Duas camadas de cor, de proposito:
 *  1) IDENTIDADE DO SIG (esta, fixa): Deep Navy, Emerald e o vidro. E a cara do produto ANTES de a prefeitura
 *     entrar (login, vitrine) e o que nunca muda entre municipios.
 *  2) MARCA DO MUNICIPIO (white-label): `primary`/`accent`, variaveis CSS preenchidas por useTheme.ts como
 *     TRIPLAS "r g b" (o formato que permite opacidade: bg-primary/10, border-primary/30...).
 */
export default {
  // modo escuro por classe: useModoCor alterna `dark` na tag <html>
  darkMode: 'class',
  content: ['./index.html', './src/**/*.{vue,ts}'],
  theme: {
    extend: {
      fontFamily: {
        // Inter e carregada de verdade (style.css, @fontsource-variable/inter); o resto e so rede de seguranca
        sans: ['"Inter Variable"', 'Inter', 'ui-sans-serif', 'system-ui', '-apple-system', '"Segoe UI"', 'Roboto', '"Helvetica Neue"', 'Arial', 'sans-serif'],
      },
      colors: {
        primary: {
          DEFAULT: 'rgb(var(--color-primary) / <alpha-value>)',
          dark: 'rgb(var(--color-primary-dark) / <alpha-value>)',
          light: 'rgb(var(--color-primary-light) / <alpha-value>)',
          contrast: 'rgb(var(--color-on-primary) / <alpha-value>)',
        },
        accent: 'rgb(var(--color-accent) / <alpha-value>)',
        sig: {
          navy: '#020617', // fundo principal no escuro (Deep Navy)
          deep: '#050c24', // degrau acima do fundo: paineis e dobras
          ink: '#0b1736', // degrau de destaque: cartoes e brilhos
          emerald: '#10b981', // CTA e sucesso
          'emerald-claro': '#34d399',
        },
      },
      boxShadow: {
        // reflexo na borda superior + sombra funda: o "vidro" no escuro
        vidro: 'inset 0 1px 0 0 rgb(255 255 255 / 0.08), 0 24px 48px -24px rgb(0 0 0 / 0.6)',
        // o mesmo no claro: borda superior branca e sombra curta e fria
        // lente no claro: aresta clara em cima, filete escuro em baixo, sombra longa e fria para dar profundidade
        'vidro-claro': 'inset 0 1px 0 0 rgb(255 255 255 / 0.95), inset 0 -1px 0 0 rgb(15 23 42 / 0.05), 0 2px 4px rgb(15 23 42 / 0.04), 0 24px 48px -20px rgb(15 23 42 / 0.22)',
        'vidro-modal': 'inset 0 1px 0 0 rgb(255 255 255 / 0.12), 0 32px 80px -16px rgb(0 0 0 / 0.65)',
        'brilho-emerald': '0 10px 40px -8px rgb(16 185 129 / 0.55)',
      },
    },
  },
} satisfies Config
