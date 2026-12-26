import { renderNav, courseFromUrl, setCourse } from "/site/navigation.js";
// 作业与批改模块的公共请求封装：统一前缀、同源登录会话与 CSRF 令牌，并把错误整理成可读提示。

export class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

let csrfToken = "";
let currentAccount = null;
let sessionVersion = 0;

/** 读取当前登录会话（B 的 /auth/session）：刷新页面后可恢复账号与 CSRF 令牌。 */
export async function loadSession() {
  const version = ++sessionVersion;
  const previous = csrfToken;
  try {
    const data = await api("/api/v1/auth/session");
    if (version !== sessionVersion) return false;
    currentAccount = data?.account || null;
    csrfToken = data?.csrfToken || "";
  } catch (error) {
    if (version !== sessionVersion || error.status !== 401) return false;
    currentAccount = null;
    csrfToken = "";
  }
  return csrfToken !== previous;
}

/** 登录：成功后浏览器保存同源会话，返回的 csrfToken 用于后续写请求的 X-CSRF-Token 请求头。 */
export async function login(loginName, password) {
  const data = await api("/api/v1/auth/login", { method: "POST", json: { loginName, password } });
  sessionVersion++;
  currentAccount = data?.account || null;
  csrfToken = data?.csrfToken || "";
  return data;
}

/** 退出登录：按接口约定，退出也是写请求，需要携带 CSRF 令牌。 */
export async function logout() {
  try {
    await api("/api/v1/auth/logout", { method: "POST" });
  } catch (error) {
    if (error.status !== 401) throw error;
  }
  sessionVersion++;
  currentAccount = null;
  csrfToken = "";
}

export function bindCourse(select) {
  const current = () => Number(select.value) || null;
  select.addEventListener('change', () => {
    setCourse(current());
    renderNav('assignments',currentAccount,current());
  });
  return current;
}

export async function loadCourses(select, role) {
  const account = currentAccount;
  const token = csrfToken;
  renderNav('assignments',account);
  select.replaceChildren();
  select.disabled = true;
  if (!account) throw new Error("请先登录后查看作业。");
  if (account.role !== role) throw new Error(role === 'TEACHER' ? "请切换到任课教师账号。" : "请切换到学生账号。");
  const courses = await api('/api/v1/me/courses');
  if (token !== csrfToken) return false;
  if (!courses.length) throw new Error("你还没有加入开课中的课程。");
  const id = courseFromUrl();
  select.replaceChildren(...courses.map(c => new Option(c.title,c.id)));
  select.disabled = false;
  if (id && !courses.some(c => c.id === id)) {
    select.prepend(new Option('请选择已加入的课程','',true,true));
    select.options[0].disabled = true;
    throw new Error('你没有加入这门课，请切换课程。');
  }
  select.value = String(id || courses[0].id);
  setCourse(select.value);
  renderNav('assignments',account,select.value);
  return true;
}

export function getAccount() {
  return currentAccount;
}

function writeHeaders(headers, method) {
  const finalHeaders = new Headers(headers || {});
  if (!["GET", "HEAD", "OPTIONS"].includes(String(method).toUpperCase()) && csrfToken) {
    finalHeaders.set("X-CSRF-Token", csrfToken);
  }
  return finalHeaders;
}

export async function api(path, { method = "GET", json, body, headers } = {}) {
  const finalHeaders = writeHeaders(headers, method);
  let payload = body;
  if (json !== undefined) {
    finalHeaders.set("Content-Type", "application/json");
    payload = JSON.stringify(json);
  }
  let response;
  try {
    response = await fetch(path, { method, headers: finalHeaders, body: payload, credentials: "same-origin" });
  } catch {
    throw new ApiError("无法连接到服务，请确认本地应用已启动。", 0, "NETWORK");
  }
  let data = null;
  if ((response.headers.get("Content-Type") || "").includes("application/json")) {
    try {
      data = await response.json();
    } catch {
      data = null;
    }
  }
  if (!response.ok) {
    throw new ApiError(data?.message || `请求失败（${response.status}）`, response.status, data?.code || "ERROR");
  }
  return data ? data.data : null;
}

/** 下载文件：携带当前浏览器的同源会话 Cookie，文件名优先取 Content-Disposition。 */
export async function download(path, fallbackName) {
  let response;
  try {
    response = await fetch(path, { credentials: "same-origin" });
  } catch {
    throw new ApiError("无法连接到服务，请确认本地应用已启动。", 0, "NETWORK");
  }
  if (!response.ok) {
    let message = `下载失败（${response.status}）`;
    try {
      const body = await response.json();
      if (body?.message) message = body.message;
    } catch {
      // 非 JSON 响应时保留默认提示
    }
    throw new ApiError(message, response.status, "DOWNLOAD");
  }
  const blob = await response.blob();
  const disposition = response.headers.get("Content-Disposition") || "";
  let name = fallbackName;
  const star = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  const plain = /filename="?([^";]+)"?/i.exec(disposition);
  if (star) {
    try {
      name = decodeURIComponent(star[1]);
    } catch {
      name = fallbackName;
    }
  } else if (plain) {
    name = plain[1];
  }
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function esc(value) {
  return String(value ?? "").replace(/[&<>"']/g, (ch) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
  }[ch]));
}

export function formatTime(iso) {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return iso;
  const pad = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function formatScore(value) {
  if (value === null || value === undefined) return "—";
  return String(Number(value));
}

export function formatBytes(bytes) {
  if (bytes === null || bytes === undefined) return "—";
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`;
}

/** 把 ISO 时间转成 <input type="datetime-local"> 需要的本地时间字符串。 */
export function toLocalInput(iso) {
  const date = new Date(iso);
  const pad = (n) => String(n).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function explainError(error) {
  if (error?.status === 401) return "请先登录后再操作（可在页面右上角点击“登录”）。";
  if (error?.status === 403) return `没有权限：${error.message}`;
  return error?.message || "操作失败，请稍后重试。";
}

export function submissionStatusLabel(status) {
  switch (status) {
    case "GRADED": return "已批改";
    case "SUBMITTED": return "已提交，待批改";
    case "NOT_SUBMITTED": return "未提交";
    default: return status || "—";
  }
}
