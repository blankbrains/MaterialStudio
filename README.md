# 素材工坊 · Material Studio

> 杭州小影 全栈开发笔试题（项目题 · 100 分）实现
> **GitHub 仓库：<https://github.com/blankbrains/MaterialStudio>（公开）**
> **验收 commit：`7271ace`（代码 / 测试 / CI 验证提交，tag `v1.0-submit` 指向该提交；其后的提交仅修改 README 提交说明，不改动代码与测试）；核心实现提交：`1815f33`；设计文档基线：`5dedc59`（tag `v0.1-docs`）；源码压缩包：`MaterialStudio-7271ace.zip`（由 `git archive 7271ace` 生成，不含依赖与构建缓存）**
> **CI 状态：`main` 分支 GitHub Actions 运行（run 51102195985，对应 commit `7271ace`，含 24 条集成测试与 99 个前端用例）三个 job 全部通过** —— backend `mvn test`(69) + `mvn verify`(含 24 条 Testcontainers 集成测试)、frontend lint/typecheck/test(99)/build、docker images build。CI 地址：<https://github.com/blankbrains/MaterialStudio/actions>

一个可独立运行的「模板化素材制作」网站：浏览模板 → 上传图片素材 → 提交制作任务 → 后台异步三段处理（素材检查 → 模拟生成 → 结果整理）→ 在任务中心查看历史记录与结果。

- 不调用任何真实 AI 服务：由后端 `MockResultGenerator`（Java ImageIO 合成）完成「模拟生成」，耗时/失败可通过受保护的开发接口精确控制。
- 前后端分离：**Next.js 15（App Router）前端** + **Java 17 / Spring Boot 3.3 / MyBatis / MySQL 8.4 后端**；业务接口与持久化全部由 Java 完成。
- 一键启动：`docker compose up --build`。

设计文档：[项目文档](docs/01-项目文档.md) · [架构文档](docs/02-架构文档.md) · [技术文档](docs/03-技术文档.md) · [TDD 测试文档](docs/04-TDD测试文档.md)

---

## 1. 技术栈与版本

| 层 | 选型 | 版本（以锁文件 / pom 为准） |
| --- | --- | --- |
| 前端框架 | Next.js（App Router，`output: standalone`） | **15.5.31** |
| UI | React / React DOM | 19.0.0 |
| 语言 | TypeScript（strict） | 5.7.x |
| 样式 | Tailwind CSS + `@tailwindcss/postcss` | 4.x |
| 客户端状态 | Zustand | 5.x |
| 前端测试 | Vitest + @testing-library/react + jsdom + user-event | 3.2.x / 16.x / 26.x / 14.x |
| 后端框架 | Spring Boot（Web / Validation / Security / Actuator） | 3.3.5 |
| 语言 | **Java 17**（LTS；本机与 CI 均为 17，未用 21 的新特性） | 17 |
| ORM | MyBatis Spring Boot Starter（XML Mapper） | 3.0.3 |
| 数据库 | MySQL | 8.4（utf8mb4_0900_ai_ci，InnoDB） |
| 迁移 | Flyway（`flyway-core` + `flyway-mysql`） | Boot BOM（10.x） |
| 认证 | jjwt（HS256）+ Spring Security BCrypt | 0.12.6 |
| 后端测试 | JUnit 5 + Mockito + MockMvc + Testcontainers MySQL | 1.21.4 |
| 容器 | Docker 多阶段构建 + Docker Compose | — |
| CI | GitHub Actions | — |

> 说明：原设计文档曾写 Java 21，实际环境为 JDK 17，代码与容器镜像统一为 17（Spring Boot 3.3 最低要求 17，功能不受影响）。Next.js 选用 15.5.31（15.x 最新补丁，修复了 15.1.6 的已知安全公告）；API 与 15.1 完全兼容。

---

## 2. 项目结构

```
.
├── docker-compose.yml            # 一键启动：mysql + backend + frontend
├── .env.example                  # 全部配置项（无真实凭据）
├── .github/workflows/ci.yml      # 后端 mvn verify / 前端 lint+tsc+test+build / docker build
├── README.md
├── docs/                         # 01 项目 / 02 架构 / 03 技术 / 04 TDD 测试
├── scripts/
│   ├── generate-demo-assets.py   # 生成模板封面 / 示例素材 / 种子结果图（纯 Python 零依赖）
│   └── smoke-demo.sh             # curl 端到端冒烟脚本
├── backend/                      # Spring Boot 3.3 + MyBatis + Flyway
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main
│       ├── java/com/materialstudio/
│       │   ├── auth/             # 注册/登录/me/logout、JWT、登录限流
│       │   ├── template/         # 模板列表与详情
│       │   ├── upload/           # 图片上传、魔数校验、本地存储、素材内容/删除
│       │   ├── task/             # 任务受理、查询、状态机、阶段处理器、启动恢复
│       │   ├── simulation/       # 模拟场景（耗时/失败/暂停）与 /api/_mock/scenario
│       │   ├── file/             # 结果图归属校验输出
│       │   ├── config/           # 安全、异步线程池、健康检查
│       │   └── common/           # 统一错误、TraceId、分页
│       └── resources/
│           ├── application*.yml
│           ├── db/migration/V1__schema.sql、V2__seed.sql
│           ├── mapper/*.xml
│           └── static/demo/      # 模板封面 covers、示例素材 samples、种子结果 results
│   └── src/test/java/...         # 69 个单元/切片测试 + 24 个 Testcontainers 集成测试（23 in TaskFlowIT + 1 in QueueOverflowIT）
└── frontend/                     # Next.js 15 App Router
    ├── Dockerfile
    ├── next.config.ts            # standalone 输出（同源代理由 route handler 在运行时读取 BACKEND_URL）
    └── src/
        ├── app/                  # page(模板列表) / templates/[id](详情) / tasks / login / account
        ├── components/           # TopNav、TemplateCard、ImageSlot、TaskCard、StatusBadge、状态组件
        ├── hooks/                # useTaskTracker（轮询生命周期）、useUploads（上传状态机）
        ├── stores/               # taskStore、authStore（Zustand）
        ├── lib/                  # api 封装、taskMerge（纯函数合并规则）、uploadValidation、polling
        └── types/api.ts          # 与 Java 接口契约对应的类型
```

