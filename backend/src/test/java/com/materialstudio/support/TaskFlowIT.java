package com.materialstudio.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * 端到端集成测试（真实 Spring 上下文 + 真实 MySQL 容器 + 真实线程池）：
 * 覆盖 R-04/R-05/R-06/R-09/R-10 的核心后端行为。
 * 运行条件：本地或 CI 有 Docker（mvn verify，surefire 默认排除 @Tag("it")）。
 */
@Tag("it")
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TaskFlowIT {

    @Container
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4")
            .withDatabaseName("material_studio")
            .withUsername("studio")
            .withPassword("studio_pass");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper om;
    @Autowired JdbcTemplate jdbc;

    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    String base;
    String token;
    long userId;

    @BeforeEach
    void setUp() throws Exception {
        base = "http://localhost:" + port;
        resetScenario();
        token = login("demo", "demo123456");
        userId = 1L;
    }

    @AfterEach
    void tearDown() throws Exception {
        resetScenario();
    }

    // ---------- helpers ----------

    private HttpRequest.Builder req(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15));
    }

    private HttpResponse<String> send(HttpRequest.Builder b) throws Exception {
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> json(HttpRequest.Builder b, String method, String body, String tok) throws Exception {
        b.header("Content-Type", "application/json");
        if (tok != null) b.header("Authorization", "Bearer " + tok);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return send(b);
    }

    private JsonNode parse(HttpResponse<String> res) throws Exception {
        return om.readTree(res.body());
    }

    private String login(String username, String password) throws Exception {
        var res = json(req("/api/auth/login"), "POST",
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}", null);
        assertEquals(200, res.statusCode(), "login failed: " + res.body());
        return parse(res).get("token").asText();
    }

    @SuppressWarnings("unchecked")
    private void resetScenario() throws Exception {
        send(req("/api/_mock/scenario").header("X-Mock-Token", "test-mock-token").DELETE());
    }

    private void setScenario(String body) throws Exception {
        var res = json(req("/api/_mock/scenario").header("X-Mock-Token", "test-mock-token"), "PUT", body, null);
        assertEquals(200, res.statusCode(), "set scenario failed: " + res.body());
    }

    private byte[] png(int w, int h, Color color) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private JsonNode upload(String tok, String templateId, int slotIndex, byte[] bytes, String filename) throws Exception {
        String boundary = "----ms" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n").getBytes());
        body.write(("Content-Type: image/png\r\n\r\n").getBytes());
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
        var res = http.send(r, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, res.statusCode(), "upload failed: " + res.body());
        return parse(res);
    }

    private long uploadStart(String templateId, int slotIndex) throws Exception {
        var node = upload(token, templateId, slotIndex, png(200, 150, new Color(200, 80, 80)), "a" + slotIndex + ".png");
        return node.get("assetId").asLong();
    }

    private JsonNode submitAndAwait(String templateId, long[] assetIds, String promptText, Duration timeout) throws Exception {
        StringBuilder assets = new StringBuilder();
        for (int i = 0; i < assetIds.length; i++) {
            if (i > 0) assets.append(",");
            assets.append("{\"slotIndex\":").append(i).append(",\"assetId\":").append(assetIds[i]).append("}");
        }
        String body = "{\"templateId\":\"" + templateId + "\",\"assets\":[" + assets + "]"
                + (promptText == null ? "" : ",\"options\":{\"promptText\":\"" + promptText + "\"}") + "}";
        long start = System.currentTimeMillis();
        var res = json(req("/api/tasks"), "POST", body, token);
        long submitMs = System.currentTimeMillis() - start;
        assertEquals(202, res.statusCode(), "submit failed: " + res.body());
        assertTrue(submitMs < 1500, "受理接口应立即返回，实际耗时 " + submitMs + "ms");
        long taskId = parse(res).get("taskId").asLong();
        return awaitTask(taskId, n -> n.get("status").asText().equals("SUCCEEDED") || n.get("status").asText().equals("FAILED"), timeout);
    }

    private JsonNode awaitTask(long taskId, Predicate<JsonNode> cond, Duration timeout) throws Exception {
        long deadline = System.currentTimeMillis() + timeout.toMillis();
        JsonNode last = null;
        while (System.currentTimeMillis() < deadline) {
            var res = send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET());
            assertEquals(200, res.statusCode(), "get task failed: " + res.body());
            last = parse(res);
            if (cond.test(last)) return last;
            Thread.sleep(60);
        }
        fail("等待任务终态超时，最后状态: " + last);
        return last;
    }

    // ---------- tests ----------

    @Test @Order(1)
    @DisplayName("BE-IT-01 受理立即返回 202 与 taskId；关闭页面不影响后台完成")
    void submitReturnsImmediately() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":50,\"GENERATE\":600,\"FINALIZE\":50}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        long start = System.currentTimeMillis();
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long elapsed = System.currentTimeMillis() - start;
        assertEquals(202, res.statusCode());
        long taskId = parse(res).get("taskId").asLong();
        assertTrue(elapsed < 1000, "受理耗时 " + elapsed + "ms 应远小于处理耗时");
        JsonNode detail = parse(res);
        assertEquals("PENDING", detail.get("status").asText());
        assertEquals("/api/tasks/" + taskId, detail.get("statusUrl").asText());

        // 不轮询，等待后台自己完成（模拟用户关闭页面）
        Thread.sleep(1200);
        var after = send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET());
        JsonNode done = parse(after);
        assertEquals("SUCCEEDED", done.get("status").asText(), "后台应独立完成: " + after.body());
        assertEquals("DONE", done.get("currentStage").asText());
    }

    @Test @Order(2)
    @DisplayName("BE-IT-02 三阶段顺序执行：日志事件顺序、耗时记录、成功终态与结果图可访问")
    void fullSuccessFlow() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":30,\"GENERATE\":80,\"FINALIZE\":30}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, "圣诞快乐", Duration.ofSeconds(20));

        assertEquals("SUCCEEDED", task.get("status").asText());
        assertEquals("DONE", task.get("currentStage").asText());
        assertEquals(100, task.get("progress").asInt());
        String resultUrl = task.get("resultUrl").asText();
        assertEquals("/api/files/results/" + task.get("id").asLong(), resultUrl);

        List<String> seq = new java.util.ArrayList<>();
        for (JsonNode s : task.get("stages")) seq.add(s.get("stage").asText() + ":" + s.get("event").asText());
        assertTrue(seq.contains("QUEUED:CREATED"), "缺少 CREATED 日志: " + seq);
        assertTrue(seq.indexOf("ASSET_CHECK:SUCCEEDED") < seq.indexOf("GENERATE:STARTED"), "阶段顺序错误: " + seq);
        assertTrue(seq.indexOf("GENERATE:SUCCEEDED") < seq.indexOf("FINALIZE:STARTED"), "阶段顺序错误: " + seq);
        assertTrue(seq.contains("FINALIZE:SUCCEEDED"), "缺少 FINALIZE 成功日志: " + seq);

        var fileReq = req(resultUrl).header("Authorization", "Bearer " + token).GET().build();
        var fileRes = http.send(fileReq, HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, fileRes.statusCode());
        assertEquals("image/png", fileRes.headers().firstValue("Content-Type").orElse(""));
        byte[] bytes = fileRes.body();
        assertTrue(bytes.length > 100 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P', "结果应为合法 PNG");
    }

    @Test @Order(3)
    @DisplayName("BE-IT-03/04 GENERATE 阶段失败：ASSET_CHECK 成功、GENERATE FAILED、无 FINALIZE 执行")
    void generateFailureStopsSubsequentStages() throws Exception {
        setScenario("{\"failStage\":\"GENERATE\",\"failMessage\":\"显卡驱动异常（模拟）\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));

        assertEquals("FAILED", task.get("status").asText());
        assertEquals("GENERATE", task.get("currentStage").asText());
        assertEquals("GENERATE", task.get("failure").get("stage").asText());
        assertEquals("MOCK_INJECTED", task.get("failure").get("code").asText());
        assertEquals("显卡驱动异常（模拟）", task.get("failure").get("message").asText());
        assertTrue(task.get("resultUrl").isNull() || task.get("resultUrl").isMissingNode());

        List<String> seq = new java.util.ArrayList<>();
        for (JsonNode s : task.get("stages")) seq.add(s.get("stage").asText() + ":" + s.get("event").asText());
        assertTrue(seq.contains("ASSET_CHECK:SUCCEEDED"));
        assertTrue(seq.contains("GENERATE:STARTED"));
        assertTrue(seq.contains("GENERATE:FAILED"));
        assertTrue(seq.stream().noneMatch(x -> x.startsWith("FINALIZE")), "失败后不应执行 FINALIZE: " + seq);
        assertTrue(seq.stream().noneMatch(x -> x.equals("GENERATE:SUCCEEDED")), "失败阶段不应有 SUCCEEDED 日志");

        // 终态稳定：再次查询不变
        JsonNode again = parse(send(req("/api/tasks/" + task.get("id").asLong()).header("Authorization", "Bearer " + token).GET()));
        assertEquals("FAILED", again.get("status").asText());
        assertEquals("显卡驱动异常（模拟）", again.get("failure").get("message").asText());
    }

    @Test @Order(4)
    @DisplayName("BE-IT-03b 失败注入可重复触发；重置后新任务成功")
    void failureInjectionIsRepeatable() throws Exception {
        setScenario("{\"failStage\":\"ASSET_CHECK\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode t1 = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        assertEquals("FAILED", t1.get("status").asText());
        assertEquals("ASSET_CHECK", t1.get("failure").get("stage").asText());

        long a2 = uploadStart("demo-xmas-card", 0);
        JsonNode t2 = submitAndAwait("demo-xmas-card", new long[]{a2}, null, Duration.ofSeconds(10));
        assertEquals("FAILED", t2.get("status").asText());

        resetScenario();
        long a3 = uploadStart("demo-xmas-card", 0);
        JsonNode t3 = submitAndAwait("demo-xmas-card", new long[]{a3}, null, Duration.ofSeconds(15));
        assertEquals("SUCCEEDED", t3.get("status").asText());
    }

    @Test @Order(5)
    @DisplayName("BE-IT-08 查询只读：短时间高频查询不推进任务，阶段日志行数不增长")
    void queryDoesNotAdvanceTask() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":30,\"GENERATE\":900,\"FINALIZE\":30}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long taskId = parse(res).get("taskId").asLong();

        awaitTask(taskId, n -> n.get("status").asText().equals("PROCESSING"), Duration.ofSeconds(3));
        int logsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM task_stage_log WHERE task_id = ?", Integer.class, taskId);
        String stageBefore = jdbc.queryForObject("SELECT current_stage FROM task WHERE id = ?", String.class, taskId);

        long t0 = System.currentTimeMillis();
        int queries = 0;
        while (System.currentTimeMillis() - t0 < 250) {
            send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET());
            queries++;
        }
        int logsAfter = jdbc.queryForObject("SELECT COUNT(*) FROM task_stage_log WHERE task_id = ?", Integer.class, taskId);
        String stageAfter = jdbc.queryForObject("SELECT current_stage FROM task WHERE id = ?", String.class, taskId);
        assertTrue(queries >= 3, "应完成多次查询");
        assertEquals(logsBefore, logsAfter, "查询不应写入阶段日志");
        assertEquals(stageBefore, stageAfter, "查询不应推进阶段");

        JsonNode done = awaitTask(taskId, n -> n.get("status").asText().equals("SUCCEEDED"), Duration.ofSeconds(5));
        assertEquals("SUCCEEDED", done.get("status").asText());
    }

    @Test @Order(6)
    @DisplayName("BE-IT-09 终态不可逆：成功后反复查询仍为 SUCCEEDED")
    void terminalStateIsStable() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":20,\"FINALIZE\":10}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode done = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        long id = done.get("id").asLong();
        String url = done.get("resultUrl").asText();

        for (int i = 0; i < 5; i++) {
            JsonNode again = parse(send(req("/api/tasks/" + id).header("Authorization", "Bearer " + token).GET()));
            assertEquals("SUCCEEDED", again.get("status").asText());
            assertEquals(url, again.get("resultUrl").asText());
            assertEquals("DONE", again.get("currentStage").asText());
        }
        // 条件更新对终态无效
        int affected = jdbc.update("UPDATE task SET status='FAILED' WHERE id=? AND status IN ('PENDING','PROCESSING')", id);
        assertEquals(0, affected);
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM task WHERE id=?", String.class, id));
    }

    @Test @Order(7)
    @DisplayName("BE-IT-12 越权：用户 B 无法查询/访问用户 A 的任务与结果；使用 A 的素材提交被拒")
    void dataIsolation() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":20,\"FINALIZE\":10}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        long taskId = task.get("id").asLong();

        String alice = login("alice", "alice123456");
        var get = send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + alice).GET());
        assertEquals(404, get.statusCode(), "非本人任务应返回 404: " + get.body());
        assertEquals("TASK_NOT_FOUND", parse(get).get("code").asText());

        var file = send(req("/api/files/results/" + taskId).header("Authorization", "Bearer " + alice).GET());
        assertEquals(404, file.statusCode());

        var list = parse(send(req("/api/tasks").header("Authorization", "Bearer " + alice).GET()));
        for (JsonNode item : list.get("items")) {
            assertTrue(item.get("id").asLong() != taskId, "B 的列表不应包含 A 的任务");
        }

        // 用 A 的素材以 B 身份提交
        var bad = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", alice);
        assertEquals(404, bad.statusCode(), "使用他人素材应被拒: " + bad.body());
        assertEquals("ASSET_NOT_FOUND", parse(bad).get("code").asText());
    }

    @Test @Order(8)
    @DisplayName("BE-IT-13 未登录保护：/api/tasks、/api/uploads 需登录；/api/templates 公开")
    void unauthenticatedProtected() throws Exception {
        assertEquals(401, send(req("/api/tasks").GET()).statusCode());
        assertEquals(401, json(req("/api/tasks"), "POST", "{}", null).statusCode());
        assertEquals(200, send(req("/api/templates").GET()).statusCode());
    }

    @Test @Order(9)
    @DisplayName("BE-IT-14/15 上传校验与提交数量校验")
    void uploadAndSubmitValidation() throws Exception {
        // 文本伪装 png → 415
        var fake = uploadRaw(token, "demo-xmas-card", 0, "not an image".getBytes(), "fake.png", "image/png");
        assertEquals(415, fake.statusCode(), "伪装文件应被魔数校验拒绝: " + fake.body());

        // 数量不符 → 400
        long a1 = uploadStart("demo-postcard", 0);
        var bad = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        assertEquals(400, bad.statusCode());
        assertTrue(parse(bad).get("message").asText().contains("需要 2 张"));

        // slotIndex 重复 → 400
        long a2 = uploadStart("demo-postcard", 0);
        var dup = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "},{\"slotIndex\":0,\"assetId\":" + a2 + "}]}", token);
        assertEquals(400, dup.statusCode());

        // 模板不匹配：用 demo-xmas-card 的素材提交 demo-postcard → 409
        long xmas = uploadStart("demo-xmas-card", 0);
        var mismatch = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "},{\"slotIndex\":1,\"assetId\":" + xmas + "}]}", token);
        assertEquals(409, mismatch.statusCode(), "模板不匹配: " + mismatch.body());
        assertEquals("ASSET_TEMPLATE_MISMATCH", parse(mismatch).get("code").asText());
    }

    private HttpResponse<String> uploadRaw(String tok, String templateId, int slotIndex, byte[] bytes, String filename, String contentType) throws Exception {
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

    @Test @Order(10)
    @DisplayName("BE-IT-21 种子数据：demo 可登录且有 4 条历史任务（3 成功 1 失败）")
    void seedHistory() throws Exception {
        var res = send(req("/api/tasks?page=0&size=20").header("Authorization", "Bearer " + token).GET());
        assertEquals(200, res.statusCode());
        JsonNode page = parse(res);
        long succ = 0, failed = 0;
        boolean hasFailureDetail = false;
        for (JsonNode t : page.get("items")) {
            if (t.get("id").asLong() < 1000) continue;
            if (t.get("status").asText().equals("SUCCEEDED")) succ++;
            if (t.get("status").asText().equals("FAILED")) {
                failed++;
                hasFailureDetail = t.get("failure").get("code").asText().equals("MOCK_INJECTED")
                        && t.get("failure").get("stage").asText().equals("GENERATE")
                        && t.get("failure").get("message").asText().contains("模拟生成失败");
            }
        }
        assertTrue(succ >= 3, "应有至少 3 条种子成功任务，实际 " + succ);
        assertTrue(failed >= 1, "应有至少 1 条种子失败任务，实际 " + failed);
        assertTrue(hasFailureDetail, "失败种子任务应带阶段/原因");
    }

    @Test @Order(11)
    @DisplayName("BE-IT-10 多任务连续提交：各自独立成功，结果不串")
    void multipleTasksIndependent() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":60,\"FINALIZE\":10}}");
        long[] ids = new long[3];
        String[] urls = new String[3];
        for (int i = 0; i < 3; i++) {
            long a = uploadStart("demo-xmas-card", 0);
            var res = json(req("/api/tasks"), "POST",
                    "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a + "}]}", token);
            assertEquals(202, res.statusCode());
            ids[i] = parse(res).get("taskId").asLong();
        }
        for (int i = 0; i < 3; i++) {
            JsonNode done = awaitTask(ids[i], n -> n.get("status").asText().equals("SUCCEEDED"), Duration.ofSeconds(20));
            assertEquals("SUCCEEDED", done.get("status").asText());
            urls[i] = done.get("resultUrl").asText();
            assertEquals("/api/files/results/" + ids[i], urls[i]);
        }
        assertTrue(ids[0] != ids[1] && ids[1] != ids[2]);
    }

    @Test @Order(12)
    @DisplayName("BE-IT-11 暂停屏障：pauseAt=GENERATE BEFORE 时任务停在该阶段，删除场景后完成")
    void pauseBarrier() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":0,\"FINALIZE\":0},\"pauseAt\":\"GENERATE\",\"pauseMode\":\"BEFORE\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long taskId = parse(res).get("taskId").asLong();

        JsonNode paused = awaitTask(taskId, n -> n.get("status").asText().equals("PROCESSING")
                && n.get("currentStage").asText().equals("GENERATE"), Duration.ofSeconds(5));
        assertEquals("PROCESSING", paused.get("status").asText());
        List<String> seq = new java.util.ArrayList<>();
        for (JsonNode s : paused.get("stages")) seq.add(s.get("stage").asText() + ":" + s.get("event").asText());
        assertTrue(seq.contains("ASSET_CHECK:SUCCEEDED"), "ASSET_CHECK 应已完成: " + seq);
        assertTrue(seq.contains("GENERATE:STARTED"), "GENERATE 应已 STARTED: " + seq);
        assertTrue(seq.stream().noneMatch(x -> x.equals("GENERATE:SUCCEEDED")), "不应越过暂停点: " + seq);

        // 保持 600ms 仍停在原处
        Thread.sleep(600);
        JsonNode still = parse(send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET()));
        assertEquals("PROCESSING", still.get("status").asText());
        assertEquals("GENERATE", still.get("currentStage").asText());

        resetScenario();
        JsonNode done = awaitTask(taskId, n -> n.get("status").asText().equals("SUCCEEDED") || n.get("status").asText().equals("FAILED"), Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", done.get("status").asText());
    }

    @Test @Order(13)
    @DisplayName("BE-IT-20 历史分页与状态过滤")
    void historyPagination() throws Exception {
        var res = parse(send(req("/api/tasks?page=0&size=2").header("Authorization", "Bearer " + token).GET()));
        assertEquals(2, res.get("items").size());
        assertEquals(2, res.get("size").asInt());
        assertTrue(res.get("total").asLong() >= 7);
        assertTrue(res.get("hasNext").asBoolean());

        var failed = parse(send(req("/api/tasks?status=FAILED&page=0&size=20").header("Authorization", "Bearer " + token).GET()));
        for (JsonNode t : failed.get("items")) assertEquals("FAILED", t.get("status").asText());
    }
}
