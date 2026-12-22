# 素材工坊（Material Studio）TDD 测试文档

> 文档版本：v1.0 ｜ 编写日期：2026-12-22 ｜ 配套：`01-项目文档.md`、`02-架构文档.md`、`03-技术文档.md`
> 本文定义测试策略、分层与用例矩阵、关键测试代码骨架、模拟/夹具设计、CI 集成与需求追踪。遵循「**先写失败测试 → 最小实现 → 重构**」的 TDD 节奏；用例编号可直接映射为测试方法名。

---

## 1. 测试目标与原则

### 1.1 要证明的核心命题（对应 R-12）
| # | 命题 | 主要验证层 |
| --- | --- | --- |
| P1 | 后端严格按 `ASSET_CHECK → GENERATE → FINALIZE` 顺序执行，每步有独立边界（日志/阶段/耗时） | 后端单元 + 集成 |
| P2 | 任一阶段失败后**立即停止**，后续阶段不执行，失败阶段与原因持久化 | 后端单元 + 集成 |
| P3 | 查询接口**只读**，重复查询不会推进任务或把终态改回处理中 | 后端集成 |
| P4 | 受理接口立即返回（不等待后台处理）；关闭页面/线程异步执行不受影响 | 后端集成（耗时断言 + 状态推进） |
| P5 | 前端多个任务状态互不串扰（独立更新、独立失败、独立查询异常） | 前端单元（store/纯函数）+ 组件 |
| P6 | 查询异常 ≠ 任务失败：查询失败只写 `queryError`，保留既有状态/结果；恢复后清除 | 前端纯函数 + Hook + 组件 |
| P7 | 轮询生命周期：未完成才轮询、全部终态停止、卸载/切换用户清理且旧响应丢弃 | 前端 Hook 测试（fake timers） |
| P8 | 刷新恢复：历史接口数据合并为任务视图，未完成任务重新进入跟踪 | 前端 store + 组件 |
| P9 | 数据隔离：用户只能看到自己的任务/素材/结果；越权返回 404 | 后端集成（安全） |
| P10 | 上传与提交校验：类型（魔数）、大小、数量、归属、重复占用；错误码与消息可理解 | 后端集成 + 前端单元 |

### 1.2 测试分层（金字塔）

```mermaid
flowchart TB
    E2E["手工验收 / curl 冒烟（少量，不自动）\n§7 验收清单"]
    INT["后端集成测试（Testcontainers MySQL + MockMvc）\n~22 例 · 真实 DB/事务/线程池"]
    SLICE["后端切片测试（@WebMvcTest 控制器 + Mock 服务）\n~10 例 · 参数校验/错误映射/鉴权"]
    UNIT_B["后端单元测试（JUnit5 + Mockito）\n~28 例 · 状态机/处理器/校验器/场景注册表"]
    UNIT_F["前端单元测试（Vitest）\n~24 例 · mergeTask/校验/store/轮询 Hook"]
    COMP["前端组件测试（RTL）\n~18 例 · TaskCard/ImageSlot/详情页/列表"]
    E2E --- INT --- SLICE --- UNIT_B --- UNIT_F --- COMP
```

- **不追求覆盖率数字**，但要求 §6 追踪矩阵中每条 R 与 P 命题至少 1 个失败可复现的测试。
- 所有测试**可独立重复运行**：时间相关用可控时钟/虚拟时间；模拟耗时在 `application-test.yml` 中降到 20~60ms，或用 `MockScenarioRegistry` 显式设为 0。
- 集成测试使用真实 MySQL 容器（与生产同引擎），不用 H2 替代（SQL 方言/唯一索引/时间精度差异）。**本机 Docker 守护进程不可用时**：`mvn test` 自动排除 `@Tag("it")`，仍覆盖核心逻辑；`mvn verify` 在 CI（ubuntu-latest 自带 Docker）执行完整 24 个集成用例（`TaskFlowIT` 23 + `QueueOverflowIT` 1）。

### 1.3 测试环境与配置
| 项 | 内容 |
| --- | --- |
| 后端测试 profile | `application-test.yml`：耗时 `20/60/20`ms；`app.task.pool-size=2`（多任务用例）/ 默认 1 由用例覆写；`app.mock.enabled=true`；`storage.root=${java.io.tmpdir}/ms-test-${random}` |
| 集成测试 DB | Testcontainers `mysql:8.4`（`@ServiceConnection` 或 `@DynamicPropertySource`）；Flyway 自动执行 `V1/V2`；每个测试类前清空业务表（保留模板种子）或使用 `@Sql` 重置 |
| 前端测试 | Vitest + jsdom + RTL；`vi.useFakeTimers()`；`fetch` 用 `vi.fn()` 或 MSW 的 node 拦截器；`vi.mock("next/navigation")` |
| CI | `mvn -B verify`（含 `@Tag("it")` 集成测试）＋ `npm run lint && npm run typecheck && npm run test -- --run && npm run build` |

---

## 2. 后端测试设计

### 2.1 单元测试（JUnit 5 + Mockito）

#### A. `TaskProcessorTest`（重点：P1 顺序、P2 失败中断）
使用 `@ExtendWith(MockitoExtension.class)`，Mock `TaskStateMachine`、`TaskStageLogMapper`、三个 `StageHandler`、`MockScenarioRegistry`、`TaskMapper`；用 `InOrder` 验证调用顺序。

