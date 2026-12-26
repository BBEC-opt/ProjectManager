# 序 · ProjectManager

M01「组织与项目管理」的可运行实现：Next.js 中文工作台、Spring Boot 模块化后端、PostgreSQL 数据库。

## 设计文档

[M02 任务与团队协作初步架构设计](docs/M02任务与团队协作初步架构设计.md)覆盖模块边界、任务状态机、依赖与验收、数据模型、接口草案、成员交接、通知同步及分阶段验收。当前为设计评审稿，M02 业务功能尚未实现。

## 启动

需要 Java 17、Maven 3.9+、Node.js 22。依赖版本在 `backend/pom.xml` 和 `frontend/package-lock.json` 中锁定。

**快速体验（无需安装 Docker/PostgreSQL）**：在两个终端分别执行：

```powershell
cd backend
mvn spring-boot:test-run "-Dspring-boot.run.main-class=com.projectmanager.LocalApplication"
```

```powershell
cd frontend
npm ci
npm run dev
```

打开 <http://localhost:3000>，创建账号、创建空间，然后创建项目。快速体验使用真实的临时 PostgreSQL，首次启动下载所需二进制；停止后数据不保留。该启动器位于测试源码，不打入生产包。

**使用持久化数据库**：在仓库根目录启动数据库，再启动后端和前端：

```powershell
docker compose up -d db
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
```

数据库数据保存在 Docker 卷。也可连接已有 PostgreSQL，设置 `DATABASE_URL`、`DATABASE_USER`、`DATABASE_PASSWORD`。Flyway 自动执行迁移，Hibernate 校验结构。

后端默认端口 8080，前端 3000。浏览器请求由 Next.js `/api/*` 同源代理给 Java；不要混用 `localhost` 与 `127.0.0.1` 登录同一个会话。后端地址可通过前端 `API_ORIGIN` 配置，邀请链接地址通过后端 `PUBLIC_URL` 配置。

## 已实现

- 账号注册开关、登录/注销、服务端 Session、CSRF、认证限流。
- 创建和切换空间、管理员与成员角色、已有账号邀请、邀请撤销/过期/一次性接受。
- 私有项目与项目角色、候选成员、背景/目标/范围/周期/IANA 时区、负责人交接。
- 里程碑计划、编辑、人工确认完成、重开及完成依据。
- 项目归档/恢复、生命周期版本、乐观版本冲突和前端草稿核对。
- 项目/空间退出和降权、逐项目确认、最终空间移除、最后管理员/经理保护。
- 审计查询、事务 Outbox、消费者重试与去重、请求幂等。
- 桌面与移动端页面，后端接口测试及浏览器端到端流程。

空间管理员没有项目角色时不能查看该项目，也不能自行加入。项目角色与空间角色独立。邀请需要管理员确认已在线下核验已有账号身份；加入空间不自动加入项目。

项目、交接、邀请和审计列表每次加载 20 条，点击“加载更多”继续。项目名称搜索和状态筛选在服务端分页前执行。

## 验证

```powershell
cd backend
mvn verify
```

集成测试自动启动真实 PostgreSQL，不使用 H2 或内存仓储替代；默认嵌入式测试数据库为 PostgreSQL 14.19，持久化开发配置为 PostgreSQL 17.7。Docker 环境不参与测试启动。

```powershell
cd frontend
npm ci
npm run typecheck
npm run build
npx playwright install chromium
npm run test:e2e
```

Playwright 自动启动临时 PostgreSQL 后端和前端，也可复用本机已运行的开发服务。测试使用随机账号，涉及邀请、负责人转交、成员退出、归档恢复和多人编辑冲突。页面截图与失败追踪位于 `frontend/test-results/`。Linux 首次安装浏览器可使用 `npx playwright install --with-deps chromium`。

GitHub Actions 已配置相同检查。

## 接口与工程结构

- `backend/src/main/java/com/projectmanager/identity`：身份和会话。
- `workspace`、`project`、`membership`：空间、项目、职责交接。
- `common`：授权、事务存储、DTO、校验、幂等、错误、审计、Outbox。
- `backend/src/main/resources/db/migration`：数据库迁移。
- `frontend/src/components`：工作台与保留草稿的表单弹窗。

登录后访问 <http://localhost:3000/api/docs> 查看完整 OpenAPI，契约文件为 [m01-openapi.json](backend/src/main/resources/static/api/m01-openapi.json)。使用 `node scripts/generate-openapi.mjs` 重新生成。

写请求先 `GET /api/v1/auth/csrf`，再用返回的 `headerName/token` 设置请求头；登录后重新获取。创建/动作接口需要 `Idempotency-Key`，普通编辑需要 `version`。邀请凭证仅首次返回，幂等缓存和审计不保存原始凭证；链接遗失时撤销并重建。

## 部署与当前边界

生产默认关闭注册、启用 Secure/HttpOnly/SameSite=Lax 会话 Cookie；请通过 HTTPS 同源提供前后端，配置数据库凭证及 `PUBLIC_URL`。`dev` 配置仅供本地 HTTP 开发。初始化账号可在受控环境临时启用 `REGISTRATION_ENABLED=true`，完成后关闭；首版没有邮箱归属验证和密码找回。

当前为单实例 Session 和单实例认证限流。多实例前需接入共享会话与共享限流，并在可信反向代理处设置真实客户端地址。普通业务写操作采用空间 → 项目锁，优先确保成员与归档不变量；后续可按测量结果细化锁粒度。

M02/M03/M06 尚未实现。M01 提供 `HandoverParticipant`，测试用职责接口替身验证同事务回滚；未宣称真实任务、知识或交付职责已完成联调。M05 的旧计划失效由 `Policy.requireLifecycle` 契约支持，真实 Agent 审批入口仍需在 M05 中接入。当前没有站内信、订阅和邮件发送端；未来消费者必须在发送与读取时重新鉴权。没有消费者时，Outbox 保留待处理事件。
