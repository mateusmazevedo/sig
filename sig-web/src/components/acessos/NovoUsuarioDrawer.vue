<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import PainelLateral from '@/components/ui/PainelLateral.vue'
import PerfilChip from '@/components/ui/PerfilChip.vue'
import { ApiError } from '@/services/api'
import { alterarContato, alterarPerfis, alterarSecretaria, criarUsuario } from '@/services/usuariosService'
import type { Papel, PerfilOpcao, SecretariaItem, UsuarioCriado, UsuarioItem } from '@/types/api'
import { apenasDigitos, celularValido, emailValido, formatarCelular, formatarCnpj } from '@/utils/pessoa'
import { alternarPerfil, mesmosPerfis, ORDEM_PERFIS, PERFIL_INFO, PRIVILEGIOS_ADMIN } from '@/utils/perfis'

/**
 * Slide-over de cadastro E de edicao de acessos.
 *  - sem `usuario`: cria (nome, e-mail, perfis; a API devolve a senha provisoria);
 *  - com `usuario`: edita SO os perfis (nome e e-mail ficam somente leitura) e chama PUT /{id}/perfis.
 */
const props = defineProps<{
  aberto: boolean
  /** Perfis que quem esta logado pode conceder (a API decide; MASTER so aparece para MASTER). */
  perfis: PerfilOpcao[]
  /** Secretarias do municipio (dropdown; obrigatoria para SECRETARIO e GESTOR_CONTRATO). */
  secretarias: SecretariaItem[]
  /** Usuario em edicao; null/ausente = novo cadastro. */
  usuario?: UsuarioItem | null
  /** Id de quem esta logado (para impedir que remova de si mesmo o acesso administrativo). */
  meuId?: string | null
}>()

const emit = defineEmits<{
  fechar: []
  criado: [resposta: UsuarioCriado]
  salvo: [usuario: UsuarioItem]
}>()

const form = reactive({ nome: '', email: '', perfis: [] as Papel[], cnpj: '', telefone: '', secretariaId: '' })
const tocado = reactive({ nome: false, email: false, perfis: false, secretaria: false, cnpj: false, telefone: false })
const enviando = ref(false)
const erroServidor = reactive<{ nome?: string; email?: string; perfis?: string; secretaria?: string; cnpj?: string; telefone?: string; geral?: string }>({})

const editando = computed(() => !!props.usuario)
const editandoAMimMesmo = computed(() => !!props.usuario && props.usuario.id === props.meuId)

const opcoes = computed(() =>
  [...props.perfis].sort((a, b) => ORDEM_PERFIS.indexOf(a.codigo) - ORDEM_PERFIS.indexOf(b.codigo)),
)
/** SECRETARIO e GESTOR_CONTRATO atuam so na propria secretaria: sem uma, nao enxergam dados fiscais nem contratos. */
const precisaSecretaria = computed(() => form.perfis.some((p) => p === 'SECRETARIO' || p === 'GESTOR_CONTRATO'))
const secretariaMudou = computed(() => !!props.usuario && precisaSecretaria.value && form.secretariaId !== (props.usuario.secretariaId ?? ''))
const ehTerceirizada = computed(() => form.perfis.includes('TERCEIRIZADA'))

/** Ao editar a si mesmo, o acesso administrativo que ja se tem nao pode ser desmarcado (a API tambem recusa). */
function travado(codigo: Papel): boolean {
  return editandoAMimMesmo.value && PRIVILEGIOS_ADMIN.includes(codigo) && !!props.usuario?.perfis.includes(codigo)
}

/** Perfis (e CNPJ, se terceirizada) mudaram: vai para PUT /perfis. No cadastro, sempre true. */
const perfisMudaram = computed(() => {
  const u = props.usuario
  if (!u) return true
  return (
    !mesmosPerfis(form.perfis, u.perfis) ||
    (ehTerceirizada.value && apenasDigitos(form.cnpj) !== (u.fornecedorCnpj ?? ''))
  )
})

/** Celular mudou: vai para PUT /contato. */
const telefoneMudou = computed(
  () => !!props.usuario && apenasDigitos(form.telefone) !== (props.usuario.telefoneWhatsapp ?? ''),
)

const mudou = computed(() => perfisMudaram.value || telefoneMudou.value || secretariaMudou.value)

