import {
  api, closeOnBackdrop, courseUrl, formatTime, getCourseId, loadSession, node,
  rememberCourseId, renderShell, replaceCourseInUrl, setMessage, statusLabel, toast
} from "/announcements/app.js";

const $ = id => document.getElementById(id);
const state = {
  session: null,
  courses: [],
  courseId: getCourseId(),
  items: [],
  editingId: null,
  deleteTarget: null,
  eventSource: null,
  refreshTimer: null,
  courseVersion: 0,
  listVersion: 0,
  canManage: false,
  saving: false
};

function showGate(title, message) {
  $("manage-app").hidden = true;
  $("auth-gate").hidden = false;
  if (title) $("gate-title").textContent = title;
  if (message) $("gate-message").textContent = message;
}

function showPageNotice(message, kind = "info") {
  setMessage($("page-notice"), message, kind);
}

function populateCourses() {
  const select = $("manage-course");
  select.replaceChildren();
  for (const course of state.courses) {
    const option = node("option", "", `${course.id} · ${course.title}`);
    option.value = String(course.id);
    select.append(option);
  }
  select.value = String(state.courseId);
}

function resetForm() {
  state.editingId = null;
  $("announcement-form").reset();
  $("form-title").textContent = "发布新公告";
  $("submit-button").textContent = "发布公告";
  $("cancel-edit").hidden = true;
  setMessage($("form-error"), "");
}

function setAccess(allowed) {
  state.canManage = allowed;
  for (const field of $("announcement-form").elements) field.disabled = !allowed;
  $("submit-button").disabled = !allowed || state.saving;
  if (!allowed) {
    state.items = [];
    state.deleteTarget = null;
    if ($("delete-dialog").open) $("delete-dialog").close();
    $("managed-list").replaceChildren();
    $("managed-count").textContent = "";
    resetForm();
  }
}

function beginEdit(item) {
  if (!state.canManage || item.courseId !== state.courseId || state.saving) return;
  state.editingId = item.id;
  $("announcement-title").value = item.title;
  $("announcement-content").value = item.content;
  $("form-title").textContent = `编辑公告 #${item.id}`;
  $("submit-button").textContent = "保存修改";
  $("cancel-edit").hidden = false;
  setMessage($("form-error"), "");
  $("announcement-form").scrollIntoView({ behavior: "smooth", block: "start" });
  $("announcement-title").focus({ preventScroll: true });
}

function shortContent(text) {
  const normalized = text.replace(/\s+/g, " ").trim();
  return normalized.length > 240 ? normalized.slice(0, 240) + "…" : normalized;
}

function renderList() {
  const host = $("managed-list");
  host.replaceChildren();
  $("managed-count").textContent = `${state.items.length} 条`;
  if (!state.items.length) {
    const empty = node("div", "empty-state");
    empty.append(node("strong", "", "本课程还没有公告"), node("span", "", "填写标题和正文即可发布第一条公告。"));
    host.append(empty);
    return;
  }
  for (const item of state.items) {
    const card = node("article", "managed-card");
    const head = node("div", "managed-head");
    head.append(node("h3", "", item.title));
    const badge = node("span", `badge ${item.status === "PUBLISHED" ? "badge-published" : "badge-offline"}`, statusLabel(item.status));
    head.append(badge);
    const body = node("p", "managed-body", shortContent(item.content));
    const meta = node("div", "managed-meta");
    meta.append(
      node("span", "", `公告 #${item.id}`),
      node("span", "", `发布人：${item.authorName}`),
      node("span", "", `发布时间：${formatTime(item.publishedAt)}`)
    );
    const actions = node("div", "card-actions");
    if (item.status === "PUBLISHED") {
      const edit = node("button", "button-small", "编辑");
      edit.type = "button";
      edit.addEventListener("click", () => beginEdit(item));
      const remove = node("button", "button-small danger", "删除");
      remove.type = "button";
      remove.addEventListener("click", () => askDelete(item));
      actions.append(edit, remove);
    } else {
      actions.append(node("span", "help-text", "已下线公告仅保留管理记录与操作日志。"));
    }
    card.append(head, body, meta, actions);
    host.append(card);
  }
}

async function loadList() {
  const version = ++state.listVersion;
  const courseId = state.courseId;
  try {
    const items = await api(`/teaching/courses/${courseId}/announcements`);
    if (version !== state.listVersion) return;
    setAccess(true);
    state.items = items;
    renderList();
    showPageNotice("");
  } catch (error) {
    if (version !== state.listVersion) return;
    if ([401, 403].includes(error.status)) setAccess(false);
    if (error.status === 401) {
      showGate("登录已失效", "请重新登录教师账号后继续管理公告。");
    } else if (error.status === 403) {
      showPageNotice("无权管理该课程公告，请选择任教的课程。", "error");
    } else {
      showPageNotice(error.message || "公告列表读取失败", "error");
    }
  }
}

