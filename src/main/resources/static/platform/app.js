import { renderNav, courseLink, courseFromUrl, setCourse } from "/site/navigation.js";
const $ = id => document.getElementById(id);
const node = (tag, text) => {
  const element = document.createElement(tag);
  element.textContent = text;
  return element;
};
let session, mode = "courses", course, version = 0, page = 1;
const isAdmin = () => session?.account.role === "ADMIN";
const actions = { LOGIN:"登录", REGISTER:"注册", APPROVE:"通过审核", REJECT:"驳回申请", SET_STATUS:"更改账号状态",
  RESET_PASSWORD:"重置密码", CHANGE_PASSWORD:"修改密码", CREATE:"新建", UPDATE:"修改", ARCHIVE:"归档",
  PUBLISH:"发布", DELETE:"删除", OFFLINE:"下线" };
const targets = { USER:"账号", COURSE:"课程", CHAPTER:"章节", ANNOUNCEMENT:"公告", MATERIAL:"课件",
  ASSIGNMENT:"作业", QUIZ:"测验", QUESTION:"题目", GRADE:"成绩", ASSIGNMENT_GRADE:"作业评分", DISCUSSION:"讨论主题", REPLY:"讨论回复" };

function notify(text = "", fail = false) {
  $("notice").textContent = text;
  $("notice").classList.toggle("fail", fail);
}

async function api(path, method = "GET", payload) {
  const headers = {};
  if (payload) headers["Content-Type"] = "application/json";
  if (method !== "GET" && session) headers["X-CSRF-Token"] = session.csrfToken;
  const response = await fetch("/api/v1" + path, { method, headers, body:JSON.stringify(payload), cache:"no-store" });
  const result = await response.json();
  if (!response.ok) {
    if (response.status === 401 && path !== "/auth/login") {
      $("modal").close();
      setSession(null);
      await show("courses");
      throw Error("登录已失效，请重新登录。");
    }
    throw Error(path === "/auth/login" ? "登录失败，请检查账号、密码和审核状态。" : result.message);
  }
  return result.data;
}

function run(fn) {
  return (...args) => Promise.resolve().then(() => fn(...args)).catch(e => {
    const message = e instanceof TypeError ? "未能读取数据，请检查连接后重试。" : e.message;
    if ($("modal").open) $("error").textContent = message;
    else notify(message, true);
  });
}

function setSession(value) {
  session = value;
  renderNav("platform",session?.account);
  $("archives").hidden = $("logs").hidden = !isAdmin();
  $("manage").hidden = true;
  $("events").replaceChildren();
}

function dialog(title, template, submit, save = "保存") {
  const fields = $("fields");
  fields.replaceChildren();
  if (template) fields.append($(template).content.cloneNode(true));
  $("modal-title").textContent = title;
  $("error").textContent = "";
  $("save").textContent = save;
  $("save").disabled = false;
  $("form").onsubmit = run(async event => {
    $("save").disabled = true;
    $("error").textContent = "";
    try {
      const done = await submit(Object.fromEntries(new FormData(event.target)));
      $("modal").close();
      await done();
    } finally {
      $("save").disabled = false;
    }
  });
  $("modal").showModal();
  if (title === "归档课程") $("cancel").focus();
}

$("form").addEventListener("submit", event => event.preventDefault());
$("cancel").onclick = () => $("modal").close();
$("modal").onclose = () => $("fields").replaceChildren();
if (typeof BroadcastChannel === "function") new BroadcastChannel("spm-session").onmessage = resetIdentity;
function resetIdentity() {
  version++;
  $("modal").close();
  $("events").replaceChildren();
  document.body.hidden = true;
  location.reload();
}
async function checkSession() {
  try {
    const next = await api("/auth/session");
    if (next?.csrfToken !== session?.csrfToken) resetIdentity();
  } catch { notify("无法核对登录状态，请刷新页面。",true); }
}
window.addEventListener("focus",checkSession);
window.addEventListener("pageshow",event => {if (event.persisted) checkSession();});