```java
@ExtendWith(MockitoExtension.class)
class TaskProcessorTest {
    @Mock TaskStateMachine stateMachine;
    @Mock TaskStageLogMapper logMapper;
    @Mock MockScenarioRegistry scenarios;
    StageHandler assetCheck = mock(StageHandler.class);
    StageHandler generate   = mock(StageHandler.class);
    StageHandler finalize   = mock(StageHandler.class);

    TaskProcessor newProcessor(long poolSize) {
        // 构造顺序：ASSET_CHECK, GENERATE, FINALIZE；注入 registry 默认无失败、耗时 0
        when(scenarios.current()).thenReturn(MockScenario.empty());
        when(assetCheck.stage()).thenReturn(Stage.ASSET_CHECK);
        when(generate.stage()).thenReturn(Stage.GENERATE);
        when(finalize.stage()).thenReturn(Stage.FINALIZE);
        when(stateMachine.markProcessing(42L)).thenReturn(true);
        return new TaskProcessor(stateMachine, logMapper, scenarios, List.of(assetCheck, generate, finalize), mapper);
    }

    @Test @DisplayName("P1: 正常任务按 ASSET_CHECK → GENERATE → FINALIZE 顺序执行并各自落日志")
    void processesStagesInOrder() {
        var processor = newProcessor(1);
        processor.process(42L);

        var order = inOrder(assetCheck, generate, finalize, logMapper, stateMachine);
        order.verify(logMapper).insert(42L, Stage.ASSET_CHECK, "STARTED", any(), eq(0L));
        order.verify(assetCheck).execute(any());
        order.verify(logMapper).insert(42L, Stage.ASSET_CHECK, "SUCCEEDED", any(), anyLong());
        order.verify(logMapper).insert(42L, Stage.GENERATE, "STARTED", any(), eq(0L));
        order.verify(generate).execute(any());
        order.verify(logMapper).insert(42L, Stage.GENERATE, "SUCCEEDED", any(), anyLong());
        order.verify(logMapper).insert(42L, Stage.FINALIZE, "STARTED", any(), eq(0L));
        order.verify(finalize).execute(any());
        order.verify(logMapper).insert(42L, Stage.FINALIZE, "SUCCEEDED", any(), anyLong());
        order.verify(stateMachine).markSucceeded(eq(42L), startsWith("/api/files/results/42"));
        verify(stateMachine, never()).markFailed(anyLong(), any(), any(), any());
    }

    @Test @DisplayName("P2: GENERATE 阶段失败后不执行 FINALIZE，并记录失败阶段与原因")
    void stopsAfterGenerateFailure() {
        var processor = newProcessor(1);
        when(scenarios.current()).thenReturn(
            new MockScenario(null, Stage.GENERATE, "模拟生成失败（mock）", null, null));
        // StageHandler.execute 在 TaskProcessor 中不会对 GENERATE 被调用：失败注入先于 handler
        processor.process(42L);

        verify(assetCheck, times(1)).execute(any());
        verify(generate, never()).execute(any());
        verify(finalize, never()).execute(any());
        verify(logMapper, never()).insert(42L, Stage.FINALIZE, any(), any(), anyLong());
        verify(logMapper).insert(42L, Stage.GENERATE, "STARTED", any(), eq(0L));
        verify(logMapper).insert(eq(42L), eq(Stage.GENERATE), eq("FAILED"), eq("模拟生成失败（mock）"), anyLong());
        verify(stateMachine).markFailed(42L, Stage.GENERATE, "MOCK_INJECTED", "模拟生成失败（mock）");
        verify(stateMachine, never()).markSucceeded(anyLong(), any());
    }

    @Test @DisplayName("P2: 处理器抛出未预期异常 → 兜底标记 FAILED(INTERNAL_ERROR)，不向上抛出")
    void handlerExceptionIsCaughtAndMarkedFailed() {
        doThrow(new StageFailedException("GENERATION_ERROR", "图片处理异常"))
            .when(generate).execute(any());
        var processor = newProcessor(1);
        assertDoesNotThrow(() -> processor.process(42L));
        verify(stateMachine).markFailed(42L, Stage.GENERATE, "GENERATION_ERROR", "图片处理异常");
        verify(finalize, never()).execute(any());
    }

    @Test @DisplayName("ASSET_CHECK 失败：GENERATE/FINALIZE 均不执行")
    void stopsAfterAssetCheckFailure() { ... }

    @Test @DisplayName("FINALIZE 失败：记录 failed_stage=FINALIZE，永不 markSucceeded")
    void finalizeFailure() { ... }

    @Test @DisplayName("任务已被取消/终态：markProcessing 返回 false 时不执行任何阶段（幂等）")
    void skipsWhenAlreadyFinal() {
        when(stateMachine.markProcessing(99L)).thenReturn(false);
        newProcessor(1).process(99L);
        verifyNoInteractions(assetCheck, generate, finalize);
    }

    @Test @DisplayName("失败消息为空时使用默认文案「模拟生成失败（mock）」")
    void defaultFailureMessage() { ... }
}
```

#### B. `MockScenarioRegistryTest`
| 用例 | 断言 |
| --- | --- |
| `update` 局部合并 | 设 `durations={GENERATE:5000}` 后再设 `failStage=GENERATE`，前者保留 |
| `durations` 局部合并 | 只改 `FINALIZE` 时 `ASSET_CHECK/GENERATE` 保持之前值 |
| 显式 `null` 清除 | `failStage=null` 后场景 `failStage` 为 null |
| 耗时生效值 | 未覆盖的阶段返回 `DefaultSimulationProperties` 值；覆盖后返回覆盖值 |
| 范围校验 | 负数/超 120000 抛 `IllegalArgumentException` → Controller 400 |
| `reset` | 全部清空回默认 |
| 暂停释放 | `awaitRelease` 阻塞直到 `reset`/`update(pauseAt=null)`；超时 `pause-max-seconds` 自动释放（用 `maxPauseSeconds=1` 测试） |
| 并发可见性 | 写后另一线程读 `current()` 能看到新值（volatile/AtomicReference） |

#### C. `TaskStateMachineSqlTest`（Testcontainers 轻集成）
直接调用 Mapper 方法验证条件更新：
| 用例 | SQL 前置 | 断言 |
| --- | --- | --- |
| `markSucceeded` 对 `PROCESSING` 生效 | 任务 PROCESSING | 返回 1；行状态 SUCCEEDED/current_stage=DONE/progress=100/finished_at 非空 |
| `markSucceeded` 对已 `FAILED` 无效 | 任务 FAILED | 返回 0；行保持 FAILED |
| `markFailed` 对终态 `SUCCEEDED` 无效 | 任务 SUCCEEDED | 返回 0；行保持 SUCCEEDED（**终态不可逆转**） |
| `markProcessing` 仅对 PENDING 生效 | 任务 PENDING | 返回 1；`started_at` 被设置 |
| `advanceStage` 需匹配 from | PROCESSING+GENERATE，from=ASSET_CHECK | 返回 0，current_stage 不变 |
| `markInterruptedOnStartup` | 2 PENDING + 1 PROCESSING + 1 SUCCEEDED + 1 FAILED | 仅前 3 条变 FAILED(STAGE_INTERRUPTED)，`failed_stage` 为各自当前阶段；SUCCEEDED/FAILED 不变 |

#### D. 其他纯单元测试
| 测试类 | 用例 |
| --- | --- |
| `UploadValidatorTest` | JPEG 魔数通过；PNG 魔数通过；文本改扩展名 `.jpg` 被拒（魔数不匹配，`UNSUPPORTED_MEDIA_TYPE`）；大小 == 限制 通过；限制+1 拒绝（`FILE_TOO_LARGE`）；模板 MIME 列表不含 → 拒绝；空文件拒绝；WebP 在允许列表内通过、不在则拒 |
| `AuthServiceTest` | 注册用户名已存在 → `USERNAME_TAKEN`；密码 < 8 → 校验错误；登录失败 → `INVALID_CREDENTIALS`；登录成功返回 token 且 BCrypt 校验通过；用户名大小写敏感（约定） |
| `JwtTokenProviderTest` | 生成/解析；过期 token 解析失败；签名篡改失败；subject=userId 正确 |
| `LoginAttemptServiceTest` | 5 次失败后第 6 次 `RATE_LIMITED`；成功登录后清零；窗口过期后重置（可控时钟） |
| `SimulationPropertiesTest` | 默认耗时读取；环境变量覆盖 |
| `TaskMerge`—后端不涉及；`ResultComposerTest`（ImageIO） | 给定 800×600 JPEG → 输出 1200×800 PNG 且可读；输入损坏字节 → 降级占位图仍成功；标题超长截断不抛异常 |
| `TemplateServiceTest` | `category` 空/`全部` 返回全部；分类精确匹配；未知分类返回空列表但 `categories` 仍全量 |
| `TaskServiceValidationTest`（Mock Mapper） | 数量不足/过多；slotIndex 重复/缺失；asset 非本人；asset 模板不匹配；asset 已用于未完成任务（422）；超出 max-active-per-user（429）；promptText>200（400） |

