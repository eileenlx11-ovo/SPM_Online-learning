import {
  $, $$, api, esc, showMessage, typeLabel, typeClass, statusLabel, statusClass,
  formatPoints, formatDateTime, requireTeacher, selectCourse
} from './common.js';

import { pending, selectAttempts } from '/site/quiz-state.mjs';

const state = {
  quizzes: [],
  published: false,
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
    `<option value="${course.id}">${esc(course.title)}${course.status === 'ARCHIVED' ? '（已归档）' : ''}</option>`).join('');
  const param = Number(new URLSearchParams(location.search).get('courseId'));
  const target = courses.find(course => course.id === param) || courses[0];
  state.courseId = target.id;
  selectCourse(state.courseId);
  select.value = String(target.id);
  return true;
}

/* ---------- 测验下拉与答卷列表 ---------- */

function syncLocation() {
  const url = new URL(location.href);
  const filter = $('#grading-filter').value;
  if (state.quizId) url.searchParams.set('quizId', state.quizId);
  else url.searchParams.delete('quizId');
  if (filter === 'all') url.searchParams.delete('status');
  else url.searchParams.set('status', filter);
  history.replaceState(null, '', url);
  const report = $('#grade-report');
  report.hidden = !state.quizId;
  report.href = `/grades/index.html?courseId=${state.courseId}&quizId=${state.quizId}`;
}

function renderQuizOptions() {
  const rows = state.quizzes.filter(q => q.courseId === state.courseId);
  $('#grading-quiz-id').innerHTML = rows.map(q => {
    const status = q.publishedAt ? '已出分' : q.pendingCount ? '待批改 ' + q.pendingCount + ' 份' :
        q.submittedCount ? '已批完' : '暂无答卷';
    return `<option value="${q.id}">${esc(q.title)}（${status}）</option>`;
  }).join('') || '<option value="">本课程暂无已发布测验</option>';
  return rows;
}

async function loadQuizzes() {
  const rows = renderQuizOptions();
  const requested = Number(new URLSearchParams(location.search).get('quizId'));
  const target = rows.find(q => q.id === requested) ?? rows.find(q => q.pendingCount > 0)
    ?? rows.find(q => q.submittedCount > 0) ?? rows[0];
  $('#grading-quiz-id').value = target?.id ?? '';
  await loadAttempts();
}

async function loadAttempts() {
  const version = ++selectionVersion;
  const select = $('#grading-quiz-id');
  const quizId = Number(select.value);
  const list = $('#grading-list');
  state.quizId = Number.isInteger(quizId) && quizId > 0 ? quizId : null;

  state.published = Boolean(state.quizzes.find(q => q.id === state.quizId)?.publishedAt);
  syncLocation();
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

  const quiz = state.quizzes.find(q => q.id === quizId);
  quiz.submittedCount = state.attempts.length;
  quiz.pendingCount = state.attempts.filter(pending).length;
  renderQuizOptions();
  select.value = String(quizId);
  renderStats();
  await filterAttempts();
}

async function filterAttempts() {
  if (!state.quizId) return;
  syncLocation();
  const { rows, selected } = selectAttempts(state.attempts, $('#grading-filter').value, state.selectedAttemptId);
  state.selectedAttemptId = selected?.id ?? null;
  renderAttempts(rows);
  if (!state.attempts.length) {
    renderDetailEmpty('还没有人交卷', '学生交卷后，答卷会出现在这里。');
  } else if (!selected) {
    ++selectionVersion;
    renderDetailEmpty($('#grading-filter').value === 'pending' ? '没有待批改的答卷' : '还没有已批改的答卷',
      '切换到「全部答卷」可查看本次测验的所有提交。');
  } else {
    await loadAttemptDetail(selected.id);
  }
}

function renderStats() {
  const total = state.attempts.length;
  const remaining = state.attempts.filter(pending).length;
  const graded = total - remaining;
  $('#grade-report').textContent = total && !remaining && !state.published ? '核对并发布成绩' : '成绩与学情';
  $('#grading-stats').innerHTML = `
    <span class="stat-chip">已交答卷<strong>${total}</strong></span>
    <span class="stat-chip ${remaining ? 'pending' : ''}">待批改<strong>${remaining}</strong></span>
    <span class="stat-chip">已批改<strong>${graded}</strong></span>`;
}

