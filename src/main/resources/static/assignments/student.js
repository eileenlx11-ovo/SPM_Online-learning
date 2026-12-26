// 学生端页面逻辑：作业列表、提交/覆盖提交、我的提交记录与教师评语。
import {
  api, bindCourse, loadCourses, download, esc, formatTime, formatScore, formatBytes,
  explainError, submissionStatusLabel
} from "/assignments/api.js";
import { initAuthUI } from "/assignments/auth-ui.js";

const byId = (id) => document.getElementById(id);
const listEl = byId("assignmentList");
const recordsEl = byId("records");
const messageEl = byId("globalMessage");
const courseInput = byId("courseId");
const authArea = byId("authArea");
byId("refresh").addEventListener("click", () => {
  clearMessage();
  load();
});
courseInput.addEventListener("change", () => {
  clearMessage();
  load();
});

function setMessage(text, type = "") {
  messageEl.textContent = text || "";
  messageEl.className = `message ${type}`.trim();
}

function clearMessage() {
  setMessage("");
}

const currentCourseId = bindCourse(courseInput);
let loadVersion = 0;

async function load() {
  setMessage("正在加载…");
  const version = ++loadVersion;
  listEl.replaceChildren();
  recordsEl.replaceChildren();
  const courseId = currentCourseId();
  if (!courseId) return setMessage("请选择课程。", "error");
  try {
    const [assignments, records] = await Promise.all([
      api(`/api/v1/courses/${courseId}/assignments`),
      api(`/api/v1/me/submissions?courseId=${courseId}`)
    ]);
    if (version !== loadVersion) return;
    renderAssignments(assignments);
    renderRecords(records);
    setMessage(`已加载 ${assignments.length} 项已发布作业、${records.length} 条提交记录。`, "ok");
  } catch (error) {
    if (version !== loadVersion) return;
    const hint = explainError(error);
    listEl.innerHTML = `<p class="empty">${esc(hint)}</p>`;
    recordsEl.innerHTML = `<p class="empty">${esc(hint)}</p>`;
    setMessage(hint, "error");
  }
}

function renderAssignments(assignments) {
  if (!assignments.length) {
    listEl.innerHTML = `<p class="empty">该课程暂无已发布的作业。</p>`;
    return;
  }
  listEl.innerHTML = assignments.map(assignmentCard).join("");
}

function assignmentCard(a) {
  const mine = a.mySubmission;
  let badge;
  if (mine) {
    badge = mine.score !== null && mine.score !== undefined
      ? `<span class="badge graded">已批改 ${esc(formatScore(mine.score))} / ${esc(formatScore(a.maxScore))} 分</span>`
      : `<span class="badge submitted">已提交，待批改</span>`;
  } else if (a.overdue) {
    badge = `<span class="badge closed">已截止 · 未提交</span>`;
  } else {
    badge = `<span class="badge todo">未提交</span>`;
  }

  const attachment = a.attachment
    ? `<button type="button" class="link" data-download-attachment="${a.id}" data-file-name="${esc(a.attachment.originalName)}">${esc(a.attachment.originalName)}（${esc(formatBytes(a.attachment.sizeBytes))}）</button>`
    : "无";

  const mineBlock = mine ? minePanel(a, mine) : "";

  const submitBlock = a.overdue
    ? `<p class="notice closed">作业已截止，不能再提交或覆盖；已提交的记录与成绩保留不变。</p>`
    : `
      <form class="submit-form" data-submit-form="${a.id}">
        <label class="file-field">选择文件（不超过 30 MB，支持 PDF、Word、图片等任意格式）
          <input type="file" name="file" required>
        </label>
        <span class="selected-file muted" data-selected-file></span>
        <button type="submit" class="btn primary">${mine ? "重新提交（覆盖原文件）" : "提交作业"}</button>
        <span class="message" data-message role="status"></span>
        ${mine ? `<span class="muted" style="font-size:12px">截止前重新提交会替换原文件，原评分将清空并等待教师重新批改。</span>` : ""}
      </form>`;

  return `
    <article class="assignment" data-id="${a.id}">
      <header class="assignment-head">
        <div>
          <h3>${esc(a.title)}</h3>
          <div class="badges">${badge}</div>
        </div>
        <div class="deadline">
          <span class="muted">截止时间</span>
          <strong>${esc(formatTime(a.dueAt))}</strong>
          <span class="${a.overdue ? "danger" : "muted"}">${a.overdue ? "已截止" : "截止前可提交"}</span>
        </div>
      </header>
      <p class="description">${esc(a.description)}</p>
      <dl class="meta">
        <div><dt>满分</dt><dd>${esc(formatScore(a.maxScore))}</dd></div>
        <div><dt>作业附件</dt><dd>${attachment}</dd></div>
      </dl>
      ${mineBlock}
      ${submitBlock}
    </article>`;
}

