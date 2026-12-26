const discussions = ['discussions','课程讨论','/discussions/index.html'];
const byRole = {
  STUDENT: [
    ['materials','课件学习','/materials/index.html'],
    ['assignments','我的作业','/assignments/student.html'],
    ['attempts','答卷与错题','/attempts/study.html'],
    ['grades','我的成绩','/grades/index.html'],
    discussions
  ],
  TEACHER: [
    ['manage','公告管理','/announcements/manage.html'],
    ['materials','课件管理','/materials/index.html'],
    ['assignments','作业与批改','/assignments/teacher.html'],
    ['quizzes','出卷与阅卷','/quizzes/index.html'],
    ['grades','成绩与学情','/grades/index.html'],
    discussions
  ],
  ADMIN: [
    ['platform','课程管理','/platform/index.html'],
    ['accounts','账号管理','/accounts/index.html'],
    ['manage','公告管理','/announcements/manage.html'],
    ['admin','异常公告','/announcements/admin.html']
  ]
};
const roles = { ADMIN:'管理员', TEACHER:'教师', STUDENT:'学生' };

// 与角色菜单共用路径，另收录公共页和在模块内打开的页面。
const destinations = new Set([
  ...Object.values(byRole).flat().map(item => item[2]),
  '/announcements/index.html', '/announcements/help.html', '/quizzes/compose.html', '/quizzes/grading.html',
  '/attempts/index.html'
]);
export function loginTarget(next) {
  return typeof next === 'string' && destinations.has(next.split(/[?#]/,1)[0]) ? next : '/accounts/index.html';
}

export function courseLink(path,id) {
  return path + (/^[1-9]\d*$/.test(String(id)) ? '?courseId=' + id : '');
}
export function courseFromUrl() {
  const id = new URLSearchParams(location.search).get('courseId');
  return /^[1-9]\d*$/.test(id || '') ? Number(id) : null;
}
export function setCourse(id) {
  if (!id) return;
  const url = new URL(location.href);
  if (url.searchParams.get('courseId') !== String(id)) {
    url.searchParams.delete('quizId');
    url.searchParams.set('courseId',String(id));
    history.replaceState(null,'',url);
  }
  try { localStorage.setItem('spm.courseId',String(id)); } catch { /* 浏览器禁止站点存储时仍保留网址。 */ }
}
function link(label,path,className) {
  const a = document.createElement('a');
  a.textContent = label;
  a.href = path;
  a.className = className;
  return a;
}
export function renderNav(active,account,courseId = courseFromUrl()) {
  const header = document.getElementById('site-header');
  if (!header) return;
  const home = '/announcements/index.html';
  const brand = link('',courseLink(home,courseId),'spm-brand');
  brand.setAttribute('aria-label','SPM 在线学习首页');
  brand.innerHTML = '<svg viewBox="0 0 40 38" width="34" height="34" aria-hidden="true"><path fill="currentColor" d="M1 7l16 6v22L1 28zM39 7l-16 6v22l16-7z"/><path fill="#e99741" d="M5 4l15-4 15 4-15 6z"/></svg><strong>SPM</strong> 在线学习';
  const bar = document.createElement('div');
  bar.className = 'spm-bar';
  const menu = document.createElement('nav');
  menu.className = 'spm-menu';
  menu.setAttribute('aria-label','公共导航');
  const items = [['home','课程首页',home], ...(byRole[account?.role] || [['platform','课程目录','/platform/index.html']]),
    ['help','帮助中心','/announcements/help.html']];
  for (const [key,label,path] of items) {
    const item = link(label,courseLink(path,courseId) + (key === 'accounts' ? '#administration' : ''),'spm-entry');
    if (key === active) item.setAttribute('aria-current','page');
    menu.append(item);
  }
  bar.append(brand,menu);
  if (account) {
    const chip = link('',courseLink('/accounts/index.html',courseId),'spm-account');
    chip.setAttribute('aria-label',account.displayName + '，个人中心');
    const avatar = document.createElement('span');
    avatar.className = 'spm-avatar';
    avatar.textContent = Array.from(account.displayName || '用')[0];
    if (account.avatarFileId) {
      const image = document.createElement('img');
      image.src = '/api/v1/me/avatar';
      image.alt = '';
      image.onload = () => avatar.replaceChildren(image);
    }
    const name = document.createElement('span');
    name.className = 'spm-name';
    name.textContent = account.displayName;
    const role = document.createElement('small');
    role.textContent = roles[account.role];
    name.append(role);
    chip.append(avatar,name);
    bar.append(chip);
  } else {
    const next = location.pathname + location.search + location.hash;
    const guest = document.createElement('div');
    guest.className = 'spm-guest';
    guest.append(link('注册','/accounts/register.html','spm-register'),
      link('登录','/accounts/login.html?next=' + encodeURIComponent(next),'spm-login'));
    bar.append(guest);
  }
  header.replaceChildren(bar);
}
