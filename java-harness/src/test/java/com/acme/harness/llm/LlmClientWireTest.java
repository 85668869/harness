package com.acme.harness.llm;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 用本地 HttpServer 冒充 LLM 端点，真实收发一次请求，验证线格式（请求构造 + 响应解析）。
 * 不依赖外网/真 key —— 但真正跑通了 HttpClient + JSON 编解码，等价于验证 DeepSeek/Claude 可接。
 */
class LlmClientWireTest {

    /** 起一个只回一次固定响应的本地服务器；捕获收到的请求体与鉴权头。 */
    private HttpServer serve(int status, String responseJson,
                             AtomicReference<String> reqBody, AtomicReference<String> auth,
                             AtomicReference<String> path) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            path.set(ex.getRequestURI().getPath());
            String a = ex.getRequestHeaders().getFirst("Authorization");
            if (a == null) a = ex.getRequestHeaders().getFirst("x-api-key");
            auth.set(a);
            reqBody.set(new String(ex.getRequestBody().readAllBytes(), UTF_8));
            byte[] body = responseJson.getBytes(UTF_8);
            ex.sendResponseHeaders(status, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        return server;
    }

    @Test void openAiCompat_buildsRequestAndParsesResponse() throws Exception {
        var reqBody = new AtomicReference<String>();
        var auth = new AtomicReference<String>();
        var path = new AtomicReference<String>();
        HttpServer server = serve(200,
                "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"HELLO-DS\"}}]}",
                reqBody, auth, path);
        try {
            int port = server.getAddress().getPort();
            var client = new OpenAiCompatLlmClient("sk-ds-test", "http://127.0.0.1:" + port, "deepseek-chat", 1024);
            String out = client.complete("你是助手", "你好");

            assertEquals("HELLO-DS", out);                       // 响应解析正确
            assertEquals("Bearer sk-ds-test", auth.get());       // Bearer 鉴权
            assertEquals("/chat/completions", path.get());       // OpenAI 兼容端点
            assertTrue(reqBody.get().contains("deepseek-chat")); // model 进了请求
            assertTrue(reqBody.get().contains("\"role\":\"system\""));
        } finally {
            server.stop(0);
        }
    }

    @Test void openAiCompat_non2xxThrows() throws Exception {
        var r = new AtomicReference<String>(); var a = new AtomicReference<String>(); var p = new AtomicReference<String>();
        HttpServer server = serve(401, "{\"error\":\"bad key\"}", r, a, p);
        try {
            var client = new OpenAiCompatLlmClient("x", "http://127.0.0.1:" + server.getAddress().getPort(), "m", 8);
            assertThrows(RuntimeException.class, () -> client.complete("s", "u"));
        } finally {
            server.stop(0);
        }
    }

    @Test void anthropic_buildsRequestAndParsesResponse() throws Exception {
        var reqBody = new AtomicReference<String>();
        var auth = new AtomicReference<String>();
        var path = new AtomicReference<String>();
        HttpServer server = serve(200,
                "{\"content\":[{\"type\":\"text\",\"text\":\"HELLO-CLAUDE\"}]}",
                reqBody, auth, path);
        try {
            int port = server.getAddress().getPort();
            var client = new AnthropicLlmClient("sk-ant-test", "http://127.0.0.1:" + port, "claude-sonnet-4-5", 1024);
            String out = client.complete("system", "hi");

            assertEquals("HELLO-CLAUDE", out);                   // content[0].text 解析
            assertEquals("sk-ant-test", auth.get());             // x-api-key 鉴权
            assertEquals("/v1/messages", path.get());            // Messages 端点
            assertTrue(reqBody.get().contains("claude-sonnet-4-5"));
        } finally {
            server.stop(0);
        }
    }
}
