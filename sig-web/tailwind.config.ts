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
    // FLAT / INSTITUCIONAL: cantos quase retos em todo o app (os rounded-xl/2xl legados viram 2-4 px) e nenhuma
    // sombra projetada. `full` fica so para pontos e avatares circulares.
    borderRadius: {
      none: '0',
      sm: '2px',
      DEFAULT: '2px',
      md: '3px',
      lg: '3px',
      xl: '4px',
      '2xl': '4px',
      '3xl': '4px',
      full: '9999px',
    },
    boxShadow: {
      sm: 'none',
      DEFAULT: 'none',
      md: 'none',
      lg: 'none',
      xl: 'none',
      '2xl': 'none',
      inner: 'none',
      none: 'none',
      vidro: 'none',
      'vidro-claro': 'none',
      'vidro-modal': 'none',
      'brilho-emerald': 'none',
    },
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
        // verde institucional, sobrio (substitui o verde-esmeralda vivo do Tailwind em todo o app)
        emerald: {
          50: '#f2f6f3', 100: '#e0e9e3', 200: '#c0d2c7', 300: '#97b4a3', 400: '#6e9680',
          500: '#4c7a62', 600: '#3b6350', 700: '#304f41', 800: '#274035', 900: '#1f332a', 950: '#10201a',
        },
        sig: {
          navy: '#020617', // fundo principal no escuro (Deep Navy)
          deep: '#050c24', // degrau acima do fundo: paineis e dobras
          ink: '#0b1736', // degrau de destaque: cartoes e brilhos
          emerald: '#4c7a62', // sucesso e avanco (verde sobrio)
          'emerald-claro': '#6e9680',
        },
      },
    },
  },
} satisfies Config
