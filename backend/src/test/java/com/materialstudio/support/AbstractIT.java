package com.materialstudio.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 集成测试共享基类：
 * - 一个 MySQL 8.4 容器在 JVM 内只启动一次（static 初始化，由 Testcontainers 的 shutdown hook 回收）
 * - 真实 Spring Boot 上下文（RANDOM_PORT）+ 真实线程池 + 真实 HTTP 调用
 * - 提供 登录 / 上传（multipart）/ 提交 / 轮询 / 场景注入 等辅助方法
 *
 * 子类通过 @SpringBootTest 声明各自的属性（例如队列容量不同的 QueueOverflowIT），
 * 共享同一容器与同一数据库（用例按 @Order 顺序执行，互不依赖对方的残留数据）。
 */
@Tag("it")
@ActiveProfiles("test")
public abstract class AbstractIT {

    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("material_studio")
            .withUsername("studio")
            .withPassword("studio_pass");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasourceProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    protected static final String MOCK_TOKEN = "test-mock-token"; // application-test.yml 的 app.mock.token

    @LocalServerPort protected int port;
    @Autowired protected ObjectMapper om;
    @Autowired protected JdbcTemplate jdbc;

    protected final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    protected String base;
    protected String token;
    protected String aliceToken;

    @BeforeEach
    void baseSetUp() throws Exception {
        base = "http://localhost:" + port;
        resetScenario();
        token = login("demo", "demo123456");
        aliceToken = login("alice", "alice123456");
    }

    @AfterEach
    void baseTearDown() throws Exception {
        resetScenario();
    }

    // ---------- HTTP helpers ----------

    protected HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20));
    }

    protected HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    protected HttpResponse<String> json(HttpRequest.Builder b, String method, String body, String tok) throws Exception {
        b.header("Content-Type", "application/json");
        if (tok != null) b.header("Authorization", "Bearer " + tok);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return send(b);
    }

    protected JsonNode parse(HttpResponse<String> res) throws Exception {
        return om.readTree(res.body());
    }

    protected String login(String username, String password) throws Exception {
        var res = json(req("/api/auth/login"), "POST",
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}", null);
        assertEquals(200, res.statusCode(), "login failed: " + res.body());
        return parse(res).get("token").asText();
    }

    // ---------- 模拟场景 ----------

    protected void resetScenario() throws Exception {
        send(req("/api/_mock/scenario").header("X-Mock-Token", MOCK_TOKEN).DELETE());
    }

    protected void setScenario(String body) throws Exception {
        var res = json(req("/api/_mock/scenario").header("X-Mock-Token", MOCK_TOKEN), "PUT", body, null);
        assertEquals(200, res.statusCode(), "set scenario failed: " + res.body());
    }

    // ---------- 素材 / 任务辅助 ----------

    protected byte[] png(int w, int h, Color color) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    protected HttpResponse<String> uploadRaw(String tok, String templateId, int slotIndex, byte[] bytes,
                                             String filename, String contentType) throws Exception {
        String boundary = "----ms" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n").getBytes());
        body.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes());
        body.write(bytes);
        body.write(("\r\n--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"templateId\"\r\n\r\n" + templateId + "\r\n").getBytes());
        body.write(("--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"slotIndex\"\r\n\r\n" + slotIndex + "\r\n").getBytes());
        body.write(("--" + boundary + "--\r\n").getBytes());
        HttpRequest r = req("/api/uploads")
                .header("Authorization", "Bearer " + tok)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();
        return http.send(r, HttpResponse.BodyHandlers.ofString());
    }

    protected JsonNode upload(String tok, String templateId, int slotIndex, byte[] bytes, String filename) throws Exception {
        var res = uploadRaw(tok, templateId, slotIndex, bytes, filename, "image/png");
        assertEquals(201, res.statusCode(), "upload failed: " + res.body());
        return parse(res);
    }

    protected long uploadStart(String templateId, int slotIndex) throws Exception {
        return uploadStart(token, templateId, slotIndex);
    }

    protected long uploadStart(String tok, String templateId, int slotIndex) throws Exception {
        var node = upload(tok, templateId, slotIndex, png(200, 150, new Color(200, 80, 80)), "a" + slotIndex + ".png");
        return node.get("assetId").asLong();
    }

    protected String submitBody(String templateId, long[] assetIds, String promptText) {
        StringBuilder assets = new StringBuilder();
        for (int i = 0; i < assetIds.length; i++) {
            if (i > 0) assets.append(",");
            assets.append("{\"slotIndex\":").append(i).append(",\"assetId\":").append(assetIds[i]).append("}");
        }
        return "{\"templateId\":\"" + templateId + "\",\"assets\":[" + assets + "]"
                + (promptText == null ? "" : ",\"options\":{\"promptText\":\"" + promptText + "\"}") + "}";
    }

    protected JsonNode submitAndAwait(String templateId, long[] assetIds, String promptText, Duration timeout) throws Exception {
        return submitAndAwait(token, templateId, assetIds, promptText, timeout);
    }

    protected JsonNode submitAndAwait(String tok, String templateId, long[] assetIds, String promptText, Duration timeout) throws Exception {
        long start = System.currentTimeMillis();
        var res = json(req("/api/tasks"), "POST", submitBody(templateId, assetIds, promptText), tok);
        long submitMs = System.currentTimeMillis() - start;
        assertEquals(202, res.statusCode(), "submit failed: " + res.body());
        assertTrue(submitMs < 1500, "受理接口应立即返回，实际耗时 " + submitMs + "ms");
        long taskId = parse(res).get("taskId").asLong();
        return awaitTask(tok, taskId, n -> terminal(n), timeout);
    }

    protected static boolean terminal(JsonNode n) {
        String s = n.get("status").asText();
        return s.equals("SUCCEEDED") || s.equals("FAILED") || s.equals("CANCELLED") || s.equals("EXPIRED");
    }

    protected JsonNode awaitTask(long taskId, Predicate<JsonNode> cond, Duration timeout) throws Exception {
        return awaitTask(token, taskId, cond, timeout);
    }

    protected JsonNode awaitTask(String tok, long taskId, Predicate<JsonNode> cond, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            var res = send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + tok).GET());
            assertEquals(200, res.statusCode(), "get task failed: " + res.body());
            last = parse(res);
            if (cond.test(last)) return last;
            Thread.sleep(60);
        }
        fail("等待任务终态超时，最后状态: " + last);
        return last;
    }

    protected List<String> stageSeq(JsonNode task) {
        List<String> seq = new ArrayList<>();
        for (JsonNode s : task.get("stages")) seq.add(s.get("stage").asText() + ":" + s.get("event").asText());
        return seq;
    }
}
