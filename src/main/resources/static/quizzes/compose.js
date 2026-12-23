import {
  $, $$, api, esc, showMessage, typeLabel, typeClass, difficultyLabel, difficultyClass,
  statusLabel, statusClass, formatPoints, formatDateTime, numberOrNull,
  requireTeacher, loadTeacherCourses, loadChapters
} from './common.js?v=20261223a';

let courseVersion = 0;
const state = {
  courseId: null,
  chapters: [],
  questions: [],
  quizzes: [],
  selected: new Map(),
  submitting: false
};

/* ---------- 工具 ---------- */

function roundTwo(value) {
  return Math.round((Number(value) + Number.EPSILON) * 100) / 100;
}

/** 分值必须是正数且最多两位小数。 */
function validPointsText(text) {
  return /^\d+(\.\d{1,2})?$/.test(text) && Number(text) > 0;
}

/** 用当前教师参与的课程填充下拉，并读取 URL 中合法的 courseId。 */
function initCourses(courses) {
  const select = $('#compose-course');
  if (!courses.length) {
    state.courseId = null;
    select.innerHTML = '<option value="">暂无可管理课程</option>';
    return false;
  }
  select.innerHTML = courses.map(course =>
    `<option value="${course.id}">${esc(course.title)}</option>`).join('');
  const param = Number(new URLSearchParams(location.search).get('courseId'));
  const target = courses.find(course => course.id === param) || courses[0];
  state.courseId = target.id;
  select.value = String(target.id);
  return true;
}

function renderNoCourse() {
  $('#quiz-list').innerHTML = `
    <div class="empty">
      <div class="empty-icon">＋</div>
      <strong>暂无可管理的课程</strong>
      <p>当前账号还没有被加入任何课程，请联系管理员在课程团队中添加你。</p>
    </div>`;
  $('#compose-questions').innerHTML = '<p class="empty-inline">暂无可管理课程。</p>';
  $('#picker-count').textContent = '';
  renderPicked();
  $('#quiz-submit').disabled = true;
}

/* ---------- 章节与测验列表 ---------- */

async function refreshChapters(version) {
  try {
    const chapters = await loadChapters(state.courseId);
    if (version !== courseVersion) return;
    state.chapters = chapters;
  } catch (error) {
    if (version !== courseVersion) return;
    state.chapters = [];
    showMessage('加载章节失败：' + error.message, true);
  }
  const chapterOptions = state.chapters.map(chapter =>
    `<option value="${chapter.id}">${esc(chapter.title)}</option>`).join('');

  const pick = $('#pick-chapter');
  const previousPick = pick.value;
  pick.innerHTML = `<option value="">全部章节</option>${chapterOptions}`;
  if (previousPick && state.chapters.some(chapter => String(chapter.id) === previousPick)) {
    pick.value = previousPick;
  }

  const quizChapter = $('#quiz-chapter');
  const previousQuiz = quizChapter.value;
  quizChapter.innerHTML = state.chapters.length
    ? chapterOptions
    : '<option value="">不指定章节</option>';
  if (previousQuiz && state.chapters.some(chapter => String(chapter.id) === previousQuiz)) {
    quizChapter.value = previousQuiz;
  } else if (state.chapters.length) {
    quizChapter.value = String(state.chapters[0].id);
  }
}

let quizListVersion = 0;
async function loadQuizzes() {
  if (!state.courseId) return;
  const version = ++quizListVersion;
  const wrap = $('#quiz-list');
  wrap.innerHTML = '<p class="loading">正在加载测验…</p>';
  try {
    const quizzes = await api(`/courses/${state.courseId}/quizzes`);
    if (version !== quizListVersion) return;
    state.quizzes = quizzes;
    renderQuizTable();
  } catch (error) {
    if (version !== quizListVersion) return;
    state.quizzes = [];
    wrap.innerHTML = '';
    showMessage('加载测验列表失败：' + error.message, true);
  }
}