### 2.2 控制器切片测试（`@WebMvcTest` + MockMvc）
| 类 | 用例 |
| --- | --- |
| `AuthControllerTest` | 登录 200 返回 user+token 并设置 `Set-Cookie: ms_token`（HttpOnly/SameSite=Lax）；me 未登录 200 `{authenticated:false}`；注册 201；非法用户名 400 错误体 `{code:"VALIDATION_FAILED", traceId}` |
| `TemplateControllerTest` | 列表 200 结构含 categories/items；未知 id 404 `TEMPLATE_NOT_FOUND` |
| `UploadControllerTest` | 无 Cookie 401；mock 服务返回 201；`MaxUploadSizeExceededException` → 413 `FILE_TOO_LARGE`；缺字段 400 |
| `TaskControllerTest` | 提交 202 且响应体含 taskId；校验失败 400；查询 404 错误体；列表分页字段完整 |
| `MockScenarioControllerTest` | `app.mock.enabled=false` 时 GET/PUT/DELETE 均 404；token 错误 403；非法 `failStage` 400；正常 PUT 回显生效场景（含默认耗时合并） |
| `GlobalExceptionHandlerTest` | 未知异常不泄露堆栈；响应含 `traceId` 且头 `X-Trace-Id` 存在 |

### 2.3 集成测试（Testcontainers MySQL + `@SpringBootTest(webEnvironment=RANDOM_PORT)` + MockMvc 或 TestRestTemplate）

**基础设施**
```java
@SpringBootTest(webEnvironment = RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@Tag("it")
class TaskFlowIT {
    @Container @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4")
        .withDatabaseName("material_studio").withUsername("test").withPassword("test");

    @BeforeEach void resetScenario() { mockScenarioClient.reset(); }   // 每例重置模拟场景
    // 辅助：registerAndLogin() → token；uploadPng(token, templateId, slot) → assetId；submit(token, ...) → taskId
}
```
> 说明：`@ServiceConnection` 需 Spring Boot 3.1+ 与 `spring-boot-testcontainers` 依赖。若评估环境无 Docker，`@Tag("it")` 的类在 `mvn test` 下默认不跑（`surefire` 配置 `excludedGroups=it`），`mvn verify` 在 CI（ubuntu-latest 有 Docker）运行。**README 写明**。

**核心用例（后端集成）**

| ID | 用例 | 步骤与断言 | 对应 |
| --- | --- | --- | --- |
| BE-IT-01 | 受理立即返回 | 配置 `GENERATE=2000ms`；`POST /api/tasks` 计时 < 800ms（含首查/建连预热）；响应 202 含 taskId；立即查 DB：status ∈ {PENDING, PROCESSING}（还未到 GENERATE 完成） | R-04、P4 |
| BE-IT-02 | 完整成功流程 | 设置耗时 20/40/20；提交；轮询（测试内最多 3s，每 25ms）直到 `SUCCEEDED`；断言 `current_stage=DONE`、`progress=100`、`result_url=/api/files/results/{id}`；`stages` 日志顺序为 `CREATED, ASSET_CHECK STARTED/SUCCEEDED, GENERATE STARTED/SUCCEEDED, FINALIZE STARTED/SUCCEEDED`；各阶段 `duration_ms ≥ 设定耗时`（±裕量）；`GET /api/files/results/{id}` 返回 200 `image/png` 且字节以 PNG 魔数开头 | R-04、R-05、P1 |
| BE-IT-03 | 阶段失败中断（ASSET_CHECK） | `PUT failStage=ASSET_CHECK`，提交，轮询至 `FAILED`；断言 `failed_stage=ASSET_CHECK`、`current_stage=ASSET_CHECK`、`failure.code=MOCK_INJECTED`、`failure.message` 为默认或自定义；日志中**无** `GENERATE`/`FINALIZE` 任何事件；等待 500ms 后再查状态仍 FAILED 且无新日志 | R-05、R-06、P2 |
| BE-IT-04 | 阶段失败中断（GENERATE） | 同上，`failStage=GENERATE`；断言 `ASSET_CHECK SUCCEEDED`、`GENERATE STOPPED(FAILED)`、无 `FINALIZE`；`result_url` 为空 | R-06、P2 |
| BE-IT-05 | 阶段失败中断（FINALIZE） | 同上，`failStage=FINALIZE`；前两阶段成功、FINALIZE 失败；无 SUCCEEDED 终态 | R-06、P2 |
| BE-IT-06 | 失败注入可重复 | 注入 `GENERATE` 后连续提交 2 个任务均失败于 GENERATE；`DELETE` 场景后再提交 → 成功 | R-06 |
| BE-IT-07 | 失败消息自定义 | `failStage=GENERATE, failMessage="显卡驱动异常（模拟）"` → `failure.message` 精确等于该文案 | R-06 |
| BE-IT-08 | 查询只读/不推进 | 设置 `GENERATE=800ms`；提交后立即连续查询 20 次（< 100ms 内）→ 状态/阶段不因查询而前进，且 `stage_log` 行数不变；仅在后台线程时间到后推进 | R-05、P3 |
| BE-IT-09 | 终态不可逆 | 任务 `SUCCEEDED` 后反复查询 5 次并调用 `markFailed`（Service 层直接）→ 仍 SUCCEEDED，`result_url` 不变；种子失败任务反复查询仍 FAILED 且 `failure` 一致 | R-05、P3 |
| BE-IT-10 | 多任务独立与排队 | 池大小 1，耗时 20/40/20；连续提交 3 个（不同模板）；最终 3 个均 SUCCEEDED，各自 `task_asset`/`result_url` 不串；`started_at` 证明第 2 个在第 1 个 `finished_at` 之后（顺序执行）；池大小 2 时至少 2 个 `started_at` 相同/重叠→并行 | R-04、R-08 |
| BE-IT-11 | 暂停屏障 | `pauseAt=GENERATE, BEFORE` 提交；轮询至 `PROCESSING/GENERATE` 且 `GENERATE STARTED` 已写、无 `SUCCEEDED`；保持 800ms 状态不变；`DELETE` 场景后短时间内变为 SUCCEEDED | R-05、R-06 |
| BE-IT-12 | 越权访问 | 用户 A 提交任务；用户 B `GET /api/tasks/{A的id}` → 404 `TASK_NOT_FOUND`；B 的列表不含 A 任务；B 访问 A 的结果文件 404；B 的 `POST /api/tasks` 使用 A 的 assetId → 404/422（文档选 404 `ASSET_NOT_FOUND`） | R-10、P9 |
| BE-IT-13 | 未登录保护 | 无 Cookie 访问 `/api/tasks`、`/api/uploads`、`POST /api/tasks` → 401 `UNAUTHENTICATED`；`/api/templates`、`/api/auth/me` 可匿名 | R-10 |
| BE-IT-14 | 上传类型/大小校验 | 上传 `.txt` 伪装 `image/jpeg` → 415；上传超 5MB 的 PNG（模板 limit）→ 413；上传缺 `slotIndex` → 400；合法 PNG → 201 且文件存在 storage 目录；`DELETE /api/uploads/{id}` → 204，物理文件被删 | R-03 |
| BE-IT-15 | 提交数量不符 | 模板需 2 张，仅传 1 张 → 400 `VALIDATION_FAILED`（message 含「需要 2 张」）；传 3 张 → 400；slotIndex 重复 → 400 | R-03、R-04 |
| BE-IT-16 | 素材归属/模板校验 | 用另一模板上传的 asset 提交 → 409 `ASSET_TEMPLATE_MISMATCH`；用已删除 asset → 422/404 | R-03 |
| BE-IT-17 | 同一素材不能并发复用 | 提交任务 T1 使用 asset X 且未完成；再提交使用 X 的任务 → 422 `TASK_NOT_SUBMITTABLE`；T1 结束后可再用 X（仍为 ACTIVE） | 扩展校验（文档说明） |
| BE-IT-18 | 阶段处理器真实行为（ASSET_CHECK 失败路径） | 手工删除某 asset 物理文件后提交（或直接调 Processor）→ 任务失败于 `ASSET_CHECK`，`failure_code=ASSET_UNREADABLE` | R-05、P2 |
| BE-IT-19 | 真实生成结果内容 | 用一张 800×600 红色 PNG 提交「宠物头像」模板（1 张）→ 成功后结果 PNG 尺寸 1200×800（或模板尺寸）且非纯黑（可读像素） | R-05 |
| BE-IT-20 | 历史分页 | 为用户创建 5 任务（混合状态），`GET /api/tasks?page=0&size=2` → 2 条按 createdAt DESC、`total=5、hasNext=true`；`page=2&size=2` → 1 条、`hasNext=false`；`status=FAILED` 过滤正确；列表项不含 `stages` 字段 | R-09 |
| BE-IT-21 | 种子数据可登录 & 历史存在 | `POST /api/auth/login demo/demo123456` → 200；`GET /api/tasks` 含 4 条种子任务（3 成功 1 失败），失败条目 failure 完整；成功条目结果 URL 可访问 | R-09、R-10 |
| BE-IT-22 | 启动恢复 | 直接用 JDBC 插入 PENDING、PROCESSING 任务 → 调 `TaskRecoveryRunner.run()` → 两者 FAILED、`failure_code=STAGE_INTERRUPTED`、`failure.stage` 为原当前阶段；原 SUCCEEDED 不变 | R-05 边界、文档 |
| BE-IT-23 | 队列满 | `pool-size=1, queue-capacity=1`；暂停首任务 + 阻塞第二个 + 第三个被拒 → 第三个任务 `FAILED/QUEUE_OVERFLOW`（或按设计策略），无未处理异常、后续任务可正常提交（需新的容量） | 稳健性 |
| BE-IT-24 | BFF 不可达（前端侧单测，非后端） | — | 见前端 |