async function show(next, preferred) {
  const current = ++version;
  mode = next;
  notify();
  $("detail").hidden = $("empty").hidden = true;
  $("list").replaceChildren();
  $("picker").replaceChildren();
  $("title").textContent = $(mode).textContent;
  document.title = $("title").textContent + " · SPM 在线学习";
  for (const id of ["courses","archives","logs"]) $(id).setAttribute("aria-pressed", id === mode);
  $("catalog").hidden = mode === "logs";
  $("history").hidden = mode !== "logs";
  $("create").hidden = !isAdmin() || mode !== "courses";
  if (mode === "logs") return loadLogs(1);
  const items = await api(mode === "archives" ? "/admin/courses" : "/courses");
  if (version !== current) return;
  $("picker").hidden = !items.length;
  if (!items.length) {
    course = null;
    $("empty").hidden = false;
    $("empty").textContent = mode === "archives" ? "还没有归档课程。" :
      isAdmin() ? "暂无课程，点击“新建课程”开始。" : "目前没有开放的课程。";
    return;
  }
  for (const item of items) {
    const button = node("button", item.title);
    button.prepend(node("span", "课程 " + item.id));
    button.dataset.id = item.id;
    button.onclick = run(() => select(item.id));
    $("list").append(button);
    $("picker").add(new Option(item.id + "　" + item.title, item.id));
  }
  await select(items.find(item => item.id === preferred)?.id ?? items[0].id);
}

async function select(id) {
  const current = ++version;
  const archived = mode === "archives";
  $("detail").hidden = true;
  $("picker").value = id;
  for (const button of $("list").children) button.setAttribute("aria-pressed", Number(button.dataset.id) === id);
  const [data, chapters] = archived ? [(await api("/admin/courses/" + id)).course, []] :
    await Promise.all([api("/courses/" + id),api("/courses/" + id + "/chapters")]);
  if (version !== current) return;
  course = data;
  $("enter-course").hidden = archived;
  if (!archived) {
    setCourse(id);
    renderNav("platform",session?.account,id);
    $("enter-course").href = courseLink("/announcements/index.html",id);
  }
  $("code").textContent = (archived ? "已归档 · 课程 " : "课程 ") + course.id;
  $("course-title").textContent = course.title;
  $("description").textContent = course.description;
  $("manage").hidden = !isAdmin() || archived;
  $("syllabus").hidden = archived;
  const rows = (id, pairs, fallback) => {
    $(id).replaceChildren();
    if (!pairs.length) $(id).append(node("li", fallback));
    for (const [first,second] of pairs) {
      const li = node("li", "");
      li.append(node("span", first), node("div", second));
      $(id).append(li);
    }
  };
  rows("team", course.team.map(t => [t.displayName,t.responsibility]), "暂未安排授课教师。");
  rows("chapters", chapters.map(c => ["第 " + c.positionNo + " 章", c.title]), "暂未添加章节。");
  $("detail").hidden = false;
}

for (const id of ["courses","archives","logs"]) $(id).onclick = run(() => show(id));
$("picker").onchange = run(() => select(Number($("picker").value)));

