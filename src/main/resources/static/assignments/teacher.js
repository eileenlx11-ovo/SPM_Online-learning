// 教师端页面逻辑：发布作业与截止时间、草稿发布、编辑作业、提交列表、评分评语、批量下载。
import {
  api, bindCourse, loadCourses, download, esc, formatTime, formatScore, formatBytes, toLocalInput,
  explainError, submissionStatusLabel
} from "/assignments/api.js";
import { initAuthUI } from "/assignments/auth-ui.js";

const byId = (id) => document.getElementById(id);
const listEl = byId("assignmentList");
const globalMessage = byId("globalMessage");
const courseInput = byId("courseId");
const authArea = byId("authArea");
const submissionPanel = byId("submissionPanel");
const submissionTable = byId("submissionTable");
const submissionMessage = byId("submissionMessage");
const submissionHint = byId("submissionHint");
const archiveButton = byId("archiveButton");
const gradeDialog = byId("gradeDialog");
const gradeForm = byId("gradeForm");
const gradeMessage = byId("gradeMessage");

const state = {
  assignments: [],
  selectedAssignmentId: null,
  editingId: null,
  grading: null
};

byId("refresh").addEventListener("click", () => {
  setGlobal("");
  loadAll();
});
const courseId = bindCourse(courseInput);
let context = 0;
let listRequest = 0;
let tableRequest = 0;
let editVersion = 0;

function resetContext() {
  context++;
  listRequest++;
  tableRequest++;
  state.assignments = [];
  state.selectedAssignmentId = null;
  listEl.replaceChildren();
  submissionTable.replaceChildren();
  submissionHint.textContent = "";
  setText(submissionMessage, "");
  submissionPanel.classList.add("hidden");
  closeEdit();
  closeGrade();
  createForm.reset();
  byId("createDueAt").value = defaultDueAt();
  setText(byId("createMessage"), "");
  setGlobal("");
}

courseInput.addEventListener("input", resetContext);
courseInput.addEventListener("change", loadAll);

function setGlobal(text, type = "") {
  globalMessage.textContent = text || "";
  globalMessage.className = `message ${type}`.trim();
}

function setText(el, text, type = "") {
  el.textContent = text || "";
  el.className = `message ${type}`.trim();
}

function defaultDueAt() {
  const date = new Date(Date.now() + 7 * 24 * 60 * 60 * 1000);
  date.setMinutes(0, 0, 0);
  return toLocalInput(date.toISOString());
}

async function loadAll() {
  const request = ++listRequest;
  byId("createForm").closest("section").hidden = true;
  const course = courseId();
  if (!course) return setGlobal("请选择课程。", "error");
  setGlobal("正在加载作业列表…");
  try {
    const assignments = await api(`/api/v1/courses/${course}/assignments`);
    if (request !== listRequest) return;
    byId("createForm").closest("section").hidden = false;
    state.assignments = assignments;
    renderAssignments();
    setGlobal(`共 ${state.assignments.length} 项作业（含草稿）。`, "ok");
    if (state.selectedAssignmentId && state.assignments.some((a) => a.id === state.selectedAssignmentId)) {
      await loadSubmissions(state.selectedAssignmentId);
    } else {
      state.selectedAssignmentId = null;
      submissionPanel.classList.add("hidden");
    }
  } catch (error) {
    if (request !== listRequest) return;
    const hint = explainError(error);
    state.assignments = [];
    listEl.innerHTML = `<p class="empty">${esc(hint)}</p>`;
    setGlobal(hint, "error");
  }
}

function renderAssignments() {
  if (!state.assignments.length) {
    listEl.innerHTML = `<p class="empty">该课程还没有作业。请在上方表单中发布第一份作业。</p>`;
    return;
  }
  listEl.innerHTML = state.assignments.map(assignmentCard).join("");
}

