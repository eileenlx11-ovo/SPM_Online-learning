import {
  api, courseUrl, getCourseId, loadSession, node, renderShell, setMessage
} from "/announcements/app.js";

const $ = id => document.getElementById(id);
const state = { courseId: getCourseId(), courses: [], session: null };

function fillPath(path) {
  if (!state.courseId) return path.split("?")[0];
  return path.replaceAll("{courseId}", encodeURIComponent(state.courseId));
}

function renderGuides(guides) {
  const host = $("guide-list");
  host.replaceChildren();
  const role = state.session?.account.role;
  const audience = { STUDENT: "学生", TEACHER: "教师" }[role];
  for (const guide of guides.filter(g => !audience || g.audience === audience || g.audience === "师生")) {
    const card = node("article", "guide-card");
    card.id = `guide-${guide.id}`;
    const badge = node("span", "badge badge-role", guide.audience);
    card.append(badge, node("h3", "", guide.title));
    const entry = node("div", "guide-entry");
    const link = node("a", "text-link", `${role ? "进入" : "登录后进入"}「${guide.entry}」`);
    const path = fillPath(guide.entryPath);
    link.href = role ? path : "/accounts/login.html?next=" + encodeURIComponent(path);
    if (role !== "ADMIN") entry.append(link);
    card.append(entry);
    const steps = node("ol");
    for (const step of guide.steps) steps.append(node("li", "", step));
    card.append(steps);
    host.append(card);
  }
}

function renderFaq(faq) {
  const host = $("faq-list");
  host.replaceChildren();
  for (const item of faq) {
    const details = node("details", "faq-item");
    details.id = `faq-${item.id}`;
    details.open = item.id === "login-failed";
    details.append(node("summary", "", item.title));
    const body = node("div", "faq-body");
    const symptom = node("p");
    symptom.append(node("span", "faq-label", "常见表现"), document.createTextNode(item.symptom));
    const solution = node("p");
    solution.append(node("span", "faq-label", "处理方法"), document.createTextNode(item.solution));
    body.append(symptom, solution);
    if (item.entryPath) {
      const title = { attempts:"答卷与错题", accounts:"登录", materials:"课件", grades:"成绩" }[item.entryPath.split("/")[1]];
      const link = node("a", "text-link", `前往「${title}」`);
      link.href = fillPath(item.entryPath);
      body.append(link);
    }
    details.append(body);
    host.append(details);
  }
}

function renderAbout(about) {
  const host = $("about-list");
  host.replaceChildren();
  for (const item of about) {
    const card = node("article", "about-card");
    card.id = `about-${item.id}`;
    card.append(node("h3", "", item.title), node("p", "", item.content));
    host.append(card);
  }
}

async function initialize() {
  try {
    state.session = await loadSession();
  } catch {
    state.session = null;
  }
  renderShell({ active: "help", courseId: state.courseId, session: state.session });
  try {
    state.courses = await api("/courses");
  } catch {
    state.courses = [];
  }
  const course = state.courses.find(item => item.id === state.courseId) ?? state.courses[0];
  state.courseId = course?.id ?? null;
  renderShell({ active: "help", courseId: state.courseId, session: state.session });
  const label = course ? `${course.id} · ${course.title}` : "暂无开课";
  $("help-course-chip").textContent = `当前课程：${label}`;
  $("back-to-course").href = courseUrl("index.html", state.courseId);
  $("return-course-button").href = courseUrl("index.html", state.courseId);
  $("return-course-label").textContent = course ? `返回「${course.title}」继续查看公告` : "返回原课程继续查看公告";

  try {
    const help = await api("/help");
    renderGuides(help.guides || []);
    renderFaq(help.faq || []);
    renderAbout(help.about || []);
    if (location.hash) {
      requestAnimationFrame(() => document.getElementById(location.hash.slice(1))?.scrollIntoView({ block: "start" }));
    }
  } catch (error) {
    setMessage($("page-error"), error.message || "帮助内容读取失败", "error");
  }
}

initialize();