function renderQuizTable() {
  const wrap = $('#quiz-list');
  const rows = state.quizzes;
  if (!rows.length) {
    wrap.innerHTML = `
      <div class="empty">
        <div class="empty-icon">＋</div>
        <strong>本课程还没有测验</strong>
        <p>在下方「新建测验」中从题库选题并保存草稿。</p>
      </div>`;
    return;
  }
  wrap.innerHTML = `
    <table>
      <thead>
        <tr>
          <th>编号</th><th>测验标题</th><th>状态</th><th>题数</th><th>总分</th>
          <th>限交次数</th><th>发布时间</th><th>操作</th>
        </tr>
      </thead>
      <tbody>
        ${rows.map(quiz => `
          <tr>
            <td class="mono">#${quiz.id}</td>
            <td>
              <div class="stem-text">${esc(quiz.title)}</div>
              ${quiz.requirements ? `<div class="stem-sub">${esc(quiz.requirements)}</div>` : ''}
            </td>
            <td><span class="badge ${statusClass(quiz.status)}">${statusLabel(quiz.status)}</span></td>
            <td>${quiz.questionCount}</td>
            <td><strong>${formatPoints(quiz.totalPoints)}</strong> 分</td>
            <td>${quiz.maxAttempts} 次</td>
            <td>${quiz.publishedAt ? formatDateTime(quiz.publishedAt) : '<span class="muted">未发布</span>'}</td>
            <td>
              ${quiz.status === 'DRAFT'
                ? `<button type="button" class="btn-ghost btn-sm" data-publish="${quiz.id}">发布</button>`
                : `<a class="btn-ghost btn-sm" href="grading.html?courseId=${state.courseId}&quizId=${quiz.id}">批改答卷</a>`}
            </td>
          </tr>`).join('')}
      </tbody>
    </table>`;
}

async function publishQuiz(quizId, button) {
  const quiz = state.quizzes.find(item => item.id === quizId);
  if (!quiz || !button.isConnected) return;
  const version = courseVersion;
  const name = `《${quiz.title}》`;
  if (!window.confirm(`确定发布测验${name}吗？\n发布后题目与分值将锁定，学生即可看到该测验。`)) return;
  button.disabled = true;
  try {
    const published = await api(`/quizzes/${quizId}/publish`, { method: 'POST' });
    if (version !== courseVersion) return;
    showMessage(`测验 #${published.id}《${published.title}》已发布。`);
    await loadQuizzes();
  } catch (error) {
    if (version !== courseVersion) return;
    button.disabled = false;
    showMessage('发布失败：' + error.message, true);
  }
}

/* ---------- 从题库选题 ---------- */

async function loadQuestions() {
  const version = courseVersion;
  $('#compose-questions').innerHTML = '<p class="loading">正在加载题库…</p>';
  try {
    const questions = await api(`/courses/${state.courseId}/questions`);
    if (version !== courseVersion) return;
    state.questions = questions;
    renderPicker();
    renderPicked();
  } catch (error) {
    if (version !== courseVersion) return;
    state.questions = [];
    $('#compose-questions').innerHTML = '';
    $('#picker-count').textContent = '';
    showMessage('加载题库失败：' + error.message, true);
  }
}

function filteredQuestions() {
  const chapterId = $('#pick-chapter').value;
  const type = $('#pick-type').value;
  const difficulty = $('#pick-difficulty').value;
  const keyword = $('#pick-knowledge').value.trim().toLowerCase();
  return state.questions.filter(question => {
    if (chapterId && String(question.chapterId ?? '') !== chapterId) return false;
    if (type && question.type !== type) return false;
    if (difficulty && question.difficulty !== difficulty) return false;
    if (keyword && !String(question.knowledgePoint || '').toLowerCase().includes(keyword)) return false;
    return true;
  });
}