// validacao no cliente (espelha as regras do backend; a API continua sendo a autoridade)
const erros = computed(() => ({
  nome: !editando.value && form.nome.trim().length < 3 ? 'Informe o nome completo.' : '',
  email: !editando.value && !emailValido(form.email) ? 'Informe um e-mail válido.' : '',
  perfis: form.perfis.length === 0 ? 'Escolha ao menos um perfil.' : '',
  secretaria: precisaSecretaria.value && !form.secretariaId ? 'Escolha a secretaria deste cargo.' : '',
  cnpj: ehTerceirizada.value && apenasDigitos(form.cnpj).length !== 14 ? 'Informe o CNPJ com 14 dígitos.' : '',
  // vazio e valido (celular e opcional); se preenchido, precisa ser DDD + numero
  telefone: apenasDigitos(form.telefone) && !celularValido(form.telefone) ? 'Informe DDD e número: 10 ou 11 dígitos.' : '',
}))
const valido = computed(() => Object.values(erros.value).every((e) => e === ''))

const mostrar = (campo: 'nome' | 'email' | 'perfis' | 'secretaria' | 'cnpj' | 'telefone') =>
  (tocado[campo] ? erros.value[campo] : '') || erroServidor[campo] || ''

function escolherCargo(valor: string) {
  tocado.perfis = true
  erroServidor.perfis = undefined
  form.perfis = valor ? [valor as Papel] : []
  if (!precisaSecretaria.value) form.secretariaId = ''
}

function alternar(codigo: Papel) {
  if (travado(codigo)) return
  tocado.perfis = true
  erroServidor.perfis = undefined
  form.perfis = alternarPerfil(form.perfis, codigo)
}

watch(
  () => props.aberto,
  (abriu) => {
    if (!abriu) return
    const u = props.usuario
    Object.assign(form, {
      nome: u?.nome ?? '',
      email: u?.email ?? '',
      perfis: u ? [...u.perfis] : [],
      cnpj: u?.fornecedorCnpj ? formatarCnpj(u.fornecedorCnpj) : '',
      telefone: u?.telefoneWhatsapp ? formatarCelular(u.telefoneWhatsapp) : '',
      secretariaId: u?.secretariaId ?? '',
    })
    Object.assign(tocado, { nome: false, email: false, perfis: false, secretaria: false, cnpj: false, telefone: false })
    Object.assign(erroServidor, { nome: undefined, email: undefined, perfis: undefined, cnpj: undefined, telefone: undefined, geral: undefined })
  },
)

function tratarErro(e: unknown) {
  if (!(e instanceof ApiError)) {
    erroServidor.geral = 'Não foi possível concluir. Tente novamente.'
  } else if (e.status === 400 && e.problem.erros?.length) {
    for (const { campo, mensagem } of e.problem.erros) {
      if (campo === 'fornecedorCnpj') erroServidor.cnpj = mensagem
      else if (campo === 'secretariaId') erroServidor.secretaria = mensagem
      else if (campo === 'telefoneWhatsapp') erroServidor.telefone = mensagem
      else if (campo === 'nome' || campo === 'email' || campo === 'perfis') erroServidor[campo] = mensagem
    }
  } else if (e.status === 409 && !editando.value) {
    erroServidor.email = e.message // e-mail ja cadastrado
  } else if (e.status === 0) {
    erroServidor.geral = 'Sem conexão com o servidor. Verifique sua internet.'
  } else if (e.status === 404) {
    erroServidor.geral = 'Este usuário não existe mais. Feche e atualize a lista.'
  } else {
    erroServidor.geral = e.message // 403 (sem permissao), 409 (edicao simultanea), 422 (regra de negocio)
  }
}

