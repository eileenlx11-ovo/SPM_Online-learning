import {
  api, closeOnBackdrop, courseUrl, formatTime, getCourseId, loadSession, node,
  rememberCourseId, renderShell, replaceCourseInUrl, setMessage, statusLabel, toast
} from "/announcements/app.js";

const $ = id => document.getElementById(id);
const state = {
  session: null,
  courses: [],
  courseId: getCourseId(),
  announcements: [],
  editId: null,
  offlineId: null
};

function showGate(title, message) {
  $("admin-app").hidden = true;
  $("auth-gate").hidden = false;
  if (title) $("auth-gate").querySelector("h1").textContent = title;
  if (message) $("auth-gate").querySelector("p").textContent = message;
}

function showNotice(message, kind = "info") {
  setMessage($("page-notice"), message, kind);
}

async function loadCourses() {
  const [activeResult, archivedResult] = await Promise.allSettled([
    api("/courses"),
    api("/admin/courses?status=ARCHIVED")
  ]);
  if (activeResult.status !== "fulfilled") throw activeResult.reason;
  const map = new Map();
  for (const course of activeResult.value) map.set(course.id, course);
  if (archivedResult.status === "fulfilled") {
    for (const course of archivedResult.value) map.set(course.id, course);
  }
  state.courses = [...map.values()].sort((a, b) => b.id - a.id);
  const select = $("filter-course");
  select.replaceChildren(new Option("全部课程", ""));
  for (const course of state.courses) {
    select.append(new Option(`${course.id} · ${course.title}${course.status === "ARCHIVED" ? "（已归档）" : ""}`, String(course.id)));
  }
  if (state.courses.some(course => course.id === state.courseId)) select.value = String(state.courseId);
}

function renderAnnouncements() {
  const host = $("admin-list");
  host.replaceChildren();
  $("admin-count").textContent = `${state.announcements.length} 条`;
  if (!state.announcements.length) {
    const empty = node("div", "empty-state");
    empty.append(node("strong", "", "没有符合条件的公告"), node("span", "", "调整筛选条件或等待教师发布新公告。"));
    host.append(empty);
    return;
  }
  for (const item of state.announcements) {
    const card = node("article", "admin-card");
    const head = node("div", "admin-head");
    const titleWrap = node("div");
    titleWrap.append(node("h3", "", item.title));
    const badge = node("span", `badge ${item.status === "PUBLISHED" ? "badge-published" : "badge-offline"}`, statusLabel(item.status));
    head.append(titleWrap, badge);
    const meta = node("div", "admin-meta");
    meta.append(
      node("span", "", `公告 #${item.id}`),
      node("span", "", `课程 #${item.courseId}`),
      node("span", "", `作者：${item.authorName}`),
      node("span", "", `发布时间：${formatTime(item.publishedAt)}`)
    );
    const content = item.content.length > 260 ? item.content.slice(0, 260) + "…" : item.content;
    const body = node("p", "admin-body", content);
    const actions = node("div", "card-actions");
    if (item.status === "PUBLISHED") {
      const edit = node("button", "button-small", "编辑修正");
      edit.type = "button";
      edit.addEventListener("click", () => openEdit(item));
      const offline = node("button", "button-small danger", "下线公告");
      offline.type = "button";
      offline.addEventListener("click", () => openOffline(item));
      actions.append(edit, offline);
    } else {
      actions.append(node("span", "help-text", "已下线：访客和学生不可读，维护记录仍可查询。"));
    }
    card.append(head, meta, body, actions);
    host.append(card);
  }
}

async function loadAnnouncements() {
  const params = new URLSearchParams();
  if ($("filter-course").value) params.set("courseId", $("filter-course").value);
  if ($("filter-status").value) params.set("status", $("filter-status").value);
  try {
    state.announcements = await api("/admin/announcements" + (params.size ? "?" + params : ""));
    renderAnnouncements();
    showNotice("");
  } catch (error) {
    if (error.status === 401 || error.status === 403) {
      showGate("需要管理员权限", error.message || "请使用管理员账号登录后处理异常公告。");
    } else {
      showNotice(error.message || "公告读取失败", "error");
    }
  }
}

function actionLabel(action) {
  return { PUBLISH: "发布公告", UPDATE: "修正公告", DELETE: "删除公告", OFFLINE: "下线公告" }[action] || action;
}

function actionMark(action) {
  if (action === "OFFLINE") return "下";
  if (action === "DELETE") return "删";
  if (action === "UPDATE") return "修";
  return "发";
}