**集成测试编写注意**
- 线程池异步：使用轮询辅助 `awaitUntil(() -> client.getTask(id).status() == SUCCEEDED, 5_000)`（Awaitility 或自写，间隔 25ms），不用 `Thread.sleep(固定值)` 做主断言。
- 测试间隔离：`@DirtiesContext` 太慢 → 用 `@Sql(scripts="/sql/clean-test-data.sql")` 在每个用例前清理 `task_stage_log/task_asset/task/asset/app_user WHERE username LIKE 't_%'`（保留种子）；模拟场景 `@BeforeEach` 重置；storage root 用每类独立临时目录。
- MockMvc/TestRestTemplate 带 Cookie：`MockMvc.perform(post("/api/auth/login")...).andReturn().getResponse().getCookie("ms_token")` → 后续请求 `.cookie(cookie)`。或获取 body `token` 用 `Authorization: Bearer`。
- 计时断言留裕量（CI 机器慢）：`elapsed < 800ms`（受理），`< 3000ms`（等待上限）。

### 2.4 测试数据工厂（`TestFixtures`）
```java
public final class TestFixtures {
    static byte[] png(int w, int h);           // 生成合法 PNG 字节（BufferedImage + ImageIO）
    static byte[] jpeg(int w, int h);
    static byte[] textBytes();                  // 伪装测试
    static String registerAndLogin(TestRestTemplate rt, String prefix);  // 返回 token
    static long upload(TestRestTemplate rt, String token, String templateId, int slot, byte[] bytes, String filename);
    static long submit(TestRestTemplate rt, String token, String templateId, long... assetIds);
    static void awaitStatus(TestRestTemplate rt, String token, long taskId, String expected, Duration timeout);
}
```

---

## 3. 前端测试设计

### 3.1 纯函数/Store 单元测试（Vitest）

#### A. `lib/taskMerge.test.ts`（P5 / P6 / P8）
| ID | 用例 | 输入 | 期望 |
| --- | --- | --- | --- |
| FE-U-01 | 首次插入 | existing=undefined，incoming=PROCESSING/GENERATE | 返回 incoming |
| FE-U-02 | 非终态→非终态更新 | existing PROCESSING/ASSET_CHECK/10，incoming PROCESSING/GENERATE/35 | 取 incoming；progress=35 |
| FE-U-03 | 进度不回退 | existing PROCESSING/GENERATE/35，incoming PROCESSING/ASSET_CHECK/10（乱序旧响应） | 保留 incoming 阶段？——**约定**：非终态以服务端为准，但 `progress = max(existing, incoming)`；断言 progress=35 |
| FE-U-04 | 终态拒绝非终态（乱序） | existing SUCCEEDED，incoming PROCESSING/FINALIZE | 返回 existing（仍 SUCCEEDED、resultUrl 保留） |
| FE-U-05 | 终态拒绝失败 | existing SUCCEEDED，incoming FAILED | 返回 existing |
| FE-U-06 | 失败终态拒绝处理中 | existing FAILED，incoming PROCESSING | 返回 existing；failure 保留 |
| FE-U-07 | 终态后再次同终态 | existing SUCCEEDED，incoming SUCCEEDED 不同 resultUrl | 返回 existing（终态不可逆），`queryError: null` |
| FE-U-08 | 成功快照清除查询异常 | existing {PROCESSING, queryError:{...}}，incoming {PROCESSING, GENERATE} | 结果 `queryError` 为 null |
| FE-U-09 | 查询异常不改状态 | existing {PROCESSING, GENERATE} → store.setQueryError(42,"x") | `byId[42].status` 仍 PROCESSING、`failure` 仍 null；`queryError.message === "x"` |
| FE-U-10 | queryError 不被 merge 覆盖丢失 | existing queryError 存在，incoming PROCESSING 正常 | 正常快照到达 → queryError 清空（即恢复） |
| FE-U-11 | 列表快照合并 | store 有本地终态 SUCCEEDED（刚完成）与 PENDING；applySnapshot 返回服务端较旧 PROCESSING 快照 | 保留本地终态；PENDING 以服务端为准；order 按 createdAt desc |
| FE-U-12 | pendingIds | 3 任务：PENDING、PROCESSING、SUCCEEDED | `pendingIds() = [前两个]`（按 order） |
| FE-U-13 | reset | 有数据 → reset() | byId={}、order=[]、queryError={}、loaded=false |

