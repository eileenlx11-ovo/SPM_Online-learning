import {
  api, closeOnBackdrop, courseUrl, formatTime, getCourseId, loadSession,
  node, rememberCourseId, renderShell, replaceCourseInUrl, setMessage, toast
} from "/announcements/app.js";

const $ = id => document.getElementById(id);
const state = {
  courseId: getCourseId(),
  courses: [],
  session: null,
  announcements: [],
  openId: null,
  savedScrollY: 0,
  eventSource: null,
  loadVersion: 0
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
    const option = node("option", "", `${course.id} · ${course.title}`);
    option.value = String(course.id);
    select.append(option);
  }
  select.value = String(state.courseId);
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
      node("div", "team-role", member.responsibility || "课程教师"),
      node("p", "team-task", `课程编号 ${state.courseId} · 账号编号 ${member.userId}`)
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

function openAnnouncement(id) {
  const announcement = state.announcements.find(item => item.id === id);
  if (!announcement) return;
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

async function refreshFromEvent(payload) {
  const courseId = state.courseId;
  const openedId = state.openId;
  try {
    const announcements = await api(`/courses/${courseId}/announcements`);
    if (courseId !== state.courseId) return;
    state.announcements = announcements;
    renderAnnouncements();
    if (openedId) {
      const found = announcements.find(item => item.id === openedId);
      if (found) {
        if (payload.announcementId === openedId && payload.type === "UPDATED") {
          updateModal(found);
          toast("当前公告内容已实时更新", "info");
        } else {
          toast("公告列表已实时同步", "info");
        }
      } else {
        closeAnnouncement();
        const message = payload.type === "DELETED" ? "公告已删除，已为你同步关闭详情" : "公告已下线，已为你同步关闭详情";
        toast(message, "info");
      }
    } else {
      toast("公告列表已实时同步", "info");
    }
  } catch {
    setLive(false, "同步失败，正在重试");
  }
}

function connectEvents() {
  state.eventSource?.close();
  const source = new EventSource(`/api/v1/courses/${state.courseId}/announcements/events`);
  state.eventSource = source;
  source.onopen = () => setLive(true, "实时同步已连接");
  source.addEventListener("ready", () => setLive(true, "实时同步已连接"));
  source.addEventListener("announcement", event => {
    try {
      const payload = JSON.parse(event.data);
      if (payload.courseId === state.courseId) refreshFromEvent(payload);
    } catch {
      // 忽略格式异常的单条实时事件，下一次重连会重新读取完整列表。
    }
  });
  source.onerror = () => setLive(false, "实时连接中断，正在重连");
}

async function switchCourse(courseId) {
  if (courseId === state.courseId) return;
  closeAnnouncement();
  state.eventSource?.close();
  state.courseId = courseId;
  state.openId = null;
  rememberCourseId(courseId);
  replaceCourseInUrl(courseId);
  renderShell({ active: "home", courseId, session: state.session });
  setLive(null, "正在连接实时同步");
  await loadHome();
  connectEvents();
}

async function initialize() {
  try {
    state.session = await loadSession();
  } catch {
    state.session = null;
  }
  renderShell({ active: "home", courseId: state.courseId, session: state.session });

  try {
    state.courses = await api("/courses");
  } catch (error) {
    setMessage($("page-error"), error.message || "课程目录读取失败", "error");
    return;
  }
  if (!state.courses.length) {
    setMessage($("page-error"), "当前没有可访问的课程，请联系管理员创建课程。", "warning");
    $("course-title").textContent = "暂无课程";
    $("course-description").textContent = "课程创建后会显示在这里。";
    return;
  }
  if (!state.courses.some(course => course.id === state.courseId)) {
    state.courseId = state.courses[0].id;
    rememberCourseId(state.courseId);
    replaceCourseInUrl(state.courseId);
  }
  renderShell({ active: "home", courseId: state.courseId, session: state.session });
  populateCoursePicker();
  $("course-select").addEventListener("change", event => switchCourse(Number(event.target.value)));
  await loadHome();
  connectEvents();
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