function renderLogs() {
  const host = $("log-list");
  host.replaceChildren();
  if (!state.logs?.length) {
    const empty = node("div", "empty-state");
    empty.append(node("strong", "", "暂无公告维护记录"), node("span", "", "发布、修正、删除或下线后会在此处出现。"));
    host.append(empty);
    return;
  }
  for (const entry of state.logs) {
    const item = node("article", "log-item");
    const markClass = entry.action === "OFFLINE" ? "offline" : entry.action === "DELETE" ? "delete" : "";
    const mark = node("div", `log-mark ${markClass}`, actionMark(entry.action));
    mark.setAttribute("aria-hidden", "true");
    const body = node("div");
    body.append(node("p", "log-title", `${actionLabel(entry.action)} · 公告 #${entry.targetId ?? "未知"}`));
    const actor = entry.actorId ? `${entry.actorName || "未知用户"}（#${entry.actorId}）` : "未知账号";
    body.append(node("p", "log-meta", `${formatTime(entry.createdAt)} · ${actor} · ${entry.success ? "成功" : "失败"}`));
    body.append(node("p", "log-detail", `日志 #${entry.id} · 对象类型 ${entry.targetType} · 结果 ${entry.success ? "成功" : "失败"}`));
    item.append(mark, body);
    host.append(item);
  }
}

async function loadLogs() {
  const button = $("refresh-logs");
  button.disabled = true;
  try {
    const page = await api("/admin/audit-logs?targetType=ANNOUNCEMENT&size=50&page=1");
    state.logs = page.items || [];
    renderLogs();
  } catch (error) {
    if (error.status === 401 || error.status === 403) {
      showGate("需要管理员权限", error.message || "请使用管理员账号登录后查看维护记录。");
    } else {
      showNotice(error.message || "维护记录读取失败", "error");
    }
  } finally {
    button.disabled = false;
  }
}

function openEdit(item) {
  state.editId = item.id;
  $("edit-id").value = String(item.id);
  $("edit-title-input").value = item.title;
  $("edit-content-input").value = item.content;
  setMessage($("edit-error"), "");
  $("edit-dialog").showModal();
  $("edit-title-input").focus();
}

async function saveEdit(event) {
  event.preventDefault();
  const title = $("edit-title-input").value.trim();
  const content = $("edit-content-input").value.trim();
  if (!title || !content) {
    setMessage($("edit-error"), "标题和正文都不能为空。", "error");
    return;
  }
  const button = $("edit-save");
  button.disabled = true;
  try {
    await api(`/announcements/${state.editId}`, {
      method: "PATCH",
      body: { title, content },
      csrf: state.session.csrfToken
    });
    $("edit-dialog").close();
    toast("异常公告已修正，访客和学生将看到新内容", "success");
    await Promise.all([loadAnnouncements(), loadLogs()]);
  } catch (error) {
    setMessage($("edit-error"), error.message || "公告修正失败", "error");
  } finally {
    button.disabled = false;
  }
}

function openOffline(item) {
  state.offlineId = item.id;
  $("offline-message").textContent = `下线「${item.title}」（#${item.id}）后，首页列表与旧详情链接均不可读；管理员仍可在右侧维护记录中查到处理结果。`;
  $("offline-dialog").showModal();
}

async function confirmOffline() {
  const button = $("offline-confirm");
  button.disabled = true;
  try {
    await api(`/admin/announcements/${state.offlineId}/offline`, {
      method: "POST",
      csrf: state.session.csrfToken
    });
    $("offline-dialog").close();
    toast("公告已下线，旧链接已失效", "success");
    await Promise.all([loadAnnouncements(), loadLogs()]);
  } catch (error) {
    $("offline-dialog").close();
    showNotice(error.message || "公告下线失败", "error");
  } finally {
    button.disabled = false;
  }
}

async function initialize() {
  try {
    state.session = await loadSession();
  } catch {
    state.session = null;
  }
  renderShell({ active: "admin", courseId: state.courseId, session: state.session });
  if (!state.session) {
    showGate("管理员登录后处理异常公告", "异常公告处理只对已启用的管理员账号开放。");
    return;
  }
  if (state.session.account.role !== "ADMIN") {
    showGate("当前账号没有管理员权限", "教师请在「公告管理」维护本课程公告；异常公告处理仅对管理员开放。");
    return;
  }
  try {
    await loadCourses();
  } catch (error) {
    showNotice(error.message || "课程目录读取失败", "error");
    return;
  }
  renderShell({ active: "admin", courseId: state.courseId, session: state.session });
  $("auth-gate").hidden = true;
  $("admin-app").hidden = false;

  $("filter-course").addEventListener("change", event => {
    const id = Number(event.target.value);
    if (id) {
      state.courseId = id;
      rememberCourseId(id);
      replaceCourseInUrl(id);
      renderShell({ active: "admin", courseId: id, session: state.session });
    }
  });
  $("filter-form").addEventListener("submit", event => {
    event.preventDefault();
    loadAnnouncements();
  });
  $("refresh-logs").addEventListener("click", loadLogs);
  $("edit-form").addEventListener("submit", saveEdit);
  $("edit-cancel").addEventListener("click", () => $("edit-dialog").close());
  $("offline-cancel").addEventListener("click", () => $("offline-dialog").close());
  $("offline-confirm").addEventListener("click", confirmOffline);
  closeOnBackdrop($("edit-dialog"));
  closeOnBackdrop($("offline-dialog"));

  await Promise.all([loadAnnouncements(), loadLogs()]);
}

initialize();