#### B. `lib/uploadValidation.test.ts`
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-U-14 | 类型允许 | image/png 通过 |
| FE-U-15 | 类型不允许 | image/gif 或 application/pdf → `{message:"仅支持 JPG / PNG 图片"}`（由模板 acceptedMimeTypes 动态生成） |
| FE-U-16 | file.type 为空回退扩展名 | `{name:"a.JPG", type:""}` 通过 |
| FE-U-17 | 大小边界 | == limit 通过；limit+1 → `{message:"文件超过 5MB 限制"}`（格式化） |
| FE-U-18 | 校验顺序 | 同时类型错+超大 → 返回类型错误（或约定的优先级） |

#### C. `stores/taskStore.test.ts`
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-U-19 | addOptimistic | 新任务插入 byId + order 头部/尾部（按 createdAt），状态 PENDING/QUEUED |
| FE-U-20 | 多任务独立更新 | 任务 1 更新 GENERATE，任务 2 保持 ASSET_CHECK；任务 1 失败不影响任务 2 的 status/queryError |
| FE-U-21 | 一个任务 queryError 不串扰 | setQueryError(1) → byId[1].queryError 有值，byId[2].queryError 为 undefined |
| FE-U-22 | 移除/404 处理 | markNotFound(1) → 移出 tracking/pendingIds；可标记 unavailable（或保留 card 显示记录不可用） |
| FE-U-23 | 顺序稳定 | 多次 upsert 不改变 order |

### 3.2 Hook 测试：`useTaskTracker`（P5 / P6 / P7）
测试渲染一个调用 `useTaskTracker()` 的轻量组件，`vi.useFakeTimers()`，mock `api.getTask`；用 `renderHook`（`@testing-library/react`）。

| ID | 用例 | 步骤 | 断言 |
| --- | --- | --- | --- |
| FE-H-01 | 无任务不轮询 | store 为空，render | 推进 10s，`getTask` 调用 0 次；无未清理 timer |
| FE-H-02 | 未完成任务轮询并推进 | store 有 1 个 PENDING；mock 第 1 次 PROCESSING/ASSET_CHECK，第 2 次 PROCESSING/GENERATE，第 3 次 SUCCEEDED | 等待每次间隔（1500ms）；store 依次更新；第 3 次后推进 10s 不再调用 `getTask`；调用次数=3 |
| FE-H-03 | 完成后停止 | 同上，终态后 `advanceTimersByTime(15000)` | 无新增调用；`pendingIds()=[]` |
| FE-H-04 | 多任务并发查询独立 | 2 个未完成；任务 1 第 1 次成功，任务 2 第 1 次 503、第 2 次成功 | 任务 1 状态 SUCCEEDED；任务 2 仍 PROCESSING 且 `queryError` 存在；任务 1 不再被查询（第 2 轮只查任务 2）；任务 2 恢复后 `queryError` 清空并最终 SUCCEEDED |
| FE-H-05 | 查询异常不标失败 | 1 个 PROCESSING→ mock 一次 reject(ApiError 503) | `byId[id].status === "PROCESSING"`；`failure` null；`queryError.message` 含「暂时无法更新」；无 `FAILED` 写入 |
| FE-H-06 | 退避与恢复 | 连续 3 次 503：验证请求间隔为 1500 → 3000 → 5000 上限；第 4 次成功 → 回到 1500ms 间隔 | 用 `vi.getTimerCount()`/调用时间戳断言 |
| FE-H-07 | 404 处理 | mock reject(ApiError 404) | 任务被标记不可用并移出 `pendingIds`；不再轮询；不标 `FAILED` |
| FE-H-08 | 新任务动态加入 | 轮询进行中 addOptimistic(2) | 下一轮 `getTask` 包含任务 2；两者都完成才停止 |
| FE-H-09 | 卸载清理 | 挂载→推进 1 次→`unmount()`→推进 10s | `getTask` 不再新增调用；`AbortController.abort` 被调用（signal.aborted === true）；timer 清除 |
| FE-H-10 | 切换用户 | epoch=1 发起请求（pending promise）；`authStore.logout()`（epoch=2，store reset）→ 旧 promise 以迟到数据 resolve | store 保持空（旧响应被丢弃）；不再对旧任务轮询 |
| FE-H-11 | 慢响应乱序 | 第 1 次请求（延迟 3000ms）返回 PROCESSING；期间第 2 次请求（立即）返回 SUCCEEDED | 迟到的 PROCESSING 被 `mergeTask` 拒绝，store 保持 SUCCEEDED |
| FE-H-12 | 手动重试 | `requestRefresh(id)` | 立即触发一次 `getTask`（不等 1500ms），退避清零 |
| FE-H-13 | 同 tick 不重入 | 上次 tick 的 promise 未 resolve 时推进 1500ms | 不发起第二次并发查询（`inFlight` 保护） |
| FE-H-14 | 一个任务抛非 ApiError 异常 | 任务 1 reject(new TypeError("Failed to fetch"))，任务 2 正常 | 任务 1 写 queryError，任务 2 正常更新（`Promise.allSettled` 隔离） |

**实现示例（片段）**
```ts
vi.useFakeTimers();
const getTask = vi.mocked(api.getTask);
const { unmount } = renderHook(() => useTaskTracker(), { wrapper: Providers });
// 初始 pendingKey=[1] → tick 立即执行
await act(async () => { await vi.advanceTimersByTimeAsync(0); });
expect(getTask).toHaveBeenCalledTimes(1);
await act(async () => { await vi.advanceTimersByTimeAsync(1500); });
expect(getTask).toHaveBeenCalledTimes(2);
unmount();
await act(async () => { await vi.advanceTimersByTimeAsync(10000); });
expect(getTask).toHaveBeenCalledTimes(2);
```
> 注意：`advanceTimersByTimeAsync` 可冲刷 promise 微任务；`fetch` 若用真实 `setTimeout` 需一并 fake。

### 3.3 `useUploads` 测试（P10）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-H-15 | 初始槽位数量 | `slots.length === template.requiredImageCount`，全 idle |
| FE-H-16 | 校验失败不入上传 | 选 `.gif` → 槽位 error（validation），api.upload 未被调用 |
| FE-H-17 | 上传中状态 | select 文件 → `uploading`（`aria-busy` 可由组件测）；resolve 后 `uploaded` + assetId |
| FE-H-18 | 上传失败可重试 | mock reject(ApiError 415) → error 显示 message；调用 `retry(0)` → 再次 upload 成功 |
| FE-H-19 | 替换 | 槽位已 uploaded(asset 5)；再选文件 → 新上传成功(asset 6) → 槽位 assetId=6；`deleteUpload(5)` 被调用 |
| FE-H-20 | 替换失败保留旧值 | 新上传失败 → 槽位仍指向 asset 5（或按设计 error 且保留旧 asset？——约定：失败回滚到旧 uploaded，error 提示 toast），`deleteUpload(5)` 未被调用 |
| FE-H-21 | 移除上传中的槽位 | 上传中 → remove → abort 调用；状态 idle；revokeObjectURL 调用 |
| FE-H-22 | 移除已上传 | remove → `deleteUpload(assetId)`；409 时保持 uploaded 并提示 |
| FE-H-23 | canSubmit 派生 | 1/2 上传：false；2/2 且无 uploading：true；submitting 中：false |
| FE-H-24 | 提交成功 | mock POST /tasks 202 {taskId: 42} → `taskStore.addOptimistic(42)` 被调用；slots 重置为 idle；`submitting` 回到 false；不抛出 |
| FE-H-25 | 提交失败保留输入 | mock 422 → 槽位/文案保留；显示服务端 message；`submitting=false` 可再次提交 |
| FE-H-26 | 卸载清理 | 上传中卸载 → abort 所有 controller、revoke 所有 URL |

