import { initialCourse, matchesCourse, studyUrl } from './course-url.mjs';

const $ = (id) => document.getElementById(id);
const labels = {
  SINGLE: '单选题',
  TRUE_FALSE: '判断题',
  SHORT: '简答题',
  NOT_STARTED: '未开始',
  DRAFT: '作答中',
  SUBMITTED: '待教师批改',
  GRADED: '已批改'
};
let csrf,
  paper,
  version = 0,
  savedVersion = 0,
  saveTimer,
  saving = Promise.resolve(),
  busy = false;
function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (className) node.className = className;
  return node;
}
function message(text, error = false) {
  $('message').textContent = text;
  $('message').className = error ? 'error' : '';
  $('message').hidden = !text;
}
function updateHomeLinks(courseId) {
  const home = /^[1-9]\d*$/.test(courseId) ? '/attempts/home?courseId=' + courseId : '/';
  $('home-link').href = home;
  document.querySelector('.brand').href = home;
}
function updateLocation(attemptId) {
  const courseId = $('course').value;
  history.replaceState(null, '', studyUrl(location.href, courseId, attemptId));
  updateHomeLinks(courseId);
}
function showLogin(title) {
  clearTimeout(saveTimer);
  message('');
  csrf = null;
  paper = null;
  $('submit-dialog').close('cancel');
  $('account-link').textContent = '账号与个人中心';
  updateHomeLinks(new URLSearchParams(location.search).get('courseId'));
  $('study-nav').hidden = true;
  $('login-title').textContent = title;
  $('login-panel').hidden = false;
  for (const id of ['course', 'quiz-list', 'workspace', 'wrong-list']) $(id).replaceChildren();
  show('login');
}
async function api(path, method = 'GET', body, revision) {
  const token = csrf;
  const response = await fetch('/api/v1' + path, {
    method,
    credentials: 'same-origin',
    headers: {
      ...(revision !== undefined ? { 'X-Draft-Revision': String(revision) } : {}),
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(method !== 'GET' ? { 'X-CSRF-Token': csrf } : {})
    },
    body: body ? JSON.stringify(body) : undefined
  });
  const result = await response.json();
  if (token !== csrf) throw new DOMException('登录状态已改变', 'AbortError');
  if (!response.ok) {
    const error = new Error(result.message || '请求失败，请稍后重试');
    error.status = response.status;
    throw error;
  }
  return result.data;
}
async function run(action) {
  try {
    await action();
  } catch (error) {
    if (error.name === 'AbortError') return;
    if (error.status === 401) return showLogin('登录已失效，请重新登录');
    message(error.message || '网络异常，请检查连接后重试。', true);
  }
}
function button(text, handler, secondary = false) {
  const node = el('button', text, secondary ? 'secondary' : '');
  node.type = 'button';
  node.onclick = () =>
    run(async () => {
      node.disabled = true;
      try {
        await handler();
      } finally {
        node.disabled = false;
      }
    });
  return node;
}
function meta(values) {
  const node = el('div', null, 'meta');
  values.forEach((value) => node.append(el('span', value)));
  return node;
}
function show(view) {
  $('quiz-section').hidden = view !== 'quiz';
  $('workspace').hidden = view !== 'paper';
  $('wrong-section').hidden = view !== 'wrong';
  for (const name of ['quiz', 'wrong']) {
    $(name + '-tab').classList.toggle('active', view === name || (view === 'paper' && name === 'quiz'));
    $(name + '-tab').removeAttribute('aria-current');
  }
  $((view === 'wrong' ? 'wrong' : 'quiz') + '-tab').setAttribute('aria-current', 'page');
}
async function leave(view) {
  if (busy) return;
  busy = true;
  const form = $('paper-form');
  if (form) form.inert = true;
  try {
    await flush();
    clearTimeout(saveTimer);
    paper = null;
    $('workspace').replaceChildren();
    updateLocation();
    message('');
    show(view);
  } finally {
    if (form) form.inert = false;
    busy = false;
  }
}
async function loadQuizzes() {
  message('');
  const list = $('quiz-list');
  list.replaceChildren(el('p', '正在读取测验…', 'muted'));
  const courseId = $('course').value;
  updateLocation();
  if (!courseId) {
    list.replaceChildren(el('p', '你还没有加入课程，请联系任课教师。', 'empty'));
    return;
  }
  const data = await api('/me/courses/' + courseId + '/quizzes');
  if (courseId !== $('course').value) return;
  list.replaceChildren();
  if (!data.length) list.append(el('p', '本课程暂时没有已发布的测验。', 'empty'));
  for (const quiz of data) {
    const card = el('article', null, 'card');
    card.append(
      el('span', labels[quiz.status], 'badge' + (quiz.status === 'SUBMITTED' ? ' pending' : '')),
      el('h2', quiz.title),
      el('p', quiz.requirements, 'muted'),
      meta([
        quiz.questionCount + ' 道题',
        '总分 ' + quiz.totalPoints,
        '已提交 ' + quiz.usedAttempts + ' / ' + quiz.maxAttempts + ' 次'
      ])
    );
    const actions = el('div', null, 'actions');
    actions.append(button('查看测验要求', () => requirements(quiz)));
    if (quiz.currentAttemptId)
      actions.append(
        button(
          quiz.status === 'DRAFT' && !quiz.gradesPublished ? '继续作答' : '查看答卷',
          () => openPaper(quiz.currentAttemptId),
          true
        )
      );
    card.append(actions);
    list.append(card);
  }
}
async function requirements(quiz) {
  const data = await api('/me/quizzes/' + quiz.id + '/requirements');
  if (String(data.courseId) !== $('course').value) return;
  show('paper');
  $('workspace').replaceChildren();
  const back = button('← 返回测验列表', async () => {
    await leave('quiz');
    await loadQuizzes();
  });
  back.className = 'back';
  const card = el('article', null, 'card');
  card.append(
    el('p', '作答前请阅读', 'eyebrow'),
    el('h2', data.title),
    el('p', data.requirements),
    meta(['总分 ' + data.totalPoints, '已提交 ' + data.usedAttempts + ' / ' + data.maxAttempts + ' 次'])
  );
  const counts = new Map();
  data.questions.forEach((q) => {
    const item = counts.get(q.type) || { count: 0, points: 0 };
    item.count++;
    item.points += q.points;
    counts.set(q.type, item);
  });
  const list = el('ul', null, 'requirements-list');
  for (const [type, item] of counts)
    list.append(el('li', labels[type] + '：' + item.count + ' 题，共 ' + item.points + ' 分'));
  card.append(list);
  card.append(
    el('p', '答案会自动暂存，也可手动保存；交卷后客观题自动判分，简答题等待教师批改。', 'muted')
  );
  if (data.courseArchived) card.append(el('p', '本课程已归档，仅可查看已有答卷。', 'muted'));
  else if (data.gradesPublished) card.append(el('p', '成绩已发布，仅可查看已有答卷。', 'muted'));
  else if (quiz.status === 'DRAFT')
    card.append(button('继续作答', () => openPaper(quiz.currentAttemptId)));
  else if (data.usedAttempts < data.maxAttempts)
    card.append(
      button('开始作答', async () => {
        const result = await api('/quizzes/' + data.id + '/attempts', 'POST');
        await openPaper(result.id);
      })
    );
  else card.append(el('p', '已达到提交次数限制，可返回列表查看已交答卷。', 'muted'));
  $('workspace').append(back, card);
}
function answerFields(question, group, disabled) {
  const fieldset = el('fieldset', null, 'question');
  fieldset.disabled = disabled;
  const legend = el('legend');
  legend.append(el('div', question.content, 'question-content'));
  fieldset.append(legend);
  const answers =
    question.type === 'TRUE_FALSE'
      ? [
          ['TRUE', '正确'],
          ['FALSE', '错误']
        ]
      : question.options.map((option, i) => [
          String.fromCharCode(65 + i),
          String.fromCharCode(65 + i) + '. ' + option
        ]);
  if (question.type === 'SHORT') {
    const input = el('textarea');
    input.name = group;
    input.maxLength = 20000;
    input.value = question.answerText || '';
    input.placeholder = '在这里填写你的答案…';
    input.setAttribute('aria-label', '简答题答案');
    fieldset.append(input);
  } else
    for (const [value, text] of answers) {
      const label = el('label', null, 'option');
      const input = el('input');
      input.type = 'radio';
      input.name = group;
      input.value = value;
      input.checked = question.answerText === value;
      label.append(input, el('span', text));
      fieldset.append(label);
    }
  return fieldset;
}
async function openPaper(id) {
  const selected = $('course').value;
  const data = await api('/me/attempts/' + id + '/paper');
  if (selected !== $('course').value) return;
  if (!matchesCourse(location.href, data.courseId)) {
    await loadQuizzes();
    message('该答卷不属于当前课程，请从本课程的测验列表中选择。', true);
    return;
  }
  $('course').value = String(data.courseId);
  clearTimeout(saveTimer);
  paper = data;
  version = 0;
  savedVersion = 0;
  show('paper');
  message('');
  updateLocation(id);
  const root = $('workspace');
  root.replaceChildren();
  const readonly = data.status !== 'DRAFT' || data.courseArchived || data.gradesPublished;
  const back = button('← 返回测验列表', async () => {
    await leave('quiz');
    await loadQuizzes();
  });
  back.className = 'back';
  const header = el('div', null, 'card');
  header.append(
    el('span', labels[data.status], 'badge'),
    el('h2', data.title),
    meta(['第 ' + data.attemptNo + ' 次作答', data.questions.length + ' 道题'])
  );
  if (data.status !== 'DRAFT') {
    const summary =
      data.objectiveScore != null
        ? '客观题得分：' + data.objectiveScore + ' 分'
        : data.pendingManualGrading
          ? '简答题待教师批改，成绩发布后可查看分数。'
          : '批改已完成，成绩发布后可查看分数。';
    header.append(el('p', summary, 'muted'));
  }
  if (data.courseArchived) header.append(el('p', '课程已归档，当前答卷只可查看。', 'muted'));
  else if (data.gradesPublished && data.status === 'DRAFT')
    header.append(el('p', '成绩已发布，当前草稿只可查看。', 'muted'));
  root.append(back, header);
  const form = el('form');
  form.id = 'paper-form';
  form.autocomplete = 'off';
  form.onsubmit = (event) => event.preventDefault();
  data.questions.forEach((question, i) => {
    const card = el('div', null, 'card');
    const heading = el('div', null, 'question-heading');
    heading.append(
      el('strong', String(i + 1).padStart(2, '0') + ' / ' + labels[question.type]),
      el('span', question.points + ' 分')
    );
    card.append(heading, answerFields(question, 'q-' + question.questionId, readonly));
    form.append(card);
  });
  form.oninput = () => {
    if (busy) return;
    version++;
    $('save-state').textContent = '有待保存的作答';
    clearTimeout(saveTimer);
    saveTimer = setTimeout(() => run(flush), 1000);
    updateAnswered();
  };
  root.append(form);
  if (!readonly) {
    const bar = el('div', null, 'paper-summary');
    const info = el('div');
    info.append(el('strong', '', ''), el('div', '作答已从服务器读取', 'save-state'));
    info.firstChild.id = 'answered-count';
    info.lastChild.id = 'save-state';
    const actions = el('div', null, 'actions');
    actions.append(
      button(
        '保存草稿',
        async () => {
          if (!busy) await flush(true);
        },
        true
      ),
      button('提交试卷', confirmSubmit)
    );
    bar.append(info, actions);
    root.append(bar);
    updateAnswered();
  }
  window.scrollTo({ top: 0, behavior: 'smooth' });
}
function currentAnswers() {
  const form = $('paper-form');
  return paper.questions.map((q) => ({
    questionId: q.questionId,
    answerText: form.elements.namedItem('q-' + q.questionId)?.value || ''
  }));
}
function updateAnswered() {
  if ($('answered-count'))
    $('answered-count').textContent =
      '已作答 ' +
      currentAnswers().filter((q) => q.answerText.trim()).length +
      ' / ' +
      paper.questions.length +
      ' 题';
}
function flush(force = false) {
  if (!paper || paper.status !== 'DRAFT' || paper.courseArchived || paper.gradesPublished) return Promise.resolve();
  const draft = paper;
  clearTimeout(saveTimer);
  const task = async () => {
    if (paper !== draft || draft.status !== 'DRAFT') return;
    if (savedVersion === version && !force) return;
    const snapshot = version,
      id = paper.id,
      answers = currentAnswers();
    $('save-state').textContent = '正在保存…';
    try {
      const receipt = await api('/me/attempts/' + id + '/answers', 'PUT', { answers }, draft.revision);
      if (paper !== draft) return;
      draft.revision = receipt.revision;
      savedVersion = snapshot;
      $('save-state').textContent =
        savedVersion === version
          ? '已保存 · ' + new Date().toLocaleTimeString('zh-CN', { hour12: false })
          : '有待保存的作答';
    } catch (error) {
      if (paper !== draft) return;
      if ($('save-state')) $('save-state').textContent = error.status === 409 ? error.message : '保存失败，请手动重试';
      throw error;
    }
  };
  saving = saving.catch(() => {}).then(task);
  return saving;
}
async function confirmSubmit() {
  const draft = paper;
  if (busy || draft?.status !== 'DRAFT' || draft.gradesPublished || draft.courseArchived) return;
  const unanswered = currentAnswers().filter((q) => !q.answerText.trim()).length;
  $('submit-summary').textContent = unanswered
    ? '你还有 ' + unanswered + ' 道题未作答。'
    : '所有题目都已作答。';
  const dialog = $('submit-dialog');
  dialog.returnValue = '';
  dialog.showModal();
  const result = await new Promise((resolve) =>
    dialog.addEventListener('close', () => resolve(dialog.returnValue), { once: true })
  );
  if (result !== 'submit' || paper !== draft) return;
  busy = true;
  const id = paper.id;
  const fields = [...$('paper-form').querySelectorAll('fieldset')];
  fields.forEach((f) => (f.disabled = true));
  try {
    await flush();
    if (paper !== draft) return;
    const receipt = await api('/me/attempts/' + id + '/submit', 'POST', undefined, draft.revision);
    if (paper !== draft) return;
    paper.status = receipt.status;
    await openPaper(id);
    message('交卷成功，已保存第 ' + receipt.attemptNo + ' 次作答。');
  } catch (error) {
    if (error.status === 401 || paper?.id !== id) throw error;
    // 服务端可能已完成交卷。先查回执，避免重试时用草稿覆盖已交答卷。
    const latest = await api('/me/attempts/' + id + '/paper').catch(() => null);
    if (!latest || latest.status === 'DRAFT') throw error;
    await openPaper(id);
    message('答卷已提交。');
  } finally {
    busy = false;
    if (paper?.status === 'DRAFT') fields.forEach((f) => (f.disabled = false));
  }
}
async function loadWrong() {
  const root = $('wrong-list');
  root.replaceChildren(el('p', '正在整理已发布的客观错题…', 'muted'));
  const data = await api('/me/wrong-questions');
  root.replaceChildren();
  if (!data.length) root.append(el('p', '暂时没有已发布的客观错题，继续保持。', 'empty'));
  data.forEach((q) => {
    const card = el('article', null, 'card');
    const info = meta([q.quizTitle, labels[q.type], '已练习 ' + q.practiceCount + ' 次']);
    card.append(info);
    const form = el('form');
    form.onsubmit = (event) => event.preventDefault();
    const question = { ...q, answerText: '' };
    form.append(answerFields(question, 'practice-' + q.questionId, false));
    const original =
      q.type === 'TRUE_FALSE'
        ? { TRUE: '正确', FALSE: '错误' }[q.answerText] || '未作答'
        : q.answerText || '未作答';
    const feedback = el('p');
    feedback.hidden = true;
    feedback.setAttribute('role', 'status');
    const actions = el('div', null, 'actions');
    actions.append(
      button('检查答案', async () => {
        const value = form.elements.namedItem('practice-' + q.questionId)?.value || '';
        if (!value) {
          feedback.className = 'feedback incorrect';
          feedback.textContent = '请先选择一个练习答案。';
          feedback.hidden = false;
          return;
        }
        const result = await api('/me/wrong-questions/' + q.questionId + '/practice', 'POST', {
          answerText: value
        });
        message('');
        info.lastElementChild.textContent = '已练习 ' + result.practiceCount + ' 次';
        feedback.hidden = false;
        feedback.className = 'feedback' + (result.correct ? '' : ' incorrect');
        feedback.textContent = result.feedback;
      })
    );
    card.append(el('p', '原卷作答：' + original, 'muted'), form, actions, feedback);
    root.append(card);
    form.oninput = () => {
      feedback.hidden = true;
    };
  });
}
$('quiz-tab').onclick = () =>
  run(async () => {
    await leave('quiz');
    await loadQuizzes();
  });