async function enviar() {
  Object.assign(tocado, { nome: true, email: true, perfis: true, secretaria: true, cnpj: true, telefone: true })
  if (!valido.value || enviando.value || (editando.value && !mudou.value)) return
  enviando.value = true
  Object.assign(erroServidor, { nome: undefined, email: undefined, perfis: undefined, cnpj: undefined, telefone: undefined, geral: undefined })
  const cnpj = ehTerceirizada.value ? apenasDigitos(form.cnpj) : undefined
  const telefone = apenasDigitos(form.telefone) || undefined
  try {
    if (props.usuario) {
      // dois endpoints, so os que mudaram; o resultado da ultima chamada vale como "salvo"
      let atualizado = props.usuario
      if (telefoneMudou.value) atualizado = await alterarContato(props.usuario.id, { telefoneWhatsapp: telefone ?? null })
      if (perfisMudaram.value) {
        atualizado = await alterarPerfis(props.usuario.id, {
          perfis: form.perfis,
          fornecedorCnpj: cnpj,
          secretariaId: precisaSecretaria.value && form.secretariaId ? form.secretariaId : undefined,
        })
      }
      if (secretariaMudou.value && atualizado.secretariaId !== (form.secretariaId || null)) atualizado = await alterarSecretaria(props.usuario.id, form.secretariaId || null)
      emit('salvo', atualizado)
    } else {
      emit('criado', await criarUsuario({ nome: form.nome.trim(), email: form.email.trim(), perfis: form.perfis, fornecedorCnpj: cnpj, telefoneWhatsapp: telefone,
        secretariaId: precisaSecretaria.value && form.secretariaId ? form.secretariaId : undefined }))
    }
  } catch (e) {
    tratarErro(e)
  } finally {
    enviando.value = false
  }
}

const campo =
  'mt-1.5 block min-h-12 w-full rounded-xl border-0 px-3.5 text-base shadow-sm ring-1 ring-inset placeholder:text-slate-500 dark:placeholder:text-slate-400 focus:ring-2 focus:ring-inset focus:ring-primary'
const campoLivre = 'bg-white dark:bg-slate-800/70 text-slate-900 dark:text-slate-100'
const campoBloqueado = 'cursor-not-allowed bg-slate-100 dark:bg-slate-800/30 text-slate-600 dark:text-slate-400 ring-slate-200 dark:ring-slate-700 focus:ring-slate-300 dark:focus:ring-slate-600'
</script>

