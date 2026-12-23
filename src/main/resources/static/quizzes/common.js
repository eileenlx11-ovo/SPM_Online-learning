export const $ = (selector, root = document) => root.querySelector(selector);
export const $$ = (selector, root = document) => [...root.querySelectorAll(selector)];

let courseCache = [];

export function courseTitle(courseId) {
  const found = courseCache.find(course => Number(course.id) === Number(courseId));
  return found ? found.title : `课程 #${courseId}`;
}

/** 课程列表来自 A 的课程接口；教师端只保留当前教师参与的课程。 */
export async function loadTeacherCourses(me) {
  const rows = await api('/courses');
  if (!Array.isArray(rows)) {
    courseCache = [];
    return courseCache;
  }
  const checked = await Promise.all(rows.map(async course => {
    try {
      const detail = await api(`/courses/${course.id}`);
      const teaches = Array.isArray(detail.team)
        && detail.team.some(member => Number(member.userId) === Number(me.id));
      return teaches ? { id: Number(course.id), title: course.title } : null;
    } catch {
      // 单个课程读取失败时跳过，不影响其他课程显示
      return null;
    }
  }));
  // 按课程编号升序排列，默认选中第一门（与基准课程 1001 的顺序一致）
  courseCache = checked.filter(Boolean).sort((left, right) => left.id - right.id);
  return courseCache;
}

export function esc(value) {
  return String(value ?? '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));
}

export function formatPoints(value) {
  if (value == null) return '0';
  const number = Number(value);
  if (!Number.isFinite(number)) return '0';
  return Number.isInteger(number) ? String(number) : number.toFixed(2).replace(/0+$/, '').replace(/\.$/, '');
}

export function formatDateTime(value) {
  if (!value) return '—';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return String(value);
  const pad = n => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function typeLabel(type) {
  return { SINGLE: '单选题', TRUE_FALSE: '判断题', SHORT: '简答题' }[type] || type;
}

export function typeClass(type) {
  return { SINGLE: 'single', TRUE_FALSE: 'tf', SHORT: 'short' }[type] || '';
}

export function difficultyLabel(difficulty) {
  return { EASY: '简单', MEDIUM: '中等', HARD: '困难' }[difficulty] || difficulty;
}

export function difficultyClass(difficulty) {
  return { EASY: 'easy', MEDIUM: 'medium', HARD: 'hard' }[difficulty] || '';
}

export function statusLabel(status) {
  return { DRAFT: '草稿', PUBLISHED: '已发布', SUBMITTED: '待批改', GRADED: '已批改' }[status] || status;
}

export function statusClass(status) {
  return { DRAFT: 'draft', PUBLISHED: 'published', SUBMITTED: 'submitted', GRADED: 'graded' }[status] || '';
}

export function roleLabel(role) {
  return { STUDENT: '学生', TEACHER: '教师', ADMIN: '管理员' }[role] || role;
}

export function numberOrNull(value) {
  const text = String(value ?? '').trim();
  return text === '' ? null : Number(text);
}

/** 去掉旧数据选项里可能带的 "A. " 前缀，界面统一按顺序生成字母。 */
export function stripOptionPrefix(text) {
  return String(text ?? '').replace(/^\s*[A-Za-z][.、．)）]\s*/, '').trim();
}

let messageTimer;

export function showMessage(text, error = false) {
  const box = $('#message');
  if (!box) return;
  if (!box.dataset.dismissible) {
    box.dataset.dismissible = '1';
    box.addEventListener('click', () => {
      clearTimeout(messageTimer);
      box.hidden = true;
    });
  }
  clearTimeout(messageTimer);
  box.textContent = text;
  box.classList.toggle('error', Boolean(error));
  box.hidden = !text;
  if (text && !error) {
    messageTimer = setTimeout(() => { box.hidden = true; }, 5000);
  }
}

let csrfToken = '';
let reloading = false;

function resetSession() {
  if (reloading) return;
  reloading = true;
  csrfToken = '';
  document.querySelector('dialog[open]')?.close();
  document.body.style.display = 'none';
  location.reload();
}

async function checkSession() {
  if (!csrfToken || reloading) return;
  try {
    const session = await api('/auth/session');
    if (session?.csrfToken !== csrfToken) resetSession();
  } catch {
    resetSession();
  }
}

if (typeof BroadcastChannel === 'function') {
  new BroadcastChannel('spm-session').addEventListener('message', resetSession);
}
window.addEventListener('focus', checkSession);
window.addEventListener('pageshow', event => { if (event.persisted) checkSession(); });
document.addEventListener('visibilitychange', () => { if (!document.hidden) checkSession(); });

export async function api(path, options = {}) {
  const method = (options.method || 'GET').toUpperCase();
  const headers = { ...(options.headers || {}) };
  if (options.body) {
    headers['Content-Type'] = 'application/json';
  }
  if (method !== 'GET' && method !== 'HEAD' && !headers['X-CSRF-Token']) {
    if (!csrfToken) throw new Error('请重新登录教师账号。');
    headers['X-CSRF-Token'] = csrfToken;
  }
  const response = await fetch('/api/v1' + path, {
    ...options, method, headers, credentials: 'same-origin', cache: 'no-store'
  });
  let body;
  try {
    body = await response.json();
  } catch {
    throw new Error(`服务返回了无法解析的响应（${response.status}）`);
  }
  if (!response.ok || body.code !== 'OK') {
    throw new Error(body.message || `请求失败（${response.status}）`);
  }
  return body.data;
}

/* ---------- 章节：直接读取 A 的章节接口 ---------- */

const chapterCache = new Map();

export async function loadChapters(courseId) {
  const key = Number(courseId);
  if (chapterCache.has(key)) {
    return chapterCache.get(key);
  }
  const remote = await api(`/courses/${key}/chapters`);
  const rows = Array.isArray(remote)
    ? remote.map(item => ({ id: Number(item.id), title: item.title }))
    : [];
  chapterCache.set(key, rows);
  return rows;
}

export function chapterTitle(chapters, chapterId) {
  if (chapterId == null) return '未分章节';
  const found = chapters.find(chapter => Number(chapter.id) === Number(chapterId));
  return found ? found.title : `章节 #${chapterId}`;
}

// 从同一个会话响应取得身份和写入令牌，避免换号时将两次请求的结果混用。
export async function requireTeacher() {
  const session = await api('/auth/session');
  if (!session) throw new Error('请先登录教师账号。');
  const me = session.account;
  csrfToken = session.csrfToken;
  if (me.role !== 'TEACHER') {
    throw new Error('当前身份不是教师，本页面仅课程教师可用。');
  }
  const who = $('#who');
  who.innerHTML = `<span class="avatar">${esc((me.displayName || '师').slice(0, 1))}</span>
    <span class="user-meta"><strong>${esc(me.displayName)}</strong><small>${esc(roleLabel(me.role))} · 编号 ${me.id}</small></span>`;
  who.hidden = false;
  $('#page-nav').hidden = false;
  $('#app').hidden = false;
  return me;
}
