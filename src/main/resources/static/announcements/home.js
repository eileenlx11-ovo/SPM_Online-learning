import {
  api, closeOnBackdrop, courseUrl, formatTime, getCourseId, loadSession,
  node, rememberCourseId, renderShell, replaceCourseInUrl, setMessage, toast
} from "/announcements/app.js";

const $ = id => document.getElementById(id);
const state = {
  courseId: getCourseId(),
  courses: [],
  enrolled: [],
  session: null,
  announcements: [],
  openId: null,
  savedScrollY: 0,
  eventSource: null,
  loadVersion: 0,
  syncVersion: 0,
  detailVersion: 0,
  retryTimer: null
};

function setLive(online, text) {
  const chip = $("live-status");
  chip.classList.toggle("online", online === true);
  chip.classList.toggle("offline", online === false);
  $("live-text").textContent = text;
}

function populateCoursePicker() {
  const select = $("course-select");
  select.replaceChildren();
  for (const course of state.courses) {
    const joined = state.enrolled.some(item => item.id === course.id);
    const option = node("option", "", course.title + (joined ? "（我的课程）" : ""));
    option.value = String(course.id);
    select.append(option);
  }
  select.value = String(state.courseId);
}

function renderAction() {
  const host = $("course-action");
  host.replaceChildren();
  const id = state.courseId;
  const role = state.session?.account.role;
  const member = state.enrolled.some(course => course.id === id);
  const entry = (label, href) => {
    const link = node("a", "button", label);
    link.href = href;
    host.append(link);
  };
  if (!role) {
    host.append(node("p", "", "加入课程后，登录即可查看课件、作业和测验。"));
    entry("登录学习", "/accounts/login.html?next=" + encodeURIComponent(courseUrl("index.html",id)));
  } else if (role === "ADMIN") {
    entry("管理这门课程", "/platform/index.html?courseId=" + id);
  } else if (!member) {
    host.append(node("p", "", "你还没有加入这门课，可联系管理员添加。"));
    if (state.enrolled.length) entry("返回我的课程", courseUrl("index.html",state.enrolled[0].id));
  } else if (role === "TEACHER") {
    entry("管理课程课件", "/materials/index.html?courseId=" + id);
  } else {
    entry("打开课程课件", "/materials/index.html?courseId=" + id);
  }
}

function renderTeam(team) {
  const host = $("team-list");
  host.replaceChildren();
  if (!team?.length) {
    const empty = node("div", "empty-state");
    empty.append(node("strong", "", "暂无教学团队信息"), node("span", "", "课程管理员可在课程资料中补充教师与分工。"));
    host.append(empty);
    return;
  }
  for (const member of team) {
    const card = node("article", "team-card");
    const avatar = node("div", "team-avatar", (member.displayName || "师").slice(0, 1));
    avatar.setAttribute("aria-hidden", "true");
    const body = node("div");
    body.append(
      node("h3", "", member.displayName || "教师"),
      node("div", "team-role", member.responsibility || "课程教师")
    );
    card.append(avatar, body);
    host.append(card);
  }
}

function updateModal(announcement) {
  $("modal-title").textContent = announcement.title;
  $("modal-meta").textContent = `发布人：${announcement.authorName} · 发布时间：${formatTime(announcement.publishedAt)}`;
  $("modal-content").textContent = announcement.content;
  $("modal-help").href = courseUrl("help.html", state.courseId, "faq");
}

async function openAnnouncement(id) {
  const version = ++state.detailVersion;
  let announcement;
  try {
    announcement = await api(`/announcements/${id}`);
  } catch (error) {
    if (version !== state.detailVersion) return;
    if (error.status === 404) {
      state.announcements = state.announcements.filter(item => item.id !== id);
      renderAnnouncements();
    }
    toast(error.message || "公告无法打开，请刷新列表", "error");
    return;
  }
  if (version !== state.detailVersion || announcement.courseId !== state.courseId ||
      !state.announcements.some(item => item.id === id)) return;
  const dialog = $("announcement-dialog");
  if (!dialog.open) {
    state.savedScrollY = window.scrollY;
    dialog.showModal();
  }
  state.openId = id;
  updateModal(announcement);
}

