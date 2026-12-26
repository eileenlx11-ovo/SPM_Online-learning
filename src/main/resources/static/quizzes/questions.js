import {
  $, $$, api, esc, showMessage, typeLabel, typeClass, difficultyLabel, difficultyClass,
  numberOrNull, requireTeacher, selectCourse, loadTeacherCourses, loadChapters, chapterTitle, stripOptionPrefix
} from './common.js';

let courseVersion = 0;
const state = {
  courseId: null,
  chapters: [],
  questions: [],
  formType: 'SINGLE',
  submitting: false
};

/** 用当前教师参与的课程填充下拉，并读取 URL 中合法的 courseId。 */
function initCourses(courses) {
  const select = $('#q-course');
  if (!courses.length) {
    state.courseId = null;
    select.innerHTML = '<option value="">暂无可管理课程</option>';
    $('#question-new').disabled = true;
    return false;
  }
  select.innerHTML = courses.map(course =>
    `<option value="${course.id}">${esc(course.title)}</option>`).join('');
  const param = Number(new URLSearchParams(location.search).get('courseId'));
  const target = courses.find(course => course.id === param) || courses[0];
  state.courseId = target.id;
  selectCourse(state.courseId);
  select.value = String(target.id);
  return true;
}

function renderNoCourse() {
  $('#question-count').textContent = '';
  $('#question-list').innerHTML = `
    <div class="empty">
      <div class="empty-icon">?</div>
      <strong>暂无可管理的课程</strong>
      <p>当前账号还没有被加入任何课程，请联系管理员在课程团队中添加你。</p>
    </div>`;
}

function setFormError(text) {
  const box = $('#question-form-error');
  box.textContent = text || '';
  box.hidden = !text;
}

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

  const filter = $('#q-chapter');
  const previousFilter = filter.value;
  filter.innerHTML = `<option value="">全部章节</option>${chapterOptions}`;
  if (previousFilter && state.chapters.some(chapter => String(chapter.id) === previousFilter)) {
    filter.value = previousFilter;
  }

  const dialogSelect = $('#question-chapter');
  const previousDialog = dialogSelect.value;
  dialogSelect.innerHTML = state.chapters.length ? chapterOptions : '<option value="">不指定章节</option>';
  if (previousDialog && state.chapters.some(chapter => String(chapter.id) === previousDialog)) {
    dialogSelect.value = previousDialog;
  }
}

async function loadQuestions() {
  const version = courseVersion;
  $('#question-list').innerHTML = '<p class="loading">正在加载题目…</p>';
  try {
    const questions = await api(`/courses/${state.courseId}/questions`);
    if (version !== courseVersion) return;
    state.questions = questions;
    renderQuestionTable();
  } catch (error) {
    if (version !== courseVersion) return;
    state.questions = [];
    $('#question-list').innerHTML = '';
    $('#question-count').textContent = '';
    showMessage('加载题库失败：' + error.message, true);
  }
}

function filteredQuestions() {
  const chapterId = $('#q-chapter').value;
  const type = $('#q-type').value;
  const difficulty = $('#q-difficulty').value;
  const keyword = $('#q-knowledge').value.trim().toLowerCase();
  return state.questions.filter(question => {
    if (chapterId && String(question.chapterId ?? '') !== chapterId) return false;
    if (type && question.type !== type) return false;
    if (difficulty && question.difficulty !== difficulty) return false;
    if (keyword && !String(question.knowledgePoint || '').toLowerCase().includes(keyword)) return false;
    return true;
  });
}

function optionPreview(question) {
  if (question.type !== 'SINGLE' || !Array.isArray(question.options) || !question.options.length) return '';
  const items = question.options.map((option, index) =>
    `${String.fromCharCode(65 + index)}. ${stripOptionPrefix(option)}`);
  return `<div class="stem-sub">${esc(items.join('　'))}</div>`;
}

function answerCell(question) {
  if (question.type === 'SINGLE' && question.correctAnswer) {
    return `<span class="answer-pill">${esc(question.correctAnswer)}</span>`;
  }
  if (question.type === 'TRUE_FALSE') {
    return question.correctAnswer === 'TRUE'
      ? '<span class="badge easy">正确</span>'
      : '<span class="badge hard">错误</span>';
  }
  return '<span class="muted">教师评分</span>';
}

