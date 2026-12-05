// Executa antes do app (evita o flash). MESMA regra de src/utils/modoCor.ts:
//  - "light"/"dark" guardados = escolha manual, ABSOLUTA (ignora o modo do sistema);
//  - nada guardado (ou qualquer outro valor, como o antigo "auto") = a pessoa nunca escolheu: segue o sistema.
(function () {
  var escuro = false
  try {
    var salvo = localStorage.getItem('sig:modo-cor')
    escuro = salvo === 'dark' || (salvo !== 'light' && window.matchMedia('(prefers-color-scheme: dark)').matches)
  } catch (e) {
    /* storage bloqueado: segue o sistema, se possivel */
    try {
      escuro = window.matchMedia('(prefers-color-scheme: dark)').matches
    } catch (e2) {}
  }
  var raiz = document.documentElement
  if (escuro) raiz.classList.add('dark')
  // color-scheme ja no primeiro frame: o fundo padrao do navegador (e as barras de rolagem) nasce no modo certo
  raiz.style.colorScheme = escuro ? 'dark' : 'light'
})()