function assignmentCard(a) {
  const draft = a.status === "DRAFT";
  const statusBadge = draft
    ? `<span class="badge draft">草稿（学生不可见）</span>`
    : `<span class="badge published">已发布</span>`;
  // 草稿还没有截止和提交的概念，只展示发布后的信息
  const dueBadge = draft ? "" : (a.overdue
    ? `<span class="badge closed">已截止</span>`
    : `<span class="badge todo">未截止</span>`);
  const counts = draft
    ? ""
    : `<span class="badge">提交 ${a.submissionCount == null ? "—" : a.submissionCount} 份</span><span class="badge">已批 ${a.gradedCount == null ? "—" : a.gradedCount} 份</span>`;
  const attachment = a.attachment
    ? `<button type="button" class="link" data-download-attachment="${a.id}" data-file-name="${esc(a.attachment.originalName)}">${esc(a.attachment.originalName)}（${esc(formatBytes(a.attachment.sizeBytes))}）</button>`
    : "无";
  const selected = a.id === state.selectedAssignmentId;
  return `
    <article class="assignment" data-id="${a.id}" style="${selected ? "border-color:#106b62" : ""}">
      <header class="assignment-head">
        <div>
          <h3>#${a.id} ${esc(a.title)}</h3>
          <div class="badges">${statusBadge}${dueBadge}${counts}</div>
        </div>
        <div class="deadline">
          <span class="muted">截止时间</span>
          <strong>${esc(formatTime(a.dueAt))}</strong>
          <span class="muted">满分 ${esc(formatScore(a.maxScore))}</span>
        </div>
      </header>
      <p class="description">${esc(a.description)}</p>
      <dl class="meta">
        <div><dt>作业附件</dt><dd>${attachment}</dd></div>
      </dl>
      <div class="teacher-actions">
        ${a.status === "DRAFT" ? `<button type="button" class="btn primary small" data-publish="${a.id}">发布</button>` : ""}
        <button type="button" class="btn small" data-edit="${a.id}">编辑 / 调整截止时间</button>
        <button type="button" class="btn small" data-submissions="${a.id}">${selected ? "正在查看提交" : "查看提交与批改"}</button>
      </div>
    </article>`;
}

// ---------- 发布作业 ----------

function validateCreate() {
  const title = byId("createTitleInput").value.trim();
  const description = byId("createDescription").value.trim();
  const dueAtRaw = byId("createDueAt").value;
  const maxScoreRaw = byId("createMaxScore").value;
  if (!title) return { error: "请填写作业标题。" };
  if (!description) return { error: "请填写作业要求。" };
  if (!dueAtRaw) return { error: "请设置截止时间。" };
  const dueDate = new Date(dueAtRaw);
  if (Number.isNaN(dueDate.getTime())) return { error: "截止时间格式不正确。" };
  if (maxScoreRaw === "" || Number.isNaN(Number(maxScoreRaw))) return { error: "请填写有效的满分。" };
  const maxScore = Number(maxScoreRaw);
  if (maxScore <= 0) return { error: "满分必须大于 0。" };
  if (maxScore > 99999.99) return { error: "满分不能超过 99999.99。" };
  if (byId("createMaxScore").validity.stepMismatch) return { error: "满分最多保留两位小数。" };
  const fileInput = byId("createAttachment");
  const file = fileInput.files && fileInput.files.length ? fileInput.files[0] : null;
  if (file && file.size === 0) return { error: "附件内容为空，请重新选择文件。" };
  if (file && file.size > 30 * 1024 * 1024) return { error: "附件不能超过 30 MB。" };
  return { title, description, dueAt: dueDate.toISOString(), maxScore, file };
}

