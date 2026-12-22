package com.tomato.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.tomato.config.AppProperties;
import com.tomato.support.service.LlmClient;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GroqClientTest {
    @Test
    void asksForNativeToolsAndRejectsUntrustedResults() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var request = new AtomicReference<String>();
        var reply = new AtomicReference<String>();
        server.createContext("/openai/v1/chat/completions", exchange -> {
            request.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = reply.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(body.length == 0 ? 429 : 200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var props = new AppProperties();
            props.getAi().setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/openai/v1");
            props.getAi().setApiKey(UUID.randomUUID().toString());
            var mapper = new ObjectMapper();
            var client = new LlmClient(props, mapper);
            String id = UUID.randomUUID().toString();
            String valid = """
                    {"choices":[{"message":{"tool_calls":[{"function":{"name":"classifyDelayReason","arguments":"{}"}}]}}]}
                    """;
            reply.set(valid);
            assertThat(client.selectTools("Why is " + id + " late?").orElseThrow())
                    .containsExactly("classifyDelayReason");
            assertThat(request.get()).doesNotContain(id, props.getAi().getApiKey());
            assertThat(mapper.readTree(request.get()).path("tool_choice").asText()).isEqualTo("required");
            assertThat(mapper.readTree(request.get()).path("tools").size()).isEqualTo(5);
            reply.set(valid.replace("classifyDelayReason", "unrecognized"));
            assertThat(client.selectTools("Why?")).isEmpty();
            reply.set(valid.replace("{}", "[1]"));
            assertThat(client.selectTools("Why?")).isEmpty();
            reply.set("{\"choices\":[{\"message\":{\"content\":\"DELIVERED\"}}]}");
            assertThat(client.selectTools("Where?")).isEmpty();
            reply.set("");
            assertThat(client.selectTools("Where?")).isEmpty();
        } finally {
            server.stop(0);
        }
    }
}
