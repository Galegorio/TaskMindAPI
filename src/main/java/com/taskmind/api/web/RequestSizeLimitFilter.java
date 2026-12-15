package com.taskmind.api.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limite de tamanho do corpo das requisições: acima dele, 413 {@value #PAYLOAD_TOO_LARGE} antes de qualquer
 * processamento. Sem isto, um único corpo enorme ocuparia memória e CPU do servidor (o Spring não limita JSON).
 *
 * <ul>
 *   <li>com {@code Content-Length}: decide pelo cabeçalho, sem ler nada;</li>
 *   <li>em partes ({@code Transfer-Encoding}, sem tamanho declarado): lê até o limite e para ali.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    public static final String PAYLOAD_TOO_LARGE = "PAYLOAD_TOO_LARGE";

    /** Limite geral: folga grande para uma tarefa (título de 200 e descrição de 2.000 caracteres). */
    public static final int MAX_BODY_BYTES = 1024 * 1024;

    /** O ranking aceita até {@link RankRequest#MAX_TASKS} tarefas num corpo só; no teto, ~3 MB em JSON compacto. */
    public static final int MAX_RANK_BODY_BYTES = 4 * 1024 * 1024;

    static final String RANK_PATH = "/api/prioritization/rank";
    static final String V1_RANK_PATH = "/api/v1/prioritization/rank";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int limit = limitFor(request);
        long declared = request.getContentLengthLong();
        if (declared > limit) {
            reject(response, limit);
            return;
        }
        if (declared < 0 && request.getHeader(HttpHeaders.TRANSFER_ENCODING) != null) {
            byte[] body = request.getInputStream().readNBytes(limit + 1);
            if (body.length > limit) {
                reject(response, limit);
                return;
            }
            chain.doFilter(new BufferedBodyRequest(request, body), response);
            return;
        }
        chain.doFilter(request, response);
    }

    static int limitFor(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return RANK_PATH.equals(path) || V1_RANK_PATH.equals(path) ? MAX_RANK_BODY_BYTES : MAX_BODY_BYTES;
    }

    /** Mesmo formato de erro do {@link ApiExceptionHandler}. */
    private static void reject(HttpServletResponse response, int limit) throws IOException {
        response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"PayloadTooLarge\",\"code\":\"" + PAYLOAD_TOO_LARGE
                + "\",\"message\":\"corpo da requisição maior que " + limit + " bytes\"}");
    }

    /** A requisição com o corpo já lido (e dentro do limite) em memória. */
    static final class BufferedBodyRequest extends HttpServletRequestWrapper {

        private final byte[] body;

        BufferedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body.clone();
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() throws IOException {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    return in.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("leitura assíncrona não suportada");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String encoding = getCharacterEncoding();
            Charset charset = encoding != null ? Charset.forName(encoding) : StandardCharsets.UTF_8;
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
