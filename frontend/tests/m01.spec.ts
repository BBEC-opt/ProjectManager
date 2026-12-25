import {
  test,
  expect,
  type APIRequestContext,
  type Page,
} from "@playwright/test";

async function call(
  request: APIRequestContext,
  path: string,
  method = "GET",
  body?: unknown,
) {
  const csrf = await (await request.get("/api/v1/auth/csrf")).json();
  const response = await request.fetch(`/api/v1${path}`, {
    method,
    data: body,
    headers: {
      [csrf.headerName]: csrf.token,
      "Idempotency-Key": crypto.randomUUID(),
    },
  });
  expect(response.ok(), await response.text()).toBeTruthy();
  return response.json();
}
async function save(page: Page, label = "保存") {
  await page
    .getByRole("dialog")
    .getByRole("button", { name: label, exact: true })
    .click();
  await expect(page.getByRole("dialog")).toBeHidden();
}

test("项目按需翻页、全量搜索、失败重试与筛选重置", async ({ page }) => {
  const credentials = {
    email: `pagination-${Date.now()}@example.test`,
    password: "correct-password-123",
  };
  await call(page.request, "/auth/register", "POST", credentials);
  await call(page.request, "/auth/login", "POST", credentials);
  const workspace = await call(page.request, "/workspaces", "POST", {
    name: "分页测试",
  });
  const path = `/workspaces/${workspace.id}/projects`;
  const names = Array.from(
    { length: 21 },
    (_, i) => `分页项目 ${String(i).padStart(2, "0")}`,
  );
  for (const name of names)
    await call(page.request, path, "POST", {
      name,
      goal: "分页验证",
      timezone: "UTC",
    });
  const archived = await call(page.request, path, "POST", {
    name: "已归档项目",
    goal: "筛选验证",
    timezone: "UTC",
  });
  await call(page.request, `/projects/${archived.id}/archive`, "POST", {
    version: 0,
    reason: "完成",
  });
  const requests: URL[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (request.method() === "GET" && url.pathname === `/api/v1${path}`)
      requests.push(url);
  });
  await page.goto(`/w/${workspace.id}/projects`);
  const cards = page.locator(".project-card");
  const more = page.getByRole("button", { name: "加载更多", exact: true });
  await expect(cards).toHaveCount(20);
  await expect(more).toBeVisible();
  expect(requests).toHaveLength(1);
  expect(requests[0].searchParams.get("limit")).toBe("20");
  const visible = await cards.locator("h2").allTextContents();
  const missing = names.find((name) => !visible.includes(name))!;
  await page.getByLabel("搜索项目").fill(missing);
  await expect(cards).toHaveCount(1);
  await expect(cards.locator("h2")).toHaveText(missing);
  await expect(more).toBeHidden();
  await page.getByLabel("搜索项目").fill("");
  await expect(cards).toHaveCount(20);
  let failNext = true;
  await page.route(`**/api/v1${path}?**`, async (route) => {
    if (new URL(route.request().url()).searchParams.has("cursor") && failNext) {
      failNext = false;
      await route.fulfill({ status: 503, json: { message: "测试暂时失败" } });
    } else await route.continue();
  });
  await more.click();
  await expect(page.locator(".pagination").getByRole("alert")).toHaveText(
    "测试暂时失败",
  );
  await expect(cards).toHaveCount(20);
  await page.getByRole("button", { name: "重试", exact: true }).click();
  await expect(cards).toHaveCount(21);
  expect(new Set(await cards.locator("h2").allTextContents()).size).toBe(21);
  await expect(more).toBeHidden();
  await page.getByRole("button", { name: "已归档", exact: true }).click();
  await expect(cards).toHaveCount(1);
  await expect(cards.locator("h2")).toHaveText("已归档项目");
  await page.getByRole("button", { name: "进行中", exact: true }).click();
  await expect(cards).toHaveCount(20);
  await expect(more).toBeVisible();
  expect(requests.at(-1)!.searchParams.has("cursor")).toBe(false);
});

