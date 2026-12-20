// 页面间共用的会话读取与请求封装：身份和 CSRF 令牌都来自服务端会话接口，刷新页面不会丢失。
let csrf = "";
const sessionEvents = typeof BroadcastChannel === "function" ? new BroadcastChannel("spm-session") : null;

function notifySessionChange() {
  sessionEvents?.postMessage("changed");
}

async function api(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (csrf) headers["X-CSRF-Token"] = csrf;
  if (options.json !== undefined) {
    headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(options.json);
  }
  try {
    const response = await fetch("/api/v1" + path, {
      ...options, headers, credentials: "same-origin", cache: "no-store"
    });
    const body = await response.json().catch(() => ({}));
    return { status: response.status, body };
  } catch {
    return { status: 0, body: { message: "网络连接中断，操作结果未确认。请检查网络后核实。" } };
  }
}

async function loadSession() {
  const result = await api("/auth/session");
  return result.body.data || null;
}

function notice(id, message, ok) {
  const el = document.getElementById(id);
  if (!el) return;
  el.textContent = message || "";
  el.className = "notice" + (ok === true ? " ok" : ok === false ? " err" : "");
}

function failMessage(result) {
  return result?.body?.message || "操作失败，请稍后重试";
}

const ROLE_LABEL = { STUDENT: "学生", TEACHER: "教师", ADMIN: "管理员" };
const STATUS_LABEL = { ACTIVE: "正常", PENDING: "待审核", REJECTED: "已驳回", DISABLED: "已禁用" };
