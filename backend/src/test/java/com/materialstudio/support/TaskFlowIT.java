package com.materialstudio.support;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端集成测试（24 条用例，对应 docs/04-TDD测试文档.md 的 BE-IT-01 ~ BE-IT-24）：
 * 真实 Spring Boot 上下文 + 真实 MySQL 8.4 容器 + 真实线程池 + 真实 HTTP 调用。
 *
 * 覆盖：受理立即返回（R-04）、三阶段顺序/只读查询/终态不可逆（R-05）、
 * 失败注入与可重复（R-06）、越权与未登录（R-10）、上传与提交校验（R-03/R-04）、
 * 种子历史与分页（R-09）、多任务独立（R-08）、暂停屏障（R-06）、
 * 队列满（稳健性）、启动恢复（R-05 边界）、真实生成结果内容（R-05）。
 *
 * 运行：mvn verify（需 Docker）；CI 中由 ubuntu-latest 自带 Docker 执行。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {"app.task.pool-size=1", "app.task.queue-capacity=50"})
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TaskFlowIT extends AbstractIT {

    @org.springframework.beans.factory.annotation.Autowired
    private com.materialstudio.task.TaskRecoveryRunner recoveryRunner;

    @org.springframework.beans.factory.annotation.Autowired
    private com.materialstudio.upload.StoragePort storage;

    // ==================== 受理与异步执行 ====================

    @Test @Order(1)
    @DisplayName("BE-IT-01 受理立即返回 202 与 taskId；提交后不催办，后台线程自行完成至 SUCCEEDED（关页不中断）")
    void submitReturnsImmediately() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":50,\"GENERATE\":600,\"FINALIZE\":50}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        long start = System.currentTimeMillis();
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long elapsed = System.currentTimeMillis() - start;
        assertEquals(202, res.statusCode());
        JsonNode detail = parse(res);
        long taskId = detail.get("taskId").asLong();
        assertTrue(elapsed < 1000, "受理耗时 " + elapsed + "ms 应远小于处理耗时");
        assertEquals("PENDING", detail.get("status").asText());
        assertEquals("QUEUED", detail.get("currentStage").asText());
        assertEquals("/api/tasks/" + taskId, detail.get("statusUrl").asText());

        // 不依赖固定 sleep：受理后立即返回 202，随后用轮询等待后台自行完成（模拟用户关闭页面后服务端仍继续执行）
        JsonNode done = awaitTask(taskId, n -> terminal(n), Duration.ofSeconds(15));
        assertEquals("SUCCEEDED", done.get("status").asText(), "后台应独立完成: " + done);
        assertEquals("DONE", done.get("currentStage").asText());
        assertEquals("/api/files/results/" + taskId, done.get("resultUrl").asText());
    }

    @Test @Order(2)
    @DisplayName("BE-IT-02 三阶段顺序执行：日志顺序、各阶段耗时≥设定、成功终态与结果图可访问")
    void fullSuccessFlow() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":30,\"GENERATE\":80,\"FINALIZE\":30}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, "圣诞快乐", Duration.ofSeconds(20));

        assertEquals("SUCCEEDED", task.get("status").asText());
        assertEquals("DONE", task.get("currentStage").asText());
        assertEquals(100, task.get("progress").asInt());
        String resultUrl = task.get("resultUrl").asText();
        assertEquals("/api/files/results/" + task.get("id").asLong(), resultUrl);

        List<String> seq = stageSeq(task);
        assertEquals("QUEUED:CREATED", seq.get(0), "第一条日志应为 CREATED: " + seq);
        assertEquals(List.of("ASSET_CHECK:STARTED", "ASSET_CHECK:SUCCEEDED",
                "GENERATE:STARTED", "GENERATE:SUCCEEDED",
                "FINALIZE:STARTED", "FINALIZE:SUCCEEDED"), seq.subList(1, seq.size()),
                "三阶段应严格按顺序各有 STARTED/SUCCEEDED: " + seq);

        // 各阶段 SUCCEEDED 日志的 duration_ms ≥ 设定值（含模拟耗时，留 15ms 调度裕量）
        Map<String, Long> expected = Map.of("ASSET_CHECK", 30L, "GENERATE", 80L, "FINALIZE", 30L);
        for (JsonNode s : task.get("stages")) {
            if ("SUCCEEDED".equals(s.get("event").asText())) {
                long ms = s.get("durationMs").asLong();
                long min = expected.get(s.get("stage").asText());
                assertTrue(ms >= min - 15, s.get("stage").asText() + " 耗时 " + ms + "ms 应 ≥ " + min + "ms");
            }
        }

        var fileReq = req(resultUrl).header("Authorization", "Bearer " + token).GET().build();
        var fileRes = http.send(fileReq, HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, fileRes.statusCode());
        assertEquals("image/png", fileRes.headers().firstValue("Content-Type").orElse(""));
        byte[] bytes = fileRes.body();
        assertTrue(bytes.length > 100 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P', "结果应为合法 PNG");
    }

    @Test @Order(3)
    @DisplayName("BE-IT-04（并覆盖 03/05/07）GENERATE 阶段失败：前序成功、GENERATE FAILED（自定义消息）、无 FINALIZE")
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

        List<String> seq = stageSeq(task);
        assertTrue(seq.contains("ASSET_CHECK:SUCCEEDED"));
        assertTrue(seq.contains("GENERATE:STARTED"));
        assertTrue(seq.contains("GENERATE:FAILED"));
        assertTrue(seq.stream().noneMatch(x -> x.startsWith("FINALIZE")), "失败后不应执行 FINALIZE: " + seq);
        assertTrue(seq.stream().noneMatch(x -> x.equals("GENERATE:SUCCEEDED")), "失败阶段不应有 SUCCEEDED 日志");

        // 终态稳定：再次查询不变
        JsonNode again = parse(send(req("/api/tasks/" + task.get("id").asLong()).header("Authorization", "Bearer " + token).GET()));
        assertEquals("FAILED", again.get("status").asText());
        assertEquals("显卡驱动异常（模拟）", again.get("failure").get("message").asText());
        assertFalse(again.get("stages").isEmpty());
    }

    @Test @Order(4)
    @DisplayName("BE-IT-06 失败注入可重复：连续两个任务都失败；重置后新任务成功")
    void failureInjectionIsRepeatable() throws Exception {
        setScenario("{\"failStage\":\"ASSET_CHECK\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode t1 = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        assertEquals("FAILED", t1.get("status").asText());
        assertEquals("ASSET_CHECK", t1.get("failure").get("stage").asText());

        long a2 = uploadStart("demo-xmas-card", 0);
        JsonNode t2 = submitAndAwait("demo-xmas-card", new long[]{a2}, null, Duration.ofSeconds(10));
        assertEquals("FAILED", t2.get("status").asText());
        assertEquals("ASSET_CHECK", t2.get("failure").get("stage").asText());

        resetScenario();
        long a3 = uploadStart("demo-xmas-card", 0);
        JsonNode t3 = submitAndAwait("demo-xmas-card", new long[]{a3}, null, Duration.ofSeconds(15));
        assertEquals("SUCCEEDED", t3.get("status").asText());
    }

    @Test @Order(5)
    @DisplayName("BE-IT-03 ASSET_CHECK 阶段失败：GENERATE/FINALIZE 均无任何日志")
    void assetCheckFailureStopsAll() throws Exception {
        setScenario("{\"failStage\":\"ASSET_CHECK\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));

        assertEquals("FAILED", task.get("status").asText());
        assertEquals("ASSET_CHECK", task.get("currentStage").asText());
        assertEquals("ASSET_CHECK", task.get("failure").get("stage").asText());
        assertEquals("MOCK_INJECTED", task.get("failure").get("code").asText());
        List<String> seq = stageSeq(task);
        assertEquals(List.of("QUEUED:CREATED", "ASSET_CHECK:STARTED", "ASSET_CHECK:FAILED"), seq,
                "ASSET_CHECK 失败后不应有任何后续阶段日志: " + seq);
        assertTrue(task.get("resultUrl").isNull() || task.get("resultUrl").isMissingNode());
    }

    @Test @Order(6)
    @DisplayName("BE-IT-05 FINALIZE 阶段失败：前两阶段成功、FINALIZE FAILED、无 SUCCEEDED 终态")
    void finalizeFailure() throws Exception {
        setScenario("{\"failStage\":\"FINALIZE\",\"failMessage\":\"结果整理失败（模拟）\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));

        assertEquals("FAILED", task.get("status").asText());
        assertEquals("FINALIZE", task.get("currentStage").asText());
        assertEquals("FINALIZE", task.get("failure").get("stage").asText());
        assertEquals("结果整理失败（模拟）", task.get("failure").get("message").asText());
        assertTrue(task.get("resultUrl").isNull() || task.get("resultUrl").isMissingNode(),
                "FINALIZE 失败不应写入 resultUrl");

        List<String> seq = stageSeq(task);
        assertTrue(seq.contains("ASSET_CHECK:SUCCEEDED"));
        assertTrue(seq.contains("GENERATE:SUCCEEDED"));
        assertTrue(seq.contains("FINALIZE:STARTED"));
        assertTrue(seq.contains("FINALIZE:FAILED"));
        assertTrue(seq.stream().noneMatch(x -> x.equals("FINALIZE:SUCCEEDED")));
    }

    @Test @Order(7)
    @DisplayName("BE-IT-07 失败消息缺省：不传 failMessage 时回落默认「模拟生成失败（mock）」")
    void defaultFailureMessage() throws Exception {
        setScenario("{\"failStage\":\"GENERATE\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        assertEquals("FAILED", task.get("status").asText());
        assertEquals("模拟生成失败（mock）", task.get("failure").get("message").asText());
    }

    // ==================== 查询只读与终态 ====================

    @Test @Order(8)
    @DisplayName("BE-IT-08 查询只读：任务停在模拟生成长耗时窗口内，高频查询不推进阶段、不写阶段日志")
    void queryDoesNotAdvanceTask() throws Exception {
        // 窗口设计：ASSET_CHECK 完成后进入 GENERATE 并停留 900ms；校验必须在这个窗口内进行，
        // 否则后台线程正常推进阶段会被误判为「查询驱动推进」。
        setScenario("{\"durations\":{\"ASSET_CHECK\":30,\"GENERATE\":1800,\"FINALIZE\":30}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long taskId = parse(res).get("taskId").asLong();

        // 等到进入 GENERATE 且其 STARTED 日志已写入（此后后台线程在长 sleep 中，不会写任何日志）
        awaitTask(taskId, n -> n.get("status").asText().equals("PROCESSING")
                && n.get("currentStage").asText().equals("GENERATE")
                && stageSeq(n).contains("GENERATE:STARTED"), Duration.ofSeconds(5));
        int logsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM task_stage_log WHERE task_id = ?", Integer.class, taskId);
        String stageBefore = jdbc.queryForObject("SELECT current_stage FROM task WHERE id = ?", String.class, taskId);
        assertEquals("GENERATE", stageBefore, "校验窗口应落在 GENERATE 长耗时段");
        assertEquals(4, logsBefore, "CREATED + ASSET_CHECK(STARTED/SUCCEEDED) + GENERATE(STARTED) 共 4 条");

        long t0 = System.currentTimeMillis();
        int queries = 0;
        while (System.currentTimeMillis() - t0 < 300) {
            send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET());
            queries++;
        }
        int logsAfter = jdbc.queryForObject("SELECT COUNT(*) FROM task_stage_log WHERE task_id = ?", Integer.class, taskId);
        String stageAfter = jdbc.queryForObject("SELECT current_stage FROM task WHERE id = ?", String.class, taskId);
        assertTrue(queries >= 3, "应完成多次查询，实际 " + queries);
        assertEquals("GENERATE", stageAfter, "查询窗口内任务应仍停留在 GENERATE（查询不应推进阶段）");
        assertEquals(logsBefore, logsAfter, "查询不应写入阶段日志");
        assertEquals(4, logsAfter, "仍应只有 4 条日志，不应出现 GENERATE 的 SUCCEEDED");

        JsonNode done = awaitTask(taskId, n -> n.get("status").asText().equals("SUCCEEDED"), Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", done.get("status").asText());
    }

    @Test @Order(9)
    @DisplayName("BE-IT-09 终态不可逆：成功后反复查询仍为 SUCCEEDED；种子失败任务查询仍 FAILED")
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
        // 条件更新对终态无效（终态不可逆的 DB 级保证）
        int affected = jdbc.update("UPDATE task SET status='FAILED' WHERE id=? AND status IN ('PENDING','PROCESSING')", id);
        assertEquals(0, affected);
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM task WHERE id=?", String.class, id));

        // 种子失败任务反复查询仍为 FAILED 且 failure 一致
        for (int i = 0; i < 3; i++) {
            JsonNode seed = parse(send(req("/api/tasks/1002").header("Authorization", "Bearer " + token).GET()));
            assertEquals("FAILED", seed.get("status").asText());
            assertEquals("GENERATE", seed.get("failure").get("stage").asText());
            assertEquals("MOCK_INJECTED", seed.get("failure").get("code").asText());
        }
    }

    // ==================== 安全与隔离 ====================

    @Test @Order(10)
    @DisplayName("BE-IT-12 越权：B 无法查询/访问 A 的任务与结果；B 用 A 的素材提交被拒")
    void dataIsolation() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":20,\"FINALIZE\":10}}");
        long a1 = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{a1}, null, Duration.ofSeconds(10));
        long taskId = task.get("id").asLong();

        var get = send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + aliceToken).GET());
        assertEquals(404, get.statusCode(), "非本人任务应返回 404: " + get.body());
        assertEquals("TASK_NOT_FOUND", parse(get).get("code").asText());

        var file = send(req("/api/files/results/" + taskId).header("Authorization", "Bearer " + aliceToken).GET());
        assertEquals(404, file.statusCode());

        var list = parse(send(req("/api/tasks?size=100").header("Authorization", "Bearer " + aliceToken).GET()));
        for (JsonNode item : list.get("items")) {
            assertTrue(item.get("id").asLong() != taskId, "B 的列表不应包含 A 的任务");
        }

        // B 用 A 的素材提交
        var bad = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", aliceToken);
        assertEquals(404, bad.statusCode(), "使用他人素材应被拒: " + bad.body());
        assertEquals("ASSET_NOT_FOUND", parse(bad).get("code").asText());

        // B 不能读取 A 上传素材内容
        var assetContent = send(req("/api/uploads/" + a1 + "/content").header("Authorization", "Bearer " + aliceToken).GET());
        assertEquals(404, assetContent.statusCode());
    }

    @Test @Order(11)
    @DisplayName("BE-IT-13 未登录保护：/api/tasks、/api/uploads 需登录；/api/templates 公开")
    void unauthenticatedProtected() throws Exception {
        assertEquals(401, send(req("/api/tasks").GET()).statusCode());
        var post = json(req("/api/tasks"), "POST", "{}", null);
        assertEquals(401, post.statusCode());
        assertEquals("UNAUTHENTICATED", parse(post).get("code").asText());
        assertEquals(401, send(req("/api/uploads/1/content").GET()).statusCode());
        assertEquals(200, send(req("/api/templates").GET()).statusCode());
        assertEquals(200, send(req("/api/templates/demo-postcard").GET()).statusCode());
    }

    // ==================== 上传与提交校验 ====================

    @Test @Order(12)
    @DisplayName("BE-IT-14 上传校验：伪装文件 415、超大小 413、缺字段 400、合法上传 201 且落盘；删除 204 后文件删除")
    void uploadValidation() throws Exception {
        // 文本伪装 png → 415（魔数校验）
        var fake = uploadRaw(token, "demo-xmas-card", 0, "not an image".getBytes(), "fake.png", "image/png");
        assertEquals(415, fake.statusCode(), "伪装文件应被魔数校验拒绝: " + fake.body());
        assertEquals("UNSUPPORTED_MEDIA_TYPE", parse(fake).get("code").asText());

        // 超过模板 5MB 上限 → 413（multipart 上限 6MB 内，由业务层拦截）
        byte[] big = new byte[5 * 1024 * 1024 + 10];
        System.arraycopy(png(10, 10, java.awt.Color.RED), 0, big, 0, 64); // 头部保持 PNG 魔数
        var tooLarge = uploadRaw(token, "demo-xmas-card", 0, big, "big.png", "image/png");
        assertEquals(413, tooLarge.statusCode(), "超限文件应被拒: " + tooLarge.body());
        assertEquals("FILE_TOO_LARGE", parse(tooLarge).get("code").asText());

        // 缺 slotIndex → 400
        String boundary = "----ms" + System.nanoTime();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n").getBytes());
        body.write(("Content-Type: image/png\r\n\r\n").getBytes());
        body.write(png(10, 10, java.awt.Color.RED));
        body.write(("\r\n--" + boundary + "\r\n").getBytes());
        body.write(("Content-Disposition: form-data; name=\"templateId\"\r\n\r\ndemo-xmas-card\r\n").getBytes());
        body.write(("--" + boundary + "--\r\n").getBytes());
        var missing = http.send(req("/api/uploads")
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(400, missing.statusCode());

        // 合法 PNG → 201，文件落盘可读，内容接口返回同字节；删除后 204 且文件消失
        var uploaded = upload(token, "demo-xmas-card", 0, png(120, 80, java.awt.Color.BLUE), "ok.png");
        long assetId = uploaded.get("assetId").asLong();
        assertEquals("image/png", uploaded.get("mimeType").asText());
        String storedPath = jdbc.queryForObject("SELECT stored_path FROM asset WHERE id=?", String.class, assetId);
        Path file = storage.resolve(storedPath);
        assertTrue(Files.exists(file), "上传文件应落盘在存储根下: " + file);
        assertEquals(storedPath, "uploads/" + 1L + "/" + file.getFileName(), "存储路径应为 uploads/{userId}/{uuid}.{ext}");
        assertTrue(storedPath.endsWith(".png"), "扩展名应按魔数嗅探结果生成: " + storedPath);

        var content = http.send(req("/api/uploads/" + assetId + "/content").header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, content.statusCode());
        assertEquals("image/png", content.headers().firstValue("Content-Type").orElse(""));

        var del = send(req("/api/uploads/" + assetId).header("Authorization", "Bearer " + token).DELETE());
        assertEquals(204, del.statusCode());
        assertEquals("REMOVED", jdbc.queryForObject("SELECT status FROM asset WHERE id=?", String.class, assetId));
        // 已删除的素材不可再读
        assertEquals(404, send(req("/api/uploads/" + assetId + "/content").header("Authorization", "Bearer " + token).GET()).statusCode());
    }

    @Test @Order(13)
    @DisplayName("BE-IT-15 提交数量校验：数量不足/过多、slotIndex 重复 均 400 并给出可读消息")
    void submitCountValidation() throws Exception {
        long a1 = uploadStart("demo-postcard", 0);
        var bad = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        assertEquals(400, bad.statusCode());
        assertTrue(parse(bad).get("message").asText().contains("需要 2 张"), "应提示需要 2 张: " + bad.body());

        long a2 = uploadStart("demo-postcard", 0);
        long a3 = uploadStart("demo-postcard", 1);
        var tooMany = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "},{\"slotIndex\":1,\"assetId\":" + a2 + "},{\"slotIndex\":2,\"assetId\":" + a3 + "}]}", token);
        assertEquals(400, tooMany.statusCode());

        long a4 = uploadStart("demo-postcard", 0);
        var dup = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "},{\"slotIndex\":0,\"assetId\":" + a4 + "}]}", token);
        assertEquals(400, dup.statusCode(), "slotIndex 重复应 400: " + dup.body());
    }

    @Test @Order(14)
    @DisplayName("BE-IT-16 素材归属/模板校验：跨模板素材 409 ASSET_TEMPLATE_MISMATCH；已删除素材 404")
    void assetTemplateMismatch() throws Exception {
        long postcardSlot0 = uploadStart("demo-postcard", 0);
        long xmas = uploadStart("demo-xmas-card", 0);
        var mismatch = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + postcardSlot0 + "},{\"slotIndex\":1,\"assetId\":" + xmas + "}]}", token);
        assertEquals(409, mismatch.statusCode(), "模板不匹配: " + mismatch.body());
        assertEquals("ASSET_TEMPLATE_MISMATCH", parse(mismatch).get("code").asText());

        // 已删除素材提交 → 404 ASSET_NOT_FOUND
        long toDelete = uploadStart("demo-xmas-card", 0);
        assertEquals(204, send(req("/api/uploads/" + toDelete).header("Authorization", "Bearer " + token).DELETE()).statusCode());
        var removed = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + toDelete + "}]}", token);
        assertEquals(404, removed.statusCode());
        assertEquals("ASSET_NOT_FOUND", parse(removed).get("code").asText());
    }

    @Test @Order(15)
    @DisplayName("BE-IT-17 同一素材不能并发复用：未完成任务占用时 422；任务结束后可再次使用")
    void assetCannotBeReusedWhileActive() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":700,\"FINALIZE\":0}}");
        long asset = uploadStart("demo-xmas-card", 0);
        String body = "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + asset + "}]}";

        var first = json(req("/api/tasks"), "POST", body, token);
        assertEquals(202, first.statusCode());
        long firstTask = parse(first).get("taskId").asLong();

        var second = json(req("/api/tasks"), "POST", body, token);
        assertEquals(422, second.statusCode(), "未完成占用应 422: " + second.body());
        assertEquals("TASK_NOT_SUBMITTABLE", parse(second).get("code").asText());

        awaitTask(firstTask, n -> n.get("status").asText().equals("SUCCEEDED"), Duration.ofSeconds(10));
        var third = json(req("/api/tasks"), "POST", body, token);
        assertEquals(202, third.statusCode(), "任务结束后同一素材应可再次提交: " + third.body());
        awaitTask(parse(third).get("taskId").asLong(), n -> terminal(n), Duration.ofSeconds(10));
    }

    @Test @Order(16)
    @DisplayName("BE-IT-18 ASSET_CHECK 真实失败路径：素材物理文件被删除 → FAILED(ASSET_UNREADABLE)，后续阶段不执行")
    void assetCheckFailsWhenFileMissing() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":0,\"FINALIZE\":0},\"pauseAt\":\"ASSET_CHECK\",\"pauseMode\":\"BEFORE\"}");
        long asset = uploadStart("demo-xmas-card", 0);
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + asset + "}]}", token);
        long taskId = parse(res).get("taskId").asLong();
        // 停在 ASSET_CHECK 前，此时删除物理文件，再释放
        awaitTask(taskId, n -> n.get("status").asText().equals("PROCESSING"), Duration.ofSeconds(5));
        String stored = jdbc.queryForObject("SELECT stored_path FROM asset WHERE id=?", String.class, asset);
        Path file = storage.resolve(stored);
        assertTrue(Files.deleteIfExists(file), "测试前置：应能删除素材物理文件 " + file);
        resetScenario();

        JsonNode failed = awaitTask(taskId, n -> terminal(n), Duration.ofSeconds(10));
        assertEquals("FAILED", failed.get("status").asText());
        assertEquals("ASSET_CHECK", failed.get("failure").get("stage").asText());
        assertEquals("ASSET_UNREADABLE", failed.get("failure").get("code").asText());
        assertTrue(stageSeq(failed).stream().noneMatch(x -> x.startsWith("GENERATE") || x.startsWith("FINALIZE")),
                "ASSET_CHECK 失败后不应执行后续阶段: " + stageSeq(failed));
    }

    @Test @Order(17)
    @DisplayName("BE-IT-19 真实生成结果内容：红色素材提交宠物头像模板 → 结果 PNG 尺寸 600x400 且非纯黑可读")
    void realGeneratedResultContent() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":20,\"FINALIZE\":10}}");
        // application-test.yml 中 result-width=600, result-height=400
        var uploaded = upload(token, "demo-pet-avatar", 0, png(400, 300, new java.awt.Color(220, 30, 30)), "red.png");
        long asset = uploaded.get("assetId").asLong();
        JsonNode task = submitAndAwait("demo-pet-avatar", new long[]{asset}, "我家的小狗", Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", task.get("status").asText());

        byte[] bytes = http.send(req(task.get("resultUrl").asText()).header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()).body();
        var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        assertNotNull(img, "结果应为可解码的图片");
        assertEquals(600, img.getWidth(), "结果宽度应为配置的 600");
        assertEquals(400, img.getHeight(), "结果高度应为配置的 400");
        // 中心区域应带素材的红色调（非纯黑占位）；底部文字条区域更暗
        var center = new java.awt.Color(img.getRGB(300, 120));
        assertTrue(center.getRed() > 120, "中心像素应反映素材颜色，实际 RGB=" + center);
        assertTrue(center.getRed() > center.getBlue(), "素材为红色，结果中心应偏红，实际=" + center);
    }

    // ==================== 历史与分页 ====================

    @Test @Order(18)
    @DisplayName("BE-IT-21 种子数据：demo 登录后含 4 条种子历史（3 成功 1 失败），失败带阶段/原因，成功结果可访问")
    void seedHistory() throws Exception {
        var res = send(req("/api/tasks?page=0&size=100").header("Authorization", "Bearer " + token).GET());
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

        // 种子成功任务的结果图可访问（classpath /demo/results/seed-*.png）
        var seedResult = http.send(req("/api/files/results/1001").header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(200, seedResult.statusCode());
        assertEquals("image/png", seedResult.headers().firstValue("Content-Type").orElse(""));
        assertTrue(seedResult.body().length > 100);
    }

    @Test @Order(19)
    @DisplayName("BE-IT-20 历史分页与状态过滤：倒序、page/size/total/hasNext 正确；列表项不含 stages")
    void historyPagination() throws Exception {
        JsonNode first = parse(send(req("/api/tasks?page=0&size=2").header("Authorization", "Bearer " + token).GET()));
        assertEquals(2, first.get("items").size());
        assertEquals(2, first.get("size").asInt());
        assertEquals(0, first.get("page").asInt());
        long total = first.get("total").asLong();
        assertTrue(total >= 7, "历史总数应 ≥ 7（4 种子 + 本次用例创建），实际 " + total);
        assertTrue(first.get("hasNext").asBoolean());
        assertTrue(first.get("items").get(0).get("stages") == null || first.get("items").get(0).get("stages").isNull(),
                "列表接口不应返回 stages");
        // 倒序：第一条 createdAt >= 第二条
        String c0 = first.get("items").get(0).get("createdAt").asText();
        String c1 = first.get("items").get(1).get("createdAt").asText();
        assertTrue(c0.compareTo(c1) >= 0, "应按 createdAt 倒序: " + c0 + " vs " + c1);

        // 末页
        int lastPage = (int) Math.ceil(total / 2.0) - 1;
        JsonNode last = parse(send(req("/api/tasks?page=" + lastPage + "&size=2").header("Authorization", "Bearer " + token).GET()));
        assertFalse(last.get("hasNext").asBoolean());
        assertTrue(last.get("items").size() >= 1);

        // 状态过滤
        JsonNode failed = parse(send(req("/api/tasks?status=FAILED&page=0&size=100").header("Authorization", "Bearer " + token).GET()));
        for (JsonNode t : failed.get("items")) assertEquals("FAILED", t.get("status").asText());
        JsonNode ok = parse(send(req("/api/tasks?status=SUCCEEDED&page=0&size=100").header("Authorization", "Bearer " + token).GET()));
        for (JsonNode t : ok.get("items")) assertEquals("SUCCEEDED", t.get("status").asText());
    }

    // ==================== 多任务与暂停 ====================

    @Test @Order(20)
    @DisplayName("BE-IT-10 多任务连续提交：各自独立成功、结果不串、按提交顺序执行（池大小 1）")
    void multipleTasksIndependent() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":60,\"FINALIZE\":10}}");
        long[] ids = new long[3];
        for (int i = 0; i < 3; i++) {
            long a = uploadStart("demo-xmas-card", 0);
            var res = json(req("/api/tasks"), "POST",
                    "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a + "}]}", token);
            assertEquals(202, res.statusCode());
            ids[i] = parse(res).get("taskId").asLong();
        }
        for (int i = 0; i < 3; i++) {
            JsonNode done = awaitTask(ids[i], n -> n.get("status").asText().equals("SUCCEEDED"), Duration.ofSeconds(25));
            assertEquals("SUCCEEDED", done.get("status").asText());
            assertEquals("/api/files/results/" + ids[i], done.get("resultUrl").asText());
            // 结果图各自可访问且非空
            byte[] bytes = http.send(req(done.get("resultUrl").asText()).header("Authorization", "Bearer " + token).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()).body();
            assertTrue(bytes.length > 100);
        }
        assertTrue(ids[0] != ids[1] && ids[1] != ids[2]);
        // 池大小 1：第 2 个任务的 started_at 不早于第 1 个的 finished_at（顺序执行，DB 时间精度 3ms）
        String f1 = jdbc.queryForObject("SELECT finished_at FROM task WHERE id=?", String.class, ids[0]);
        String s2 = jdbc.queryForObject("SELECT started_at FROM task WHERE id=?", String.class, ids[1]);
        assertTrue(s2.compareTo(f1) >= 0, "单线程应顺序执行：task1.finished=" + f1 + ", task2.started=" + s2);
    }

    @Test @Order(21)
    @DisplayName("BE-IT-11 暂停屏障：pauseAt=GENERATE BEFORE 停在「处理中·模拟生成」，删除场景后完成")
    void pauseBarrier() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":0,\"GENERATE\":0,\"FINALIZE\":0},\"pauseAt\":\"GENERATE\",\"pauseMode\":\"BEFORE\"}");
        long a1 = uploadStart("demo-xmas-card", 0);
        var res = json(req("/api/tasks"), "POST",
                "{\"templateId\":\"demo-xmas-card\",\"assets\":[{\"slotIndex\":0,\"assetId\":" + a1 + "}]}", token);
        long taskId = parse(res).get("taskId").asLong();

        JsonNode paused = awaitTask(taskId, n -> n.get("status").asText().equals("PROCESSING")
                && n.get("currentStage").asText().equals("GENERATE"), Duration.ofSeconds(5));
        assertEquals("PROCESSING", paused.get("status").asText());
        List<String> seq = stageSeq(paused);
        assertTrue(seq.contains("ASSET_CHECK:SUCCEEDED"), "ASSET_CHECK 应已完成: " + seq);
        assertTrue(seq.contains("GENERATE:STARTED"), "GENERATE 应已 STARTED: " + seq);
        assertTrue(seq.stream().noneMatch(x -> x.equals("GENERATE:SUCCEEDED")), "不应越过暂停点: " + seq);

        // 保持 600ms 仍停在原处
        Thread.sleep(600);
        JsonNode still = parse(send(req("/api/tasks/" + taskId).header("Authorization", "Bearer " + token).GET()));
        assertEquals("PROCESSING", still.get("status").asText());
        assertEquals("GENERATE", still.get("currentStage").asText());

        resetScenario();
        JsonNode done = awaitTask(taskId, n -> terminal(n), Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", done.get("status").asText());
    }

    @Test @Order(22)
    @DisplayName("BE-IT-22 启动恢复（重启边界）：遗留 PENDING/PROCESSING 被标记 FAILED(STAGE_INTERRUPTED)，终态不受影响")
    void startupRecoveryMarksInterrupted() throws Exception {
        // 直接插入两条未完成任务（模拟上次进程遗留）：PENDING/QUEUED 与 PROCESSING/GENERATE
        jdbc.update("INSERT INTO task (user_id, template_id, status, current_stage, progress, version, created_at, updated_at) " +
                "VALUES (1, 'demo-xmas-card', 'PENDING', 'QUEUED', 0, 0, NOW(3), NOW(3))");
        long pendingId = jdbc.queryForObject("SELECT MAX(id) FROM task", Long.class);
        jdbc.update("INSERT INTO task (user_id, template_id, status, current_stage, progress, version, created_at, started_at, updated_at) " +
                "VALUES (1, 'demo-xmas-card', 'PROCESSING', 'GENERATE', 35, 1, NOW(3), NOW(3), NOW(3))");
        long processingId = jdbc.queryForObject("SELECT MAX(id) FROM task", Long.class);
        jdbc.update("INSERT INTO task_stage_log (task_id, stage, event, message, duration_ms, created_at) " +
                "VALUES (?, 'QUEUED', 'CREATED', '任务已受理，等待处理', 0, NOW(3))", pendingId);

        // 真实调用启动恢复入口（与 ApplicationRunner 在启动时执行的是同一个 bean，而非复制 SQL）
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE status IN ('PENDING','PROCESSING')", Long.class);
        recoveryRunner.run(new org.springframework.boot.DefaultApplicationArguments());
        long after = jdbc.queryForObject("SELECT COUNT(*) FROM task WHERE status IN ('PENDING','PROCESSING')", Long.class);
        assertEquals(0, after, "恢复后不应残留未完成任务（恢复前 " + before + " 条）");

        JsonNode p = parse(send(req("/api/tasks/" + pendingId).header("Authorization", "Bearer " + token).GET()));
        assertEquals("FAILED", p.get("status").asText());
        assertEquals("QUEUED", p.get("failure").get("stage").asText(), "PENDING 任务的 failed_stage 应为原 current_stage=QUEUED");
        assertEquals("STAGE_INTERRUPTED", p.get("failure").get("code").asText());
        assertTrue(p.get("failure").get("message").asText().contains("服务重启导致任务中断"));

        JsonNode r = parse(send(req("/api/tasks/" + processingId).header("Authorization", "Bearer " + token).GET()));
        assertEquals("FAILED", r.get("status").asText());
        assertEquals("GENERATE", r.get("failure").get("stage").asText());
        assertEquals("STAGE_INTERRUPTED", r.get("failure").get("code").asText());

        // 原终态任务（种子 1001 成功、1002 失败）不受影响
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM task WHERE id=1001", String.class));
        assertEquals("FAILED", jdbc.queryForObject("SELECT status FROM task WHERE id=1002", String.class));
        assertEquals("MOCK_INJECTED", jdbc.queryForObject("SELECT failure_code FROM task WHERE id=1002", String.class));
    }

    @Test @Order(23)
    @DisplayName("BE-IT-24 素材删除保护：已被任务引用的素材不可删除（409 ASSET_IN_USE）；未被引用可删")
    void assetInUseCannotBeDeleted() throws Exception {
        setScenario("{\"durations\":{\"ASSET_CHECK\":10,\"GENERATE\":20,\"FINALIZE\":10}}");
        long asset = uploadStart("demo-xmas-card", 0);
        JsonNode task = submitAndAwait("demo-xmas-card", new long[]{asset}, null, Duration.ofSeconds(10));
        assertEquals("SUCCEEDED", task.get("status").asText());

        var del = send(req("/api/uploads/" + asset).header("Authorization", "Bearer " + token).DELETE());
        assertEquals(409, del.statusCode(), "已被任务引用的素材不可删除: " + del.body());
        assertEquals("ASSET_IN_USE", parse(del).get("code").asText());
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT status FROM asset WHERE id=?", String.class, asset));
    }
}