function renderQuestionTable() {
  if (!state.courseId) return;
  const rows = filteredQuestions();
  const total = state.questions.length;
  $('#question-count').textContent = rows.length === total
    ? `共 ${total} 道题`
    : `筛选出 ${rows.length} / ${total} 道题`;

  const wrap = $('#question-list');
  if (!rows.length) {
    wrap.innerHTML = `
      <div class="empty">
        <div class="empty-icon">?</div>
        <strong>${total ? '没有符合条件的题目' : '题库还是空的'}</strong>
        <p>${total ? '调整筛选条件，或重置后重新查看。' : '点击右上角「新增题目」录入第一道题。'}</p>
      </div>`;
    return;
  }

  wrap.innerHTML = `
    <table>
      <thead>
        <tr>
          <th>题号</th><th>题型</th><th>题干</th><th>知识点</th>
          <th>章节</th><th>难度</th><th>正确答案</th><th>操作</th>
        </tr>
      </thead>
      <tbody>
        ${rows.map(question => `
          <tr>
            <td class="mono">#${question.id}</td>
            <td><span class="badge ${typeClass(question.type)}">${typeLabel(question.type)}</span></td>
            <td class="cell-stem">
              <div class="stem-text">${esc(question.content)}</div>
              ${optionPreview(question)}
            </td>
            <td>${esc(question.knowledgePoint)}</td>
            <td>${esc(chapterTitle(state.chapters, question.chapterId))}</td>
            <td><span class="badge ${difficultyClass(question.difficulty)}">${difficultyLabel(question.difficulty)}</span></td>
            <td>${answerCell(question)}</td>
            <td><button type="button" class="btn-ghost btn-sm" data-edit="${question.id}">编辑</button></td>
          </tr>`).join('')}
      </tbody>
    </table>`;

  $$('#question-list [data-edit]').forEach(button => {
    button.addEventListener('click', () => openQuestionDialog(Number(button.dataset.edit)));
  });
}

/* ---------- 新增 / 编辑题目弹窗 ---------- */

function renumberOptions() {
  const rows = $$('#option-rows .option-row');
  rows.forEach((row, index) => {
    row.querySelector('.opt-letter').textContent = String.fromCharCode(65 + index);
    row.querySelector('input[type="radio"]').value = String(index);
    row.querySelector('.remove-opt').hidden = rows.length <= 2;
  });
}

function addOptionRow(value = '', checked = false, restoring = false) {
  const rowsBox = $('#option-rows');
  if (!restoring && rowsBox.children.length >= 26) {
    setFormError('单选题最多支持 A 到 Z 共 26 个选项。');
    return;
  }
  const row = document.createElement('div');
  row.className = 'option-row';
  row.innerHTML = `
    <input type="radio" name="correct-option" aria-label="设为正确答案">
    <span class="opt-letter"></span>
    <input type="text" class="opt-text" placeholder="请输入选项内容" value="${esc(value)}">
    <button type="button" class="icon-btn remove-opt" aria-label="删除选项" title="删除选项">✕</button>`;
  row.querySelector('input[type="radio"]').checked = checked;
  row.querySelector('input[type="radio"]').addEventListener('change', () => setFormError(''));
  row.querySelector('.remove-opt').addEventListener('click', () => {
    if (rowsBox.children.length <= 2) return;
    row.remove();
    renumberOptions();
  });
  rowsBox.append(row);
  renumberOptions();
}

function setOptionRows(options, answerLetter) {
  const rowsBox = $('#option-rows');
  rowsBox.innerHTML = '';
  const items = Array.isArray(options) && options.length ? options : ['', '', '', ''];
  const answerIndex = answerLetter ? answerLetter.toUpperCase().charCodeAt(0) - 65 : -1;
  items.forEach((option, index) => addOptionRow(stripOptionPrefix(option), index === answerIndex, true));
  while (rowsBox.children.length < 2) addOptionRow('', false);
  renumberOptions();
}

function setFormType(type) {
  state.formType = type;
  $$('#question-type-tabs button').forEach(button => {
    button.classList.toggle('active', button.dataset.type === type);
  });
  $('#single-options-field').hidden = type !== 'SINGLE';
  $('#tf-answer-field').hidden = type !== 'TRUE_FALSE';
  $('#short-answer-field').hidden = type !== 'SHORT';
  if (type === 'SINGLE' && !$('#option-rows').children.length) {
    setOptionRows([], null);
  }
  setFormError('');
}

function resetQuestionForm() {
  $('#question-form').reset();
  $('#question-id').value = '';
  $('#question-form-title').textContent = '新增题目';
  $('#question-difficulty').value = 'EASY';
  if (state.chapters.length) {
    $('#question-chapter').value = String(state.chapters[0].id);
  }
  const trueRadio = document.querySelector('input[name="judge"][value="TRUE"]');
  if (trueRadio) trueRadio.checked = true;
  $('#option-rows').innerHTML = '';
  setFormType('SINGLE');
}

function openQuestionDialog(questionId) {
  if (state.submitting) return;
  resetQuestionForm();
  if (questionId) {
    const question = state.questions.find(item => item.id === questionId);
    if (!question) return;
    $('#question-id').value = String(question.id);
    $('#question-form-title').textContent = `编辑题目 #${question.id}`;
    $('#question-knowledge').value = question.knowledgePoint;
    $('#question-difficulty').value = question.difficulty;
    $('#question-content').value = question.content;
    const chapterSelect = $('#question-chapter');
    chapterSelect.value = question.chapterId != null
      && [...chapterSelect.options].some(option => option.value === String(question.chapterId))
      ? String(question.chapterId)
      : '';
    setFormType(question.type);
    if (question.type === 'SINGLE') {
      setOptionRows(question.options || [], question.correctAnswer);
    }
    if (question.type === 'TRUE_FALSE') {
      const value = question.correctAnswer === 'FALSE' ? 'FALSE' : 'TRUE';
      const radio = document.querySelector(`input[name="judge"][value="${value}"]`);
      if (radio) radio.checked = true;
    }
  }
  const dialog = $('#question-dialog');
  if (!dialog.open) dialog.showModal();
  $('#question-content').focus();
}