async function editor(id) {
  const [users, roster] = await Promise.all([api("/admin/users"), id ? api("/admin/courses/" + id) : null]);
  const teachers = new Map(roster?.course.team.map(t => [t.userId,t.responsibility]));
  const students = new Set(roster?.studentIds);
  const people = [];
  dialog(id ? "编辑课程" : "新建课程", "course-fields", async values => {
    const payload = { title:values.title.trim(), description:values.description.trim(), team:[], studentIds:[] };
    if (!id) payload.chapters = values.chapters.split("\n").map(line => line.trim()).filter(Boolean);
    for (const { userId, check, task } of people) {
      if (!check.checked) continue;
      if (task) payload.team.push({ userId, responsibility:task.value.trim() });
      else payload.studentIds.push(userId);
    }
    const saved = await api(id ? "/courses/" + id : "/courses", id ? "PATCH" : "POST", payload);
    return async () => {
      await show("courses", saved.id);
      notify(id ? "课程资料已更新。" : "已创建课程 " + saved.id + "。");
    };
  });
  $("outline").hidden = !!id;
  if (id) {
    $("form").elements.namedItem("title").value = roster.course.title;
    $("form").elements.namedItem("description").value = roster.course.description;
  }
  for (const user of users.items) {
    const teacher = user.role === "TEACHER";
    if (!teacher && user.role !== "STUDENT") continue;
    const checked = teacher ? teachers.has(user.id) : students.has(user.id);
    if (user.status !== "ACTIVE" && !checked) continue;
    const check = node("input", "");
    check.type = "checkbox";
    check.checked = checked;
    const label = node("label", user.displayName + "（" + user.id + "）" + (user.status === "ACTIVE" ? "" : "已停用"));
    label.prepend(check);
    const host = teacher ? $("teachers") : $("students");
    host.append(label);
    let task;
    if (teacher) {
      task = node("input", "");
      task.placeholder = "填写教学分工";
      task.setAttribute("aria-label", user.displayName + "的教学分工");
      task.maxLength = 160;
      task.value = teachers.get(user.id) || "";
      task.required = true;
      check.onchange = () => { task.hidden = task.disabled = !check.checked; };
      check.onchange();
      host.append(task);
    }
    people.push({ userId:user.id, check, task });
  }
  if (!$("teachers").childElementCount) $("teachers").textContent = "暂无可选教师，请先在账号管理中审核教师申请。";
  if (!$("students").childElementCount) $("students").textContent = "暂无可选学生。";
}

$("create").onclick = run(() => editor());
$("edit").onclick = run(() => editor(course.id));
$("add-chapter").onclick = () => {
  const id = course.id;
  dialog("添加章节", "chapter-fields", async values => {
    await api("/courses/" + id + "/chapters", "POST", values);
    return () => show("courses", id);
  });
};
$("archive").onclick = () => {
  const {id,title} = course;
  dialog("归档课程", null, async () => {
    await api("/courses/" + id,"PATCH",{ status:"ARCHIVED" });
    return async () => { await show("courses"); notify("课程已归档，历史成绩已保留。"); };
  }, "确认归档");
  $("fields").textContent = "《" + title + "》将从课程目录移除。归档后不能再编辑或提交，仍可查询历史成绩。";
};

for (const [key,label] of Object.entries(actions)) $("filter").elements.action.add(new Option(label,key));
for (const [key,label] of Object.entries(targets)) $("filter").elements.targetType.add(new Option(label,key));
$("filter").onsubmit = event => { event.preventDefault(); run(() => loadLogs(1))(); };
$("prev").onclick = run(() => loadLogs(page-1));
$("next").onclick = run(() => loadLogs(page+1));

async function loadLogs(number) {
  const current = ++version;
  const params = new URLSearchParams({ page:number, size:10 });
  for (const [key,value] of new FormData($("filter"))) if (value) params.set(key,value);
  const data = await api("/admin/audit-logs?" + params);
  if (version !== current) return;
  page = data.page;
  $("events").replaceChildren();
  for (const entry of data.items) {
    const tr = node("tr","");
    const actor = entry.actorId ? entry.actorName + "（" + entry.actorId + "）" : "未知账号";
    const target = (targets[entry.targetType] || entry.targetType) + (entry.targetId ? " " + entry.targetId : "");
    const time = new Date(entry.createdAt).toLocaleString("zh-CN",{hour12:false});
    for (const text of [time, actor, actions[entry.action] || entry.action, target, entry.success ? "成功" : "失败"]) {
      tr.append(node("td",text));
    }
    tr.lastChild.className = entry.success ? "ok" : "fail";
    $("events").append(tr);
  }
  $("total").textContent = data.total ? "共 " + data.total + " 条，第 " + page + " 页" : "没有符合条件的记录。";
  $("prev").disabled = page === 1;
  $("next").disabled = page * data.size >= data.total;
}

run(async () => { setSession(await api("/auth/session")); await show("courses",courseFromUrl()); })();