const createForm = byId("createForm");
createForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const messageEl = byId("createMessage");
  const course = courseId();
  if (!course) return setText(messageEl, "请选择课程。", "error");
  const started = context;
  const status = event.submitter?.dataset.status || "PUBLISHED";
  const payload = validateCreate();
  if (payload.error) {
    setText(messageEl, payload.error, "error");
    return;
  }
  const buttons = createForm.querySelectorAll("button[type=submit], button[type=reset]");
  buttons.forEach((b) => { b.disabled = true; });
  setText(messageEl, "正在保存…");
  try {
    let attachmentFileId;
    if (payload.file) {
      const formData = new FormData();
      formData.append("file", payload.file);
      const uploaded = await api(`/api/v1/courses/${course}/assignments/attachments`, { method: "POST", body: formData });
      if (started !== context) return;
      attachmentFileId = uploaded.fileId;
    }
    const body = {
      title: payload.title,
      description: payload.description,
      dueAt: payload.dueAt,
      maxScore: payload.maxScore,
      status
    };
    if (attachmentFileId !== undefined) body.attachmentFileId = attachmentFileId;
    const created = await api(`/api/v1/courses/${course}/assignments`, { method: "POST", json: body });
    if (started !== context) return;
    setText(messageEl, created.status === "DRAFT"
      ? `已保存为草稿（作业 #${created.id}），学生暂时看不到。`
      : `作业已发布（作业 #${created.id}），学生现在可以查看并提交。`, "ok");
    createForm.reset();
    byId("createDueAt").value = defaultDueAt();
    byId("createMaxScore").value = "100";
    await loadAll();
  } catch (error) {
    if (started === context) setText(messageEl, explainError(error), "error");
  } finally {
    buttons.forEach((b) => { b.disabled = false; });
  }
});

// ---------- 编辑作业 ----------

function openEdit(id) {
  const assignment = state.assignments.find((a) => a.id === id);
  if (!assignment) return;
  editVersion++;
  state.editingId = id;
  byId("editTarget").textContent = `#${assignment.id} ${assignment.title}`;
  byId("editTitleInput").value = assignment.title;
  byId("editDescription").value = assignment.description;
  byId("editDueAt").value = toLocalInput(assignment.dueAt);
  byId("editMaxScore").value = formatScore(assignment.maxScore) === "—" ? "" : String(Number(assignment.maxScore));
  byId("editAttachmentCurrent").textContent = assignment.attachment
    ? `当前附件：${assignment.attachment.originalName}（${formatBytes(assignment.attachment.sizeBytes)}）`
    : "当前无附件";
  byId("editAttachment").value = "";
  setText(byId("editMessage"), "");
  byId("editPanel").classList.remove("hidden");
  byId("editPanel").scrollIntoView({ behavior: "smooth", block: "nearest" });
}

function closeEdit() {
  editVersion++;
  state.editingId = null;
  byId("editForm").reset();
  byId("editTarget").textContent = "";
  byId("editAttachmentCurrent").textContent = "";
  byId("editPanel").classList.add("hidden");
  setText(byId("editMessage"), "");
}