function renderPicker() {
  const rows = filteredQuestions();
  const total = state.questions.length;
  $('#picker-count').textContent = rows.length === total
    ? `共 ${total} 道题`
    : `筛选出 ${rows.length} / ${total} 道题`;

  const box = $('#compose-questions');
  if (!rows.length) {
    box.innerHTML = `
      <p class="empty-inline">${total ? '没有符合筛选条件的题目，请调整条件。' : '题库为空，请先到「题库管理」录入题目。'}</p>`;
    return;
  }

  box.innerHTML = rows.map(question => {
    const selected = state.selected.get(question.id);
    return `
      <div class="pick-row ${selected ? 'selected' : ''}" data-row="${question.id}">
        <input type="checkbox" class="pick-check" data-id="${question.id}" ${selected ? 'checked' : ''} aria-label="选择题目 ${question.id}">
        <div class="pick-main">
          <div class="pick-content">${esc(question.content)}</div>
          <div class="pick-meta">
            <span class="badge ${typeClass(question.type)}">${typeLabel(question.type)}</span>
            <span>${esc(question.knowledgePoint)}</span>
            <span class="dot">·</span>
            <span class="badge ${difficultyClass(question.difficulty)}">${difficultyLabel(question.difficulty)}</span>
            <span class="dot">·</span>
            <span class="mono">#${question.id}</span>
          </div>
        </div>
        <label class="points-field">
          <input class="pick-points" data-id="${question.id}" type="text" inputmode="decimal"
                 value="${selected ? formatPoints(selected.points) : '10'}"
                 ${selected ? '' : 'disabled'} aria-label="题目 ${question.id} 分值">
          <span>分</span>
        </label>
      </div>`;
  }).join('');
}

function renderPicked() {
  const entries = [...state.selected.values()];
  $('#picked-count').textContent = `${entries.length} 题`;
  const box = $('#picked-list');
  if (!entries.length) {
    box.innerHTML = '<p class="empty-inline">还没有选择题目，请在左侧勾选。</p>';
  } else {
    box.innerHTML = entries.map((entry, index) => `
      <div class="picked-item">
        <span class="picked-no">${index + 1}</span>
        <div class="picked-main">
          <div class="picked-content">${esc(entry.question.content)}</div>
          <small>${typeLabel(entry.question.type)} · ${esc(entry.question.knowledgePoint)}</small>
        </div>
        <span class="picked-points">${formatPoints(entry.points)} 分</span>
        <button type="button" class="icon-btn" data-remove="${entry.question.id}"
                aria-label="移除题目 ${entry.question.id}" title="移除题目">✕</button>
      </div>`).join('');
  }
  const total = entries.reduce((sum, entry) => sum + Number(entry.points || 0), 0);
  $('#quiz-total').textContent = formatPoints(roundTwo(total));
}

function onPickerChange(event) {
  const target = event.target;

  if (target.classList.contains('pick-check')) {
    const id = Number(target.dataset.id);
    const row = target.closest('.pick-row');
    const pointsInput = row.querySelector('.pick-points');
    if (target.checked) {
      const text = pointsInput.value.trim();
      const points = validPointsText(text) ? roundTwo(Number(text)) : 10;
      pointsInput.value = formatPoints(points);
      pointsInput.disabled = false;
      row.classList.add('selected');
      const question = state.questions.find(item => item.id === id);
      if (question) state.selected.set(id, { question, points });
    } else {
      pointsInput.disabled = true;
      row.classList.remove('selected');
      state.selected.delete(id);
    }
    renderPicked();
    return;
  }

  if (target.classList.contains('pick-points')) {
    const id = Number(target.dataset.id);
    const selected = state.selected.get(id);
    if (!selected) return;
    const text = target.value.trim();
    if (validPointsText(text)) {
      selected.points = roundTwo(Number(text));
      target.value = formatPoints(selected.points);
    } else {
      target.value = formatPoints(selected.points);
      showMessage('每题分值必须大于 0，且最多保留两位小数。', true);
    }
    renderPicked();
  }
}

function onPickerInput(event) {
  const target = event.target;
  if (!target.classList.contains('pick-points')) return;
  const id = Number(target.dataset.id);
  const selected = state.selected.get(id);
  if (!selected) return;
  const text = target.value.trim();
  if (!validPointsText(text)) return;
  selected.points = roundTwo(Number(text));
  renderPicked();
}

function removePicked(id) {
  if (!state.selected.delete(id)) return;
  const row = $(`.pick-row[data-row="${id}"]`);
  if (row) {
    row.classList.remove('selected');
    const checkbox = row.querySelector('.pick-check');
    if (checkbox) checkbox.checked = false;
    const points = row.querySelector('.pick-points');
    if (points) points.disabled = true;
  }
  renderPicked();
}

/* ---------- 保存测验 ---------- */

function resetBuilder() {
  state.selected.clear();
  $('#quiz-form').reset();
  $('#quiz-attempts').value = '1';
  if (state.chapters.length) {
    $('#quiz-chapter').value = String(state.chapters[0].id);
  }
  renderPicker();
  renderPicked();
}