function restoreListPosition() {
  requestAnimationFrame(() => window.scrollTo({ top: state.savedScrollY, behavior: "auto" }));
}

function closeAnnouncement() {
  state.detailVersion++;
  state.openId = null;
  const dialog = $("announcement-dialog");
  if (dialog.open) dialog.close();
}

function renderAnnouncements() {
  const host = $("announcement-list");
  host.replaceChildren();
  $("announcement-count").textContent = `${state.announcements.length} 条`;
  if (!state.announcements.length) {
    const empty = node("div", "empty-state");
    empty.append(node("strong", "", "本课程暂无已发布公告"), node("span", "", "教师发布后，这里会自动出现，无需刷新页面。"));
    host.append(empty);
    return;
  }
  state.announcements.forEach((announcement, index) => {
    const card = node("article", "announcement-card");
    card.dataset.announcementId = String(announcement.id);
    const number = node("div", "announcement-index", String(index + 1).padStart(2, "0"));
    number.setAttribute("aria-hidden", "true");
    const content = node("div", "announcement-main");
    const title = node("button", "announcement-title", announcement.title);
    title.type = "button";
    title.addEventListener("click", () => openAnnouncement(announcement.id));
    const excerpt = announcement.content.replace(/\s+/g, " ").slice(0, 110);
    content.append(title, node("p", "announcement-excerpt", excerpt + (announcement.content.length > 110 ? "…" : "")));
    const meta = node("div", "announcement-meta");
    meta.append(node("strong", "", announcement.authorName), node("span", "", formatTime(announcement.publishedAt)));
    card.append(number, content, meta);
    host.append(card);
  });
}

async function loadHome() {
  const version = ++state.loadVersion;
  const courseId = state.courseId;
  setMessage($("page-error"), "");
  try {
    const [course, announcements] = await Promise.all([
      api(`/courses/${courseId}`),
      api(`/courses/${courseId}/announcements`)
    ]);
    if (version !== state.loadVersion) return;
    $("course-title").textContent = course.title;
    $("course-description").textContent = course.description;
    $("course-id-chip").textContent = `课程编号 ${course.id}`;
    document.title = `${course.title} · SPM 在线学习`;
    renderTeam(course.team);
    state.announcements = announcements;
    renderAnnouncements();
    const open = state.openId && announcements.find(item => item.id === state.openId);
    if (open) updateModal(open);
    else if (state.openId) closeAnnouncement();
  } catch (error) {
    if (version !== state.loadVersion) return;
    setMessage($("page-error"), error.message || "课程首页读取失败", "error");
    $("course-title").textContent = "暂时无法读取课程";
    $("course-description").textContent = "请确认课程编号有效，或稍后刷新页面重试。";
    renderTeam([]);
    state.announcements = [];
    renderAnnouncements();
  }
}

async function refreshFromEvent(source, payload, retry = 0) {
  if (source !== state.eventSource) return;
  const version = ++state.syncVersion;
  clearTimeout(state.retryTimer);
  try {
    const announcements = await api(`/courses/${state.courseId}/announcements`);
    if (version !== state.syncVersion || source !== state.eventSource) return;
    state.announcements = announcements;
    renderAnnouncements();
    if (state.openId) {
      const found = announcements.find(item => item.id === state.openId);
      if (found) {
        updateModal(found);
        if (payload?.announcementId === state.openId) toast("当前公告内容已实时更新", "info");
      } else {
        closeAnnouncement();
        toast(payload?.type === "DELETED" ? "公告已删除，已关闭详情" : "公告已下线，已关闭详情", "info");
      }
    } else if (payload) {
      toast("公告列表已实时同步", "info");
    }
    if (source.readyState === EventSource.OPEN) setLive(true, "公告实时更新中");
  } catch {
    if (version !== state.syncVersion || source !== state.eventSource) return;
    if (retry >= 3) return setLive(false, "同步失败，请刷新页面");
    setLive(false, "同步失败，正在重试");
    state.retryTimer = setTimeout(() => refreshFromEvent(source, payload, retry + 1), 1000 * 2 ** retry);
  }
}