function renderAttempts(rows = []) {
  const list = $('#grading-list');
  $('#attempt-count').textContent = `共 ${rows.length} 份`;
  if (!rows.length) {
    list.innerHTML = state.attempts.length ? '<p class="empty-inline">没有符合条件的答卷</p>' :
      '<p class="empty-inline">暂无已提交答卷</p>';
    return;
  }
  list.innerHTML = rows.map(attempt => {
    const active = attempt.id === state.selectedAttemptId ? 'active' : '';
    const pendingLabel = attempt.pendingCount > 0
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
          <span class="attempt-meta">答卷 #${attempt.id} · 提交于 ${formatDateTime(attempt.submittedAt)}</span>
          <span class="attempt-score">${pendingLabel ? '已评分小计' : '得分'} <strong>${formatPoints(attempt.totalScore)}</strong> 分${pendingLabel}</span>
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
      ${state.published ? `<div class="grade-box">成绩已发布 · ${formatPoints(answer.score)} / ${formatPoints(answer.points)} 分
        <p>${esc(answer.feedback || '未填写评语')}</p></div>` : `<div class="grade-box" data-points="${answer.points}">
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
          <button type="button" class="btn-primary btn-sm" data-position="${index + 1}" data-save-grade="${answer.questionId}">保存批改</button>
        </div>
      </div>`}
    </article>`;
}

// 逐题保存会刷新答卷，只在此标签页保留同一份答卷上其余题目的未保存输入。
const unsaved = new Map();
window.addEventListener('beforeunload',event => {
  if (unsaved.size) {
    event.preventDefault();
    event.returnValue = '';
  }
});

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
        <div class="score-big">${pending(detail) ? '<span>已评分小计</span>' : ''}<strong>${formatPoints(totalScore)}</strong><span>/ ${formatPoints(totalPoints)} 分</span></div>
      </div>
    </div>
    <div class="answer-list">${answersHtml}</div>`;

  $$('#grading-detail [data-save-grade]').forEach(button => {
    const key = detail.id + '/' + button.dataset.saveGrade;
    const box = button.closest('.grade-box');
    const score = box.querySelector('.grade-score');
    const feedback = box.querySelector('.grade-feedback');
    const hint = box.querySelector('.grade-state');
    if (unsaved.has(key)) {
      const values = unsaved.get(key);
      score.value = values.score;
      feedback.value = values.feedback;
      hint.textContent = '本题修改未保存';
    }
    box.addEventListener('input', () => {
      unsaved.set(key, {score:score.value, feedback:feedback.value});
      hint.textContent = '本题修改未保存';
    });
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

  const key = attemptId + '/' + questionId;
  const submitted = unsaved.get(key);
  const buttons = $$('#grading-detail [data-save-grade]');
  buttons.forEach(b => b.disabled = true);
  scoreInput.disabled = feedbackInput.disabled = true;
  try {
    const result = await api(`/attempts/${attemptId}/questions/${questionId}/grade`, {
      method: 'PUT',
      body: JSON.stringify({ score, feedback })
    });
    if (unsaved.get(key) === submitted) unsaved.delete(key);
    if (version !== selectionVersion) return;
    const suffix = result.allGraded ? '，该答卷已全部批改完成。' : '。';
    showMessage(`第 ${button.dataset.position} 题已保存，得分 ${formatPoints(result.score)} 分${suffix}`);
    await loadAttempts();
  } catch (error) {
    if (version !== selectionVersion) return;
    showMessage('保存批改失败，' + error.message, true);
  } finally {
    buttons.forEach(b => b.disabled = false);
    scoreInput.disabled = feedbackInput.disabled = false;
  }
}

/* ---------- 事件绑定与启动 ---------- */

function bindEvents() {
  $('#grading-course').addEventListener('change', () => {
    state.courseId = Number($('#grading-course').value) || null;
    selectCourse(state.courseId);
    state.selectedAttemptId = null;
    loadQuizzes();
  });
  $('#grading-quiz-id').addEventListener('change', () => {
    state.selectedAttemptId = null;
    loadAttempts();
  });
  $('#grading-load').addEventListener('click', refresh);
  const filter = $('#grading-filter');
  const value = new URLSearchParams(location.search).get('status');
  if (['pending','graded'].includes(value)) filter.value = value;
  filter.addEventListener('change', filterAttempts);
  $('#grading-list').addEventListener('click', event => {
    const card = event.target.closest('[data-attempt]');
    if (card) loadAttemptDetail(Number(card.dataset.attempt));
  });
}

async function refresh() {
  const version = ++selectionVersion;
  try {
    const {courses, quizzes} = await api('/grades/context');
    if (version !== selectionVersion) return;
    state.quizzes = quizzes;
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

bindEvents();
try {
  await requireTeacher();
  await refresh();
} catch (error) {
  showMessage(error.message, true);
}
