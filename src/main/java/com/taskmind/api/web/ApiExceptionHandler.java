package com.taskmind.api.web;

import com.taskmind.api.domain.exception.DomainException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.InvalidFormatException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Todo erro da API sai no mesmo formato JSON: {@code error} (categoria), {@code code} (estável, para quem consome a
 * API decidir o que fazer), {@code message} (legível) e, quando houver, campos extras. Erros de entrada trazem também
 * {@code messages}, uma por campo.
 *
 * <ul>
 *   <li>400 {@value #MALFORMED_REQUEST}: JSON malformado, campo desconhecido, tipo errado, enum ou instante
 *       fora do formato;</li>
 *   <li>422 {@value #VALIDATION_FAILED}: entrada bem formada que viola uma restrição (Bean Validation);</li>
 *   <li>403/404/409/412/422/428 de negócio: {@link DomainException}, com o {@code code} e os detalhes da
 *       exceção;</li>
 *   <li>409 {@value #CONCURRENT_MODIFICATION}: a tarefa mudou entre a leitura e a gravação (controle otimista);
 *       409 {@value #DATA_CONFLICT}: uma restrição do banco barrou a gravação (em geral, uma corrida que as regras
 *       do serviço não pegaram). Nos dois casos o cliente pode recarregar e tentar de novo;</li>
 *   <li>demais erros do Spring MVC (rota inexistente, método ou mídia não suportados): o status do Spring, com
 *       {@code code} igual ao nome do status (ex.: {@code METHOD_NOT_ALLOWED});</li>
 *   <li>503 {@value #DATABASE_UNAVAILABLE}: sem conexão com o banco;</li>
 *   <li>500 {@value #INTERNAL_ERROR}: falha inesperada, registrada no log; o corpo não expõe detalhes internos.</li>
 * </ul>
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    public static final String MALFORMED_REQUEST = "MALFORMED_REQUEST";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    public static final String CONCURRENT_MODIFICATION = "CONCURRENT_MODIFICATION";
    public static final String DATA_CONFLICT = "DATA_CONFLICT";
    public static final String DATABASE_UNAVAILABLE = "DATABASE_UNAVAILABLE";

    /** Valores recebidos aparecem na mensagem; acima disto são cortados, para não ecoar entradas enormes. */
    static final int MAX_ECHOED_VALUE = 100;

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(@NonNull MethodArgumentNotValidException ex,
            @NonNull HttpHeaders headers, @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        List<String> messages = Stream.concat(
                ex.getBindingResult().getFieldErrors().stream().map(e -> e.getField() + ": " + e.getDefaultMessage()),
                ex.getBindingResult().getGlobalErrors().stream().map(e -> e.getDefaultMessage()))
                .toList();
        return inputError(HttpStatus.UNPROCESSABLE_ENTITY, VALIDATION_FAILED, messages);
    }

    /** Parâmetro de rota ou query com tipo errado (ex.: {@code /api/tasks/abc}, {@code ?now=ontem}). */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(@NonNull TypeMismatchException ex, @NonNull HttpHeaders headers,
            @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        String name = ex instanceof MethodArgumentTypeMismatchException m ? m.getName() : ex.getPropertyName();
        return inputError(HttpStatus.BAD_REQUEST, MALFORMED_REQUEST, List.of(invalidValue(name, ex.getValue())));
    }

    /** Corpo ausente, JSON malformado ou valor que não converte para o tipo do campo (número, enum, instante). */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(@NonNull HttpMessageNotReadableException ex,
            @NonNull HttpHeaders headers, @NonNull HttpStatusCode status, @NonNull WebRequest request) {
        return inputError(HttpStatus.BAD_REQUEST, MALFORMED_REQUEST, List.of(describe(ex)));
    }

    /** Os demais erros do Spring MVC (404 de rota, 405, 415...): mantém o status e os cabeçalhos (ex.: Allow). */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(@NonNull Exception ex, @Nullable Object body,
            @NonNull HttpHeaders headers, @NonNull HttpStatusCode statusCode, @NonNull WebRequest request) {
        HttpStatus status = HttpStatus.resolve(statusCode.value());
        String code = status != null ? status.name() : "HTTP_" + statusCode.value();
        String message = ex instanceof ErrorResponse er && er.getBody().getDetail() != null
                ? er.getBody().getDetail()
                : (status != null ? status.getReasonPhrase() : code);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("error", errorName(status, code));
        payload.put("code", code);
        payload.put("message", message);
        return ResponseEntity.status(statusCode).headers(headers).contentType(MediaType.APPLICATION_JSON)
                .body(payload);
    }

    /** Dado semanticamente inválido que escapou do Bean Validation (ex.: ids repetidos no ranking). */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> illegalArgument(IllegalArgumentException ex) {
        return inputBody(HttpStatus.UNPROCESSABLE_ENTITY, VALIDATION_FAILED, List.of(String.valueOf(ex.getMessage())));
    }

    /**
     * Todas as regras de negócio ({@link DomainException} e subclasses): {@code error}, {@code code}, {@code message}
     * e os campos extras de {@link DomainException#details()} (ex.: {@code cycle}, {@code dependents}).
     */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Map<String, Object>> domain(DomainException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", ex.errorName());
        body.put("code", ex.code());
        body.put("message", ex.getMessage());
        body.putAll(ex.details());
        return json(statusOf(ex.kind()), body);
    }

    /** Gravação concorrente na mesma tarefa ({@code @Version}) ou bloqueio que o banco recusou. */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<Map<String, Object>> concurrency(ConcurrencyFailureException ex) {
        log.info("conflito de concorrência: {}", ex.getMessage());
        return error(HttpStatus.CONFLICT, "ConcurrentModification", CONCURRENT_MODIFICATION,
                "a tarefa foi alterada por outra requisição ao mesmo tempo; recarregue e tente de novo");
    }

    /**
     * Restrição do esquema (chave duplicada, chave estrangeira, faixa). Nem o corpo nem o log levam a mensagem do
     * banco: a do PostgreSQL traz os valores gravados (ex.: "Failing row contains (...)", com título e descrição).
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> dataIntegrity(DataIntegrityViolationException ex) {
        log.warn("restrição do banco violada: {}", violation(ex));
        return error(HttpStatus.CONFLICT, "DataConflict", DATA_CONFLICT,
                "a operação conflita com o estado atual dos dados; recarregue e tente de novo");
    }

    /** Sem conexão com o banco: falha passageira, vale tentar de novo. */
    @ExceptionHandler({CannotCreateTransactionException.class, DataAccessResourceFailureException.class})
    public ResponseEntity<Map<String, Object>> databaseUnavailable(Exception ex) {
        log.error("banco de dados indisponível", ex);
        return error(HttpStatus.SERVICE_UNAVAILABLE, "ServiceUnavailable", DATABASE_UNAVAILABLE,
                "banco de dados indisponível; tente novamente mais tarde");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String error, String code,
            String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", error);
        body.put("code", code);
        body.put("message", message);
        return json(status, body);
    }

    /** Erro sai sempre em JSON, mesmo que o cliente peça outro formato: sem isto, ele receberia um 500 vazio. */
    private static ResponseEntity<Map<String, Object>> json(HttpStatus status, Map<String, Object> body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    /** Última linha de defesa: registra a causa e devolve 500 sem vazar mensagem nem stack trace. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception ex) {
        log.error("erro inesperado ao processar a requisição", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "InternalError", INTERNAL_ERROR,
                "erro interno; tente novamente mais tarde");
    }

    /** Só o que identifica a regra violada (nome da restrição e SQLState), sem nenhum valor dos dados. */
    static String violation(Throwable ex) {
        String constraint = null;
        String sqlState = null;
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (constraint == null && t instanceof ConstraintViolationException c) {
                constraint = c.getConstraintName();
            }
            if (sqlState == null && t instanceof SQLException s) {
                sqlState = s.getSQLState();
            }
        }
        return "constraint=" + constraint + ", sqlState=" + sqlState;
    }

    /** Switch exaustivo:um {@link DomainException.Kind} novo não compila sem ganhar um status aqui. */
    static HttpStatus statusOf(DomainException.Kind kind) {
        return switch (kind) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case OUTDATED -> HttpStatus.PRECONDITION_FAILED;
            case INVALID -> HttpStatus.UNPROCESSABLE_ENTITY;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case PRECONDITION_REQUIRED -> HttpStatus.PRECONDITION_REQUIRED;
        };
    }

    private static ResponseEntity<Object> inputError(HttpStatus status, String code, List<String> messages) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(inputBody(status, code, messages).getBody());
    }

    private static ResponseEntity<Map<String, Object>> inputBody(HttpStatus status, String code,
            List<String> messages) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "ValidationError");
        body.put("code", code);
        body.put("message", String.join("; ", messages));
        body.put("messages", messages);
        return json(status, body);
    }

    /** Ex.: {@code NOT_FOUND} → {@code NotFound}, no mesmo estilo dos nomes das exceções de negócio. */
    private static String errorName(HttpStatus status, String code) {
        if (status == null) {
            return code;
        }
        StringBuilder name = new StringBuilder();
        for (String word : status.getReasonPhrase().split("[^A-Za-z]+")) {
            if (!word.isEmpty()) {
                name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1).toLowerCase());
            }
        }
        return name.toString();
    }

    /** Mensagem sem detalhes internos do Jackson: diz qual campo e qual valor, quando dá para saber. */
    static String describe(HttpMessageNotReadableException ex) {
        Throwable cause = ex.getCause();
        if (cause instanceof InvalidFormatException f && !f.getPath().isEmpty()) {
            return invalidValue(path(f), f.getValue());
        }
        if (cause instanceof UnrecognizedPropertyException u) {
            return "campo desconhecido '" + shorten(path(u)) + "'";
        }
        if (cause instanceof MismatchedInputException m && !m.getPath().isEmpty()) {
            return path(m) + ": tipo inválido";
        }
        if (cause instanceof JacksonException) {
            return "JSON malformado";
        }
        return "corpo da requisição ausente ou ilegível";
    }

    /** Caminho do campo no estilo {@code tasks[0].dueAt}. */
    static String path(JacksonException ex) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference ref : ex.getPath()) {
            if (ref.getPropertyName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(ref.getPropertyName());
            } else {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    static String invalidValue(String name, Object value) {
        return name + ": valor inválido '" + shorten(String.valueOf(value)) + "'";
    }

    private static String shorten(String text) {
        return text.length() > MAX_ECHOED_VALUE ? text.substring(0, MAX_ECHOED_VALUE) + "..." : text;
    }
}