function connectEvents() {
  state.eventSource?.close();
  const source = new EventSource(`/api/v1/courses/${state.courseId}/announcements/events`);
  state.eventSource = source;
  // 订阅建立前及断线期间的事件不会重放，收到 ready 后先取最新列表。
  source.addEventListener("ready", () => {
    if (source !== state.eventSource) return;
    setLive(null, "正在同步公告");
    refreshFromEvent(source);
  });
  source.addEventListener("announcement", event => {
    try {
      const payload = JSON.parse(event.data);
      if (payload.courseId === state.courseId) refreshFromEvent(source, payload);
    } catch {
      refreshFromEvent(source);
    }
  });
  source.onerror = () => {
    if (source !== state.eventSource) return;
    state.syncVersion++;
    clearTimeout(state.retryTimer);
    setLive(false, "实时连接中断，正在重连");
  };
}

async function loadAndConnect() {
  const loading = loadHome();
  const version = state.loadVersion;
  await loading;
  if (version === state.loadVersion) connectEvents();
}

async function switchCourse(courseId) {
  if (courseId === state.courseId) return;
  closeAnnouncement();
  state.eventSource?.close();
  state.eventSource = null;
  clearTimeout(state.retryTimer);
  state.announcements = [];
  $("announcement-list").replaceChildren();
  $("announcement-count").textContent = "";
  state.courseId = courseId;
  state.openId = null;
  rememberCourseId(courseId);
  replaceCourseInUrl(courseId);
  renderShell({ active: "home", courseId, session: state.session });
  renderAction();
  setLive(null, "正在连接实时同步");
  await loadAndConnect();
}

async function initialize() {
  try {
    state.session = await loadSession();
  } catch {
    state.session = null;
  }
  renderShell({ active: "home", courseId: state.courseId, session: state.session });

  try {
    const role = state.session?.account.role;
    [state.courses, state.enrolled] = await Promise.all([api("/courses"),
      role === "TEACHER" || role === "STUDENT" ? api("/me/courses") : []]);
  } catch (error) {
    setMessage($("page-error"), error.message || "课程目录读取失败", "error");
    return;
  }
  if (!state.courses.length) {
    setMessage($("page-error"), "当前没有可访问的课程，请联系管理员创建课程。", "warning");
    $("course-title").textContent = "暂无课程";
    $("course-select").disabled = true;
    $("live-status").hidden = $("course-id-chip").hidden = true;
    if (state.session?.account.role === "ADMIN") {
      const link = node("a","button","新建课程");
      link.href = "/platform/index.html";
      $("course-action").append(link);
    }
    $("course-description").textContent = "课程创建后会显示在这里。";
    return;
  }
  if (!new URLSearchParams(location.search).has("courseId") && state.enrolled.length &&
      !state.enrolled.some(c => c.id === state.courseId)) state.courseId = state.enrolled[0].id;
  if (!state.courses.some(course => course.id === state.courseId)) {
    state.courseId = state.courses[0].id;
    rememberCourseId(state.courseId);
    replaceCourseInUrl(state.courseId);
  }
  renderShell({ active: "home", courseId: state.courseId, session: state.session });
  rememberCourseId(state.courseId);
  replaceCourseInUrl(state.courseId);
  populateCoursePicker();
  renderAction();
  $("course-select").addEventListener("change", event => switchCourse(Number(event.target.value)));
  await loadAndConnect();
}

const dialog = $("announcement-dialog");
closeOnBackdrop(dialog);
$("modal-close").addEventListener("click", closeAnnouncement);
$("modal-done").addEventListener("click", closeAnnouncement);
dialog.addEventListener("close", () => {
  state.openId = null;
  restoreListPosition();
});

initialize();