### 3.4 组件测试（RTL）

#### `TaskCard.test.tsx`（R-07 / R-11）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-C-01 | PENDING 渲染 | 文案「等待处理」，无进度阶段，无结果图 |
| FE-C-02 | PROCESSING 渲染阶段 | 显示「处理中 · 模拟生成」，阶段列表三项，当前项 `aria-current="step"`，`aria-live=polite` 区域文本 |
| FE-C-03 | SUCCEEDED 渲染结果 | `<img alt="...结果"/>` 存在，src 为 resultUrl；无失败文案 |
| FE-C-04 | FAILED 渲染失败 | 显示「制作失败」，阶段中文名（模拟生成）+ 原因文本；`role="alert"` 或可读文本 |
| FE-C-05 | 查询异常保留信息 | 传入 `queryError` 且 status=PROCESSING → 显示「状态暂时无法更新」+ 原阶段信息仍可见 + 「重试」按钮；不显示「制作失败」 |
| FE-C-06 | 失败+查询异常并存 | status=FAILED 且 queryError → 同时显示失败原因与查询异常提示（前者为主） |
| FE-C-07 | 重试按钮回调 | 点击「重试」→ `onRetry(id)` 调用一次 |
| FE-C-08 | 可访问性 | 刷新图标按钮有 `aria-label="刷新任务状态"`；`<article>` 有可访问名称（模板标题） |

#### `ImageSlot.test.tsx`（R-03 / R-11）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-C-09 | idle 可键盘聚焦 | `getByLabelText(/第 1 张图片/)` 的 file input 可聚焦；Tab 可达（`userEvent.tab()` 后 `toHaveFocus`） |
| FE-C-10 | 选择文件触发 onSelect | `userEvent.upload(input, file)` → 回调收到 file |
| FE-C-11 | uploading 指示 | `aria-busy=true`、文本「上传中…」、替换/移除按钮禁用或仍可移除（约定：可移除） |
| FE-C-12 | uploaded 预览 | `img` 有 alt；替换按钮 `aria-label="替换第 1 张图片"`、移除按钮 `aria-label="移除第 1 张图片"` |
| FE-C-13 | error 提示 | `role="alert"` 文本包含 message；有「重试」按钮 |

#### `TemplateListPage.test.tsx`（R-02 / R-11）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-C-14 | 加载骨架 | 初始 loading → 骨架（`data-testid="template-skeleton"`），无错误文本 |
| FE-C-15 | 渲染卡片 | mock 列表 3 条 → 3 个 `<a>`，标题/分类/「需 2 张图」可见 |
| FE-C-16 | 分类切换请求参数 | 点击「节日贺卡」tab → `api.listTemplates` 以 `category="节日贺卡"` 调用；仅渲染节日贺卡项 |
| FE-C-17 | 空状态 | items=[] → 「该分类暂无模板」 |
| FE-C-18 | 请求失败重试 | 首次 reject → 错误态 + 重试按钮；点击重试后成功 → 渲染列表 |
| FE-C-19 | 卡片链接 | 卡片 href=`/templates/demo-postcard` |

#### `TemplateDetailPage.test.tsx`（R-03 / R-07 / R-08）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-C-20 | 渲染要求 | 标题、描述、需要 2 张、支持 JPG/PNG、最大 5MB 可见；2 个上传位 |
| FE-C-21 | 未传齐禁用提交 | 2 个槽位 idle → 提交按钮 disabled；`aria-describedby` 原因文本「还需上传 2 张图片」 |
| FE-C-22 | 上传中禁用提交 | 1 张 uploaded、1 张 uploading → disabled，原因「图片上传中…」 |
| FE-C-23 | 提交中防重复 | 点击提交后 mock 未 resolve：按钮 disabled 显示「提交中…」；再次点击不产生第二次 `api.createTask` 调用 |
| FE-C-24 | 受理成功后按钮恢复 | resolve 202 → `addOptimistic` 被调用、右侧 rail 出现新 TaskCard（等待处理）；按钮恢复为「开始制作」（新表单），不保持「提交中」 |
| FE-C-25 | 模板 404 | `api.getTemplate` reject(ApiError(404)) → 显示「模板不存在或已下架」+ 返回列表链接 |
| FE-C-26 | 模板加载失败 | 500 → 错误态 + 重试；重试成功后渲染 |
| FE-C-27 | 右侧记录独立更新 | 2 个任务，更新任务 1 → 只有卡片 1 内容变化（通过 store 隔离保证） |

#### `TaskStore/历史页` 组件测试（R-09）
| ID | 用例 | 期望 |
| --- | --- | --- |
| FE-C-28 | 初始化拉取并合并 | mount 后 `api.listTasks` 调用；store 有数据；未完成任务进入 pendingIds（轮询启动由 Hook 测试覆盖） |
| FE-C-29 | 刷新恢复（store 重建场景） | 新 store + 列表返回 PROCESSING → 渲染处理中卡片；Hook 随后查询到 SUCCEEDED → 结果展示 |
| FE-C-30 | 列表加载失败 | `listTasks` reject → 错误态 + 重试按钮 |
| FE-C-31 | 空历史 | items=[] → 空态文案与前往模板链接 |
| FE-C-32 | 登录页一键演示登录 | 点击「使用演示账号一键登录」→ 以 demo/demo123456 调用 login；成功后跳转（mock router） |
| FE-C-33 | BFF 503 错误展示 | `createTask` reject(ApiError(503,"UPSTREAM_UNAVAILABLE","服务暂时不可用")) → 提示文案可读，槽位保留 |

---

## 4. 模拟与夹具策略（测试专用）

| 需求 | 测试手段 |
| --- | --- |
| 模拟耗时 | 集成测试用 `application-test.yml` 的 20/40/20ms；需要观察中间态时用 `MockScenarioRegistry` 覆盖单阶段为 300~800ms 并轮询断言 |
| 模拟失败注入 | `PUT /api/_mock/scenario`（真实 HTTP）；或用 `@Autowired MockScenarioRegistry` 直接设（更快）；`@BeforeEach/@AfterEach` 重置 |
| 暂停屏障 | `pauseAt` + `DELETE` 释放；Hook/单元测试用 `maxPauseSeconds=1` 避免长时间等待 |
| 时间相关断言 | 后端用 `duration_ms ≥ 设定值 - 20ms` 与轮询 `awaitUntil`（而非精确 sleep）；前端用 Vitest fake timers；后端不引入 `Clock` 抽象也可，限流器用可注入 `Clock` |
| 上传素材 | `TestFixtures.png(200,150)` 真实生成（ImageIO），不依赖外部文件 |
| 前端 API | `vi.mock("@/lib/api")` 或 MSW（`msw/node` + `setupServer`）以真实 HTTP 语义拦截；每个用例 `server.resetHandlers()` |
| Next 路由 | `vi.mock("next/navigation", () => ({ useRouter: () => ({ push: vi.fn(), replace: vi.fn() }), useSearchParams: () => new URLSearchParams(), usePathname: () => "/" }))` |
| Zustand 隔离 | 测试 `beforeEach` 调用 `useTaskStore.getState().reset()`、`useAuthStore.setState(initial)` |
| Toast/通知 | 若使用轻量 toast 组件（自研，`aria-live`），测试查询 `role="status"` 文本；避免引入 sonner 等增加 mock 面 |

