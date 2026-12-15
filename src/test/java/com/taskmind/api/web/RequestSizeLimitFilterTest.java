package com.taskmind.api.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestSizeLimitFilterTest {

    private final RequestSizeLimitFilter filter = new RequestSizeLimitFilter();

    /** Requisição sem tamanho declarado: como chega um corpo enviado em partes. */
    private static MockHttpServletRequest chunked(String uri, byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri) {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        request.addHeader("Transfer-Encoding", "chunked");
        request.setContent(body);
        return request;
    }

    private static MockHttpServletRequest declared(String uri, long length) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri) {
            @Override
            public long getContentLengthLong() {
                return length;
            }
        };
        request.setContent(new byte[0]);
        return request;
    }

    private static ServletRequest run(RequestSizeLimitFilter filter, MockHttpServletRequest request,
            MockHttpServletResponse response) throws Exception {
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return chain.getRequest();
    }

    @Test
    void corpoDeclaradoAcimaDoLimiteDa413SemChegarAoController() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        ServletRequest passed = run(filter, declared("/api/tasks", RequestSizeLimitFilter.MAX_BODY_BYTES + 1L),
                response);
        assertNull(passed);
        assertEquals(413, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/json"));
        assertTrue(response.getContentAsString(StandardCharsets.UTF_8)
                .contains("\"code\":\"" + RequestSizeLimitFilter.PAYLOAD_TOO_LARGE + "\""));
    }

    @Test
    void rankingTemLimiteProprioMaior() throws Exception {
        long between = RequestSizeLimitFilter.MAX_BODY_BYTES * 2L;
        MockHttpServletResponse ok = new MockHttpServletResponse();
        assertTrue(run(filter, declared(RequestSizeLimitFilter.RANK_PATH, between), ok) != null);
        assertEquals(200, ok.getStatus());

        MockHttpServletResponse tooBig = new MockHttpServletResponse();
        run(filter, declared(RequestSizeLimitFilter.RANK_PATH, RequestSizeLimitFilter.MAX_RANK_BODY_BYTES + 1L),
                tooBig);
        assertEquals(413, tooBig.getStatus());
    }

    @Test
    void limiteConsideraOContextPath() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/app" + RequestSizeLimitFilter.RANK_PATH);
        request.setContextPath("/app");
        assertEquals(RequestSizeLimitFilter.MAX_RANK_BODY_BYTES, RequestSizeLimitFilter.limitFor(request));
    }

    @Test
    void corpoEmPartesAcimaDoLimiteDa413() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        byte[] body = new byte[RequestSizeLimitFilter.MAX_BODY_BYTES + 1];
        assertNull(run(filter, chunked("/api/tasks", body), response));
        assertEquals(413, response.getStatus());
    }

    @Test
    void corpoEmPartesDentroDoLimiteChegaInteiroAoController() throws Exception {
        byte[] body = "{\"título\":\"x\"}".getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = chunked("/api/tasks", body);
        request.setCharacterEncoding("UTF-8");
        ServletRequest passed = run(filter, request, new MockHttpServletResponse());

        assertEquals(body.length, passed.getContentLength());
        assertEquals(body.length, passed.getContentLengthLong());
        ServletInputStream in = passed.getInputStream();
        assertFalse(in.isFinished());
        assertTrue(in.isReady());
        assertEquals('{', in.read());
        byte[] rest = new byte[body.length];
        assertEquals(body.length - 1, in.read(rest, 0, rest.length));
        assertTrue(in.isFinished());
        assertThrows(UnsupportedOperationException.class, () -> in.setReadListener(null));
        assertEquals("{\"título\":\"x\"}", passed.getReader().readLine());
    }

    @Test
    void leitorSemCodificacaoDeclaradaUsaUtf8() throws Exception {
        byte[] body = "ação".getBytes(StandardCharsets.UTF_8);
        ServletRequest passed = run(filter, chunked("/api/tasks", body), new MockHttpServletResponse());
        assertEquals("ação", passed.getReader().readLine());
    }

    @Test
    void requisicaoSemCorpoPassaIntacta() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/tasks");
        assertSame(request, run(filter, request, new MockHttpServletResponse()));
    }

    @Test
    void corpoDeclaradoDentroDoLimitePassaIntacto() throws Exception {
        MockHttpServletRequest request = declared("/api/tasks", 10);
        assertSame(request, run(filter, request, new MockHttpServletResponse()));
    }
}