$('wrong-tab').onclick = () =>
  run(async () => {
    await leave('wrong');
    await loadWrong();
  });
$('course').onchange = () => run(loadQuizzes);
$('refresh').onclick = () => run(loadQuizzes);
$('refresh-wrong').onclick = () => run(loadWrong);
window.addEventListener('beforeunload', (event) => {
  if (paper?.status === 'DRAFT' && version !== savedVersion) {
    event.preventDefault();
    event.returnValue = '';
  }
});
async function refreshSession() {
  const session = await api('/auth/session');
  if (!session) return showLogin('请先登录学生账号');
  if (session.account.role !== 'STUDENT') return showLogin('请切换到学生账号');
  if (csrf === session.csrfToken) return;
  if (csrf) {
    showLogin('登录账号已切换');
    history.replaceState(null, '', location.pathname + location.search);
  }
  message('');
  const courses = await api('/me/attempts/courses');
  csrf = session.csrfToken;
  $('account-link').textContent = session.account.displayName + ' · 个人中心';
  $('login-panel').hidden = true;
  $('study-nav').hidden = false;
  show('quiz');
  $('course').replaceChildren();
  courses.forEach((course) => {
    const option = el('option', course.title + (course.status === 'ARCHIVED' ? '（已归档）' : ''));
    option.value = course.id;
    $('course').append(option);
  });
  $('course').value = initialCourse(courses, location.href);
  const restore = /^#attempt=([1-9]\d*)$/.exec(location.hash);
  if (!restore) {
    const requested = new URLSearchParams(location.search).get('courseId');
    await loadQuizzes();
    if (requested && $('course').value && requested !== $('course').value) {
      message('当前账号无法查看链接中的课程，已显示你加入的第一门课程。');
    }
    return;
  }
  try {
    await openPaper(restore[1]);
  } catch (error) {
    if (error.status !== 404 && error.status !== 400) throw error;
    await loadQuizzes();
    message('该答卷不可用，请从你的测验列表中选择。', true);
  }
}
$('check-session').onclick = () => run(refreshSession);
window.addEventListener('pageshow', (event) => {
  if (event.persisted) run(refreshSession);
});
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) run(refreshSession);
});
await run(refreshSession);
