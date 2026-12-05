package br.com.aetos.sig.shared.web;

import br.com.aetos.sig.auth.AutenticacaoException;
import br.com.aetos.sig.assinatura.GovBrFalhaException;
import br.com.aetos.sig.assinatura.GovBrNaoConfiguradoException;
import br.com.aetos.sig.auth.ContaBloqueadaException;
import br.com.aetos.sig.shared.error.ConflitoException;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * Traduz excecoes em RFC 7807 (application/problem+json) com um "codigo" estavel para o front.
 *
 *   400 validacao / JSON malformado (a classe base cuida dos erros do Spring MVC)
 *   403 sem papel, tenant invalido, fornecedor alheio, segregacao de funcoes
 *   404 nao existe OU pertence a outro tenant (RLS: indistinguiveis)
 *   409 duplicidade, transicao de estado invalida, edicao concorrente
 *   422 regra de negocio (inclui a trigger de limite de aditivo do banco)
 */
@RestControllerAdvice
@Slf4j
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(RecursoNaoEncontradoException.class)
    ProblemDetail naoEncontrado(RecursoNaoEncontradoException ex) {
        return problema(HttpStatus.NOT_FOUND, "NAO_ENCONTRADO", ex.getMessage());
    }

    @ExceptionHandler(RegraNegocioException.class)
    ProblemDetail regraDeNegocio(RegraNegocioException ex) {
        ProblemDetail pd = problema(HttpStatus.UNPROCESSABLE_ENTITY, ex.getCodigo(), ex.getMessage());
        if (!ex.getDetalhes().isEmpty()) {
            pd.setProperty("detalhes", ex.getDetalhes());
        }
        return pd;
    }

    @ExceptionHandler(ConflitoException.class)
    ProblemDetail conflito(ConflitoException ex) {
        return problema(HttpStatus.CONFLICT, "CONFLITO", ex.getMessage());
    }

    @ExceptionHandler(AutenticacaoException.class)
    ProblemDetail naoAutenticado(AutenticacaoException ex) {
        return problema(HttpStatus.UNAUTHORIZED, ex.getCodigo(), ex.getMessage());
    }

    @ExceptionHandler(ContaBloqueadaException.class)
    ResponseEntity<ProblemDetail> contaBloqueada(ContaBloqueadaException ex) {
        ProblemDetail pd = problema(HttpStatus.TOO_MANY_REQUESTS, "CONTA_BLOQUEADA", ex.getMessage());
        pd.setProperty("tentarNovamenteEmSegundos", ex.getTentarNovamenteEmSegundos());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getTentarNovamenteEmSegundos()))
                .body(pd);
    }

    /** Integracao ainda sem credenciais neste ambiente: 503 com o motivo exato (o que falta). */
    @ExceptionHandler(GovBrNaoConfiguradoException.class)
    ProblemDetail govBrNaoConfigurado(GovBrNaoConfiguradoException ex) {
        return problema(HttpStatus.SERVICE_UNAVAILABLE, "GOVBR_NAO_CONFIGURADO", ex.getMessage());
    }

    @ExceptionHandler(GovBrFalhaException.class)
    ProblemDetail govBrFalha(GovBrFalhaException ex) {
        return problema(HttpStatus.BAD_GATEWAY, "GOVBR_FALHA", ex.getMessage());
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail acessoNegado(AccessDeniedException ex) {
        String detalhe = "Access Denied".equals(ex.getMessage()) ? "Acesso negado" : ex.getMessage();
        return problema(HttpStatus.FORBIDDEN, "ACESSO_NEGADO", detalhe);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ProblemDetail edicaoConcorrente(ObjectOptimisticLockingFailureException ex) {
        return problema(HttpStatus.CONFLICT, "EDICAO_CONCORRENTE",
                "O registro foi alterado por outra pessoa; recarregue e tente novamente");
    }

    @ExceptionHandler(PropertyReferenceException.class)
    ProblemDetail ordenacaoInvalida(PropertyReferenceException ex) {
        return problema(HttpStatus.BAD_REQUEST, "ORDENACAO_INVALIDA", "Campo de ordenacao inexistente: " + ex.getPropertyName());
    }

    /**
     * Rede de seguranca do banco. A regra de 25% (trigger fn_aditivo_aplicar, SQLSTATE 23514)
     * normalmente e barrada antes pelo service; chega aqui em corrida entre duas requisicoes ou
     * por qualquer caminho que nao passe pelo service.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ProblemDetail integridade(DataIntegrityViolationException ex) {
        Throwable raiz = ex.getMostSpecificCause();
        String estado = raiz instanceof SQLException sql && sql.getSQLState() != null ? sql.getSQLState() : "";
        String mensagem = primeiraLinha(raiz.getMessage());

        switch (estado) {
            case "23514":   // check_violation: trigger (mensagem de negocio) ou CHECK constraint (generica)
                if (mensagem.contains("violates check constraint")) {
                    log.warn("CHECK constraint violada: {}", mensagem);
                    return problema(HttpStatus.UNPROCESSABLE_ENTITY, "DADO_INVALIDO",
                            "Os dados informados violam uma regra de integridade");
                }
                return problema(HttpStatus.UNPROCESSABLE_ENTITY, "REGRA_VIOLADA_NO_BANCO", mensagem);
            case "23505":
                return problema(HttpStatus.CONFLICT, "REGISTRO_DUPLICADO", "Ja existe um registro com estes dados");
            case "23503":
                return problema(HttpStatus.UNPROCESSABLE_ENTITY, "REFERENCIA_INVALIDA",
                        "Referencia a registro inexistente");
            default:
                log.error("Violacao de integridade nao mapeada", ex);
                return problema(HttpStatus.CONFLICT, "VIOLACAO_DE_INTEGRIDADE",
                        "O pedido conflita com os dados existentes");
        }
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail inesperado(Exception ex) {
        log.error("Erro nao tratado", ex);
        return problema(HttpStatus.INTERNAL_SERVER_ERROR, "ERRO_INTERNO", "Erro interno; tente novamente");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> erros = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> Map.of("campo", e.getField(), "mensagem", String.valueOf(e.getDefaultMessage())))
                .toList();
        ProblemDetail pd = problema(HttpStatus.BAD_REQUEST, "VALIDACAO", "Dados invalidos");
        pd.setProperty("erros", erros);
        return handleExceptionInternal(ex, pd, headers, status, request);
    }

    private static ProblemDetail problema(HttpStatus status, String codigo, String detalhe) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detalhe);
        pd.setTitle(status.getReasonPhrase());
        pd.setProperty("codigo", codigo);
        return pd;
    }

    /** "ERROR: mensagem\n  Where: PL/pgSQL ..." -> "mensagem" (sem vazar detalhes internos do banco). */
    private static String primeiraLinha(String mensagem) {
        if (mensagem == null) return "";
        String linha = mensagem.lines().findFirst().orElse("").trim();
        return linha.startsWith("ERROR:") ? linha.substring("ERROR:".length()).trim() : linha;
    }
}
