"use client";

import { useEffect, useState } from "react";
import { usePathname, useRouter } from "next/navigation";
import Link from "next/link";
import {
  ArrowDownLeft,
  ArrowRight,
  Archive,
  Check,
  CheckCircle2,
  ChevronRight,
  Circle,
  Copy,
  Flag,
  FolderKanban,
  History,
  Layers3,
  LoaderCircle,
  LogOut,
  Plus,
  Search,
  Settings2,
  ShieldCheck,
  Users,
  X,
} from "lucide-react";
import { api, all, ApiError } from "@/lib/api";
import type {
  Account,
  Audit,
  Change,
  Invitation,
  Member,
  Milestone,
  Project,
  Workspace,
} from "@/lib/types";
import { FormDialog, type DialogConfig, type Field } from "./form-dialog";

const roles: Record<string, string> = {
  ADMIN: "空间管理员",
  MEMBER: "空间成员",
  MANAGER: "项目经理",
  CONTRIBUTOR: "协作成员",
  VIEWER: "观察者",
};
const statuses: Record<string, string> = {
  ACTIVE: "进行中",
  ARCHIVED: "已归档",
  PENDING: "待确认",
  ACCEPTED: "已接受",
  REVOKED: "已撤销",
  EXPIRED: "已过期",
  CONFIRMED: "已完成",
};
const projectRoles = ["MANAGER", "CONTRIBUTOR", "VIEWER"].map((value) => ({
  value,
  label: roles[value],
}));
const reason: Field = {
  name: "reason",
  label: "操作原因",
  type: "textarea",
  required: true,
  maxLength: 2000,
};
const date = (value: string | null) =>
  value ? value.slice(0, 10).replaceAll("-", ".") : "未设置";
const memberOptions = (members: Member[]) =>
  members.map((m) => ({
    value: m.accountId,
    label: `${m.email} · ${roles[m.role] ?? "空间成员"}`,
  }));
type Data = {
  key: string;
  workspaces: Workspace[];
  workspace?: Workspace;
  projects: Project[];
  project?: Project;
  members: Member[];
  candidates: Member[];
  milestones: Milestone[];
  invitations: Invitation[];
  changes: Change[];
  audit: Audit[];
};
const empty: Data = {
  key: "",
  workspaces: [],
  projects: [],
  members: [],
  candidates: [],
  milestones: [],
  invitations: [],
  changes: [],
  audit: [],
};

function Auth({ done }: { done: (account: Account) => void }) {
  const [register, setRegister] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  return (
    <main className="auth-layout">
      <section className="auth-story">
        <div className="brand">
          <span className="brand-mark">序</span>
          <span>项目协作</span>
        </div>
        <div>
          <p className="eyebrow">A SHARED DIRECTION</p>
          <h1>
            让每一次协作，
            <br />
            都有清晰的方向。
          </h1>
          <p>
            从共同目标开始。
            <br />
            让成员、里程碑与责任，各就其位。
          </p>
        </div>
        <div className="story-bottom">
          <span>01 / 组织与项目</span>
          <span>有序协作 · 从这里开始</span>
        </div>
        <div className="orb" aria-hidden="true" />
      </section>
      <section className="auth-form">
        <div className="auth-inner">
          <p className="eyebrow">YOUR WORKSPACE</p>
          <h2>{register ? "建立你的账号" : "欢迎回来"}</h2>
          <p className="muted">
            {register
              ? "使用邮箱注册，开启团队协作。"
              : "登录后继续推进你和团队的项目。"}
          </p>
          <form
            onSubmit={async (e) => {
              e.preventDefault();
              setBusy(true);
              setError("");
              const form = new FormData(e.currentTarget);
              const credentials = {
                email: form.get("email"),
                password: form.get("password"),
              };
              try {
                if (register) await api("/auth/register", "POST", credentials);
                done(await api<Account>("/auth/login", "POST", credentials));
              } catch (err) {
                setError((err as Error).message);
              } finally {
                setBusy(false);
              }
            }}
          >
            <label>
              邮箱
              <input
                name="email"
                type="email"
                placeholder="you@team.com"
                autoComplete="username"
                required
              />
            </label>
            <label>
              密码
              <input
                name="password"
                type="password"
                placeholder="至少 10 个字符"
                autoComplete={register ? "new-password" : "current-password"}
                minLength={10}
                maxLength={72}
                required
              />
            </label>
            {error && (
              <div className="error" role="alert">
                {error}
              </div>
            )}
            <button className="full" disabled={busy}>
              {busy ? "正在处理…" : register ? "注册并登录" : "登录工作空间"}
              <ArrowRight size={17} />
            </button>
          </form>
          <p className="auth-switch">
            {register ? "已经有账号？" : "第一次来到这里？"}
            <button
              className="text-button"
              onClick={() => {
                setRegister(!register);
                setError("");
              }}
            >
              {register ? "登录" : "创建账号"}
            </button>
          </p>
          <small>邀请加入前，请与空间管理员完成身份核验。</small>
        </div>
      </section>
    </main>
  );
}