---

## 3. 快速开始

### 3.1 推荐：Docker Compose 一键启动

前置：Docker Engine + Docker Compose v2（`docker compose version`）。

```bash
cp .env.example .env          # 可选：compose 已内置同样的开发默认值
docker compose up --build     # 首次构建约 3~6 分钟（Maven 依赖 + npm ci + next build）
```

- 前端：<http://localhost:3000>（同源访问 `/api/**` 与 `/demo/**`，由 Next 反向代理到后端，Cookie 同源）
- 后端：<http://localhost:8080/api/health>（`{"status":"UP","db":"UP","mockEnabled":true,...}`）
- MySQL：`localhost:3307`（容器内 3306；库 `material_studio`，用户 `studio / studio_pass_change_me`）

启动顺序：`mysql`（健康检查 `mysqladmin ping`）→ `backend`（Flyway 自动建表 + 种子数据 → 启动监听）→ `frontend`。

常用命令：
```bash
docker compose logs -f backend        # 查看后端日志（含阶段执行日志、启动恢复日志）
docker compose down                   # 停止（保留 MySQL 与存储卷）
docker compose down -v                # 停止并清空数据卷（下次启动重新初始化种子）
docker compose --env-file .env.local up --build   # 自定义配置文件名时的等价命令
```

### 3.1.1 服务器部署（host 网络 / 端口被占用）

当宿主机 Docker bridge 网络不可用（如缺少 `iptables` 二进制）或 8080 等端口已被其他服务占用时，使用 `docker-compose.host.yml` override（三容器直接使用 host 网络，容器间经 `127.0.0.1` 通信）：

```bash
cp .env.host.example .env.host      # 按需修改 FRONTEND_PORT / BACKEND_PORT（默认 3000 / 18081）与密码
docker compose -f docker-compose.yml -f docker-compose.host.yml --env-file .env.host up --build -d
docker compose -f docker-compose.yml -f docker-compose.host.yml --env-file .env.host ps   # 三个容器应为 healthy/Up
curl -fsS http://127.0.0.1:18081/api/health         # {"status":"UP","db":"UP",...}
curl -fsS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:3000/   # 200
```

- 端口约定（host 网络下是直接监听而非映射）：mysql `3306`（需宿主机空闲）、backend `BACKEND_PORT`（默认 `18081`）、frontend `FRONTEND_PORT`（默认 `3000`）。
- `backend` 的 `HEALTHCHECK` 跟随 `SERVER_PORT`，`frontend` 的 `BACKEND_URL` 指向 `127.0.0.1:${BACKEND_PORT}`。
- 已在服务器 `djl@172.19.138.78`（Docker 29.6.0 / Compose v5.1.4，镜像加速可用、github 不可达）实测通过：镜像构建成功（backend 733MB / frontend 277MB）、三容器 healthy、`scripts/smoke-demo.sh http://127.0.0.1:18081 local-mock-token` 全链路通过（登录→上传→提交→轮询成功→结果图→失败注入→分页→越权 404），前端 3000 的同源代理 `/api/**`、`/demo/**` 均 200。

### 3.2 本地开发（不使用容器运行应用）

前置：JDK 17、Maven 3.8+、Node 20+（本机验证环境为 Node 22，兼容）、Docker（仅用于起 MySQL）。

```bash
# 1) 只启动 MySQL（容器映射到 3307）
docker compose up -d mysql

# 2) 后端（profile=dev：mock 开启、耗时缩短为 500/1500/300ms）
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev      # 或 mvn spring-boot:run -Dspring-boot.run.profiles=dev
# 后端连接：jdbc:mysql://localhost:3307/material_studio（默认值已写在 application.yml）

# 3) 前端（另一个终端）
cd frontend
npm ci
BACKEND_URL=http://localhost:8080 npm run dev             # http://localhost:3000
```

无 Maven Wrapper 时直接用 `mvn`；Windows 下在 PowerShell / Git Bash 均可。前端默认 `BACKEND_URL=http://localhost:8080`，`app/api/[...path]` 与 `app/demo/[...path]` 两个 route handler 会把 `/api/**`、`/demo/**` 转发过去（运行时读取环境变量）。

### 3.3 前后端与数据库如何连接

```
浏览器 ──▶ localhost:3000 (Next.js standalone)
              ├── /api/**  ─▶ app/api/[...path]/route.ts（运行时读 BACKEND_URL）─▶ http://backend:8080/api/** ─▶ Spring Boot ─▶ MySQL:3306
              ├── /demo/** ─▶ app/demo/[...path]/route.ts ─▶ http://backend:8080/demo/**（模板封面/示例/种子结果图）
              └── 页面（/、/templates/[id]、/tasks、/login、/account）
```

- 浏览器侧不出现后端地址与跨域：**同源代理**转发 `/api/**` 与 `/demo/**`，Cookie（`ms_token`）同源传输；前端 `fetch` 仍带 `credentials: "include"`。
- 为什么用 Route Handler 而不是 `next.config.ts` rewrites：rewrites 的目标在 `next build` 时固化，Docker 构建阶段拿不到运行时的 `http://backend:8080`，镜像内会错误指向 `localhost`；Route Handler 在 Node 运行时读取 `BACKEND_URL`，`docker compose` 换环境变量立即生效（已用 standalone 产物 + `BACKEND_URL=http://localhost:8081` 实测 `/api/health`、`/api/tasks` 401、`/demo/*.png` 200、页面 200）。
- 代理只做透传：Cookie / `Authorization` / `X-Mock-Token` / multipart / `Set-Cookie` / 状态码；后端不可达时返回 `503 {"code":"UPSTREAM_UNAVAILABLE","message":"服务暂时不可用，请稍后重试"}`。**不包含任何业务逻辑或持久化**。
- 代理路由源码：`frontend/src/app/api/[...path]/route.ts`（`/api/**`）与 `frontend/src/app/demo/[...path]/route.ts`（`/demo/**`）。
- 也可直连 Java：设 `NEXT_PUBLIC_API_BASE=http://localhost:8080`（后端已开 CORS 允许 `http://localhost:3000` 且 `allowCredentials`）。
- 后端连接 MySQL 仅通过 `SPRING_DATASOURCE_URL / USERNAME / PASSWORD` 环境变量（见 §4）。

