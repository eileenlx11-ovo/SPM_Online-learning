// 作业与批改模块的公共请求封装：统一加前缀、本地演示身份请求头，并把错误整理成可读提示。

export class ApiError extends Error {
  constructor(message, status, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

const DEV_USER_KEY_PREFIX = "spm-assignments-dev-user:";
let devUserKey = `${DEV_USER_KEY_PREFIX}student`;

/**
 * 本地演示身份按页面分开保存：学生端用 student，教师端用 teacher。
 * 同一浏览器先打开学生端再打开教师端时，教师端仍是默认的教师身份，不会沿用学生页的选择；
 * 两个标签页也可以分别保持不同身份，方便一边当教师、一边当学生。
 */
export function useIdentityScope(scope, defaultUser) {
  devUserKey = `${DEV_USER_KEY_PREFIX}${scope}`;
  if (localStorage.getItem(devUserKey) === null) {
    localStorage.setItem(devUserKey, defaultUser);
  }
  return localStorage.getItem(devUserKey);
}

export function getDevUser() {
  return localStorage.getItem(devUserKey) ?? "";
}

export function setDevUser(value) {
  localStorage.setItem(devUserKey, value);
}

function withIdentity(headers) {
  const dev = getDevUser();
  if (dev !== "") {
    headers.set("X-Dev-User", dev);
  }
  return headers;
}

export async function api(path, { method = "GET", json, body, headers } = {}) {
  const finalHeaders = withIdentity(new Headers(headers || {}));
  let payload = body;
  if (json !== undefined) {
    finalHeaders.set("Content-Type", "application/json");
    payload = JSON.stringify(json);
  }
  let response;
  try {
    response = await fetch(path, { method, headers: finalHeaders, body: payload });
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

/** 带身份请求头下载文件（浏览器直接打开链接不会携带本地演示身份请求头）。 */
export async function download(path, fallbackName) {
  let response;
  try {
    response = await fetch(path, { headers: withIdentity(new Headers()) });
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
  if (error?.status === 401) return "当前为访客或登录已失效，请在右上角切换为已登录身份。";
  if (error?.status === 403) return `没有权限：${error.message}（可在右上角切换身份后重试）`;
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
