package com.acme.harness.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * OpenAI 兼容端点客户端（/chat/completions，Bearer 认证）。
 * 一把覆盖 DeepSeek、OpenRouter、one-api/LiteLLM 网关、本地 vLLM 等——换模型=改配置。
 * 例：DeepSeek base=https://api.deepseek.com model=deepseek-chat / deepseek-reasoner
 */
public class OpenAiCompatLlmClient implements LlmClient {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ObjectMapper om = new ObjectMapper();
    private final String apiKey;
    private final String baseUrl;   // 不含 /chat/completions
    private final String model;
    private final int maxTokens;

    /** 本线程最近一次调用的 token 用量（供 Web 层记账；poll 后清除）。 */
    public record Usage(String model, int prompt, int completion) { public int total() { return prompt + completion; } }
    private static final ThreadLocal<Usage> LAST_USAGE = new ThreadLocal<>();
    public static Usage pollUsage() { Usage u = LAST_USAGE.get(); LAST_USAGE.remove(); return u; }

    public OpenAiCompatLlmClient(String apiKey, String baseUrl, String model, int maxTokens) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.maxTokens = maxTokens;
    }

    @Override
    public String complete(String system, String user) {
        try {
            ObjectNode body = om.createObjectNode();
            body.put("model", model);
            body.put("max_tokens", maxTokens);
            ArrayNode messages = body.putArray("messages");
            messages.addObject().put("role", "system").put("content", system);
            messages.addObject().put("role", "user").put("content", user);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + "/chat/completions"))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("content-type", "application/json")
                    .timeout(Duration.ofMinutes(5))
                    .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                    .build();

            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() / 100 != 2) {
                throw new RuntimeException("LLM API " + resp.statusCode() + ": " + resp.body());
            }
            JsonNode root = om.readTree(resp.body());
            JsonNode u = root.path("usage");
            if (!u.isMissingNode()) {
                LAST_USAGE.set(new Usage(model, u.path("prompt_tokens").asInt(0), u.path("completion_tokens").asInt(0)));
            }
            return root.path("choices").path(0).path("message").path("content").asText();
        } catch (java.io.IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new RuntimeException("LLM 调用失败: " + e.getMessage(), e);
        }
    }
}
