import {
  $, $$, api, esc, showMessage, typeLabel, typeClass, statusLabel, statusClass,
  formatPoints, formatDateTime, requireTeacher, loadTeacherCourses
} from './common.js?v=20261223a';

const state = {
  courseId: null,
  quizId: null,
  attempts: [],
  selectedAttemptId: null
};

// 选课、选卷和切换学生都会使上一轮请求失效，即使后来又选回同一份答卷。
let selectionVersion = 0;

function roundTwo(value) {
  return Math.round((Number(value) + Number.EPSILON) * 100) / 100;
}

/** 用当前教师参与的课程填充下拉，并读取 URL 中合法的 courseId。 */
function initCourses(courses) {
  const select = $('#grading-course');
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

/* ---------- 测验下拉与答卷列表 ---------- */

async function loadQuizzes() {
  if (!state.courseId) return;
  const select = $('#grading-quiz-id');
  const version = ++selectionVersion;
  const previous = select.value;
  state.quizId = null;
  state.attempts = [];
  select.innerHTML = '<option value="">正在加载测验…</option>';
  renderStats();
  renderAttempts();
  renderDetailEmpty('正在加载测验…', '请稍候。');
  let rows;
  try {
    rows = await api(`/courses/${state.courseId}/quizzes`);
  } catch (error) {
    if (version !== selectionVersion) return;
    select.innerHTML = '<option value="">加载测验失败</option>';
    renderDetailEmpty('无法加载测验', '请确认当前教师账号可以管理该课程，或稍后重试。');
    showMessage('加载测验列表失败：' + error.message, true);
    return;
  }

  if (version !== selectionVersion) return;
  if (!rows.length) {
    select.innerHTML = '<option value="">本课程暂无测验</option>';
    renderDetailEmpty('暂无可批改的答卷', '本课程还没有测验，请先到「组卷与发布」创建并发布测验。');
    return;
  }

  select.innerHTML = rows.map(quiz =>
    `<option value="${quiz.id}">${esc(quiz.title)}（${statusLabel(quiz.status)} · ${formatPoints(quiz.totalPoints)} 分）</option>`).join('');

  const requested = Number(new URLSearchParams(location.search).get('quizId'));
  let target;
  if (previous && rows.some(quiz => String(quiz.id) === previous)) {
    target = Number(previous);
  } else if (Number.isInteger(requested) && rows.some(quiz => quiz.id === requested)) {
    target = requested;
  } else {
    // 默认优先选择已有学生答卷的已发布测验，避免教师打开页面只看到空列表
    target = await findPublishedWithAttempts(rows, version);
    if (version !== selectionVersion) return;
    if (!target) {
      const published = rows.find(quiz => quiz.status === 'PUBLISHED');
      target = published ? published.id : rows[0].id;
    }
  }
  select.value = String(target);
  await loadAttempts();
}

async function findPublishedWithAttempts(rows, version) {
  for (const quiz of rows) {
    if (version !== selectionVersion) return null;
    if (quiz.status !== 'PUBLISHED') continue;
    try {
      const attempts = await api(`/quizzes/${quiz.id}/attempts`);
      if (attempts.length) return quiz.id;
    } catch {
      // 单个测验查询失败不影响默认选择
    }
  }
  return null;
}

async function loadAttempts() {
  const version = ++selectionVersion;
  const select = $('#grading-quiz-id');
  const quizId = Number(select.value);
  const list = $('#grading-list');
  state.quizId = Number.isInteger(quizId) && quizId > 0 ? quizId : null;

  if (!state.quizId) {
    state.attempts = [];
    renderStats();
    renderAttempts();
    renderDetailEmpty('暂无测验', '请先在「组卷与发布」中创建并发布测验。');
    return;
  }

  state.attempts = [];
  renderStats();
  $('#attempt-count').textContent = '';
  list.innerHTML = '<p class="loading">正在加载答卷…</p>';
  renderDetailEmpty('正在加载答卷…', '正在读取该测验的学生答卷。');
  try {
    const attempts = await api(`/quizzes/${quizId}/attempts`);
    if (version !== selectionVersion) return;
    state.attempts = attempts;
  } catch (error) {
    if (version !== selectionVersion) return;
    state.attempts = [];
    renderStats();
    renderAttempts();
    renderDetailEmpty('无法加载答卷', '请确认该测验属于当前教师账号的课程，或稍后重试。');
    showMessage('加载答卷失败：' + error.message, true);
    return;
  }

  renderStats();
  renderAttempts();
  if (!state.attempts.length) {
    renderDetailEmpty('该测验暂无已提交答卷', '学生提交后会自动出现在左侧：客观题自动判分，简答题等待教师评分。');
    return;
  }

  const keep = state.attempts.find(attempt => attempt.id === state.selectedAttemptId);
  const pending = state.attempts.find(attempt => attempt.pendingCount > 0);
  const target = keep || pending || state.attempts[0];
  await loadAttemptDetail(target.id);
}

function renderStats() {
  const total = state.attempts.length;
  const pending = state.attempts.filter(attempt => attempt.status === 'SUBMITTED').length;
  const graded = total - pending;
  $('#grading-stats').innerHTML = `
    <span class="stat-chip">已交答卷<strong>${total}</strong></span>
    <span class="stat-chip ${pending ? 'pending' : ''}">待批改<strong>${pending}</strong></span>
    <span class="stat-chip">已批改<strong>${graded}</strong></span>`;
}

function renderAttempts() {
  const list = $('#grading-list');
  $('#attempt-count').textContent = `共 ${state.attempts.length} 份`;
  if (!state.attempts.length) {
    list.innerHTML = '<p class="empty-inline">暂无已提交答卷</p>';
    return;
  }
  list.innerHTML = state.attempts.map(attempt => {
    const active = attempt.id === state.selectedAttemptId ? 'active' : '';
    const pending = attempt.pendingCount > 0
      ? ` · <span class="pending">${attempt.pendingCount} 题待批</span>`
      : '';
    return `
      <button type="button" class="attempt-card ${active}" data-attempt="${attempt.id}">
        <span class="avatar small" aria-hidden="true">${esc((attempt.studentName || '生').slice(0, 1))}</span>
        <span class="attempt-main">
          <span class="attempt-top">
            <strong>${esc(attempt.studentName)}</strong>
            <span class="badge ${statusClass(attempt.status)}">${statusLabel(attempt.status)}</span>
          </span>
          <span class="attempt-meta">学号 ${attempt.studentId} · 提交于 ${formatDateTime(attempt.submittedAt)}</span>
          <span class="attempt-score">得分 <strong>${formatPoints(attempt.totalScore)}</strong> 分${pending}</span>
        </span>
        <span class="chevron" aria-hidden="true">›</span>
      </button>`;
  }).join('');
}

function markActiveAttempt() {
  $$('#grading-list .attempt-card').forEach(card => {
    card.classList.toggle('active', Number(card.dataset.attempt) === state.selectedAttemptId);
  });
}

/* ---------- 答卷详情与批改 ---------- */

function renderDetailEmpty(title, text) {
  $('#grading-detail').innerHTML = `
    <div class="empty">
      <div class="empty-icon">✎</div>
      <strong>${esc(title)}</strong>
      <p>${esc(text)}</p>
    </div>`;
}

async function loadAttemptDetail(attemptId) {
  const version = ++selectionVersion;
  state.selectedAttemptId = attemptId;
  markActiveAttempt();
  renderDetailEmpty('正在读取答卷…', '请稍候。');
  try {
    const detail = await api(`/quizzes/${state.quizId}/attempts/${attemptId}`);
    if (version === selectionVersion) renderDetail(detail);
  } catch (error) {
    if (version !== selectionVersion) return;
    renderDetailEmpty('加载答卷详情失败', '请稍后重试。');
    showMessage('加载答卷详情失败：' + error.message, true);
  }
}

function displayAnswer(text, type) {
  if (text == null || String(text).trim() === '') return '未作答';
  if (type === 'TRUE_FALSE') {
    const value = String(text).trim().toUpperCase();
    if (value === 'TRUE') return '正确';
    if (value === 'FALSE') return '错误';
  }
  return String(text);
}

function standardAnswer(answer) {
  if (answer.correctAnswer == null || answer.correctAnswer === '') return '—';
  return displayAnswer(answer.correctAnswer, answer.type);
}

function objectiveCard(answer, index) {
  const graded = answer.score != null;
  const correct = graded && Number(answer.score) >= Number(answer.points);
  const resultBadge = !graded
    ? '<span class="answer-chip">未判分</span>'
    : `<span class="answer-chip ${correct ? 'right' : 'wrong'}">${correct ? '✓ 正确' : '✗ 错误'}</span>`;
  return `
    <article class="answer-card">
      <div class="answer-head">
        <div class="answer-title">
          <span class="q-no">${index + 1}</span>
          <span class="badge ${typeClass(answer.type)}">${typeLabel(answer.type)}</span>
          <span class="answer-content">${esc(answer.content)}</span>
        </div>
        <span class="points-badge">满分 ${formatPoints(answer.points)} 分</span>
      </div>
      <div class="objective-row">
        <span class="answer-chip">学生作答 <strong>${esc(displayAnswer(answer.answerText, answer.type))}</strong></span>
        <span class="answer-chip">标准答案 <strong>${esc(standardAnswer(answer))}</strong></span>
        ${resultBadge}
        <span class="answer-chip">得分 <strong>${graded ? formatPoints(answer.score) : '—'}</strong> / ${formatPoints(answer.points)} 分</span>
      </div>
    </article>`;
}

function shortCard(answer, index) {
  const hasAnswer = answer.answerText != null && String(answer.answerText).trim() !== '';
  const graded = answer.score != null;
  return `
    <article class="answer-card">
      <div class="answer-head">
        <div class="answer-title">
          <span class="q-no">${index + 1}</span>
          <span class="badge ${typeClass(answer.type)}">${typeLabel(answer.type)}</span>
          <span class="answer-content">${esc(answer.content)}</span>
        </div>
        <span class="points-badge">满分 ${formatPoints(answer.points)} 分</span>
      </div>
      <div class="student-answer">
        <span class="quote-label">学生作答</span>
        <p>${hasAnswer ? esc(answer.answerText) : '<span class="muted">未作答</span>'}</p>
      </div>
      <div class="grade-box" data-points="${answer.points}">
        <div class="grade-fields">
          <label class="field">得分（0 - ${formatPoints(answer.points)} 分）
            <div class="score-input">
              <input type="text" inputmode="decimal" class="grade-score"
                     value="${graded ? formatPoints(answer.score) : ''}"
                     placeholder="如 8 或 7.5" aria-label="第 ${index + 1} 题得分">
              <span>分</span>
            </div>
          </label>
          <label class="field">评语
            <textarea class="grade-feedback" rows="2" placeholder="给学生的反馈（可选）"
                      aria-label="第 ${index + 1} 题评语">${esc(answer.feedback ?? '')}</textarea>
          </label>
        </div>
        <div class="grade-actions">
          <span class="grade-state">${graded ? `当前得分 ${formatPoints(answer.score)} / ${formatPoints(answer.points)} 分` : '尚未批改'}</span>
          <button type="button" class="btn-primary btn-sm" data-save-grade="${answer.questionId}">保存批改</button>
        </div>
      </div>
    </article>`;
}

function renderDetail(detail) {
  const totalPoints = roundTwo(detail.answers.reduce((sum, answer) => sum + Number(answer.points || 0), 0));
  const totalScore = roundTwo(detail.answers.reduce(
    (sum, answer) => sum + (answer.score == null ? 0 : Number(answer.score)), 0));
  const gradedAt = detail.gradedAt ? ` · 批改于 ${formatDateTime(detail.gradedAt)}` : '';
  const answersHtml = detail.answers.length
    ? detail.answers.map((answer, index) =>
        answer.type === 'SHORT' ? shortCard(answer, index) : objectiveCard(answer, index)).join('')
    : '<p class="empty-inline">这份答卷没有题目记录。</p>';

  $('#grading-detail').innerHTML = `
    <div class="detail-head">
      <div>
        <h2>${esc(detail.studentName)}<span class="muted-inline">学号 ${detail.studentId}</span></h2>
        <p class="page-sub">答卷 #${detail.id} · ${esc(detail.quizTitle)} · 提交于 ${formatDateTime(detail.submittedAt)}${gradedAt}</p>
      </div>
      <div class="detail-score">
        <span class="badge ${statusClass(detail.status)}">${statusLabel(detail.status)}</span>
        <div class="score-big"><strong>${formatPoints(totalScore)}</strong><span>/ ${formatPoints(totalPoints)} 分</span></div>
      </div>
    </div>
    <div class="answer-list">${answersHtml}</div>`;

  $$('#grading-detail [data-save-grade]').forEach(button => {
    button.addEventListener('click', () => saveGrade(detail.id, Number(button.dataset.saveGrade), button));
  });
}

async function saveGrade(attemptId, questionId, button) {
  if (!button.isConnected || state.selectedAttemptId !== attemptId) return;
  const version = selectionVersion;
  const box = button.closest('.grade-box');
  const scoreInput = box.querySelector('.grade-score');
  const feedbackInput = box.querySelector('.grade-feedback');
  const points = Number(box.dataset.points);
  const scoreText = scoreInput.value.trim().replace(',', '.');
  const feedback = feedbackInput.value.trim();

  if (!scoreText) {
    showMessage('请填写简答题得分。', true);
    scoreInput.focus();
    return;
  }
  if (!/^\d+(\.\d{1,2})?$/.test(scoreText)) {
    showMessage('得分必须是最多两位小数的非负数，例如 8 或 7.5。', true);
    scoreInput.focus();
    return;
  }
  const score = Number(scoreText);
  if (score > points) {
    showMessage(`得分不能超过该题满分 ${formatPoints(points)} 分。`, true);
    scoreInput.focus();
    return;
  }

  button.disabled = true;
  try {
    const result = await api(`/attempts/${attemptId}/questions/${questionId}/grade`, {
      method: 'PUT',
      body: JSON.stringify({ score, feedback })
    });
    if (version !== selectionVersion) return;
    const suffix = result.allGraded ? '，该答卷已全部批改完成。' : '。';
    showMessage(`已保存第 ${questionId} 题的批改：${formatPoints(result.score)} 分${suffix}`);
    await loadAttempts();
  } catch (error) {
    if (version !== selectionVersion) return;
    button.disabled = false;
    showMessage('保存批改失败：' + error.message, true);
  }
}

/* ---------- 事件绑定与启动 ---------- */

function bindEvents() {
  $('#grading-course').addEventListener('change', () => {
    state.courseId = Number($('#grading-course').value) || null;
    state.selectedAttemptId = null;
    loadQuizzes();
  });
  $('#grading-quiz-id').addEventListener('change', () => {
    state.selectedAttemptId = null;
    loadAttempts();
  });
  $('#grading-load').addEventListener('click', loadQuizzes);
  $('#grading-list').addEventListener('click', event => {
    const card = event.target.closest('[data-attempt]');
    if (card) loadAttemptDetail(Number(card.dataset.attempt));
  });
}

async function boot() {
  bindEvents();
  try {
    const me = await requireTeacher();
    const courses = await loadTeacherCourses(me);
    if (!initCourses(courses)) {
      renderStats();
      renderAttempts();
      renderDetailEmpty('暂无可管理的课程', '当前账号还没有被加入任何课程，请联系管理员在课程团队中添加你。');
      showMessage('当前账号还没有可管理的课程，请联系管理员将你加入课程。');
      return;
    }
    await loadQuizzes();
  } catch (error) {
    showMessage(error.message, true);
  }
}

boot();
