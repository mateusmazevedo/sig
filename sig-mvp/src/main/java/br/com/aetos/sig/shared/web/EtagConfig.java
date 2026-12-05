package br.com.aetos.sig.shared.web;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

/**
 * ETag so nas 3 rotas do Painel de Bolso (as mesmas que o service worker do PWA guarda em cache).
 *
 * O filtro calcula um hash do corpo da resposta. Isso serve a dois fins:
 *  - o service worker compara o ETag da copia em cache com o da resposta nova e so avisa a tela
 *    quando mudou de verdade (broadcastUpdate), sem "atualizacoes" falsas;
 *  - se o cliente reenviar If-None-Match e nada mudou, responde 304 sem corpo (economiza dados moveis).
 * Fica restrito a estas rotas porque o filtro precisa guardar a resposta inteira em memoria.
 * Mantenha a lista igual a ROTAS_PAINEL do front (src/services/painelService.ts).
 */
@Configuration
class EtagConfig {

    @Bean
    FilterRegistrationBean<ShallowEtagHeaderFilter> etagDoPainelDeBolso() {
        ShallowEtagHeaderFilter filtro = new ShallowEtagHeaderFilter();
        filtro.setWriteWeakETag(true); // fraco: continua valido se um proxy comprimir o corpo

        FilterRegistrationBean<ShallowEtagHeaderFilter> registro = new FilterRegistrationBean<>(filtro);
        registro.addUrlPatterns("/api/v1/contratos/alertas", "/api/v1/dashboard/resumo",
                "/api/v1/executivo/lrf", "/api/v1/tenant/tema", "/api/v1/escalonamento/resumo");
        registro.setName("etagDoPainelDeBolso");
        registro.setOrder(Ordered.LOWEST_PRECEDENCE); // depois da cadeia de seguranca: 401 e 403 nao passam por aqui
        return registro;
    }
}