byId("editCancel").addEventListener("click", closeEdit);
byId("editForm").addEventListener("submit", async (event) => {
  event.preventDefault();
  const messageEl = byId("editMessage");
  if (!state.editingId) return;
  const version = editVersion;
  const assignment = state.assignments.find((a) => a.id === state.editingId);
  if (!assignment || assignment.courseId !== courseId()) return;
  const title = byId("editTitleInput").value.trim();
  const description = byId("editDescription").value.trim();
  const dueAtRaw = byId("editDueAt").value;
  const maxScoreRaw = byId("editMaxScore").value;
  if (!title) return setText(messageEl, "请填写作业标题。", "error");
  if (!description) return setText(messageEl, "请填写作业要求。", "error");
  if (!dueAtRaw) return setText(messageEl, "请设置截止时间。", "error");
  const dueDate = new Date(dueAtRaw);
  if (Number.isNaN(dueDate.getTime())) return setText(messageEl, "截止时间格式不正确。", "error");
  const maxScore = Number(maxScoreRaw);
  if (maxScoreRaw === "" || Number.isNaN(maxScore) || maxScore <= 0) return setText(messageEl, "请填写大于 0 的满分。", "error");
  if (maxScore > 99999.99) return setText(messageEl, "满分不能超过 99999.99。", "error");
  if (byId("editMaxScore").validity.stepMismatch) return setText(messageEl, "满分最多保留两位小数。", "error");

  // 截止时间输入框只精确到分钟：没有改动时沿用原值，避免把接口返回的秒截掉、把截止时间悄悄提前
  const dueUnchanged = assignment && dueAtRaw === toLocalInput(assignment.dueAt);
  const body = { title, description, dueAt: dueUnchanged ? assignment.dueAt : dueDate.toISOString() };
  if (assignment && Math.abs(Number(assignment.maxScore) - maxScore) > 1e-9) {
    body.maxScore = maxScore;
  }
  const fileInput = byId("editAttachment");
  const file = fileInput.files && fileInput.files.length ? fileInput.files[0] : null;
  if (file && file.size === 0) return setText(messageEl, "附件内容为空，请重新选择文件。", "error");
  if (file && file.size > 30 * 1024 * 1024) return setText(messageEl, "附件不能超过 30 MB。", "error");
  setText(messageEl, "正在保存…");
  try {
    // 选择新附件时先上传拿到 fileId，再随 PATCH 一起提交；不选文件则保留原附件
    if (file) {
      const formData = new FormData();
      formData.append("file", file);
      const uploaded = await api(`/api/v1/courses/${assignment.courseId}/assignments/attachments`, { method: "POST", body: formData });
      if (version !== editVersion) return;
      body.attachmentFileId = uploaded.fileId;
    }
    const updated = await api(`/api/v1/assignments/${assignment.id}`, { method: "PATCH", json: body });
    if (version !== editVersion) return;
    closeEdit();
    setGlobal(`作业 #${updated.id} 已更新。`, "ok");
    await loadAll();
  } catch (error) {
    if (version === editVersion) setText(messageEl, explainError(error), "error");
  }
});

// ---------- 提交列表与批改 ----------

async function loadSubmissions(assignmentId) {
  const request = ++tableRequest;
  submissionTable.replaceChildren();
  state.selectedAssignmentId = assignmentId;
  const assignment = state.assignments.find((a) => a.id === assignmentId);
  submissionPanel.classList.remove("hidden");
  submissionHint.textContent = assignment
    ? `作业 #${assignment.id} ${assignment.title} · 截止 ${formatTime(assignment.dueAt)} · 满分 ${formatScore(assignment.maxScore)}`
    : `作业 #${assignmentId}`;
  setText(submissionMessage, "正在加载提交列表…");
  try {
    const rows = await api(`/api/v1/assignments/${assignmentId}/submissions?includeMissing=true`);
    if (request !== tableRequest) return;
    renderSubmissionTable(rows);
    const submitted = rows.filter((r) => r.submitted).length;
    const graded = rows.filter((r) => r.status === "GRADED").length;
    setText(submissionMessage, `共 ${rows.length} 名学生：已提交 ${submitted} 人，已批改 ${graded} 人。`, "ok");
    renderAssignments();
    submissionPanel.scrollIntoView({ behavior: "smooth", block: "nearest" });
  } catch (error) {
    if (request !== tableRequest) return;
    setText(submissionMessage, explainError(error), "error");
    submissionTable.innerHTML = "";
  }
}