test("建空间、邀请、项目里程碑、负责人交接、归档恢复与响应式页面", async ({
  page,
  browser,
}) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  const email = `manager-${Date.now()}@example.test`,
    colleague = `colleague-${Date.now()}@example.test`;
  await page.goto("/");
  await page.getByRole("button", { name: "创建账号", exact: true }).click();
  await page.getByLabel("邮箱", { exact: true }).fill(email);
  await page.getByLabel("密码", { exact: true }).fill("correct-password-123");
  await page.getByRole("button", { name: "注册并登录" }).click();
  await page
    .getByRole("main")
    .getByRole("button", { name: "创建工作空间", exact: true })
    .click();
  await page.getByLabel("空间名称").fill("产品研发工作室");
  await save(page);
  await expect(page).toHaveURL(/\/w\/[^/]+\/projects/);
  const wid = new URL(page.url()).pathname.split("/")[2];
  const context = await browser.newContext({
    baseURL: "http://127.0.0.1:3000",
  });
  await call(context.request, "/auth/register", "POST", {
    email: colleague,
    password: "correct-password-123",
  });
  const target = await call(context.request, "/auth/login", "POST", {
    email: colleague,
    password: "correct-password-123",
  });
  await page
    .getByRole("navigation", { name: "主导航" })
    .getByRole("link", { name: "空间成员" })
    .click();
  await page.getByRole("button", { name: "邀请成员", exact: true }).click();
  await page.getByLabel("已注册账号的邮箱").fill(colleague);
  await page.getByRole("checkbox").check();
  await save(page);
  const invitationUrl = await page.locator(".invite-result code").innerText();
  const targetPage = await context.newPage();
  await targetPage.goto(invitationUrl.replace("localhost", "127.0.0.1"));
  await targetPage.getByRole("button", { name: "接受邀请" }).click();
  await expect(targetPage).toHaveURL(new RegExp(`/w/${wid}/projects`));
  await page
    .getByRole("navigation", { name: "主导航" })
    .getByRole("link", { name: "项目空间" })
    .click();
  await page.getByRole("button", { name: "新建项目" }).click();
  await page.getByLabel("项目名称").fill("团队协作平台 · 首版交付");
  await page
    .getByLabel("项目目标")
    .fill("让每个团队成员都能找到共同的目标、清晰的责任与下一步行动。");
  await page
    .getByLabel("项目背景")
    .fill("为跨职能研发团队建立统一的协作入口。");
  await page
    .getByLabel("项目范围")
    .fill("首版覆盖组织、项目、里程碑与成员交接。");
  await page.getByLabel("开始日期").fill("2026-12-01");
  await page.getByLabel("结束日期").fill("2027-02-28");
  await save(page);
  await expect(
    page.getByRole("heading", { name: /团队协作平台/ }),
  ).toBeVisible();
  const pid = new URL(page.url()).pathname.split("/")[4];
  await page.getByRole("link", { name: "项目成员与交接" }).click();
  await page.getByRole("button", { name: "添加成员", exact: true }).click();
  await page.getByLabel("空间成员", { exact: true }).selectOption(target.id);
  await page.getByLabel("项目角色", { exact: true }).selectOption("MANAGER");
  await save(page);
  await page
    .getByRole("navigation", { name: "项目导航" })
    .getByRole("link", { name: "里程碑", exact: true })
    .click();
  await page.getByRole("button", { name: "添加里程碑" }).click();
  await page.getByLabel("里程碑名称").fill("M01 验收完成");
  await page.getByLabel("阶段目标").fill("从建空间到交接的完整闭环");
  await page.getByLabel("截止日期").fill("2027-01-15");
  await page.getByLabel("完成条件").fill("权限、并发与页面流程测试全部通过");
  await save(page);
  await page.getByRole("button", { name: "确认完成", exact: true }).click();
  await page.getByLabel("完成依据").fill("接口与页面验收记录已核对");
  await page.getByLabel("操作原因").fill("人工验收通过");
  await save(page);
  await expect(
    page.getByText("接口与页面验收记录已核对", { exact: true }),
  ).toBeVisible();
  await page.getByRole("link", { name: "项目概览", exact: true }).click();
  await expect(page.locator(".goal-text")).toBeVisible();
  await page.getByRole("button", { name: "项目设置", exact: true }).click();
  await page.getByLabel("项目目标").fill("保留我的本地草稿并完成交付。");
  await call(page.request, `/projects/${pid}`, "PATCH", {
    version: 0,
    goal: "另一位经理刚刚更新了目标。",
  });
  await page
    .getByRole("dialog")
    .getByRole("button", { name: "保存", exact: true })
    .click();
  await expect(page.getByRole("dialog").getByRole("alert")).toContainText(
    "草稿已保留",
  );
  await page.getByRole("button", { name: "查看最新内容" }).click();
  await expect(page.locator(".latest pre")).toContainText("另一位经理");
  await page
    .getByRole("button", { name: "已核对，保留草稿并采用最新版本" })
    .click();
  await save(page);
  await expect(page.locator(".goal-text")).toHaveText(
    "保留我的本地草稿并完成交付。",
  );
  await page.getByRole("button", { name: "转交负责人", exact: true }).click();
  await page.getByLabel("接任负责人").selectOption(target.id);
  await page.getByLabel("操作原因").fill("负责人职责交接");
  await save(page);
  await page.getByRole("button", { name: "归档项目", exact: true }).click();
  await page.getByLabel("操作原因").fill("首版已交付");
  await save(page);
  await expect(page.locator(".archive-banner")).toBeVisible();
  await page.getByRole("button", { name: "恢复协作" }).click();
  await page.getByLabel("操作原因").fill("开启下一阶段");
  await save(page);
  await expect(page.locator(".archive-banner")).toBeHidden();
  await page.getByRole("link", { name: "项目成员与交接" }).click();
  await page.getByRole("button", { name: "申请退出此项目" }).click();
  await save(page, "生成交接清单");
  const changeRow = page.locator(".change-row").first();
  await changeRow.getByRole("button", { name: "确认交接" }).click();
  await page.getByLabel("操作原因").fill("已完成负责人交接，退出项目");
  await save(page);
  await expect(
    page.getByText("暂时无法打开这里", { exact: true }),
  ).toBeVisible();
  await targetPage.goto(`/w/${wid}/p/${pid}`);
  await expect(targetPage.locator(".goal-text")).toContainText("本地草稿");
  await targetPage.getByRole("link", { name: "返回项目空间" }).click();
  await call(context.request, `/workspaces/${wid}/projects`, "POST", {
    name: "产品体验与设计系统",
    goal: "建立一致、可访问的产品体验，让团队高效交付。",
    timezone: "Asia/Shanghai",
    endDate: "2027-03-20",
  });
  await call(context.request, `/workspaces/${wid}/projects`, "POST", {
    name: "知识沉淀与团队成长",
    goal: "把协作过程中的经验整理为可以复用的知识。",
    timezone: "Asia/Shanghai",
  });
  await targetPage.reload();
  await expect(targetPage.locator(".project-card")).toHaveCount(3);
  await targetPage.screenshot({
    path: "test-results/m01-desktop.png",
    fullPage: true,
  });
  await targetPage.setViewportSize({ width: 390, height: 844 });
  await expect(targetPage.getByLabel("移动端切换工作空间")).toBeVisible();
  expect(
    await targetPage.evaluate(
      () => document.documentElement.scrollWidth <= window.innerWidth,
    ),
  ).toBeTruthy();
  await targetPage.screenshot({
    path: "test-results/m01-mobile.png",
    fullPage: true,
  });
  expect(errors).toEqual([]);
  await context.close();
});