### 3.4 构建 / 测试命令

```bash
# ---- 后端 ----
cd backend
mvn test                       # 69 个：单元 37 + 控制器切片 32（不需要 Docker / MySQL）
mvn verify                     # 追加运行 Testcontainers 集成测试 *IT（24 个，需要 Docker）
mvn -DskipTests package        # 构建可执行 jar：target/material-studio-backend-1.0.0.jar
mvn test -Dtest=TaskProcessorTest                         # 只跑某个测试类

# ---- 前端 ----
cd frontend
npm run lint                   # ESLint（0 error / 0 warning）
npm run typecheck              # tsc --noEmit
npm run test -- --run          # Vitest：99 个用例（12 个文件）
npm run build                  # next build（standalone 输出）
```

> 本机无 Docker 时的说明：`mvn test` 自动排除 `@Tag("it")` 的集成测试，仍覆盖后端核心逻辑（步骤顺序/失败中断/状态机 SQL/校验/控制器契约）；完整端到端验证在 `mvn verify` 与 CI（ubuntu-latest 自带 Docker）执行。

---

## 4. 配置项

全部配置项见 `.env.example`（**无任何真实凭据**，均为开发默认值，生产需替换）。

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_ROOT_PASSWORD` | `material_studio` / `studio` / `studio_pass_change_me` / `root_pass_change_me` | Compose 初始化 MySQL 用 |
| `MYSQL_PORT` | `3307` | 宿主机映射端口 |
| `SPRING_DATASOURCE_URL` | `jdbc:mysql://mysql:3306/material_studio?...` | 后端 JDBC 连接 |
| `APP_JWT_SECRET` | 开发默认值（32 字节示例） | HS256 签名密钥；**生产必须替换为 ≥32 字节随机值** |
| `APP_JWT_TTL_HOURS` | `24` | Token 有效期 |
| `APP_CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | 直连模式下的允许来源（逗号分隔） |
| `APP_STORAGE_ROOT` | `/app/storage`（本地 dev 为 `./storage`） | 上传素材与结果图根目录（`uploads/`、`results/`） |
| `APP_MOCK_ENABLED` | Compose/dev/test：`true`；`application.yml` 默认：`false` | 是否启用 `/api/_mock/scenario` 模拟控制接口 |
| `APP_MOCK_TOKEN` | `local-mock-token` | 调用模拟接口需带 `X-Mock-Token` 头（为空则不校验，仅限本机） |
| `APP_TASK_POOL_SIZE` | `1` | 后台任务线程数（1 = 顺序执行便于观察；可设 3 演示并行） |
| `APP_TASK_QUEUE_CAPACITY` | `50` | 线程池有界队列；满则任务标记 `FAILED/QUEUE_OVERFLOW` |
| `APP_TASK_RECOVERY_ON_STARTUP` | `mark-failed` | 重启恢复策略：把遗留未完成任务标记为 `FAILED(STAGE_INTERRUPTED)` |
| `APP_TASK_PAUSE_MAX_SECONDS` | `300` | 暂停屏障最长等待秒数 |
| `APP_TASK_MAX_ACTIVE_PER_USER` | `20` | 单用户未完成任务上限（超限 429） |
| `APP_SIMULATION_ASSET_CHECK_MS` / `GENERATE_MS` / `FINALIZE_MS` | `800 / 2500 / 700`（dev：500/1500/300；test：20/40/20） | 三阶段默认模拟耗时 |
| `BACKEND_URL` | `http://backend:8080`（本地 dev 为 `http://localhost:8080`） | Next 同源代理目标（运行时读取） |
| `NEXT_PUBLIC_API_BASE` | 空 | 留空 = 走同源代理（/api/** 经 route handler 到 Java）；填 `http://localhost:8080` = 前端直连 Java |

---

## 5. 数据库初始化与演示数据

- **自动初始化**：后端启动时 Flyway 执行
  - `V1__schema.sql`：`app_user`、`template`、`template_slot`、`asset`、`task`、`task_asset`、`task_stage_log`
  - `V2__seed.sql`：2 个演示用户、6 个模板 + 11 个槽位、demo 用户的 4 条历史任务（3 成功 + 1 失败）及其阶段日志
- **重置**：`docker compose down -v && docker compose up --build`（清空 `mysql_data` 卷后重新迁移）。
- **手工导入（可选）**：`mysql -h 127.0.0.1 -P 3307 -u studio -p material_studio < backend/src/main/resources/db/migration/V1__schema.sql`，再导入 `V2__seed.sql`。

### 5.1 演示账号
| 用户名 | 密码 | 说明 |
| --- | --- | --- |
| `demo` | `demo123456` | 预置 4 条历史任务（3 成功 + 1 失败），登录页有「使用演示账号一键登录」 |
| `alice` | `alice123456` | 空历史，用于演示数据隔离 |

### 5.2 模板与示例素材
| 模板 id | 标题 | 分类 | 需图数 | 大小上限 |
| --- | --- | --- | --- | --- |
| `demo-postcard` | 旅行明信片 | 创意图片 | 2 | 5MB |
| `demo-xmas-card` | 圣诞贺卡 | 节日贺卡 | 1 | 5MB |
| `demo-pet-avatar` | 宠物头像贴纸 | 宠物生活 | 1 | 2MB（演示不同大小限制） |
| `demo-wedding-invite` | 婚礼请柬 | 创意图片 | 2 | 5MB |
| `demo-sea-journal` | 海边旅行相册页 | 旅行风景 | 3 | 5MB（演示多槽位） |
| `demo-couple-frame` | 情侣合影相框 | 宠物生活 | 2 | 5MB |

素材准备方式：
- 模板封面：`/demo/covers/{id}.png`；详情页示例图：`/demo/samples/{id}.png`；种子结果图：`/demo/results/seed-{1001,1003,1004}.png`。均由 `scripts/generate-demo-assets.py` **脚本生成（原创渐变 + 像素字体）**，无第三方版权素材，生成结果已入库，无需运行脚本。
- 复现生成：`python scripts/generate-demo-assets.py`（零第三方依赖，输出到 `backend/src/main/resources/static/demo/`）。
- 种子任务 `1004` 的状态为 `SUCCEEDED`：**不插入伪造的 `PROCESSING` 任务**（否则与启动恢复策略冲突，重启会被标成中断失败）；「处理中」样式通过现场提交任务 + 拉长耗时/暂停屏障演示。

---

## 6. 接口一览

统一约定：响应为 JSON（除图片内容），时间为 ISO-8601 带 `+08:00`；错误统一 `{ "code", "message", "traceId", "errors"? }`；认证用 `ms_token` Cookie 或 `Authorization: Bearer <token>`；成功状态码语义化（`201/202/204`）。完整字段与示例见 [docs/03-技术文档.md](docs/03-技术文档.md) §5。

| 方法 | 路径 | 认证 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/auth/register` | 公开 | 注册：`{username, password, displayName?}` → 201 `UserView` |
| POST | `/api/auth/login` | 公开 | 登录 → 200 `{user, token}` + `Set-Cookie: ms_token`（HttpOnly; SameSite=Lax） |
| GET | `/api/auth/me` | 公开 | `{authenticated, user}`（未登录返回 `authenticated:false`，不报 401） |
| POST | `/api/auth/logout` | 公开 | 204 + 清除 Cookie |
| GET | `/api/templates?category=` | 公开 | `{categories[], activeCategory, items[TemplateCard]}` |
| GET | `/api/templates/{id}` | 公开 | `TemplateDetail`（含 `slots[]`、`sampleImageUrl`） |
| POST | `/api/uploads` | 需登录 | `multipart/form-data`：`file`、`templateId`、`slotIndex` → 201 `UploadResponse` |
| GET | `/api/uploads/{assetId}/content` | 需登录 | 归属校验后输出图片字节 |
| DELETE | `/api/uploads/{assetId}` | 需登录 | 204；已被任务引用时 409 `ASSET_IN_USE` |
| POST | `/api/tasks` | 需登录 | 受理：`{templateId, assets:[{slotIndex, assetId}], options?:{promptText}}` → **202** `{taskId, status:"PENDING", currentStage:"QUEUED", statusUrl}` |
| GET | `/api/tasks/{id}` | 需登录 | 任务详情（只读）：`status/currentStage/progress/resultUrl/failure{stage,code,message}/stages[]` |
| GET | `/api/tasks?page=&size=&status=` | 需登录 | 分页历史：`{items, page, size, total, hasNext}`（`status` 可逗号分隔） |
| GET | `/api/files/results/{taskId}` | 需登录 | 归属校验 + 任务成功才输出 PNG（`?download=1` 附件） |
| GET/PUT/DELETE | `/api/_mock/scenario` | `X-Mock-Token` | 模拟场景：查看 / 局部更新 / 重置（`app.mock.enabled=false` 时 404） |
| GET | `/api/health` | 公开 | `{status, db, mockEnabled, profile, serverTime}` |

### 6.1 任务状态、阶段与后台执行

- **整体状态 `status`**：`PENDING`（等待处理）→ `PROCESSING`（处理中）→ `SUCCEEDED`（成功） / `FAILED`（失败）。`CANCELLED`、`EXPIRED` 为预留枚举（不启用）。**终态不可逆**：所有迁移都是条件 `UPDATE ... WHERE status IN ('PENDING','PROCESSING')`，影响 0 行即忽略。
- **当前阶段 `currentStage`**：`QUEUED` → `ASSET_CHECK`（素材检查）→ `GENERATE`（模拟生成）→ `FINALIZE`（结果整理）→ `DONE`。
- **受理**：`TaskService.submit` 校验模板、素材数量/归属/模板匹配/占用/类型/大小、未完成任务上限 → 单事务写入 `task(PENDING, QUEUED)`、`task_asset`、`task_stage_log(CREATED)` → **事务提交后** `afterCommit` 投递到 `ThreadPoolTaskExecutor` → 立即返回 202。受理不等待处理。
- **后台执行**（`TaskProcessor`，线程池 `task-worker-*`）：

  | 阶段 | 处理器 | 模拟耗时 | 主要动作 | 可失败原因 |
  | --- | --- | --- | --- | --- |
  | `ASSET_CHECK` | `AssetCheckStage` | `asset-check-ms` | 每个素材 ACTIVE、文件可读、大小一致、魔数与 MIME 一致且在模板允许列表 | `ASSET_MISSING` / `ASSET_UNREADABLE` / `ASSET_INVALID_TYPE` / `ASSET_TOO_LARGE` / `ASSET_COUNT_MISMATCH` |
  | `GENERATE` | `GenerateStage` | `generate-ms` | 取首张素材，ImageIO 缩放裁剪合成到 1200×800（可配），底部叠加模板标题与文案；原子写 `results/{taskId}.png`（不可解码时降级占位图仍成功） | `RESULT_WRITE_FAILED` |
  | `FINALIZE` | `FinalizeStage` | `finalize-ms` | 校验结果文件存在非空、清理临时文件；成功终态由 Processor 统一写 `result_url=/api/files/results/{id}` | `RESULT_MISSING` |

  每个阶段开始写 `task_stage_log(STARTED)` → （可选暂停屏障）→ 模拟耗时 → 失败注入 → 业务处理 → 写 `SUCCEEDED`（含 `duration_ms`）→ 推进 `current_stage` 与 `progress`(10/35/80/100)。**任一阶段抛出 `StageFailedException` 即停止后续阶段**，写 `FAILED` 日志并更新 `status=FAILED、failed_stage、failure_code、failure_message、finished_at`；未预期异常兜底 `INTERNAL_ERROR`。
- **查询只读**：`TaskQueryService` 标注 `@Transactional(readOnly = true)`，`GET /api/tasks/{id}` 不写任何表、不触发推进；完成后反复查询结果不变。
- **重启恢复**：`TaskRecoveryRunner`（`ApplicationRunner`）在启动时把遗留的 `PENDING/PROCESSING` 任务标记为 `FAILED`（`failed_stage=原 current_stage`、`failure_code=STAGE_INTERRUPTED`、`failure_message=服务重启导致任务中断，请重新提交`），不尝试续跑。
- **多任务**：线程池默认 1 线程 + FIFO 有界队列，任务按提交顺序执行、各自独立；`APP_TASK_POOL_SIZE=2` 可演示并行。

---

## 7. 演示指南（约 5 分钟）

### 7.1 成功流程
1. 打开 <http://localhost:3000>，切换分类 Tab，进入「旅行明信片」。
2. 上传 2 张图片（可下载 `/demo/samples/demo-postcard.png` 使用；另可传 `.txt` 或 6MB 文件验证校验提示）。
3. 填文案，点「开始制作」→ 按钮短暂显示「提交中…」→ 右侧「制作记录」立即出现「等待处理」卡片，表单恢复可继续提交。
4. 也可点「任务中心」，观察卡片阶段推进：处理中·素材检查 → 处理中·模拟生成 → 处理中·结果整理 → 已完成（结果图可点击放大）。
5. DevTools Network 可观察：每 ~1.5s 一次 `GET /api/tasks/{id}`，到达终态后停止。

### 7.2 指定阶段失败（可重复）
```bash
# 注入 GENERATE 阶段失败（之后所有任务都在该阶段失败，直到清除）
curl -X PUT http://localhost:8080/api/_mock/scenario \
  -H 'Content-Type: application/json' -H 'X-Mock-Token: local-mock-token' \
  -d '{"failStage":"GENERATE","failMessage":"显卡驱动异常（模拟）"}'

# 页面再提交一个任务 → 卡片显示「制作失败」、失败阶段「模拟生成」与原因；查询接口中 failure.code=MOCK_INJECTED

# 清除场景（恢复默认）
curl -X DELETE http://localhost:8080/api/_mock/scenario -H 'X-Mock-Token: local-mock-token'
```
`failStage` 可选 `ASSET_CHECK` / `GENERATE` / `FINALIZE`；不传 `failMessage` 时默认为「模拟生成失败（mock）」。失败后 `FINALIZE` 不会执行（`stages[]` 中无 FINALIZE 记录）。

### 7.3 调整处理耗时
```bash
# 拉长各阶段耗时（毫秒；未传的阶段用默认值；null 表示清除该阶段覆盖）
curl -X PUT http://localhost:8080/api/_mock/scenario \
  -H 'Content-Type: application/json' -H 'X-Mock-Token: local-mock-token' \
  -d '{"durations":{"ASSET_CHECK":1000,"GENERATE":5000,"FINALIZE":1000}}'

# 注意：durations 是局部合并（只改你传入的阶段），PUT 不带 failStage 时不会清除已有失败注入；
# 想从干净状态开始，先 DELETE 再 PUT，或一次 PUT 传全部字段。
```
临时全局默认耗时也可用环境变量：`APP_SIMULATION_GENERATE_MS=6000 docker compose up -d backend`。

### 7.4 停在处理中（长时间观察）
```bash
curl -X PUT http://localhost:8080/api/_mock/scenario \
  -H 'Content-Type: application/json' -H 'X-Mock-Token: local-mock-token' \
  -d '{"pauseAt":"GENERATE","pauseMode":"BEFORE"}'
# 提交任务 → 停在「处理中 · 模拟生成」（ASSET_CHECK 已成功、GENERATE 已 STARTED）
curl -X DELETE http://localhost:8080/api/_mock/scenario -H 'X-Mock-Token: local-mock-token'   # 释放，任务继续完成
```
（`pauseMode` 可选 `BEFORE`/`AFTER`；最长等待 `APP_TASK_PAUSE_MAX_SECONDS`，超时自动释放；暂停不跨进程重启。）

### 7.5 多任务与刷新恢复
- 连续提交 3 个任务（可切不同模板），卡片各自独立显示状态/阶段/结果；默认单线程下按提交顺序执行。
- 在处理中直接 **F5 刷新**（或关闭再打开 `/tasks`）：历史从 Java 恢复，未完成任务继续被轮询直到成功/失败。
- 登录另一个账号（`alice` 或新注册）→ 任务中心为空；再切回 `demo` 记录回来。

### 7.6 查询异常 ≠ 任务失败
- 停掉后端观察：`docker compose stop backend`（或在浏览器 DevTools 对 `/api/tasks/*` 设 503 拦截）。
- 正在处理中的卡片出现黄色提示「状态暂时无法更新 · 重试」，**原状态与阶段保留、不显示制作失败**；轮询自动退避（1.5s→3s→5s）。
- `docker compose start backend` 后自动恢复并清除提示；也可点「重试」立即查询。

### 7.7 一键冒烟脚本
```bash
bash scripts/smoke-demo.sh          # 需要 curl；对 http://localhost:8080 走完 登录→上传→提交→轮询→失败注入→历史
```

---

## 8. 用户身份与个人记录

- **方案**：自研轻量账号（`app_user` 表，BCrypt 存密码）+ **JWT（HS256，24h）放在 HttpOnly Cookie `ms_token`**（`SameSite=Lax; Path=/`；HTTPS 部署可设 `APP_JWT_COOKIE_SECURE=true`）。登录同时返回 `token` 字段，便于 `curl`/非 Cookie 客户端使用 `Authorization: Bearer`。注册不自动登录（前端注册后立即调登录）。
- **隔离**：`asset`、`task`、`task_asset` 均带 `user_id`；所有查询/删除/结果文件访问都带 `user_id = 当前登录用户`，查不到统一返回 `404`（不泄露资源是否存在）。模板列表与详情公开（访客可浏览）；上传、提交、任务查询、结果查看需登录。
- **不选「localStorage 匿名 ID」的原因**：匿名 ID 无法在服务端校验归属、换设备/清缓存即丢历史，也无法演示真实的数据隔离；代价是体验需要一次登录，因此登录页提供「使用演示账号一键登录」。
- **演示方法**：
  1. 登录页点「使用演示账号一键登录」（`demo/demo123456`）→ 任务中心有 4 条种子历史（3 成功 + 1 失败）。
  2. 退出 → 登录 `alice / alice123456`（或注册新账号）→ 任务中心为空（看不到 demo 的任何任务）。
  3. 用 alice 的 token 尝试访问 demo 的任务：`curl -H "Authorization: Bearer <alice-token>" http://localhost:8080/api/tasks/1001` → `404 TASK_NOT_FOUND`。
  4. 账号页（参考 UI-04）：显示昵称/用户名/注册时间/登录方式；邮箱、重置密码、服务条款、删除账号为**明确标注的占位**（题外功能不扩展）。
- **限制**：无邮箱验证、无找回密码、无 refresh token（24h 过期需重新登录）；登录限流为单实例内存实现（同用户名 60s 内 5 次失败 → 429），多实例需换集中存储。

---

## 9. 测试与 CI

| 层 | 位置 | 数量 | 重点 |
| --- | --- | --- | --- |
| 后端单元 | `backend/src/test/.../{task,auth,upload,image,template}` | 37 | `TaskProcessorTest`：三阶段顺序、GENERATE/ASSET_CHECK/FINALIZE 失败即停且不执行后续阶段、未预期异常兜底、幂等跳过、耗时生效、队列拒绝；`MockScenarioRegistryTest`：局部合并/null 清除/校验/暂停与超时；`UploadValidatorTest`：魔数/大小/类型；JWT、限流、种子哈希、ImageIO 边界 |
| 后端控制器切片 | `backend/src/test/.../web` | 32 | 登录 Cookie 属性、错误体与 traceId、参数校验、401/403/404/413/415 映射、模拟接口 token 与非法值、分页结构 |
| 后端集成 | `backend/src/test/.../support/{TaskFlowIT,QueueOverflowIT}`（`@Tag("it")`，Testcontainers MySQL 8.4，共享 `AbstractIT`） | 24 | 受理立即返回且关页后完成、三阶段日志顺序/耗时/结果 PNG、失败中断（ASSET_CHECK/GENERATE/FINALIZE）与可重复注入、默认失败消息、查询只读不推进、终态不可逆、越权 404、未登录 401、上传 415/413/400/201 与落盘删除、数量/归属/模板校验、素材占用 422、缺失文件 ASSET_UNREADABLE、真实结果内容（600×400 偏红）、种子历史、分页与过滤、多任务独立且顺序执行、暂停屏障、启动恢复（真实调用 TaskRecoveryRunner）、素材引用保护 409 |
| 前端单元 | `src/lib/*.test.ts`、`src/stores/*.test.ts` | 33 | `mergeTask` 乱序/终态不可逆/查询异常清除；`validateFile`；`taskStore` 多任务独立、queryError 不串扰 |
| 前端 Hook | `src/hooks/*.test.ts`（fake timers） | 27 | `useTaskTracker`：无任务不轮询、未完成轮询到终态即停、多任务独立、查询异常不标失败、退避 1.5→3→5s、404 不可用、新增任务加入、卸载 abort、切换用户 epoch 丢弃迟到响应、同 tick 不重入；`useUploads`：校验/上传/替换回滚/移除/409/提交防重/失败保留 |
| 前端组件与页面 | `src/components/*.test.tsx`、`src/app/**/page.test.tsx` | 39 | TaskCard 等待/处理中/成功/失败/查询异常/并存/重试/可访问性；ImageSlot 键盘可达与四态；列表页骨架/分类筛选/空态/失败重试/卡片链接；详情页要求、禁用原因、防重复提交、受理后卡片出现、404、503 保留输入、右侧记录独立；任务中心初始化合并/刷新恢复/加载失败重试/空态/筛选/分页/未登录引导；登录页演示一键登录/账号登录/失败提示/注册自动登录/切换账号清理任务容器 |

- **总数**：后端 69（`mvn test`）+ 24（`mvn verify` 集成）= 93；前端 **99**（12 个测试文件）。
- **CI**：`.github/workflows/ci.yml`，`push`（main）与 `pull_request` 触发，三个并行 job：
  - `backend`：`mvn -B test` → `mvn -B verify`（Testcontainers 集成测试 + 打包）；
  - `frontend`：`npm ci` → `lint` → `typecheck` → `test -- --run` → `build`；
  - `docker`：构建前后端镜像。

---

## 10. 已完成 / 未完成 / 已知限制 / 实际投入

### 10.1 已完成（对应 R-01 ~ R-14）
- R-01 技术栈与职责：Next.js App Router + React + TS；Java + Spring Boot + MyBatis + MySQL；模板/素材/任务/记录接口与持久化全部在 Java。
- R-02 模板列表：6 模板 4 分类，分类筛选，卡片进入详情，数据来自 `GET /api/templates`；骨架/空/错误三态。
- R-03 详情与上传：要求展示、上传位四态（idle/uploading/uploaded/error）、预览/替换/移除/重试；前端校验 + 服务端魔数/大小/类型校验；素材未齐/上传中/提交中禁用提交并给出原因；404 与加载失败反馈。
- R-04 受理与异步：202 立即返回 taskId；事务提交后投递线程池；关页不中断；多任务排队/可配并行。
- R-05 多步骤状态：三阶段独立边界、STARTED/SUCCEEDED/FAILED 日志与 `duration_ms`、阶段与状态持久化、查询只读、终态不可逆。
- R-06 失败与模拟控制：`/api/_mock/scenario`（受 `app.mock.enabled` + token 保护）支持可重复的指定阶段失败、自定义失败原因、局部耗时覆盖、暂停屏障；失败即停。
- R-07 状态表达与请求异常：等待/处理中（阶段+进度条+步骤）/成功（结果图）/失败（阶段+原因）；查询异常独立提示、保留已有状态、退避与手动重试。
- R-08 多任务与生命周期：按 taskId 归一、互不串扰；仅轮询未完成任务、终态即停、无任务不轮询；卸载 abort、切换用户 epoch 丢弃旧响应；同 tick 不重入。
- R-09 刷新恢复与历史：分页历史（状态筛选/加载更多）；刷新后恢复并继续跟踪；成功结果可预览/放大。
- R-10 身份与记录：注册/登录 + JWT Cookie + 用户级隔离 + 演示账号与种子历史（见 §8）。
- R-11 视觉与可用性：参考 UI-01~04 的暗色布局与信息层级；桌面优先、小屏单列可操作；语义标签、可见焦点环、`aria-label`/`aria-live`/`aria-current`/`role=alert`。
- R-12 CI 与测试：见 §9。
- R-13 文档：README + `docs/` 四份。
- R-14 容器：`docker compose up --build` 启动 mysql + backend + frontend，自动迁移与种子。

### 10.2 未完成 / 故意不做（题目不要求）
- 服务重启后自动**续跑**：默认标记中断任务为失败（`mark-failed`），并提供 `STAGE_INTERRUPTED` 原因；`on-startup=resume` 为预留设计，不启用。
- 任务重试 / 删除 / 重新制作 / 下载按钮：题目明确不要求；UI-03 参考图中的删除图标未实现，卡片底部改为「刷新/重试」。
- SSE / WebSocket 推送、消息队列、Redis、多实例部署、对象存储、真实 AI、支付/积分、第三方登录、i18n、任务受理幂等、断点续跑、自动重试。
- 移动端专属设计：仅保证小屏可操作（单列、按钮全宽）。

### 10.3 已知限制与边界
1. **单实例架构**：线程池、模拟场景、登录限流计数都在进程内存中；多实例部署不适用（替换点见架构文档 §2.14）。
2. **模拟场景全局且对已入队任务也生效**：语义为「之后进入各阶段的任务读取当时快照」，修改场景可能影响已排队但未到该阶段的任务；这是有意设计（便于演示失败与暂停）。
3. **耗时记录含模拟 sleep**、不含暂停等待时间。
4. **结果图为合成图**：ImageIO 读首张素材缩放裁剪 + 底部文字条（1200×800）；不解析 EXIF/不处理透明 PNG 的 alpha；容器镜像安装 `fonts-noto-cjk` 以正常渲染中文（镜像因此约 +100MB）。若字体缺失，中文可能显示为方框（不影响任务成功）。
5. **上传文件不落对象存储**：`backend_storage` 卷；`docker compose down -v` 会清空素材与结果。
6. **JWT 过期需重新登录**，无 refresh；CSRF 依赖 `SameSite=Lax` + JSON 写接口（无 GET 写操作）。
7. **默认单线程顺序执行**：吞吐低，是演示取舍（可配 `APP_TASK_POOL_SIZE`）。
8. **未做端到端浏览器自动化**：UI 走查与冒烟用 `scripts/smoke-demo.sh` + 手工清单（见项目文档 §7）。

### 10.4 实际投入与取舍
| 阶段 | 计划 | 实际 |
| --- | --- | --- |
| 需求分析 + 4 份设计文档 | 0.5 天 | 约 0.5 小时（借助 AI 起草，逐节人工审阅调整） |
| 后端骨架 + 认证 + Flyway | 0.5 天 | 约 1 小时 |
| 后端上传 / 任务 / 执行器 / 模拟控制 | 1.0 天 | 约 1.5 小时 |
| 后端测试（37 单元 + 32 切片 + 24 集成） | 0.5 天 | 约 2 小时 |
| 前端页面与组件 | 1.0 天 | 约 1.5 小时 |
| 前端状态层与轮询 Hook | 0.5 天 | 约 1 小时 |
| 前端测试（99 用例） | 0.5 天 | 约 1.5 小时 |
| 容器化 + CI + 示例素材脚本 | 0.5 天 | 约 0.8 小时 |
| 文档同步 + 验收 + 提交 | 0.5 天 | 约 0.5 小时 |
| **合计** | **5.5 天** | **约 1.5 工作日（单次集中开发，含 AI 辅助）** |

关键取舍（详见架构文档 §7 ADR）：进程内线程池 + DB 状态（不做 MQ）；默认单并发；前端 1.5s 轮询 + 退避；查询纯只读；失败用异常中断、Processor 统一落终态；重启默认 mark-failed；JWT HttpOnly Cookie + 同源代理（route handler）；注册/登录身份而非匿名 ID；ImageIO 合成结果；MyBatis XML + Flyway；上传状态留在页面级 Hook；种子不造 PROCESSING 任务。

---

## 11. 部署与回滚

### 11.1 部署基本步骤（单机 Compose）
```bash
# 1) 准备配置（生产替换所有默认值：密码、JWT secret、CORS、是否启用 mock）
cp .env.example .env && vi .env
#   - APP_JWT_SECRET 使用 ≥32 字节随机串（如 openssl rand -base64 48）
#   - MYSQL_PASSWORD / MYSQL_ROOT_PASSWORD 改为强密码
#   - APP_MOCK_ENABLED=false（生产关闭模拟控制接口）
#   - APP_JWT_COOKIE_SECURE=true（HTTPS 前置终止时）

