// 页面间共用的会话读取与请求封装：身份和 CSRF 令牌都来自服务端会话接口，刷新页面不会丢失。
let csrf = "";
let account = null;

async function api(path, options = {}) {
  const headers = { ...(options.headers || {}) };
  if (csrf) headers["X-CSRF-Token"] = csrf;
  if (options.json !== undefined) {
    headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(options.json);
  }
  const response = await fetch("/api/v1" + path, {
    ...options, headers, credentials: "same-origin"
  });
  let body = {};
  try { body = await response.json(); } catch (_) { /* 非 JSON 响应 */ }
  return { status: response.status, body };
}

// 未登录时会话接口返回 data:null，据此把 account 与 csrf 一起重置。
async function loadSession() {
  try {
    const result = await api("/auth/session");
    const data = result.body.data;
    account = data?.account || null;
    csrf = data?.csrfToken || "";
  } catch (_) {
    account = null;
    csrf = "";
  }
  return account;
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