export default function Workbench() {
  const router = useRouter();
  const pathname = usePathname();
  const segments = pathname.split("/").filter(Boolean);
  const wid = segments[0] === "w" ? segments[1] : undefined;
  const pid = segments[2] === "p" ? segments[3] : undefined;
  const tab = pid ? (segments[4] ?? "overview") : (segments[2] ?? "projects");
  const [me, setMe] = useState<Account | null>();
  const [data, setData] = useState<Data>(empty);
  const [loading, setLoading] = useState(true);
  const [failure, setFailure] = useState("");
  const [revision, setRevision] = useState(0);
  const [dialog, setDialog] = useState<DialogConfig | null>(null);
  const [toast, setToast] = useState("");
  const [inviteLink, setInviteLink] = useState("");
  const [search, setSearch] = useState("");
  const [filter, setFilter] = useState("ACTIVE");
  const [inviteToken, setInviteToken] = useState("");
  const refresh = () => setRevision((r) => r + 1);
  useEffect(() => {
    const controller = new AbortController();
    api<Account>("/me", "GET", undefined, controller.signal)
      .then(setMe)
      .catch((err) => {
        if (err.name !== "AbortError") {
          setMe(null);
          if (!(err instanceof ApiError && err.status === 401))
            setFailure(err.message);
        }
      });
    return () => controller.abort();
  }, []);
  useEffect(() => {
    if (pathname === "/invite") setInviteToken(window.location.hash.slice(1));
    setDialog(null);
    setSearch("");
  }, [pathname]);
  useEffect(() => {
    if (!me) return;
    const controller = new AbortController(),
      signal = controller.signal;
    setLoading(true);
    setFailure("");
    (async () => {
      const workspaces = await all<Workspace>("/workspaces", signal);
      if (!wid) {
        setData({ ...empty, key: pathname, workspaces });
        if (pathname !== "/invite" && workspaces.length)
          router.replace(`/w/${workspaces[0].id}/projects`);
        return;
      }
      const workspace = await api<Workspace>(
        `/workspaces/${wid}`,
        "GET",
        undefined,
        signal,
      );
      const next: Data = { ...empty, key: pathname, workspaces, workspace };
      if (pid) {
        next.project = await api<Project>(
          `/projects/${pid}`,
          "GET",
          undefined,
          signal,
        );
        if (next.project.workspaceId !== wid)
          throw new Error("项目不属于当前工作空间");
        [next.members, next.milestones] = await Promise.all([
          all<Member>(`/projects/${pid}/members`, signal),
          all<Milestone>(`/projects/${pid}/milestones`, signal),
        ]);
        if (tab === "members") {
          next.changes = await all<Change>(
            `/projects/${pid}/membership-changes`,
            signal,
          );
          if (next.project.role === "MANAGER")
            next.candidates = await all<Member>(
              `/projects/${pid}/member-candidates`,
              signal,
            );
        }
        if (tab === "audit")
          next.audit = await all<Audit>(`/projects/${pid}/audit`, signal);
      } else if (tab === "members") {
        next.changes = await all<Change>(
          `/workspaces/${wid}/membership-changes`,
          signal,
        );
        if (workspace.role === "ADMIN")
          [next.members, next.invitations] = await Promise.all([
            all<Member>(`/workspaces/${wid}/members`, signal),
            all<Invitation>(`/workspaces/${wid}/invitations`, signal),
          ]);
      } else if (tab === "audit") {
        next.audit = await all<Audit>(`/workspaces/${wid}/audit`, signal);
      } else {
        next.projects = await all<Project>(
          `/workspaces/${wid}/projects`,
          signal,
        );
      }
      if (!signal.aborted) setData(next);
    })()
      .catch((err) => {
        if (err.name !== "AbortError") {
          setFailure(err.message);
          setData({ ...empty, key: pathname });
          if (err instanceof ApiError && err.status === 401) setMe(null);
        }
      })
      .finally(() => {
        if (!signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [me, wid, pid, tab, pathname, revision, router]);
  useEffect(() => {
    if (!toast) return;
    const timer = setTimeout(() => setToast(""), 5000);
    return () => clearTimeout(timer);
  }, [toast]);
  const ready = data.key === pathname && !loading;
  const workspace = ready ? data.workspace : undefined;
  const project = ready ? data.project : undefined;
  const manager = project?.role === "MANAGER",
    admin = workspace?.role === "ADMIN",
    writable = manager && project?.status === "ACTIVE";
  const base = pid ? `/projects/${pid}` : `/workspaces/${wid}`;
  function open(config: DialogConfig) {
    setDialog(config);
  }
  function action(
    title: string,
    path: string,
    version: number,
    fields: Field[] = [reason],
    extra: Record<string, unknown> = {},
  ) {
    open({
      title,
      fields,
      action: (v, key) =>
        api(path, "POST", { ...extra, ...v, version }, undefined, key),
    });
  }
  function createWorkspace() {
    open({
      title: "创建工作空间",
      description: "一个空间，一群伙伴，一个共同的方向。",
      fields: [
        { name: "name", label: "空间名称", required: true, maxLength: 100 },
      ],
      action: (v, key) =>
        api<Workspace>("/workspaces", "POST", v, undefined, key),
      onSuccess: (result) =>
        router.push(`/w/${(result as Workspace).id}/projects`),
    });
  }
  function projectForm(p?: Project) {
    let version = p?.version;
    const fields: Field[] = [
      { name: "name", label: "项目名称", value: p?.name, required: true },
      {
        name: "goal",
        label: "项目目标",
        type: "textarea",
        value: p?.goal,
        required: true,
      },
      {
        name: "background",
        label: "项目背景",
        type: "textarea",
        value: p?.background ?? "",
      },
      {
        name: "scope",
        label: "项目范围",
        type: "textarea",
        value: p?.scope ?? "",
      },
      {
        name: "startDate",
        label: "开始日期",
        type: "date",
        value: p?.startDate ?? "",
      },
      {
        name: "endDate",
        label: "结束日期",
        type: "date",
        value: p?.endDate ?? "",
      },
      {
        name: "timezone",
        label: "项目时区",
        value: p?.timezone ?? "Asia/Shanghai",
        required: true,
        hint: "使用 IANA 时区，如 Asia/Shanghai、Europe/London、UTC。",
      },
    ];
    open({
      title: p ? "编辑项目" : "开始一个新项目",
      fields,
      latest: p ? () => api(`/projects/${p.id}`) : undefined,
      rebase: p
        ? (latest) => {
            version = (latest as Project).version;
          }
        : undefined,
      action: (v, key) =>
        api(
          p ? `/projects/${p.id}` : `/workspaces/${wid}/projects`,
          p ? "PATCH" : "POST",
          {
            ...v,
            background: v.background || null,
            scope: v.scope || null,
            startDate: v.startDate || null,
            endDate: v.endDate || null,
            ...(p ? { version } : {}),
          },
          undefined,
          key,
        ),
      onSuccess: (result) => {
        if (!p) router.push(`/w/${wid}/p/${(result as Project).id}`);
      },
    });
  }
  function milestoneForm(m?: Milestone) {
    let version = m?.version;
    open({
      title: m ? "编辑里程碑" : "添加里程碑",
      fields: [
        { name: "title", label: "里程碑名称", required: true, value: m?.title },
        {
          name: "goal",
          label: "阶段目标",
          type: "textarea",
          value: m?.goal ?? "",
        },
        {
          name: "dueDate",
          label: "截止日期",
          type: "date",
          value: m?.dueDate ?? "",
        },
        {
          name: "completionCriteria",
          label: "完成条件",
          type: "textarea",
          required: true,
          value: m?.completionCriteria,
        },
      ],
      latest: m
        ? () =>
            all<Milestone>(`${base}/milestones`).then((rows) =>
              rows.find((row) => row.id === m.id),
            )
        : undefined,
      rebase: m
        ? (latest) => {
            version = (latest as Milestone).version;
          }
        : undefined,
      action: (v, key) =>
        api(
          `${base}/milestones${m ? `/${m.id}` : ""}`,
          m ? "PATCH" : "POST",
          {
            ...v,
            goal: v.goal || null,
            dueDate: v.dueDate || null,
            ...(m ? { version } : {}),
          },
          undefined,
          key,
        ),
    });
  }
  function memberRole(m: Member) {
    open({
      title: "调整成员角色",
      description: "降权会先创建交接清单，确认后才会生效。",
      fields: [
        {
          name: "role",
          label: "目标角色",
          type: "select",
          value: m.role,
          required: true,
          options: pid
            ? projectRoles
            : ["ADMIN", "MEMBER"].map((value) => ({
                value,
                label: roles[value],
              })),
        },
      ],
      action: (v, key) => {
        const rank = (role: string) =>
          ["VIEWER", "CONTRIBUTOR", "MANAGER"].indexOf(role);
        const downgrade = pid
          ? rank(v.role) < rank(m.role)
          : m.role === "ADMIN" && v.role === "MEMBER";
        return downgrade
          ? api(
              `${base}/membership-changes`,
              "POST",
              {
                targetId: m.accountId,
                changeType: "DOWNGRADE",
                targetRole: v.role,
              },
              undefined,
              key,
            )
          : api(`${base}/members/${m.accountId}`, "PATCH", {
              role: v.role,
              version: m.version,
            });
      },
    });
  }
  function removeMember(id: string) {
    open({
      title: id === me?.id ? "申请退出" : "发起成员移除",
      description: "先检查成员职责。交接确认完成前，成员仍保留当前访问权限。",
      fields: [],
      submit: "生成交接清单",
      action: (_, key) =>
        api(
          `${base}/membership-changes`,
          "POST",
          { targetId: id, changeType: "REMOVE" },
          undefined,
          key,
        ),
    });
  }
  function editPlan(c: Change) {
    const fields: Field[] = [];
    if (c.plan?.ownerId === c.targetId)
      fields.push({
        name: "newOwnerId",
        label: "接任项目负责人",
        type: "select",
        required: true,
        value: c.plan.newOwnerId,
        options: memberOptions(
          data.members.filter(
            (m) => m.role === "MANAGER" && m.accountId !== c.targetId,
          ),
        ),
      });
    Object.entries(c.plan?.responsibilities ?? {}).forEach(([module, duties]) =>
      duties.forEach((duty) =>
        fields.push({
          name: `${module}/${duty.id}`,
          label: duty.label,
          type: "select",
          required: true,
          value: c.plan?.assignments[`${module}/${duty.id}`] ?? "",
          options: [
            ...(duty.allowUnassigned
              ? [{ value: "UNASSIGNED", label: "明确设为未指派" }]
              : []),
            ...memberOptions(
              data.members.filter(
                (m) => m.role !== "VIEWER" && m.accountId !== c.targetId,
              ),
            ),
          ],
        }),
      ),
    );
    open({
      title: "编辑交接方案",
      description: "保存时将重新读取当前职责，并清除此前确认。",
      fields,
      latest: () => api(`${base}/membership-changes/${c.id}`),
      action: (v) =>
        api(`${base}/membership-changes/${c.id}`, "PATCH", {
          version: c.version,
          ...(v.newOwnerId ? { newOwnerId: v.newOwnerId } : {}),
          assignments: Object.fromEntries(
            Object.entries(v)
              .filter(([key]) => key !== "newOwnerId")
              .map(([key, value]) => [
                key,
                value === "UNASSIGNED" ? null : value,
              ]),
          ),
        }),
    });
  }
  const changes = () => (
    <section className="panel">
      <div className="section-heading">
        <div>
          <p className="eyebrow">RESPONSIBILITY & CONTINUITY</p>
          <h2>职责交接</h2>
        </div>
        <span className="count">
          {data.changes.filter((c) => c.status === "PENDING").length} 项待处理
        </span>
      </div>
      {!data.changes.length ? (
        <p className="muted compact-empty">
          暂无交接事项。团队的每一份责任，都有归属。
        </p>
      ) : (
        data.changes.map((c) => (
          <div className="change-row" key={c.id}>
            <div>
              <strong>
                {data.members.find((m) => m.accountId === c.targetId)?.email ??
                  (me?.id === c.targetId
                    ? me.email
                    : `成员 ${c.targetId.slice(0, 8)}`)}
              </strong>
              <p className="muted">
                {c.changeType === "REMOVE"
                  ? "退出 / 移除"
                  : `降权为${roles[c.targetRole ?? ""]}`}{" "}
                · {statuses[c.status]}
                {c.plan?.approved ? " · 本项目已确认" : ""}
              </p>
              {c.projects?.map((part) => (
                <p key={part.projectId} className="handover-status">
                  {part.approved ? <Check size={14} /> : <Circle size={14} />}{" "}
                  项目 {part.projectId.slice(0, 8)} ·{" "}
                  {part.approved ? "已确认" : "等待项目经理确认"}
                </p>
              ))}
            </div>
            {c.status === "PENDING" && (pid ? manager : admin) && (
              <div className="row-actions">
                {pid ? (
                  <button
                    className="secondary small"
                    onClick={() => editPlan(c)}
                  >
                    编辑方案
                  </button>
                ) : (
                  <button
                    className="secondary small"
                    onClick={() =>
                      open({
                        title: "刷新交接清单",
                        description:
                          "将纳入最新成员与项目职责，所有项目需要重新确认。",
                        fields: [],
                        action: () =>
                          api(`${base}/membership-changes/${c.id}`, "PATCH", {
                            version: c.version,
                            refresh: true,
                          }),
                      })
                    }
                  >
                    刷新清单
                  </button>
                )}
                <button
                  className="small"
                  onClick={() =>
                    action(
                      pid ? "确认项目交接" : "确认空间成员变更",
                      `${base}/membership-changes/${c.id}/confirm`,
                      c.version,
                    )
                  }
                >
                  确认交接
                </button>
              </div>
            )}
          </div>
        ))
      )}
    </section>
  );
  const memberTable = () => (
    <div className="member-table">
      {data.members.map((m) => (
        <div className="member-row" key={m.id}>
          <span className="avatar">{m.email[0].toUpperCase()}</span>
          <div className="member-identity">
            <strong>{m.email}</strong>
            <small>
              {m.accountId === me?.id ? "你" : "团队成员"}
              {m.accountId === project?.ownerId ? " · 项目负责人" : ""}
            </small>
          </div>
          <span className="badge subtle">{roles[m.role]}</span>
          {(pid ? manager : admin) && (
            <div className="row-actions">
              {(!pid || project?.status === "ACTIVE") && (
                <button className="text-button" onClick={() => memberRole(m)}>
                  调整角色
                </button>
              )}
              <button
                className="text-button danger"
                onClick={() => removeMember(m.accountId)}
              >
                移除
              </button>
            </div>
          )}
        </div>
      ))}
    </div>
  );

  if (me === undefined)
    return (
      <main className="center-screen">
        <LoaderCircle className="spin" />
        <p>正在连接工作空间…</p>
      </main>
    );
  if (me === null)
    return (
      <Auth
        done={(account) => {
          setMe(account);
          refresh();
        }}
      />
    );
  return (
    <div className="app-shell">
      <aside className="sidebar">
        <Link className="brand" href="/">
          <span className="brand-mark">序</span>
          <span>
            项目协作<small>PROJECT WORKSPACE</small>
          </span>
        </Link>
        <label className="workspace-select">
          <span>当前工作空间</span>
          <select
            aria-label="切换工作空间"
            value={wid ?? ""}
            onChange={(e) => {
              setInviteLink("");
              router.push(`/w/${e.target.value}/projects`);
            }}
          >
            <option value="" disabled>
              选择工作空间
            </option>
            {data.workspaces.map((w) => (
              <option key={w.id} value={w.id}>
                {w.name}
              </option>
            ))}
          </select>
        </label>
        <button className="new-workspace" onClick={createWorkspace}>
          <Plus size={15} />
          创建工作空间
        </button>
        <div className="nav-label">工作台</div>
        <nav aria-label="主导航">
          <Link
            className={tab === "projects" || pid ? "active" : ""}
            href={wid ? `/w/${wid}/projects` : "/"}
          >
            <FolderKanban size={19} />
            项目空间
          </Link>
          {wid && (
            <>
              <Link
                className={!pid && tab === "members" ? "active" : ""}
                href={`/w/${wid}/members`}
              >
                <Users size={19} />
                空间成员
              </Link>
              {admin && (
                <Link
                  className={tab === "audit" && !pid ? "active" : ""}
                  href={`/w/${wid}/audit`}
                >
                  <History size={19} />
                  空间审计
                </Link>
              )}
            </>
          )}
        </nav>
        <div className="sidebar-note">
          <Layers3 size={24} />
          <p>
            目标清晰，
            <br />
            协作才能更进一步。
          </p>
          <span>组织与项目管理 / M01</span>
        </div>
        <div className="account">
          <span className="avatar">{me.email[0].toUpperCase()}</span>
          <span className="account-email" title={me.email}>
            {me.email}
          </span>
          <button
            aria-label="退出登录"
            className="icon-button"
            onClick={async () => {
              try {
                await api("/auth/logout", "POST", {});
                setMe(null);
                setData(empty);
                setInviteLink("");
              } catch (e) {
                setToast((e as Error).message);
              }
            }}
          >
            <LogOut size={17} />
          </button>
        </div>
      </aside>
      <div className="main-shell">
        <header className="topbar">
          <div className="breadcrumbs">
            <span>{workspace?.name ?? "工作空间"}</span>
            <ChevronRight size={14} />
            <span>
              {project?.name ??
                (tab === "members"
                  ? "空间成员"
                  : tab === "audit"
                    ? "变更记录"
                    : "项目空间")}
            </span>
          </div>
          <span className="secure-label">
            <ShieldCheck size={15} />
            私有协作空间
          </span>
        </header>
        <div className="mobile-nav">
          <select
            aria-label="移动端切换工作空间"
            value={wid ?? ""}
            onChange={(e) => router.push(`/w/${e.target.value}/projects`)}
          >
            <option value="" disabled>
              选择工作空间
            </option>
            {data.workspaces.map((w) => (
              <option value={w.id} key={w.id}>
                {w.name}
              </option>
            ))}
          </select>
          <button className="secondary small" onClick={createWorkspace}>
            <Plus size={14} />
            空间
          </button>
          {wid && <Link href={`/w/${wid}/members`}>空间成员</Link>}
          <button
            className="icon-button"
            aria-label="移动端退出登录"
            onClick={async () => {
              try {
                await api("/auth/logout", "POST", {});
                setMe(null);
                setData(empty);
              } catch (e) {
                setToast((e as Error).message);
              }
            }}
          >
            <LogOut size={16} />
          </button>
        </div>
        <main className="workspace-main">
          {pathname === "/invite" ? (
            <section className="welcome-panel">
              <p className="eyebrow">YOU’RE INVITED</p>
              <h1>加入团队，一起向前。</h1>
              <p className="muted">
                以 {me.email} 接受邀请。加入空间后，项目经理可以邀请你参与项目。
              </p>
              <button
                disabled={!inviteToken || loading}
                onClick={async () => {
                  try {
                    const w = await api<Workspace>(
                      "/invitations/accept",
                      "POST",
                      { token: inviteToken },
                    );
                    setInviteToken("");
                    router.replace(`/w/${w.id}/projects`);
                    refresh();
                  } catch (e) {
                    setFailure((e as Error).message);
                  }
                }}
              >
                接受邀请
                <ArrowRight size={16} />
              </button>
              {!inviteToken && (
                <p className="muted">
                  邀请链接不完整，请向管理员获取新的链接。
                </p>
              )}
              {failure && (
                <div className="error" role="alert">
                  {failure}
                </div>
              )}
            </section>
          ) : loading || data.key !== pathname ? (
            <div className="loading-state">
              <LoaderCircle className="spin" />
              <p>正在加载当前空间…</p>
            </div>
          ) : failure ? (
            <div className="empty-state">
              <ShieldCheck size={38} />
              <h2>暂时无法打开这里</h2>
              <p>{failure}</p>
              <button className="secondary" onClick={refresh}>
                重新加载
              </button>
            </div>
          ) : !workspace ? (
            <section className="welcome-panel">
              <p className="eyebrow">A NEW BEGINNING</p>
              <h1>从一个共同的目标开始。</h1>
              <p className="muted">
                创建你的第一个工作空间，邀请伙伴，启动项目。
              </p>
              <button onClick={createWorkspace}>
                <Plus size={18} />
                创建工作空间
              </button>
            </section>
          ) : project ? (
            <>
              <Link className="back-link" href={`/w/${wid}/projects`}>
                <ArrowDownLeft size={15} />
                返回项目空间
              </Link>
              <div className="page-heading">
                <div>
                  <p className="eyebrow">
                    PROJECT / {project.id.slice(0, 6).toUpperCase()}
                  </p>
                  <h1>
                    {project.name}
                    <span
                      className={`badge ${project.status === "ACTIVE" ? "green" : ""}`}
                    >
                      {statuses[project.status]}
                    </span>
                  </h1>
                  <p className="muted">
                    {roles[project.role]} · {project.timezone}
                  </p>
                </div>
                {writable && (
                  <button
                    className="secondary"
                    onClick={() => projectForm(project)}
                  >
                    <Settings2 size={16} />
                    项目设置
                  </button>
                )}
              </div>
              <nav className="tabs" aria-label="项目导航">
                {[
                  {
                    id: "overview",
                    label: "项目概览",
                    icon: <FolderKanban size={16} />,
                  },
                  {
                    id: "milestones",
                    label: "里程碑",
                    icon: <Flag size={16} />,
                  },
                  {
                    id: "members",
                    label: "项目成员与交接",
                    icon: <Users size={16} />,
                  },
                  {
                    id: "audit",
                    label: "变更记录",
                    icon: <History size={16} />,
                  },
                ].map((t) => (
                  <Link
                    key={t.id}
                    href={`/w/${wid}/p/${pid}/${t.id}`}
                    className={tab === t.id ? "selected" : ""}
                  >
                    {t.icon}
                    {t.label}
                  </Link>
                ))}
              </nav>
              {project.status === "ARCHIVED" && (
                <div className="archive-banner">
                  <Archive size={18} />
                  <span>项目已归档，可查看历史内容和办理必要交接。</span>
                  {manager && (
                    <button
                      className="text-button"
                      onClick={() =>
                        action("恢复项目", `${base}/restore`, project.version)
                      }
                    >
                      恢复协作
                    </button>
                  )}
                </div>
              )}
              {tab === "overview" ? (
                <>
                  <section className="project-overview">
                    <article className="goal-panel">
                      <p className="eyebrow">OUR SHARED GOAL</p>
                      <h2>共同目标</h2>
                      <p className="goal-text">{project.goal}</p>
                      <div className="goal-footer">
                        <Flag size={17} />
                        让每一次行动，都对齐这个方向。
                      </div>
                    </article>
                    <aside className="facts">
                      <dl>
                        <div>
                          <dt>项目负责人</dt>
                          <dd>
                            {data.members.find(
                              (m) => m.accountId === project.ownerId,
                            )?.email ?? "—"}
                          </dd>
                        </div>
                        <div>
                          <dt>项目周期</dt>
                          <dd>
                            {date(project.startDate)} — {date(project.endDate)}
                          </dd>
                        </div>
                        <div>
                          <dt>协作成员</dt>
                          <dd>{data.members.length} 位</dd>
                        </div>
                        <div>
                          <dt>里程碑</dt>
                          <dd>
                            {
                              data.milestones.filter(
                                (m) => m.status === "COMPLETED",
                              ).length
                            }{" "}
                            / {data.milestones.length} 已确认完成
                          </dd>
                        </div>
                      </dl>
                    </aside>
                  </section>
                  <section className="two-columns">
                    <article className="panel prose">
                      <p className="eyebrow">CONTEXT</p>
                      <h2>项目背景</h2>
                      <p>
                        {project.background ||
                          "尚未填写背景，让团队了解我们为什么出发。"}
                      </p>
                    </article>
                    <article className="panel prose">
                      <p className="eyebrow">BOUNDARIES</p>
                      <h2>项目范围</h2>
                      <p>
                        {project.scope ||
                          "尚未定义范围，明确要做什么，也明确边界。"}
                      </p>
                    </article>
                  </section>
                  {manager && (
                    <section className="lifecycle-panel">
                      <div>
                        <h3>项目生命周期</h3>
                        <p className="muted">
                          归档保留全部历史，恢复后可以继续协作。
                        </p>
                      </div>
                      <div className="row-actions">
                        <button
                          className="secondary"
                          onClick={() =>
                            action(
                              "转交项目负责人",
                              `${base}/transfer-owner`,
                              project.version,
                              [
                                {
                                  name: "newOwnerId",
                                  label: "接任负责人",
                                  required: true,
                                  type: "select",
                                  options: memberOptions(
                                    data.members.filter(
                                      (m) =>
                                        m.role === "MANAGER" &&
                                        m.accountId !== project.ownerId,
                                    ),
                                  ),
                                },
                                reason,
                              ],
                            )
                          }
                        >
                          转交负责人
                        </button>
                        <button
                          className="secondary"
                          onClick={() =>
                            action(
                              project.status === "ACTIVE"
                                ? "归档项目"
                                : "恢复项目",
                              `${base}/${project.status === "ACTIVE" ? "archive" : "restore"}`,
                              project.version,
                            )
                          }
                        >
                          <Archive size={16} />
                          {project.status === "ACTIVE"
                            ? "归档项目"
                            : "恢复项目"}
                        </button>
                      </div>
                    </section>
                  )}
                </>
              ) : tab === "milestones" ? (
                <section className="panel">
                  <div className="section-heading">
                    <div>
                      <p className="eyebrow">ONE STEP AT A TIME</p>
                      <h2>每一步，都有明确的抵达</h2>
                    </div>
                    {writable && (
                      <button onClick={() => milestoneForm()}>
                        <Plus size={16} />
                        添加里程碑
                      </button>
                    )}
                  </div>
                  {!data.milestones.length ? (
                    <Empty
                      title="为项目设定第一个里程碑"
                      text="定义阶段目标、截止日期与完成条件，让共同目标更具体。"
                    />
                  ) : (
                    <div className="milestone-list">
                      {[...data.milestones]
                        .sort((a, b) =>
                          (a.dueDate ?? "9999").localeCompare(
                            b.dueDate ?? "9999",
                          ),
                        )
                        .map((m, i) => (
                          <article className="milestone" key={m.id}>
                            <div
                              className={`milestone-dot ${m.status === "COMPLETED" ? "done" : ""}`}
                            >
                              {m.status === "COMPLETED" ? (
                                <Check size={18} />
                              ) : (
                                String(i + 1).padStart(2, "0")
                              )}
                            </div>
                            <div className="milestone-body">
                              <div className="milestone-title">
                                <h3>{m.title}</h3>
                                <span
                                  className={`badge ${m.status === "COMPLETED" ? "green" : "subtle"}`}
                                >
                                  {m.status === "COMPLETED"
                                    ? "已完成"
                                    : "计划中"}
                                </span>
                                <time>{date(m.dueDate)}</time>
                              </div>
                              {m.goal && <p>{m.goal}</p>}
                              <div className="criteria">
                                <small>完成条件</small>
                                <p>{m.completionCriteria}</p>
                              </div>
                              {m.completionNote && (
                                <div className="completion-note">
                                  <CheckCircle2 size={16} />
                                  <span>{m.completionNote}</span>
                                </div>
                              )}
                              {writable && (
                                <div className="row-actions">
                                  {m.status === "PLANNED" ? (
                                    <>
                                      <button
                                        className="text-button"
                                        onClick={() => milestoneForm(m)}
                                      >
                                        编辑
                                      </button>
                                      <button
                                        className="secondary small"
                                        onClick={() =>
                                          action(
                                            "确认里程碑完成",
                                            `${base}/milestones/${m.id}/complete`,
                                            m.version,
                                            [
                                              {
                                                name: "completionNote",
                                                label: "完成依据",
                                                type: "textarea",
                                                required: true,
                                              },
                                              reason,
                                            ],
                                          )
                                        }
                                      >
                                        确认完成
                                      </button>
                                    </>
                                  ) : (
                                    <button
                                      className="text-button"
                                      onClick={() =>
                                        action(
                                          "重开里程碑",
                                          `${base}/milestones/${m.id}/reopen`,
                                          m.version,
                                        )
                                      }
                                    >
                                      重开里程碑
                                    </button>
                                  )}
                                </div>
                              )}
                            </div>
                          </article>
                        ))}
                    </div>
                  )}
                </section>
              ) : tab === "members" ? (
                <>
                  <section className="panel">
                    <div className="section-heading">
                      <div>
                        <p className="eyebrow">THE PEOPLE BEHIND THE PROJECT</p>
                        <h2>
                          项目成员{" "}
                          <span className="count">{data.members.length}</span>
                        </h2>
                      </div>
                      {writable && (
                        <button
                          onClick={() =>
                            open({
                              title: "添加项目成员",
                              description: "仅可添加当前空间内的有效成员。",
                              fields: [
                                {
                                  name: "accountId",
                                  label: "空间成员",
                                  type: "select",
                                  options: memberOptions(data.candidates),
                                  required: true,
                                },
                                {
                                  name: "role",
                                  label: "项目角色",
                                  type: "select",
                                  options: projectRoles,
                                  value: "CONTRIBUTOR",
                                  required: true,
                                },
                              ],
                              action: (v, key) =>
                                api(
                                  `${base}/members`,
                                  "POST",
                                  v,
                                  undefined,
                                  key,
                                ),
                            })
                          }
                        >
                          <Plus size={16} />
                          添加成员
                        </button>
                      )}
                    </div>
                    {memberTable()}
                    <button
                      className="text-button danger leave"
                      onClick={() => removeMember(me.id)}
                    >
                      申请退出此项目
                    </button>
                  </section>
                  {changes()}
                </>
              ) : tab === "audit" ? (
                <AuditList items={data.audit} timezone={project.timezone} />
              ) : (
                <Empty title="页面不存在" text="请选择上方的项目页面。" />
              )}
            </>
          ) : tab === "members" ? (
            <>
              <div className="page-heading">
                <div>
                  <p className="eyebrow">PEOPLE & PERMISSIONS</p>
                  <h1>空间成员</h1>
                  <p className="muted">邀请伙伴加入，建立清晰的协作关系。</p>
                </div>
                {admin && (
                  <button
                    onClick={() =>
                      open({
                        title: "邀请新成员",
                        description:
                          "请先与账号持有者线下核验身份。邀请有效期为 7 天，加入后默认为空间成员。",
                        fields: [
                          {
                            name: "email",
                            label: "已注册账号的邮箱",
                            type: "email",
                            required: true,
                            maxLength: 254,
                          },
                          {
                            name: "identityVerified",
                            label: "我已线下核验该账号持有者的身份",
                            type: "checkbox",
                            required: true,
                          },
                        ],
                        action: (v, key) =>
                          api(
                            `${base}/invitations`,
                            "POST",
                            {
                              email: v.email,
                              identityVerified: v.identityVerified === "true",
                            },
                            undefined,
                            key,
                          ),
                        onSuccess: (result) => {
                          const r = result as { invitationUrl?: string };
                          if (r.invitationUrl) setInviteLink(r.invitationUrl);
                          else
                            setToast(
                              "邀请已创建。链接仅首次展示，如已遗失请撤销后重建。",
                            );
                        },
                      })
                    }
                  >
                    <Plus size={16} />
                    邀请成员
                  </button>
                )}
              </div>
              {inviteLink && (
                <div className="invite-result">
                  <div>
                    <strong>邀请已创建，请复制链接发给对方</strong>
                    <code>{inviteLink}</code>
                  </div>
                  <button
                    className="secondary"
                    onClick={async () => {
                      try {
                        await navigator.clipboard.writeText(inviteLink);
                        setToast("邀请链接已复制");
                      } catch {
                        setToast("复制失败，请手动选中链接复制");
                      }
                    }}
                  >
                    <Copy size={15} />
                    复制
                  </button>
                  <button
                    className="icon-button"
                    aria-label="关闭邀请链接"
                    onClick={() => setInviteLink("")}
                  >
                    <X size={16} />
                  </button>
                </div>
              )}
              <section className="panel">
                {admin ? (
                  memberTable()
                ) : (
                  <p className="muted compact-empty">
                    你是此空间的成员。完整成员名册由空间管理员管理，项目内成员可在项目中查看。
                  </p>
                )}
                <button
                  className="text-button danger leave"
                  onClick={() => removeMember(me.id)}
                >
                  申请退出此空间
                </button>
              </section>
              {admin && (
                <section className="panel">
                  <div className="section-heading">
                    <h2>邀请记录</h2>
                  </div>
                  {!data.invitations.length ? (
                    <p className="muted compact-empty">暂无邀请记录</p>
                  ) : (
                    data.invitations.map((i) => (
                      <div className="invitation-row" key={i.id}>
                        <strong>{i.email}</strong>
                        <span className="muted">{date(i.expiresAt)} 到期</span>
                        <span className="badge subtle">
                          {statuses[i.status]}
                        </span>
                        {i.status === "PENDING" && (
                          <button
                            className="text-button danger"
                            onClick={() =>
                              action(
                                "撤销邀请",
                                `${base}/invitations/${i.id}/revoke`,
                                i.version,
                                [],
                              )
                            }
                          >
                            撤销
                          </button>
                        )}
                      </div>
                    ))
                  )}
                </section>
              )}
              {changes()}
            </>
          ) : tab === "audit" ? (
            <>
              <div className="page-heading">
                <div>
                  <p className="eyebrow">TRACEABLE COLLABORATION</p>
                  <h1>空间变更记录</h1>
                  <p className="muted">关键决策与成员变化，都有迹可循。</p>
                </div>
              </div>
              <AuditList items={data.audit} timezone="Asia/Shanghai" />
            </>
          ) : (
            <>
              <div className="page-heading">
                <div>
                  <p className="eyebrow">MAKE ROOM FOR WHAT MATTERS</p>
                  <h1>
                    项目空间<span className="heading-dot">.</span>
                  </h1>
                  <p className="muted">把共同的目标，变成有序的行动。</p>
                </div>
                <div className="row-actions">
                  {admin && (
                    <button
                      aria-label="空间设置"
                      className="secondary"
                      onClick={() =>
                        open({
                          title: "空间设置",
                          fields: [
                            {
                              name: "name",
                              label: "空间名称",
                              value: workspace.name,
                              required: true,
                              maxLength: 100,
                            },
                          ],
                          latest: () => api(`/workspaces/${wid}`),
                          action: (v) =>
                            api(`/workspaces/${wid}`, "PATCH", {
                              ...v,
                              version: workspace.version,
                            }),
                        })
                      }
                    >
                      <Settings2 size={16} />
                    </button>
                  )}
                  <button onClick={() => projectForm()}>
                    <Plus size={18} />
                    新建项目
                  </button>
                </div>
              </div>
              <section className="workspace-banner">
                <div>
                  <span className="banner-index">01 — YOUR NEXT CHAPTER</span>
                  <h2>
                    方向一致，
                    <br />
                    <em>每一步都有意义。</em>
                  </h2>
                  <p>这里是团队共同目标的起点。</p>
                </div>
                <div className="banner-graphic" aria-hidden="true">
                  <div className="graphic-ring ring-one" />
                  <div className="graphic-ring ring-two" />
                  <div className="graphic-ring ring-three" />
                  <ArrowRight size={58} />
                </div>
                <div className="banner-stat">
                  <strong>
                    {data.projects
                      .filter((p) => p.status === "ACTIVE")
                      .length.toString()
                      .padStart(2, "0")}
                  </strong>
                  <span>进行中的项目</span>
                </div>
              </section>
              <div className="project-toolbar">
                <div className="filter-tabs">
                  <button
                    className={filter === "ACTIVE" ? "selected" : ""}
                    onClick={() => setFilter("ACTIVE")}
                  >
                    进行中{" "}
                    <span>
                      {
                        data.projects.filter((p) => p.status === "ACTIVE")
                          .length
                      }
                    </span>
                  </button>
                  <button
                    className={filter === "ARCHIVED" ? "selected" : ""}
                    onClick={() => setFilter("ARCHIVED")}
                  >
                    已归档{" "}
                    <span>
                      {
                        data.projects.filter((p) => p.status === "ARCHIVED")
                          .length
                      }
                    </span>
                  </button>
                </div>
                <label className="search">
                  <Search size={17} />
                  <input
                    aria-label="搜索项目"
                    placeholder="搜索项目名称…"
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                  />
                </label>
              </div>
              {!data.projects.filter(
                (p) =>
                  p.status === filter &&
                  p.name.toLowerCase().includes(search.toLowerCase()),
              ).length ? (
                <Empty
                  title={
                    search
                      ? "没有找到匹配的项目"
                      : filter === "ARCHIVED"
                        ? "暂无归档项目"
                        : "新的目标，值得一个新的开始"
                  }
                  text={
                    search ? "试试其他关键词。" : "你加入的项目会显示在这里。"
                  }
                />
              ) : (
                <div className="project-grid">
                  {data.projects
                    .filter(
                      (p) =>
                        p.status === filter &&
                        p.name.toLowerCase().includes(search.toLowerCase()),
                    )
                    .map((p, i) => (
                      <Link
                        className="project-card"
                        href={`/w/${wid}/p/${p.id}`}
                        key={p.id}
                      >
                        <div className="project-card-top">
                          <span className={`project-icon tone-${i % 3}`}>
                            <FolderKanban size={23} />
                          </span>
                          <span
                            className={`badge ${p.status === "ACTIVE" ? "green" : ""}`}
                          >
                            {statuses[p.status]}
                          </span>
                        </div>
                        <h2>{p.name}</h2>
                        <p>{p.goal}</p>
                        <div className="project-card-footer">
                          <span>{roles[p.role]}</span>
                          <span>
                            {p.endDate ? `${date(p.endDate)} 截止` : "周期待定"}
                          </span>
                          <ArrowRight size={17} />
                        </div>
                      </Link>
                    ))}
                </div>
              )}
              <p className="privacy-note">
                <ShieldCheck size={14} />
                仅展示你已加入的项目。每个项目都有独立的成员与权限。
              </p>
            </>
          )}
        </main>
        <footer className="app-footer">
          <span>序 · 让协作有方向</span>
          <span>ORGANIZE. ALIGN. MOVE FORWARD.</span>
        </footer>
      </div>
      {dialog && (
        <FormDialog
          config={dialog}
          close={() => setDialog(null)}
          changed={() => {
            refresh();
            setToast("操作已完成");
          }}
        />
      )}
      {toast && (
        <div className="toast" role="status">
          <CheckCircle2 size={17} />
          {toast}
        </div>
      )}
    </div>
  );
}

function Empty({ title, text }: { title: string; text: string }) {
  return (
    <div className="empty-state">
      <FolderKanban size={34} strokeWidth={1.3} />
      <h2>{title}</h2>
      <p>{text}</p>
    </div>
  );
}
function AuditList({ items, timezone }: { items: Audit[]; timezone: string }) {
  const labels: Record<string, string> = {
    WorkspaceCreated: "创建空间",
    WorkspaceUpdated: "修改空间",
    InvitationCreated: "创建邀请",
    InvitationAccepted: "接受邀请",
    InvitationRevoked: "撤销邀请",
    ProjectCreated: "创建项目",
    ProjectUpdated: "修改项目",
    ProjectArchived: "归档项目",
    ProjectRestored: "恢复项目",
    ProjectOwnerTransferred: "转交负责人",
    ProjectMemberAdded: "添加项目成员",
    MemberRoleChanged: "调整成员角色",
    MemberRemoved: "移除成员",
    MilestoneChanged: "更新里程碑",
    MembershipChangeRequested: "发起成员变更",
    MembershipPlanUpdated: "更新交接方案",
    MembershipChangeConfirmed: "确认职责交接",
  };
  return (
    <section className="panel audit-panel">
      {!items.length ? (
        <Empty title="暂无变更记录" text="项目的关键变化将在这里留下记录。" />
      ) : (
        [...items]
          .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
          .map((a) => (
            <article className="audit-row" key={a.id}>
              <span className="audit-icon">
                <History size={17} />
              </span>
              <div>
                <h3>{labels[a.action] ?? a.action}</h3>
                <p>{a.reason ?? "—"}</p>
                <small className="muted">
                  操作者 {a.actorId.slice(0, 8)} ·{" "}
                  {new Intl.DateTimeFormat("zh-CN", {
                    dateStyle: "medium",
                    timeStyle: "short",
                    timeZone: timezone,
                  }).format(new Date(a.createdAt))}
                </small>
                <details>
                  <summary>查看变更内容</summary>
                  <pre>{JSON.stringify(JSON.parse(a.payload), null, 2)}</pre>
                </details>
              </div>
            </article>
          ))
      )}
    </section>
  );
}