# 2) 构建并启动
docker compose --env-file .env up --build -d

# 3) 验证
curl -fsS http://localhost:8080/api/health        # {"status":"UP","db":"UP","mockEnabled":true,...}
curl -fsS http://localhost:3000 >/dev/null && echo "frontend ok"
docker compose ps

# 4) 数据备份（升级/回滚前必做）
# 4a) 数据库：在容器内读 $MYSQL_ROOT_PASSWORD（从 .env 或 compose 环境注入），导到当前目录
docker compose exec -T mysql sh -c 'mysqldump -u root -p"$MYSQL_ROOT_PASSWORD" material_studio' > "backup-$(date +%F).sql"
# 4b) 存储卷：volume 名为 <compose 项目名>_backend_storage（默认项目名 = 目录名，可用 docker volume ls 确认）
VOL="$(docker volume ls --format '{{.Name}}' | grep -E '_backend_storage$' | head -1)"
docker run --rm -v "$VOL":/data -v "$PWD":/backup alpine tar czf /backup/"storage-$(date +%F).tgz" -C /data .
```

### 11.2 回滚步骤
1. **代码回滚**：`git checkout <上一个验收 commit 或 tag>` → `docker compose up --build -d`（镜像随源码重建；如使用 registry 则改回旧镜像 tag）。
2. **数据库回滚**：Flyway 社区版无自动 undo。本次 `V1/V2` 均为新增，回滚到「无此版本数据」即重建：`docker compose down -v && docker compose up --build`（会清空数据）；需要保留数据时用 `backup-*.sql` 恢复：`docker compose exec -T mysql mysql -u root -p"$MYSQL_ROOT_PASSWORD" material_studio < backup-YYYY-MM-DD.sql`。后续变更遵循「只加列/加表、破坏性变更拆两步」的前向兼容原则。
3. **存储卷回滚**：恢复 `storage-*.tgz` 到 `backend_storage` 卷（解压回到 `/app/storage`）。
4. **回滚后验证**：`/api/health`、登录、模板列表、提交一个任务并确认成功；检查 `docker compose logs backend` 无 Flyway 校验错误（如新增迁移已在旧库执行过而代码回退，需按上一步恢复备份）。

> 本题不要求生产部署；上述步骤在单机 Docker 环境即可执行。无公网地址/真实部署截图。

---

## 12. 素材与开源声明（来源与复用范围）

| 资源 | 来源 | 复用范围 |
| --- | --- | --- |
| 模板封面、示例素材、种子结果图 | 本仓库 `scripts/generate-demo-assets.py` 生成（原创渐变 + 5×7 像素字体） | 全原创，无第三方版权素材；仅用于演示 |
| 字体 | 系统逻辑字体（`Font.SANS_SERIF`）；容器内安装 `fonts-noto-cjk` / `fonts-dejavu-core`（Debian 包） | 仅用于结果图中文渲染 |
| 前端/后端脚手架 | 手写工程配置（参考 Next.js 15、Spring Boot 3.3、MyBatis Starter 官方文档）；未复制现成开源业务代码 | 依赖版本由 `package-lock.json`、`pom.xml` 锁定 |
| 依赖库 | Next.js、React、Tailwind CSS、Zustand、Vitest、Spring Boot、MyBatis、Flyway、jjwt、Testcontainers 等（均 Apache-2.0/MIT 等开源许可） | 按各自许可证使用 |
| 参考截图（UI-01~04） | 题目提供 | 仅参考布局/信息层级/暗色风格，不包含品牌素材与逐像素还原 |

---

## 13. AI 使用说明

**是否使用**：是。

**工作流**：
1. **拆解任务**：先把 R-01~R-14 映射为模块、接口契约、表结构与测试命题（P1~P10），输出四份设计文档作为实现基线；再按「后端骨架 → 任务执行器 → 上传/查询 → 模拟控制 → 前端状态层 → 页面 → 测试 → 容器/CI」分步实现。
2. **提供上下文**：给 AI 的上下文是仓库内的设计文档、接口契约、表结构与需求原文；明确边界（单实例、不引入 MQ/Redis、状态迁移必须条件更新、查询只读）。
3. **生成/修改代码**：按文件粒度生成，人工审阅分层、事务边界、异常路径与测试断言；对 AI 生成的测试逐条核对是否真的暴露过失败。
4. **验证**：`mvn test`、`mvn verify`、`npm run lint/typecheck/test/build`、`npm run build`、`npm ci` 锁文件一致性、Docker 构建；接口用 `curl` 冒烟（`scripts/smoke-demo.sh`）。
5. **修正**（本仓库真实发生过的例子）：
   - **轮询 Hook 的 effect 依赖**：初版把任务数组直接放进 `useEffect` 依赖，导致每次状态更新都重建 timer；改为稳定字符串 `pendingKey` + `epoch` + `refreshNonce` 依赖，并在测试 `FE-H-01~14` 中用 fake timers 验证「完成即停」「切换用户丢弃迟到响应」「同 tick 不重入」。
   - **槽位初始化竞态**：`useUploads` 初版在 `useEffect` 中初始化 `slots`，模板加载后存在一帧空数组，页面测试偶发失败；改为渲染期同步重建（比较 `templateKey`）后 3 次连续运行全绿。
   - **测试自身的错误预期**：`FE-H-04` 原断言在首次 tick 后立刻检查 `queryError`，忽略了「终态任务从 pendingKey 移除触发立即重查」的设计；修正测试而非代码，并在测试注释中写明该行为。
   - **环境问题**：本机 Docker 守护进程不可用（Docker Desktop 未启动且沙箱禁用 WSL），因此把 Testcontainers 集成测试保留给 `mvn verify`/CI，本地用 MockMvc 切片 + 纯函数/Hook 测试覆盖同一批契约；Windows 下 Next build 受沙箱 Node shim 清理临时文件影响，改为 `NODE_OPTIONS="" node node_modules/next/dist/bin/next build` 正常构建（不影响 CI/Linux/macOS）。
6. **边界**：AI 未接触任何真实凭据；所有生成代码经人工审阅与测试验证；不提交私人聊天记录或提示词全文。

---

## 14. 提交信息

- **提交物（二选一，已提供仓库链接）**：
  - GitHub 仓库（公开，可直接读取）：<https://github.com/blankbrains/MaterialStudio>，验收 commit **`7271ace`**（tag `v1.0-submit`，即 `main` HEAD）。
  - 如需压缩包：仅打包 `backend/ frontend/ docs/ scripts/ .github/ docker-compose.yml docker-compose.host.yml .env.example .env.host.example .gitignore .dockerignore README.md`，**不含** `node_modules/`、`.next/`、`target/`、`docker-data/`、`.workbuddy/`、`.git/`。
- **提交历史**：`5dedc59`（tag `v0.1-docs`，设计文档与仓库骨架）→ `1815f33`（全栈实现）→ 测试/文档/部署适配若干提交 → **`7271ace`（验收 commit，tag `v1.0-submit`）**。
- **验收环境验证记录**：
  - CI（GitHub Actions，run `51102195985`，commit `7271ace`）：backend 69 单测/切片 + 24 集成（Testcontainers MySQL 8.4）、frontend lint/typecheck/99 用例/build、docker 双镜像构建，三个 job 全绿。
  - 服务器容器运行（`djl@172.19.138.78`，Docker 29.6.0 / Compose v5.1.4）：镜像构建成功（backend 733MB / frontend 277MB）；因该机器 Docker bridge 网络不可用（缺 `iptables` 且无 sudo）改用 `docker-compose.host.yml` 的 host 网络，三容器 `mysql/backend healthy`、`frontend Up`；`/api/health` → `UP`、前端 3000 页面 200、同源代理 `/api/**` 与 `/demo/**` 均 200；`scripts/smoke-demo.sh` 全链路通过（登录→上传→提交→轮询成功→结果图→失败注入→失败任务→历史分页→越权 404）。详见 §3.1.1。
  - 本机（Windows 开发环境）Docker 守护进程不可用，`docker compose up --build` 未在本机执行；本地完成 `mvn test`(69)、前端 99 用例/lint/tsc/build、Spring Boot 离线装配探针（`/api/health`、`/demo/**`、401/403/200）。
