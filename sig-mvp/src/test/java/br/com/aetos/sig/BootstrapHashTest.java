package br.com.aetos.sig;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/** Sem Spring e sem Docker: o hash de bootstrap, resolvido como o Spring resolve o application.yml. */
class BootstrapHashTest {

    /** O valor que o Flyway recebe na subida real (placeholder + padrao do application.yml). */
    static String hashDoApplicationYml() throws Exception {
        StandardEnvironment env = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(env.getPropertySources()::addLast);
        return env.getProperty("spring.flyway.placeholders.bootstrap_senha_hash");
    }

    @Test
    void hashPadraoDoApplicationYmlEOBCryptDe123456() throws Exception {
        String hash = hashDoApplicationYml();

        assertThat(hash).startsWith("$2a$12$").hasSize(60);
        assertThat(new BCryptPasswordEncoder().matches("123456", hash)).isTrue();
        assertThat(new BCryptPasswordEncoder().matches("1234567", hash)).isFalse();
    }
}