async function saveQuestion(event) {
  event.preventDefault();
  if (state.submitting) return;
  setFormError('');

  const type = state.formType;
  const knowledgePoint = $('#question-knowledge').value.trim();
  const content = $('#question-content').value.trim();
  if (!knowledgePoint) {
    setFormError('请填写知识点。');
    $('#question-knowledge').focus();
    return;
  }
  if (!content) {
    setFormError('请填写题干。');
    $('#question-content').focus();
    return;
  }

  let options = [];
  let correctAnswer = null;
  if (type === 'SINGLE') {
    const rows = $$('#option-rows .option-row');
    const texts = rows.map(row => row.querySelector('.opt-text').value.trim());
    if (texts.length > 26) {
      setFormError('请将选项调整至 26 个以内。');
      return;
    }
    if (texts.length < 2) {
      setFormError('单选题至少需要两个选项。');
      return;
    }
    const emptyIndex = texts.findIndex(text => !text);
    if (emptyIndex >= 0) {
      setFormError(`选项 ${String.fromCharCode(65 + emptyIndex)} 还没有填写内容。`);
      rows[emptyIndex].querySelector('.opt-text').focus();
      return;
    }
    const answerIndex = rows.findIndex(row => row.querySelector('input[type="radio"]').checked);
    if (answerIndex < 0) {
      setFormError('请点击选项左侧的圆圈，设置正确答案。');
      return;
    }
    options = texts;
    correctAnswer = String.fromCharCode(65 + answerIndex);
  } else if (type === 'TRUE_FALSE') {
    const checked = document.querySelector('input[name="judge"]:checked');
    correctAnswer = checked ? checked.value : 'TRUE';
  }

  const payload = {
    chapterId: numberOrNull($('#question-chapter').value),
    type,
    knowledgePoint,
    difficulty: $('#question-difficulty').value,
    content,
    options,
    correctAnswer
  };

  const questionId = $('#question-id').value;
  const version = courseVersion;
  state.submitting = true;
  $('#question-submit').disabled = true;
  try {
    if (questionId) {
      const updated = await api(`/questions/${questionId}`, { method: 'PATCH', body: JSON.stringify(payload) });
      if (version !== courseVersion) return;
      showMessage(`已保存题目 #${updated.id} 的修改。`);
    } else {
      const created = await api(`/courses/${state.courseId}/questions`, { method: 'POST', body: JSON.stringify(payload) });
      if (version !== courseVersion) return;
      showMessage(`已新增题目 #${created.id}。`);
    }
    $('#question-dialog').close();
    await loadQuestions();
  } catch (error) {
    if (version !== courseVersion) return;
    setFormError('保存题目失败：' + error.message);
  } finally {
    state.submitting = false;
    $('#question-submit').disabled = false;
  }
}

/* ---------- 事件绑定与启动 ---------- */

async function onCourseChange() {
  const courseId = Number($('#q-course').value);
  if (!courseId) return;
  const version = ++courseVersion;
  state.courseId = courseId;
  selectCourse(state.courseId);
  state.chapters = [];
  state.questions = [];
  $('#question-dialog').close();
  $('#question-new').disabled = true;
  $('#q-chapter').replaceChildren();
  $('#question-chapter').replaceChildren();
  $('#question-filter-reset').click();
  await refreshChapters(version);
  if (version !== courseVersion) return;
  $('#question-new').disabled = false;
  await loadQuestions();
}

function bindEvents() {
  $('#question-filter').addEventListener('submit', event => {
    event.preventDefault();
    renderQuestionTable();
  });
  ['#q-chapter', '#q-type', '#q-difficulty'].forEach(selector => {
    $(selector).addEventListener('change', renderQuestionTable);
  });
  $('#q-knowledge').addEventListener('input', renderQuestionTable);
  $('#question-filter-reset').addEventListener('click', () => {
    $('#q-chapter').value = '';
    $('#q-type').value = '';
    $('#q-difficulty').value = '';
    $('#q-knowledge').value = '';
    renderQuestionTable();
  });

  $('#q-course').addEventListener('change', onCourseChange);

  $('#question-new').addEventListener('click', () => {
    if (!state.courseId) {
      showMessage('请先选择可管理的课程。', true);
      return;
    }
    openQuestionDialog(null);
  });
  $('#question-close').addEventListener('click', () => $('#question-dialog').close());
  $('#question-cancel').addEventListener('click', () => $('#question-dialog').close());
  $('#question-dialog').addEventListener('click', event => {
    if (event.target === $('#question-dialog')) $('#question-dialog').close();
  });
  $('#question-form').addEventListener('submit', saveQuestion);
  $('#question-type-tabs').addEventListener('click', event => {
    const button = event.target.closest('button[data-type]');
    if (button) setFormType(button.dataset.type);
  });
  $('#option-add').addEventListener('click', () => {
    setFormError('');
    addOptionRow('', false);
  });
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