<template>
  <PainelLateral
    :aberto="aberto"
    :titulo="editando ? 'Editar acessos' : 'Novo usuário'"
    :subtitulo="editando ? 'Ajuste os perfis e o celular do WhatsApp. Nome e e-mail não mudam aqui.' : 'Dê acesso ao SIG a uma pessoa do município.'"
    :persistente="enviando"
    @fechar="emit('fechar')"
  >
    <form id="form-usuario" class="space-y-6" novalidate @submit.prevent="enviar">
      <div>
        <label for="nu-nome" class="flex items-center gap-1.5 text-sm font-medium text-slate-800 dark:text-slate-200">
          Nome completo
          <svg v-if="editando" class="h-3.5 w-3.5 text-slate-500 dark:text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-label="Somente leitura">
            <rect x="4" y="10" width="16" height="10" rx="2.5" /><path d="M8 10V7a4 4 0 0 1 8 0v3" />
          </svg>
        </label>
        <input
          id="nu-nome"
          v-model="form.nome"
          v-bind="editando ? {} : { 'data-autofocus': '' }"
          type="text"
          autocomplete="off"
          placeholder="Ex.: Maria de Souza Lima"
          :readonly="editando"
          :class="[campo, editando ? campoBloqueado : [campoLivre, mostrar('nome') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']]"
          :aria-invalid="!!mostrar('nome')"
          aria-describedby="nu-nome-erro"
          @blur="tocado.nome = true"
        />
        <p id="nu-nome-erro" class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('nome') }}</p>
      </div>

      <div>
        <label for="nu-email" class="flex items-center gap-1.5 text-sm font-medium text-slate-800 dark:text-slate-200">
          E-mail
          <svg v-if="editando" class="h-3.5 w-3.5 text-slate-500 dark:text-slate-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-label="Somente leitura">
            <rect x="4" y="10" width="16" height="10" rx="2.5" /><path d="M8 10V7a4 4 0 0 1 8 0v3" />
          </svg>
        </label>
        <input
          id="nu-email"
          v-model="form.email"
          type="email"
          inputmode="email"
          autocomplete="off"
          autocapitalize="none"
          spellcheck="false"
          placeholder="nome@prefeitura.gov.br"
          :readonly="editando"
          :class="[campo, editando ? campoBloqueado : [campoLivre, mostrar('email') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']]"
          :aria-invalid="!!mostrar('email')"
          aria-describedby="nu-email-erro"
          @blur="tocado.email = true"
        />
        <p id="nu-email-erro" class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('email') }}</p>
      </div>

      <div>
        <label for="nu-telefone" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Celular (WhatsApp)</label>
        <input
          id="nu-telefone"
          :value="form.telefone"
          type="tel"
          inputmode="tel"
          autocomplete="off"
          placeholder="(00) 00000-0000"
          maxlength="16"
          :class="[campo, campoLivre, 'font-mono tracking-wide', mostrar('telefone') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']"
          :aria-invalid="!!mostrar('telefone')"
          aria-describedby="nu-telefone-ajuda nu-telefone-erro"
          @input="form.telefone = formatarCelular(($event.target as HTMLInputElement).value)"
          @blur="tocado.telefone = true"
        />
        <p id="nu-telefone-ajuda" class="mt-1 text-sm text-slate-500 dark:text-slate-400">
          Opcional. Recebe os alertas de processos parados.
        </p>
        <p id="nu-telefone-erro" class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('telefone') }}</p>
      </div>

      <div v-if="!editando">
        <label for="nu-cargo" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Cargo / perfil <span class="text-red-600" aria-hidden="true">*</span></label>
        <select
          id="nu-cargo"
          :value="form.perfis[0] ?? ''"
          :class="[campo, campoLivre, mostrar('perfis') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']"
          :aria-invalid="!!mostrar('perfis')"
          @change="escolherCargo(($event.target as HTMLSelectElement).value)"
          @blur="tocado.perfis = true"
        >
          <option value="">Escolha o cargo</option>
          <option v-for="o in opcoes" :key="o.codigo" :value="o.codigo">{{ o.nome }}</option>
        </select>
        <p class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('perfis') }}</p>
        <p v-if="form.perfis[0]" class="mt-1 text-sm text-slate-600 dark:text-slate-400">{{ PERFIL_INFO[form.perfis[0]].descricao }}</p>
      </div>

      <fieldset v-else>
        <legend class="text-sm font-medium text-slate-800 dark:text-slate-200">Perfis de acesso</legend>
        <p class="mt-0.5 text-sm text-slate-500 dark:text-slate-400">Toque para escolher um ou mais.</p>
        <div class="mt-3 flex flex-wrap gap-2" role="group" aria-label="Perfis de acesso">
          <PerfilChip
            v-for="(o, i) in opcoes"
            :key="o.codigo"
            v-bind="editando && i === 0 ? { 'data-autofocus': '' } : {}"
            :perfil="o.codigo"
            :rotulo="o.nome"
            selecionavel
            :selecionado="form.perfis.includes(o.codigo)"
            :desabilitado="travado(o.codigo) || (ehTerceirizada && o.codigo !== 'TERCEIRIZADA')"
            :dica="travado(o.codigo) ? 'Você não pode remover o seu próprio acesso administrativo' : undefined"
            @alternar="alternar(o.codigo)"
          />
        </div>
        <p class="mt-2 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('perfis') }}</p>

        <ul v-if="form.perfis.length" class="mt-1 space-y-1.5 rounded-xl bg-slate-900/[0.03] dark:bg-slate-900 p-3 text-sm text-slate-600 dark:text-slate-400">
          <li v-for="p in form.perfis" :key="p" class="flex gap-2">
            <span class="mt-1.5 h-1.5 w-1.5 shrink-0 rounded-full" :class="PERFIL_INFO[p].ponto" aria-hidden="true" />
            <span><strong class="font-medium text-slate-800 dark:text-slate-200">{{ PERFIL_INFO[p].rotulo }}:</strong> {{ PERFIL_INFO[p].descricao }}</span>
          </li>
        </ul>
        <p v-if="editandoAMimMesmo" class="mt-3 text-sm text-slate-500 dark:text-slate-400">
          Esta é a sua conta: os perfis administrativos que você já tem ficam travados.
        </p>
      </fieldset>

      <div v-if="precisaSecretaria">
        <label for="nu-secretaria" class="block text-sm font-medium text-slate-800 dark:text-slate-200">Secretaria <span class="text-red-600" aria-hidden="true">*</span></label>
        <select
          id="nu-secretaria"
          v-model="form.secretariaId"
          :class="[campo, campoLivre, mostrar('secretaria') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']"
          :aria-invalid="!!mostrar('secretaria')"
          required
          @change="tocado.secretaria = true"
          @blur="tocado.secretaria = true"
        >
          <option value="">Escolha a secretaria</option>
          <option v-for="sec in secretarias" :key="sec.id" :value="sec.id">{{ sec.nome }}</option>
        </select>
        <p class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('secretaria') }}</p>
        <p class="text-sm text-slate-600 dark:text-slate-400">Secretário e gestor de contrato atuam só na própria secretaria.</p>
      </div>

      <!-- so para empresa terceirizada -->
      <Transition
        enter-active-class="transition duration-300 ease-out"
        enter-from-class="-translate-y-2 opacity-0"
        leave-active-class="transition duration-150 ease-in"
        leave-to-class="-translate-y-2 opacity-0"
      >
        <div v-if="ehTerceirizada">
          <label for="nu-cnpj" class="block text-sm font-medium text-slate-800 dark:text-slate-200">CNPJ da empresa</label>
          <input
            id="nu-cnpj"
            :value="form.cnpj"
            type="text"
            inputmode="numeric"
            autocomplete="off"
            placeholder="00.000.000/0000-00"
            :class="[campo, campoLivre, 'font-mono tracking-wide', mostrar('cnpj') ? 'ring-red-400' : 'ring-slate-200 dark:ring-slate-700']"
            :aria-invalid="!!mostrar('cnpj')"
            @input="form.cnpj = formatarCnpj(($event.target as HTMLInputElement).value)"
            @blur="tocado.cnpj = true"
          />
          <p class="mt-1 min-h-5 text-sm text-red-600 dark:text-red-400">{{ mostrar('cnpj') }}</p>
        </div>
      </Transition>

      <!-- aviso: criacao x edicao -->
      <div v-if="!editando" class="flex gap-3 rounded-2xl bg-primary/[0.06] p-4 ring-1 ring-inset ring-primary/15">
        <svg class="mt-0.5 h-5 w-5 shrink-0 text-primary" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <rect x="4" y="10" width="16" height="10" rx="2.5" />
          <path d="M8 10V7a4 4 0 0 1 8 0v3" />
        </svg>
        <p class="text-sm leading-relaxed text-slate-700 dark:text-slate-300">
          O sistema gera uma <strong class="font-semibold">senha provisória</strong> e a mostra
          <strong class="font-semibold">uma única vez</strong> ao final. A pessoa deverá trocá-la no primeiro acesso.
        </p>
      </div>
      <div v-else class="flex gap-3 rounded-2xl bg-amber-50/80 dark:bg-amber-500/10 p-4 ring-1 ring-inset ring-amber-200 dark:ring-amber-500/30">
        <svg class="mt-0.5 h-5 w-5 shrink-0 text-amber-600 dark:text-amber-400" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" />
        </svg>
        <p class="text-sm leading-relaxed text-amber-900 dark:text-amber-200">
          A mudança vale a partir do <strong class="font-semibold">próximo login</strong> da pessoa. Quem já está
          conectado mantém os perfis anteriores até a sessão expirar (<strong class="font-semibold">até 4 horas</strong>).
        </p>
      </div>

      <p v-if="erroServidor.geral" class="rounded-xl bg-red-50 dark:bg-red-500/10 p-3 text-sm text-red-900 dark:text-red-200 ring-1 ring-inset ring-red-200 dark:ring-red-500/30" role="alert">
        {{ erroServidor.geral }}
      </p>
    </form>

    <template #rodape>
      <div class="flex items-center justify-end gap-3">
        <button
          type="button"
          class="min-h-12 rounded-xl px-5 text-sm font-semibold text-slate-700 dark:text-slate-300 transition hover:bg-slate-900/5 dark:hover:bg-white/10 disabled:opacity-50"
          :disabled="enviando"
          @click="emit('fechar')"
        >
          Cancelar
        </button>
        <button
          type="submit"
          form="form-usuario"
          class="inline-flex min-h-12 min-w-44 items-center justify-center gap-2 rounded-xl bg-gradient-to-b from-primary to-primary-dark px-5 text-sm font-semibold text-primary-contrast shadow-md shadow-primary/25 transition hover:brightness-110 active:scale-[0.98] disabled:opacity-50 disabled:shadow-none"
          :disabled="enviando || (editando && !mudou)"
        >
          <svg v-if="enviando" class="h-4 w-4 animate-spin" viewBox="0 0 24 24" fill="none" aria-hidden="true">
            <circle cx="12" cy="12" r="9" stroke="currentColor" stroke-width="3" opacity="0.3" />
            <path d="M21 12a9 9 0 0 0-9-9" stroke="currentColor" stroke-width="3" stroke-linecap="round" />
          </svg>
          {{ enviando ? (editando ? 'Salvando…' : 'Criando…') : editando ? 'Salvar alterações' : 'Criar usuário' }}
        </button>
      </div>
    </template>
  </PainelLateral>
</template>