---

## 5. CI 与测试执行

### 5.1 命令
```bash
# 后端：单测 + 切片（不含 Docker 也能跑）
cd backend && ./mvnw -B test
# 后端：全部（含 Testcontainers 集成测试；需 Docker）
cd backend && ./mvnw -B verify
# 只跑集成测试
cd backend && ./mvnw -B verify -Dit.test=TaskFlowIT   # 或 -Dtest='*IT'
# 只跑某个测试
cd backend && ./mvnw -B test -Dtest=TaskProcessorTest
# 前端
cd frontend && npm ci && npm run lint && npm run typecheck && npm run test -- --run && npm run build
# 前端只跑某文件
npx vitest run src/lib/taskMerge.test.ts
```

### 5.2 Maven Surefire/Failsafe 配置要点
```xml
<plugin>
  <artifactId>maven-surefire-plugin</artifactId>
  <configuration>
    <excludedGroups>it</excludedGroups>   <!-- mvn test 默认不跑 @Tag("it") -->
  </configuration>
</plugin>
<plugin>
  <artifactId>maven-failsafe-plugin</artifactId>
  <configuration>
    <groups>it</groups>
    <includes><include>**/*IT.java</include></includes>
  </configuration>
  <executions><execution><goals><goal>integration-test</goal><goal>verify</goal></goals></execution></executions>
</plugin>
```
> `mvn verify` 触发 failsafe 跑 `*IT.java`（`@Tag("it")`）；`mvn test` 仅 surefire 跑 `*Test.java`。CI 中 `ubuntu-latest` 自带 Docker，集成测试可运行；若运行失败（网络拉镜像慢），可设 `-DskipITs` 回退，但 CI 默认不跳过并在 README 说明。

### 5.3 GitHub Actions（最终版，见技术文档 §9）
- Job `backend`：`mvn -B verify`（あれば Testcontainers 拉 `mysql:8.4`）。
- Job `frontend`：`npm ci` → `lint` → `typecheck` → `test -- --run` → `build`。
- 可选 Job `docker`：`docker compose build`（验证镜像可构建；不启动）。建议加入，作为 R-14 的 CI 保障（`docker build ./backend ./frontend`）。
- 缓存：`actions/setup-java` 的 `cache: maven`、`actions/setup-node` 的 `cache: npm`。

### 5.4 失败排查手册
| 症状 | 可能原因 | 处理 |
| --- | --- | --- |
| 集成测试 `Could not find a valid Docker environment` | 无 Docker/未启动 | 本机跳过 `-DskipITs`；CI 用 ubuntu-latest |
| `markProcessing` 返回 0 | 上一个测试任务未清理/任务已是终态 | `@Sql` 清理 + 检查 `@BeforeEach` |
| 阶段耗时断言偶发失败 | CI 慢/调度抖动 | 阈值留 50% 裕量；仅断言 `≥ 设定值 - 20ms` 与 `≤ 设定值 * 3 + 500` |
| 前端 Hook 测试未触发 | fake timers 下 promise 微任务未冲刷 | 用 `await vi.advanceTimersByTimeAsync(ms)` + `await act(async () => {})` |
| 轮询测试次数多 1 次 | effect 挂载即 tick（符合设计） | 计数从 mount 后第一次 tick 算起；明确文档约定 |
| `set-cookie` 测试拿不到 | MockMvc 响应头需 `getResponse().getCookie()` | 用 Cookie 对象或 `getHeader("Set-Cookie")` |
| `npm run build` 在 CI 失败但本地通过 | 环境变量差异（`NEXT_PUBLIC_*` 构建时内联）/大小写敏感 | CI 设置相同 env；不依赖本机绝对路径 |

---

## 6. 需求 → 测试追踪矩阵

| 需求/命题 | 后端单测 | 后端切片 | 后端集成 | 前端单测/Hook | 前端组件 | 手工验收 |
| --- | --- | --- | --- | --- | --- | --- |
| R-01 技术栈/职责 | — | — | BE-IT-13/21 | — | — | 检查 Network/仓库结构 |
| R-02 模板列表 | `TemplateServiceTest` | `TemplateControllerTest` | BE-IT-21 | — | FE-C-14~19 | 分类切换演示 |
| R-03 详情/上传/校验 | `UploadValidatorTest`、`TaskServiceValidationTest` | `UploadControllerTest` | BE-IT-14~16 | FE-U-14~18、FE-H-15~26 | FE-C-09~13、FE-C-20~27 | 手工上传错类型/大文件 |
| R-04 受理与异步 | `TaskProcessorTest` | `TaskControllerTest` | BE-IT-01、BE-IT-10 | FE-H-24、FE-C-23~24 | FE-C-24 | 提交后关闭页面再回看 |
| R-05 步骤/状态/查询 | `TaskProcessorTest`、`TaskStateMachineSqlTest` | — | BE-IT-02~05、08~09、11、18~19 | FE-H-02~03 | FE-C-01~04 | 观察阶段推进+日志 |
| R-06 失败与耗时控制 | `MockScenarioRegistryTest`、`TaskProcessorTest` | `MockScenarioControllerTest` | BE-IT-03~07、11、23 | — | FE-C-04 | `curl` 注入失败/耗时 |
| R-07 状态与请求异常 | — | — | — | FE-U-08~10、FE-H-04~07、14 | FE-C-05~06、33 | 模拟 503 后恢复 |
| R-08 多任务与生命周期 | — | — | BE-IT-10 | FE-U-19~23、FE-H-01~14 | FE-C-27 | 连续 3 任务、切账号 |
| R-09 刷新恢复与历史 | `TemplateServiceTest`(分页除外) | `TaskControllerTest` | BE-IT-20~21 | FE-U-11~13 | FE-C-28~31 | 刷新页面后继续跟踪 |
| R-10 身份与隔离 | `AuthServiceTest`、`JwtTokenProviderTest`、`LoginAttemptServiceTest` | `AuthControllerTest` | BE-IT-12~13、21 | FE-H-10 | FE-C-32 | 两账号互不可见 + 越权 404 |
| R-11 视觉/可访问性 | — | — | — | — | FE-C-08~10 等 | 键盘走查 + 对比度 |
| R-12 CI 与测试 | 全部后端 | — | 全部 BE-IT | 全部 FE-U/H | 全部 FE-C | CI 运行截图/链接 |
| 启动恢复（边界） | — | — | BE-IT-22 | — | — | 重启后观察中断任务为失败 |
| 队列满（稳健性） | — | — | BE-IT-23 | — | — | 可选演示 |

