package br.com.aetos.sig.shared.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Liga o @Scheduled do SIG (Scanner Anti-Gaveta). Desligue o job com sig.anti-gaveta.ativo=false. */
@Configuration
@EnableScheduling
public class AgendamentoConfig {}