async function saveQuiz(event) {
  event.preventDefault();
  if (state.submitting) return;

  const title = $('#quiz-title').value.trim();
  if (!title) {
    showMessage('请填写测验标题。', true);
    $('#quiz-title').focus();
    return;
  }
  const attemptsText = $('#quiz-attempts').value.trim();
  const attempts = Number(attemptsText);
  if (!/^\d+$/.test(attemptsText) || attempts < 1 || attempts > 2147483647) {
    showMessage('限交次数必须为大于 0 的整数。', true);
    $('#quiz-attempts').focus();
    return;
  }
  const entries = [...state.selected.values()];
  if (!entries.length) {
    showMessage('请先从左侧题库勾选至少一道题目。', true);
    return;
  }
  for (const entry of entries) {
    if (!Number.isFinite(Number(entry.points)) || Number(entry.points) < 0.01) {
      showMessage(`题目 #${entry.question.id} 的分值必须大于等于 0.01。`, true);
      return;
    }
  }

  const payload = {
    title,
    requirements: $('#quiz-requirements').value.trim(),
    chapterId: numberOrNull($('#quiz-chapter').value),
    maxAttempts: attempts,
    questions: entries.map(entry => ({
      questionId: entry.question.id,
      points: roundTwo(entry.points)
    }))
  };

  const version = courseVersion;
  state.submitting = true;
  const button = $('#quiz-submit');
  button.disabled = true;
  try {
    const quiz = await api(`/courses/${state.courseId}/quizzes`, {
      method: 'POST',
      body: JSON.stringify(payload)
    });
    if (version !== courseVersion) return;
    showMessage(`已创建草稿测验 #${quiz.id}《${quiz.title}》，共 ${quiz.questionCount} 题，总分 ${formatPoints(quiz.totalPoints)} 分。`);
    resetBuilder();
    await loadQuizzes();
  } catch (error) {
    if (version !== courseVersion) return;
    showMessage('创建测验失败：' + error.message, true);
  } finally {
    state.submitting = false;
    button.disabled = false;
  }
}

/* ---------- 事件绑定与启动 ---------- */

async function onCourseChange() {
  const courseId = Number($('#compose-course').value);
  if (!courseId) return;
  const version = ++courseVersion;
  state.courseId = courseId;
  state.chapters = [];
  state.questions = [];
  state.quizzes = [];
  $('#pick-chapter').replaceChildren();
  $('#quiz-chapter').replaceChildren();
  resetBuilder();
  $('#pick-type').value = '';
  $('#pick-difficulty').value = '';
  $('#pick-knowledge').value = '';
  const quizzes = loadQuizzes();
  await refreshChapters(version);
  if (version !== courseVersion) return;
  await Promise.all([loadQuestions(), quizzes]);
}

function bindEvents() {
  $('#compose-course').addEventListener('change', onCourseChange);
  $('#quiz-refresh').addEventListener('click', loadQuizzes);
  $('#quiz-list').addEventListener('click', event => {
    const button = event.target.closest('[data-publish]');
    if (button) publishQuiz(Number(button.dataset.publish), button);
  });

  ['#pick-chapter', '#pick-type', '#pick-difficulty'].forEach(selector => {
    $(selector).addEventListener('change', renderPicker);
  });
  $('#pick-knowledge').addEventListener('input', renderPicker);
  $('#compose-questions').addEventListener('change', onPickerChange);
  $('#compose-questions').addEventListener('input', onPickerInput);
  $('#picked-list').addEventListener('click', event => {
    const button = event.target.closest('[data-remove]');
    if (button) removePicked(Number(button.dataset.remove));
  });

  $('#quiz-form').addEventListener('submit', saveQuiz);
}

async function boot() {
  bindEvents();
  try {
    const me = await requireTeacher();
    const courses = await loadTeacherCourses(me);
    if (!initCourses(courses)) {
      renderNoCourse();
      showMessage('当前账号还没有可管理的课程，请联系管理员将你加入课程。');
      return;
    }
    await onCourseChange();
  } catch (error) {
    showMessage(error.message, true);
  }
}

boot();
