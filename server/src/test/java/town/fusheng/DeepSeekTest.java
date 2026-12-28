package town.fusheng;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static town.fusheng.Store.JSON;

class DeepSeekTest {
    @TempDir Path dir;
    private static final String GOOD = """
        {"actionId":"a1","line":"你好！","evidence":["e1"]}
        """;
    private final DecisionPort.Observation observation = new DecisionPort.Observation("老周","守信",55,
            "第一天","公寓",List.of(new World.Memory("e1",1,"昨天借过钱",false)),
            "打招呼","你好",List.of("问好","告辞"));
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> body = new AtomicReference<>();
    private HttpServer server;
    private URI endpoint;
    private volatile int status = 200;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions", ex -> {
            try (ex) {
                calls.incrementAndGet();
                body.set(new String(ex.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                var response = JSON.writeValueAsBytes(Map.of("choices",List.of(Map.of("finish_reason","stop",
                        "message", Map.of("content", GOOD)))));
                ex.sendResponseHeaders(status, response.length);
                ex.getResponseBody().write(response);
            }
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
    }

    @AfterEach void close() { server.stop(0); }

    private DeepSeek client() {
        return new DeepSeek(dir, Map.of("AI_DAILY_BUDGET_CNY","0.006","DEEPSEEK_API_KEY","test-value"),endpoint);
    }

    @Test void requestAndBudgetSurviveRestart() throws Exception {
        assertEquals("你好！",client().decide(observation).line());
        var request = JSON.readTree(body.get());
        assertEquals("disabled", request.at("/thinking/type").asString());
        assertEquals("json_object", request.at("/response_format/type").asString());
        assertFalse(body.get().contains("test-value"));
        assertThrows(IOException.class, () -> client().decide(observation));
        assertEquals(1,calls.get());
    }

    @Test void rejectsInvalidDecision() {
        for (var bad : List.of("{}",GOOD.replace("a1","a3"),GOOD.replace("e1","e2"),
                GOOD.replace("\"e1\"","\"e1\",\"e1\""), GOOD.replace("你好！","长".repeat(81)),
                GOOD.replace("{","{\"cash\":100,"),GOOD.replace("你好！","\\u001b"))) {
            assertThrows(IllegalArgumentException.class, () -> DeepSeek.parse(bad,observation));
        }
    }

    @Test void unavailableServiceDoesNotFreezeWorldOrSpendExtra() {
        status = 429;
        var w = World.start(42);
        var e = new WorldEngine(w,client(),10);
        e.execute("聊 老周 你好");
        assertEquals(1,w.phase);
        assertEquals(1,calls.get());
        assertEquals(55,w.people.get(Resident.ZHOU).trust);
        assertEquals(4000,w.cashFen);
        assertTrue(w.diary.stream().anyMatch(s -> s.contains("暂时没有回应")));
    }
}