function minePanel(a, mine) {
  const graded = mine.score !== null && mine.score !== undefined;
  const feedback = mine.feedback
    ? `<div class="feedback"><span class="label muted">教师评语</span>${esc(mine.feedback)}</div>`
    : `<div class="feedback empty">${graded ? "教师未填写评语。" : "教师尚未批改，暂未生成分数与评语。"}</div>`;
  return `
    <div class="mine">
      <div class="row">
        <span><span class="label">提交时间</span>${esc(formatTime(mine.submittedAt))}</span>
        <span><span class="label">提交文件</span>
          <button type="button" class="link" data-download-submission="${mine.id}" data-file-name="${esc(mine.originalName)}">${esc(mine.originalName)}</button>
        </span>
        <span><span class="label">状态</span>${esc(submissionStatusLabel(mine.status))}</span>
        <span><span class="label">分数</span>${graded ? `${esc(formatScore(mine.score))} / ${esc(formatScore(mine.maxScore))}` : "—"}</span>
      </div>
      ${feedback}
    </div>`;
}

function renderRecords(records) {
  if (!records.length) {
    recordsEl.innerHTML = `<p class="empty">暂无提交记录。提交作业后，这里会显示提交时间、文件、状态、分数与教师评语。</p>`;
    return;
  }
  const rows = records.map((r) => {
    const graded = r.score !== null && r.score !== undefined;
    return `
      <tr>
        <td>${esc(r.assignmentTitle)}</td>
        <td>${esc(formatTime(r.submittedAt))}</td>
        <td><button type="button" class="link" data-download-submission="${r.id}" data-file-name="${esc(r.originalName)}">${esc(r.originalName)}</button></td>
        <td>${esc(submissionStatusLabel(r.status))}</td>
        <td>${graded ? `${esc(formatScore(r.score))} / ${esc(formatScore(r.maxScore))}` : "—"}</td>
        <td class="feedback-cell">${graded && r.feedback ? esc(r.feedback) : (graded ? "教师未填写评语。" : "待批改")}</td>
      </tr>`;
  }).join("");
  recordsEl.innerHTML = `
    <div class="table-wrap">
      <table>
        <thead><tr><th>作业</th><th>提交时间</th><th>文件</th><th>状态</th><th>分数</th><th>教师评语</th></tr></thead>
        <tbody>${rows}</tbody>
      </table>
    </div>`;
}

// 事件委托：文件下载
document.addEventListener("click", async (event) => {
  const attachmentBtn = event.target.closest("[data-download-attachment]");
  if (attachmentBtn) {
    clearMessage();
    try {
      await download(`/api/v1/assignments/${attachmentBtn.dataset.downloadAttachment}/attachment`,
        attachmentBtn.dataset.fileName || "作业附件");
      setMessage("附件已开始下载。", "ok");
    } catch (error) {
      setMessage(explainError(error), "error");
    }
    return;
  }
  const submissionBtn = event.target.closest("[data-download-submission]");
  if (submissionBtn) {
    clearMessage();
    try {
      await download(`/api/v1/submissions/${submissionBtn.dataset.downloadSubmission}/file`,
        submissionBtn.dataset.fileName || "提交文件");
      setMessage("提交文件已开始下载。", "ok");
    } catch (error) {
      setMessage(explainError(error), "error");
    }
  }
});

// 选择文件后显示已选文件名与大小，提交前先核对
listEl.addEventListener("change", (event) => {
  const input = event.target.closest("input[type=file]");
  if (!input) return;
  const form = input.closest("form");
  const hint = form?.querySelector("[data-selected-file]");
  if (!hint) return;
  const file = input.files && input.files[0];
  hint.textContent = file ? `已选择：${file.name}（${formatBytes(file.size)}）` : "";
});

// 事件委托：提交作业
listEl.addEventListener("submit", async (event) => {
  const form = event.target.closest("form[data-submit-form]");
  if (!form) return;
  event.preventDefault();
  const assignmentId = form.dataset.submitForm;
  const message = form.querySelector("[data-message]");
  const input = form.querySelector("input[type=file]");
  const button = form.querySelector("button[type=submit]");
  const show = (text, type) => {
    message.textContent = text || "";
    message.className = `message ${type || ""}`.trim();
  };
  if (!input.files || input.files.length === 0) {
    show("请先选择要提交的文件。", "error");
    return;
  }
  const file = input.files[0];
  if (file.size === 0) {
    show(`文件内容为空，无法提交：${file.name}。`, "error");
    return;
  }
  if (file.size > 30 * 1024 * 1024) {
    show(`文件不能超过 30 MB：${file.name}（${formatBytes(file.size)}）。`, "error");
    return;
  }
  button.disabled = true;
  show("正在提交…");
  try {
    const formData = new FormData();
    formData.append("file", file);
    show(`正在提交 ${file.name}（${formatBytes(file.size)}）…`);
    const saved = await api(`/api/v1/assignments/${assignmentId}/submission`, { method: "PUT", body: formData });
    const success = `提交成功：${saved.originalName}（${formatTime(saved.submittedAt)}）。`;
    await load();
    // load() 会先显示加载结果，这里再覆盖为本次提交的成功提示，避免提示一闪而过
    setMessage(success, "ok");
  } catch (error) {
    button.disabled = false;
    show(explainError(error), "error");
  }
});

async function refreshCourses() {
  loadVersion++;
  listEl.replaceChildren();
  recordsEl.replaceChildren();
  clearMessage();
  try {
    if (await loadCourses(courseInput,"STUDENT")) await load();
  } catch (err) { setMessage(err.message, "error"); }
}
await initAuthUI(authArea, refreshCourses);
await refreshCourses();