async function submitForm(event) {
  event.preventDefault();
  if (!state.canManage || state.saving) return;
  const { courseVersion, courseId, editingId } = state;
  if (editingId && !state.items.some(item => item.id === editingId &&
      item.courseId === courseId && item.status === "PUBLISHED")) {
    setMessage($("form-error"), "公告已变更，请重新选择要编辑的公告。", "error");
    return;
  }
  const title = $("announcement-title").value.trim();
  const content = $("announcement-content").value.trim();
  if (!title || !content) {
    setMessage($("form-error"), "请填写公告标题和正文。", "error");
    (!title ? $("announcement-title") : $("announcement-content")).focus();
    return;
  }
  state.saving = true;
  $("submit-button").disabled = true;
  setMessage($("form-error"), "");
  try {
    if (editingId) {
      await api(`/announcements/${editingId}`, {
        method: "PATCH",
        body: { title, content },
        csrf: state.session.csrfToken
      });
    } else {
      await api(`/courses/${courseId}/announcements`, {
        method: "POST",
        body: { title, content },
        csrf: state.session.csrfToken
      });
    }
    if (courseVersion !== state.courseVersion || editingId !== state.editingId) return;
    toast(editingId ? "公告已更新，首页会实时同步" : "公告已发布，首页会实时同步", "success");
    resetForm();
    await loadList();
  } catch (error) {
    if (courseVersion !== state.courseVersion) return;
    if ([401, 403].includes(error.status)) setAccess(false);
    if (error.status === 403) return showPageNotice("无权管理该课程公告，请选择任教的课程。", "error");
    if (error.status === 401) {
      showGate("登录已失效", "请重新登录教师账号后继续管理公告。");
    } else {
      setMessage($("form-error"), error.message || "公告保存失败", "error");
    }
  } finally {
    if (courseVersion === state.courseVersion) {
      state.saving = false;
      $("submit-button").disabled = !state.canManage;
    }
  }
}

function askDelete(item) {
  if (!state.canManage || item.courseId !== state.courseId) return;
  state.deleteTarget = item;
  $("delete-message").textContent = `将删除公告「${item.title}」（#${item.id}）。删除后首页列表不再显示，旧详情链接也不能打开，操作日志仍会保留。`;
  $("delete-dialog").showModal();
}

async function confirmDelete() {
  if (!state.canManage || state.deleteTarget?.courseId !== state.courseId) return;
  const version = state.courseVersion;
  const target = state.deleteTarget;
  const button = $("delete-confirm");
  button.disabled = true;
  try {
    await api(`/announcements/${target.id}`, {
      method: "DELETE",
      csrf: state.session.csrfToken
    });
    if (version !== state.courseVersion) return;
    $("delete-dialog").close();
    state.deleteTarget = null;
    if (state.editingId === target.id) resetForm();
    toast("公告已删除", "success");
    await loadList();
  } catch (error) {
    if (version !== state.courseVersion) return;
    $("delete-dialog").close();
    showPageNotice(error.message || "公告删除失败", "error");
  } finally {
    button.disabled = false;
  }
}

function scheduleRefresh() {
  clearTimeout(state.refreshTimer);
  state.refreshTimer = setTimeout(() => loadList(), 220);
}

function connectEvents() {
  state.eventSource?.close();
  const source = new EventSource(`/api/v1/courses/${state.courseId}/announcements/events`);
  state.eventSource = source;
  source.addEventListener("announcement", scheduleRefresh);
}

async function switchCourse(courseId) {
  if (courseId === state.courseId) return;
  const version = ++state.courseVersion;
  state.eventSource?.close();
  clearTimeout(state.refreshTimer);
  state.saving = false;
  setAccess(false);
  state.courseId = courseId;
  rememberCourseId(courseId);
  replaceCourseInUrl(courseId);
  renderShell({ active: "manage", courseId, session: state.session });
  $("admin-link").href = courseUrl("admin.html", courseId);
  showPageNotice("正在加载公告…");
  await loadList();
  if (version === state.courseVersion) connectEvents();
}

async function initialize() {
  try {
    state.session = await loadSession();
  } catch {
    state.session = null;
  }
  renderShell({ active: "manage", courseId: state.courseId, session: state.session });
  if (!state.session) {
    showGate("教师登录后管理公告", "请使用本课程的教师或管理员账号登录。");
    return;
  }
  if (!["TEACHER", "ADMIN"].includes(state.session.account.role)) {
    showGate("当前账号没有公告管理权限", "学生账号只能查看公告。请使用本课程教师或管理员账号进入。");
    return;
  }
  try {
    state.courses = await api(state.session.account.role === "TEACHER" ? "/me/courses" : "/courses");
  } catch (error) {
    showPageNotice(error.message || "课程目录读取失败", "error");
    return;
  }
  if (!state.courses.length) {
    showGate("当前没有可管理的课程", "管理员创建并启用课程后，教师即可在这里发布公告。");
    return;
  }
  if (!state.courses.some(course => course.id === state.courseId)) {
    state.courseId = state.courses[0].id;
    rememberCourseId(state.courseId);
    replaceCourseInUrl(state.courseId);
  }
  renderShell({ active: "manage", courseId: state.courseId, session: state.session });
  populateCourses();
  $("admin-link").hidden = state.session.account.role !== "ADMIN";
  $("admin-link").href = courseUrl("admin.html", state.courseId);
  $("auth-gate").hidden = true;
  setAccess(false);
  $("manage-app").hidden = false;

  $("manage-course").addEventListener("change", event => switchCourse(Number(event.target.value)));
  $("announcement-form").addEventListener("submit", submitForm);
  $("cancel-edit").addEventListener("click", resetForm);
  $("delete-cancel").addEventListener("click", () => $("delete-dialog").close());
  $("delete-confirm").addEventListener("click", confirmDelete);
  closeOnBackdrop($("delete-dialog"));
  const version = state.courseVersion;
  await loadList();
  if (version === state.courseVersion) connectEvents();
}

initialize();