function renderSubmissionTable(rows) {
  if (!rows.length) {
    submissionTable.innerHTML = `<p class="empty">该课程还没有选课学生。</p>`;
    return;
  }
  const body = rows.map((row) => {
    const statusClass = row.status === "GRADED" ? "graded" : (row.status === "SUBMITTED" ? "submitted" : "todo");
    const fileCell = row.submitted
      ? `<button type="button" class="link" data-download-submission="${row.id}" data-file-name="${esc(row.originalName)}">${esc(row.originalName)}</button><div class="muted" style="font-size:12px">${esc(formatBytes(row.sizeBytes))} · ${esc(formatTime(row.submittedAt))}</div>`
      : `<span class="muted">—</span>`;
    const scoreCell = row.status === "GRADED"
      ? `${esc(formatScore(row.score))} / ${esc(formatScore(row.maxScore))}`
      : (row.submitted ? `<span class="muted">待批改</span>` : "—");
    const feedbackCell = row.feedback ? `<div class="feedback-cell">${esc(row.feedback)}</div>` : `<span class="muted">—</span>`;
    const action = row.submitted
      ? `<button type="button" class="btn small ${row.status === "GRADED" ? "" : "primary"}" data-grade="${row.id}" data-file-id="${row.fileId}" data-student="${esc(row.studentName)}" data-max="${esc(formatScore(row.maxScore))}" data-score="${row.score ?? ""}" data-feedback="${esc(row.feedback ?? "")}">${row.status === "GRADED" ? "修改评分" : "评分"}</button>`
      : `<span class="muted">未提交</span>`;
    return `
      <tr>
        <td><strong>${esc(row.studentName)}</strong><div class="muted" style="font-size:12px">${esc(row.studentLoginName)}</div></td>
        <td><span class="badge ${statusClass}">${esc(submissionStatusLabel(row.status))}</span></td>
        <td>${fileCell}</td>
        <td>${scoreCell}</td>
        <td>${feedbackCell}</td>
        <td><div class="cell-actions">${action}</div></td>
      </tr>`;
  }).join("");
  submissionTable.innerHTML = `
    <table>
      <thead><tr><th>学生</th><th>状态</th><th>提交文件 / 时间</th><th>分数 / 满分</th><th>评语</th><th>操作</th></tr></thead>
      <tbody>${body}</tbody>
    </table>`;
}

function openGrade(button) {
  state.grading = {
    submissionId: Number(button.dataset.grade),
    fileId: Number(button.dataset.fileId),
    studentName: button.dataset.student,
    maxScore: Number(button.dataset.max),
    score: button.dataset.score,
    feedback: button.dataset.feedback
  };
  byId("gradeMeta").textContent = `${button.dataset.student} 的提交 · 满分 ${button.dataset.max} 分。保存后会覆盖该次提交原有的分数与评语。`;
  byId("gradeScore").max = button.dataset.max;
  byId("gradeScore").value = button.dataset.score === "" ? "" : button.dataset.score;
  byId("gradeScore").placeholder = `0 ~ ${button.dataset.max}`;
  byId("gradeFeedback").value = button.dataset.feedback || "";
  setText(gradeMessage, "");
  gradeDialog.showModal();
}

function closeGrade() {
  state.grading = null;
  gradeForm.reset();
  byId("gradeMeta").textContent = "";
  setText(gradeMessage, "");
  if (gradeDialog.open) gradeDialog.close();
}

byId("gradeCancel").addEventListener("click", closeGrade);
gradeDialog.addEventListener("close", () => {
  state.grading = null;
});

gradeForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  if (!state.grading) return;
  const grading = state.grading;
  const scoreRaw = byId("gradeScore").value;
  const feedback = byId("gradeFeedback").value;
  if (scoreRaw === "" || Number.isNaN(Number(scoreRaw))) {
    setText(gradeMessage, "请填写分数。", "error");
    return;
  }
  const score = Number(scoreRaw);
  const max = state.grading.maxScore;
  if (score < 0) return setText(gradeMessage, "分数不能为负数。", "error");
  if (score > max) return setText(gradeMessage, `分数不能超过满分 ${max} 分。`, "error");
  if (byId("gradeScore").validity.stepMismatch) return setText(gradeMessage, "分数最多保留两位小数。", "error");
  setText(gradeMessage, "正在保存…");
  try {
    await api(`/api/v1/submissions/${grading.submissionId}/grade`, {
      method: "PUT",
      json: { fileId: grading.fileId, score, feedback }
    });
    if (state.grading !== grading) return;
    const currentContext = context;
    closeGrade();
    await loadAll();
    if (context === currentContext) {
      setGlobal("评分与评语已保存，学生可在本人提交记录中查看。", "ok");
    }
  } catch (error) {
    // 提交文件已被学生重新提交替换：旧 fileId 失效，关闭弹窗并刷新列表，避免继续用旧文件编号保存
    if (error?.status === 409) {
      const currentContext = context;
      if (state.grading === grading) closeGrade();
      await loadAll();
      if (context === currentContext) {
        setGlobal("该提交已更新（学生重新提交过），列表已刷新。请重新打开评分，下载最新文件后再保存。", "error");
      }
      return;
    }
    if (state.grading === grading) setText(gradeMessage, explainError(error), "error");
  }
});

// ---------- 事件委托 ----------

document.addEventListener("click", async (event) => {
  const attachmentBtn = event.target.closest("[data-download-attachment]");
  if (attachmentBtn) {
    try {
      await download(`/api/v1/assignments/${attachmentBtn.dataset.downloadAttachment}/attachment`,
        attachmentBtn.dataset.fileName || "作业附件");
    } catch (error) {
      setGlobal(explainError(error), "error");
    }
    return;
  }
  const submissionDownload = event.target.closest("[data-download-submission]");
  if (submissionDownload) {
    try {
      await download(`/api/v1/submissions/${submissionDownload.dataset.downloadSubmission}/file`,
        submissionDownload.dataset.fileName || "提交文件");
    } catch (error) {
      setText(submissionMessage, explainError(error), "error");
    }
    return;
  }
  const gradeBtn = event.target.closest("[data-grade]");
  if (gradeBtn) {
    openGrade(gradeBtn);
    return;
  }
  const publishBtn = event.target.closest("[data-publish]");
  if (publishBtn) {
    publishBtn.disabled = true;
    try {
      const published = await api(`/api/v1/assignments/${publishBtn.dataset.publish}/publish`, { method: "POST" });
      setGlobal(`作业 #${published.id} 已发布，学生现在可以查看。`, "ok");
      await loadAll();
    } catch (error) {
      publishBtn.disabled = false;
      setGlobal(explainError(error), "error");
    }
    return;
  }
  const editBtn = event.target.closest("[data-edit]");
  if (editBtn) {
    openEdit(Number(editBtn.dataset.edit));
    return;
  }
  const submissionsBtn = event.target.closest("[data-submissions]");
  if (submissionsBtn) {
    await loadSubmissions(Number(submissionsBtn.dataset.submissions));
  }
});

byId("refreshSubmissions").addEventListener("click", () => {
  if (state.selectedAssignmentId) loadSubmissions(state.selectedAssignmentId);
});

archiveButton.addEventListener("click", async () => {
  if (!state.selectedAssignmentId) return;
  archiveButton.disabled = true;
  setText(submissionMessage, "正在打包提交文件…");
  try {
    await download(`/api/v1/assignments/${state.selectedAssignmentId}/submissions/archive`,
      `assignment-${state.selectedAssignmentId}-submissions.zip`);
    setText(submissionMessage, "压缩包已开始下载，内含全部已提交的原件。", "ok");
  } catch (error) {
    setText(submissionMessage, explainError(error), "error");
  } finally {
    archiveButton.disabled = false;
  }
});

// 初始化：先读取登录会话，再加载课程作业
byId("createDueAt").value = defaultDueAt();
byId("createMaxScore").value = "100";
async function refreshCourses() {
  resetContext();
  byId("createForm").closest("section").hidden = true;
  try {
    if (await loadCourses(courseInput,"TEACHER")) await loadAll();
  } catch (err) { setGlobal(err.message, "error"); }
}
await initAuthUI(authArea, refreshCourses);
await refreshCourses();