**统计（实际）**：后端 `mvn test` 69（单元 37 + 控制器切片 32）+ `mvn verify` 集成 24（`TaskFlowIT` 23 + `QueueOverflowIT` 1）= 93；前端 **99**（纯函数/store 33 + Hook 27 + 组件/页面 39）。核心断言集中在 P1~P10。实际用例编号见 §6 对应单元格；集成测试集中在 `support/AbstractIT` 子类（`@Tag("it")`），共享一个 MySQL 容器；本地无 Docker 时由 MockMvc 切片与 Hook 测试覆盖同批契约。

---

## 7. 手工验收测试脚本（补充自动化）

> 前置：`docker compose up --build`，`http://localhost:3000`，mock 已开启（`.env` 中 `APP_MOCK_ENABLED=true`）。

### 7.1 curl 冒烟（可保存为 `scripts/smoke-demo.sh`）
```bash
#!/usr/bin/env bash
set -euo pipefail
B="${BACKEND_URL:-http://localhost:8080}"; M="${MOCK_TOKEN:-local-mock-token}"
TOKEN=$(curl -s -X POST "$B/api/auth/login" -H 'Content-Type: application/json' \
  -d '{"username":"demo","password":"demo123456"}' | sed -E 's/.*"token":"([^"]+)".*/\1/')
AUTH=(-H "Authorization: Bearer $TOKEN")

echo "== 1. 模板列表 =="; curl -s "$B/api/templates" | head -c 300; echo
echo "== 2. 上传 2 张示例图 =="
# 使用仓库内示例图（classpath 静态资源同时可由容器 /demo/samples/* 获取）
curl -s -o /tmp/s1.jpg "$B/demo/samples/sample-beach.jpg"
curl -s -o /tmp/s2.jpg "$B/demo/samples/sample-city.jpg"
A1=$(curl -s "${AUTH[@]}" -F "file=@/tmp/s1.jpg;type=image/jpeg" -F templateId=demo-postcard -F slotIndex=0 "$B/api/uploads" | sed -E 's/.*"assetId":([0-9]+).*/\1/')
A2=$(curl -s "${AUTH[@]}" -F "file=@/tmp/s2.jpg;type=image/jpeg" -F templateId=demo-postcard -F slotIndex=1 "$B/api/uploads" | sed -E 's/.*"assetId":([0-9]+).*/\1/')
echo "assets: $A1 $A2"
echo "== 3. 提交 =="
TASK=$(curl -s "${AUTH[@]}" -H 'Content-Type: application/json' \
  -d "{\"templateId\":\"demo-postcard\",\"assets\":[{\"slotIndex\":0,\"assetId\":$A1},{\"slotIndex\":1,\"assetId\":$A2}],\"options\":{\"promptText\":\"海边的夏天\"}}" \
  "$B/api/tasks" | sed -E 's/.*"taskId":([0-9]+).*/\1/')
echo "taskId=$TASK"
echo "== 4. 轮询直到成功 =="
for i in $(seq 1 40); do
  R=$(curl -s "${AUTH[@]}" "$B/api/tasks/$TASK"); S=$(echo "$R" | sed -E 's/.*"status":"([A-Z_]+)".*/\1/')
  echo "  [$i] $S"; [ "$S" = "SUCCEEDED" ] || [ "$S" = "FAILED" ] && break; sleep 0.5
done
echo "$R" | head -c 500; echo
echo "== 5. 注入 GENERATE 失败 =="
curl -s -X PUT "$B/api/_mock/scenario" -H 'Content-Type: application/json' -H "X-Mock-Token: $M" -d '{"failStage":"GENERATE"}'; echo
curl -s -X DELETE "$B/api/_mock/scenario" -H "X-Mock-Token: $M" >/dev/null
echo "OK"
```
> 示例图文件名以 `scripts/generate-demo-assets.mjs` 实际输出为准（保持 `sample-beach.jpg`、`sample-city.jpg` 命名，写进 `V2__seed.sql` 的 `sampleImageUrl` 或模板描述）。

### 7.2 浏览器手工清单
按 `01-项目文档.md` §7.1 的 R-01~R-14 清单逐条勾选；重点额外观察：
1. DevTools Network：提交 202 后仅对未完成任务每隔约 1.5s 出现 `GET /api/tasks/{id}`；全部成功后 5s 内无任何 `/api/tasks/` 请求。
2. 注入 503：临时停 `backend` 容器（`docker compose stop backend`）观察卡片「状态暂时无法更新 · 重试」且状态未变失败；`start` 后自动恢复。
3. 退出登录再登录另一账号：Network 中旧请求被取消（`canceled`），卡片不串。
4. 刷新页面（F5）：未完成任务继续推进到成功。
5. 键盘：仅 Tab/Enter 完成「分类切换 → 进入详情 → 选择文件（Enter 打开）→ 提交」主流程；焦点环可见。

---

## 8. 测试代码组织清单（提交时对照）

```
backend/src/test/java/com/materialstudio/
├── task/
│   ├── TaskProcessorTest.java            # 单元：顺序/失败中断/幂等/兜底
│   ├── MockScenarioRegistryTest.java
│   ├── TaskStateMachineSqlTest.java      # 轻集成：条件更新/终态不可逆/启动恢复
│   ├── TaskServiceValidationTest.java
│   └── TaskFlowIT.java                   # 集成：BE-IT-01~23
├── upload/UploadValidatorTest.java
├── auth/{AuthServiceTest, JwtTokenProviderTest, LoginAttemptServiceTest}.java
├── template/TemplateServiceTest.java
├── web/{AuthControllerTest, TemplateControllerTest, UploadControllerTest,
│        TaskControllerTest, MockScenarioControllerTest, GlobalExceptionHandlerTest}.java
├── simulation/MockScenarioControllerIT.java（或并入 MockScenarioControllerTest）
├── image/ResultComposerTest.java
└── support/{TestFixtures, Await, TestAuthHelper}.java

frontend/src/
├── lib/{taskMerge.test.ts, uploadValidation.test.ts, format.test.ts}
├── stores/taskStore.test.ts
├── hooks/{useTaskTracker.test.ts, useUploads.test.ts}
├── components/{TaskCard.test.tsx, ImageSlot.test.tsx, StatusBadge.test.tsx, CategoryTabs.test.tsx}
├── pages/{TemplateListPage.test.tsx, TemplateDetailPage.test.tsx, TasksPage.test.tsx, LoginPage.test.tsx}
└── test/{setup.ts, renderWithProviders.tsx, mocks/api.ts, mocks/fixtures.ts}
```

---

## 9. 测试交付说明（写入 README 的摘要）
- 自动化测试总数（提交时填实际值）与分布；运行命令与耗时。
- CI 运行链接/截图（可选）；本地无 Docker 时 `mvn test` 跑哪些、`mvn verify` 跑哪些。
- 已知未覆盖：真实浏览器 E2E 未自动化（手工清单替代）；并发压力/性能测试不做；`fonts-noto-cjk` 字体渲染仅人工检查一次。
- 测试与实现的关系：按 TDD 先写核心用例（`TaskProcessorTest`、`taskMerge`、`useTaskTracker`），再实现模块；中途由测试发现并修正的问题记录在 README「AI 使用说明」的具体例子中。
