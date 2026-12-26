import { renderNav } from "/site/navigation.js";
const API_ROOT = "/api/v1";
const STORAGE_KEY = "spm.courseId";

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message || "请求失败");
    this.name = "ApiError";
    this.status = status;
    this.code = code || "REQUEST_FAILED";
  }
}

export async function api(path, options = {}) {
  const { method = "GET", body, csrf, signal, keepalive = false } = options;
  const multipart = body instanceof FormData;
  const headers = { Accept: "application/json" };
  if (body !== undefined && !multipart) headers["Content-Type"] = "application/json";
  if (csrf) headers["X-CSRF-Token"] = csrf;
  let response;
  try {
    response = await fetch(API_ROOT + path, {
      method,
      headers,
      body: body === undefined || multipart ? body : JSON.stringify(body),
      keepalive,
      credentials: "same-origin",
      cache: "no-store",
      signal
    });
  } catch (error) {
    if (error?.name === "AbortError") throw error;
    throw new ApiError(0, "NETWORK_ERROR", "无法连接服务，请检查网络后重试");
  }
  let payload = null;
  try {
    payload = await response.json();
  } catch {
    throw new ApiError(response.status, "INVALID_RESPONSE", "服务返回了无法识别的数据");
  }
  if (!response.ok || payload?.code !== "OK") {
    throw new ApiError(response.status, payload?.code, payload?.message || "请求失败");
  }
  return payload.data;
}

export async function loadSession() {
  const data = await api("/auth/session");
  return data ? { account: data.account, csrfToken: data.csrfToken } : null;
}

export function getCourseId() {
  const fromQuery = Number(new URLSearchParams(location.search).get("courseId"));
  if (Number.isSafeInteger(fromQuery) && fromQuery > 0) return fromQuery;
  try {
    const stored = Number(localStorage.getItem(STORAGE_KEY));
    if (Number.isSafeInteger(stored) && stored > 0) return stored;
  } catch {
    // 隐私模式禁用本地存储时使用默认课程。
  }
  return 1001;
}

export function rememberCourseId(courseId) {
  try {
    localStorage.setItem(STORAGE_KEY, String(courseId));
  } catch {
    // 本地存储不可用不影响页面使用。
  }
}

export function replaceCourseInUrl(courseId) {
  const url = new URL(location.href);
  url.searchParams.set("courseId", String(courseId));
  history.replaceState(null, "", url);
}

export function courseUrl(page, courseId, hash = "") {
  const url = new URL("/announcements/" + page, location.origin);
  if (courseId) url.searchParams.set("courseId", String(courseId));
  if (hash) url.hash = hash;
  return url.pathname + url.search + url.hash;
}

export function formatTime(value) {
  if (!value) return "时间未记录";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  return new Intl.DateTimeFormat("zh-CN", {
    year: "numeric", month: "2-digit", day: "2-digit",
    hour: "2-digit", minute: "2-digit", hour12: false
  }).format(date);
}

export function roleLabel(role) {
  return { ADMIN: "管理员", TEACHER: "教师", STUDENT: "学生" }[role] || role || "访客";
}

export function statusLabel(status) {
  return { PUBLISHED: "已发布", OFFLINE: "已下线" }[status] || status || "未知";
}

export function node(tag, className = "", text = "") {
  const element = document.createElement(tag);
  if (className) element.className = className;
  if (text !== "") element.textContent = text;
  return element;
}

export function setMessage(host, message, kind = "info") {
  if (!host) return;
  host.replaceChildren();
  host.hidden = !message;
  host.className = message ? `notice ${kind}` : "notice";
  if (message) {
    const icon = node("span", "notice-icon", kind === "error" ? "!" : kind === "success" ? "✓" : "i");
    icon.setAttribute("aria-hidden", "true");
    host.append(icon, node("span", "", message));
  }
}

let toastTimer;
export function toast(message, kind = "info") {
  let host = document.getElementById("toast");
  if (!host) {
    host = node("div", "toast");
    host.id = "toast";
    host.setAttribute("role", "status");
    host.setAttribute("aria-live", "polite");
    document.body.append(host);
  }
  host.textContent = message;
  host.className = `toast visible ${kind}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { host.className = "toast"; }, 3200);
}

export function renderShell({ active = "home", courseId = 1001, session = null } = {}) {
  renderNav(active, session?.account, courseId);
  const footer = document.getElementById("site-footer");
  if (footer) {
    footer.className = "site-footer";
    footer.replaceChildren();
    const wrap = node("div", "shell footer-grid");
    const identity = node("div", "footer-identity");
    identity.append(node("strong", "", "SPM 在线学习"), node("p", "", "面向《项目过程管理》课程的协作学习平台。"));
    const links = node("div", "footer-links");
    const items = [
      ["帮助中心", courseUrl("help.html", courseId)],
      ["常见问题", courseUrl("help.html", courseId, "faq")],
      ["关于我们", courseUrl("help.html", courseId, "about")]
    ];
    for (const [label, href] of items) {
      const link = node("a", "", label);
      link.href = href;
      links.append(link);
    }
    wrap.append(identity, links);
    footer.append(wrap);
  }
}

export function closeOnBackdrop(dialog) {
  dialog.addEventListener("click", event => {
    if (event.target === dialog) dialog.close();
  });
}

// 公告维护页不能沿用另一标签页退出前的教师身份。
if (location.pathname.startsWith('/announcements/')) {
  const reset = () => { document.body.hidden = true; location.reload(); };
  if (typeof BroadcastChannel === 'function') new BroadcastChannel('spm-session').onmessage = reset;
  window.addEventListener('pageshow', e => { if (e.persisted) reset(); });
}
