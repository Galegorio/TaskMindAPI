package com.taskmind.api.web;

import com.taskmind.api.service.TaskView;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.function.Predicate;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Põe o cabeçalho {@code ETag} em toda resposta com uma tarefa e confere o {@code If-Match} de quem quer alterá-la. O
 * ETag resume o conteúdo da resposta: muda sempre que algo visível muda.
 */
@RestControllerAdvice
public class TaskEtag implements ResponseBodyAdvice<TaskResponse> {

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return returnType.getParameterType() == TaskResponse.class;
    }

    @Override
    public TaskResponse beforeBodyWrite(TaskResponse body, MethodParameter returnType, MediaType contentType,
            Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
            ServerHttpResponse response) {
        if (body != null) {
            response.getHeaders().setETag(of(body));
        }
        return body;
    }

    static String of(TaskResponse task) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(task.toString().getBytes(StandardCharsets.UTF_8));
            return '"' + HexFormat.of().formatHex(hash, 0, 16) + '"';
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("toda JVM tem SHA-256", e);
        }
    }

    /** Condição do {@code If-Match}: ausente ou {@code *} aceita qualquer versão; senão, um dos ETags listados. */
    static Predicate<TaskView> matching(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank() || "*".equals(ifMatch.trim())) {
            return task -> true;
        }
        return task -> Arrays.stream(ifMatch.split(",")).map(String::trim)
                .anyMatch(of(TaskResponse.from(task))::equals);
    }
}
