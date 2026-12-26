import { api, getCourseId, loadSession, node, rememberCourseId, renderShell, setMessage, toast } from '/announcements/app.js';
import { openDocument, closeDocument } from './reader.js';
import { StudyClock, duration, matches, recentSection } from './progress.mjs';

const $ = id => document.getElementById(id);
const editor = $('editor');
const editForm = $('editor-form');
const query = new URLSearchParams(location.search);
let session, teacher, library, section, file, tracking, edit, version = 0, saving = false;
let courseId = getCourseId(), scrollSave;
const label = chapter => '第 ' + chapter.positionNo + ' 章　' + chapter.title;
const size = length => length < 1024 ? length + ' B' : length < 1048576
  ? (length / 1024).toFixed(1) + ' KB' : (length / 1048576).toFixed(1) + ' MB';

function message(text = '', type = 'error') { setMessage($('message'),text,type); }
function identityChanged() {
  version++;
  tracking?.clock.active(false);
  tracking = null;
  clearTimeout(scrollSave);
  closeDocument();
  editor.close();
  document.body.hidden = true;
  location.reload();
}
async function checkIdentity() {
  if (!session) return;
  try {
    const current = await loadSession();
    if (current?.csrfToken !== session.csrfToken) return identityChanged();
    updateClock();
  } catch { message('无法核对登录状态，请检查网络后刷新。'); }
}
function fail(err) {
  if (err.status === 401 && session) return identityChanged();
  message(err.message || '请求失败，请刷新后重试。');
}

function updateClock() {
  if (!tracking) return;
  tracking.clock.active(tracking.reading && !document.hidden && document.hasFocus() && !tracking.conflict);
  $('time').textContent = '本章已学 ' + duration(tracking.clock.seconds());
}

// 每章串行保存。即使切换了章节，也只向原章节提交当前阅读记录。
function flush(t = tracking) {
  if (!t || t.conflict) return;
  if (t.sending) {
    t.again = true;
    return t.sending;
  }
  const old = t.section.progress;
  const payload = {completed:t.complete, studySeconds:t.clock.seconds(), revision:old.revision};
  if (t.position) Object.assign(payload,t.position);
  const unchanged = payload.studySeconds === old.studySeconds && payload.completed === old.completed &&
    (!t.position || (old.lastMaterialId === payload.lastMaterialId && old.lastPage === payload.lastPage &&
      old.lastScroll === payload.lastScroll));
  if (unchanged) return;
  const actor = session;
  t.sending = api('/me/chapters/' + t.section.id + '/progress', {
    method:'PUT', csrf:actor.csrfToken, body:payload, keepalive:true
  }).then(saved => {
    t.section.progress = saved;
    if (t === tracking) {
      $('progress-status').hidden = true;
      completion();
      if (old.completed !== saved.completed) renderContents();
    }
  }).catch(err => {
    if (err.status === 401) return identityChanged();
    t.conflict = [400,403,404,409].includes(err.status);
    if (t === tracking) {
      t.complete = old.completed;
      completion();
      updateClock();
      $('progress-status').textContent = '进度未保存。' + err.message + (t.conflict ? ' 请刷新页面。' : '');
      $('progress-status').hidden = false;
    } else {
      message('“' + t.section.title + '”的进度未保存，请刷新核对。');
    }
  }).finally(() => {
    t.sending = null;
    if (t.again) {
      t.again = false;
      return flush(t);
    }
  });
  return t.sending;
}
function stopReading() {
  clearTimeout(scrollSave);
  if (!tracking) return;
  tracking.reading = false;
  updateClock();
  return flush();
}
function completion() {
  if (!tracking) return;
  $('complete').disabled = tracking.conflict;
  $('complete').textContent = tracking.complete ? '✓ 已完成' : '标记本章完成';
  $('complete').setAttribute('aria-pressed', tracking.complete);
  $('complete').title = tracking.complete ? '取消本章完成标记' : '将本章标记为已完成';
  const count = library.chapters.filter(c => c.progress.completed).length;
  $('completion').textContent = '已完成 ' + count + ' / ' + library.chapters.length;
}
$('complete').onclick = async () => {
  const t = tracking;
  if (!t || t.conflict) return;
  t.complete = !t.complete;
  $('complete').disabled = true;
  await flush(t);
  if (tracking === t) completion();
};

function renderContents() {
  const chapters = $('chapters');
  const filter = $('search').value.trim();
  chapters.replaceChildren();
  for (const c of library.chapters) {
    const results = c.materials.filter(m => matches(m,filter));
    if (filter && !results.length) continue;
    const expanded = Boolean(filter) || c === section;
    const button = node('button','chapter');
    const done = c.progress?.completed;
    const info = node('small',done ? 'done' : '', (done ? '✓ ' : '') + results.length + ' 份');
    if (done) info.setAttribute('aria-label','已完成，' + results.length + ' 份课件');
    button.append(node('span','',label(c)), info);
    button.setAttribute('aria-expanded', expanded);
    button.onclick = () => select(c,filter ? results[0] : undefined);
    chapters.append(button);
    if (expanded) for (const item of results) {
      const entry = node('button','lesson');
      const fmt = item.originalName.split('.').pop().toUpperCase().replace('MARKDOWN','MD');
      entry.append(node('span','format',fmt), node('span','',item.title));
      entry.title = item.originalName;
      if (item === file) entry.setAttribute('aria-current','page');
      entry.onclick = () => select(c,item,true);
      chapters.append(entry);
    }
  }
  if (!chapters.childElementCount) chapters.append(node('p','','没有匹配的课件，请换个关键词。'));
}

async function select(c, requested, scroll = false) {
  const seq = ++version;
  closeDocument();
  const wait = stopReading();
  if (wait) await wait;
  if (seq !== version) return;
  const p = c.progress;
  if (c !== section) {
    tracking = p ? {clock:new StudyClock(p.studySeconds),section:c,complete:p.completed,reading:false} : null;
    $('progress-status').hidden = true;
  }
  section = c;
  file = requested || c.materials.find(m => m.id === p?.lastMaterialId) || c.materials[0];
  const url = new URL(location.href);
  url.searchParams.set('courseId',courseId);
  url.searchParams.set('chapterId',c.id);
  history.replaceState(null,'',url);
  $('chapter').textContent = label(c);
  $('upload').hidden = !teacher;
  $('complete').hidden = $('time').hidden = !tracking;
  $('complete').hidden ||= !c.materials.length;
  $('document').hidden = !file;
  $('empty').hidden = !!file;
  $('empty').textContent = teacher ? '本章还没有课件。选择“上传课件”添加第一份文件。' : '本章还没有课件。';
  $('edit').hidden = $('delete').hidden = !teacher;
  completion();
  updateClock();
  renderContents();
  if (!file) return;
  $('file-title').textContent = file.title;
  $('file-meta').textContent = file.originalName + ' · ' + size(file.sizeBytes) + (file.pageCount ? ' · ' + file.pageCount + (/\.docx$/i.test(file.originalName) ? ' 段' : ' 页') : '');
  if (scroll && matchMedia('(max-width:850px)').matches) $('document').scrollIntoView({block:'start'});
  const start = p?.lastMaterialId === file.id ? p : null;
  openDocument(file,start,library.readerBase,(page,offset,scrollOnly) => {
    if (seq !== version || !tracking) return;
    tracking.reading = page !== undefined;
    if (tracking.reading) tracking.position = {lastMaterialId:file.id,fileId:file.fileId,lastPage:page,lastScroll:offset};
    updateClock();
    clearTimeout(scrollSave);
    if (scrollOnly) scrollSave = setTimeout(() => flush(),450);
    else flush();
  }, error => { if (error.status) fail(error); });
}

async function loadCourse(id, chapter, desiredFile) {
  const seq = ++version;
  message('正在读取课件…','info');
  $('library').hidden = true;
  $('search').value = '';
  closeDocument();
  const wait = stopReading();
  if (wait) await wait;
  if (seq !== version) return;
  tracking = section = file = library = null;
  courseId = id;
  rememberCourseId(id);
  history.replaceState(null,'','?courseId=' + id);
  renderShell({active:'materials',courseId,session});
  try {
    const data = await api('/courses/' + id + '/materials');
    if (seq !== version) return;
    library = data;
    if (!library.chapters.length) {
      message('这门课还没有章节，请联系管理员添加章节。','info');
      return;
    }
    message();
    $('library').hidden = false;
    const target = recentSection(library.chapters,chapter);
    await select(target,target.materials.find(m => m.id === desiredFile));
  } catch (err) { if (seq === version) fail(err); }
}

$('search').oninput = renderContents;
$('course').onchange = event => loadCourse(Number(event.target.value));
$('download').onclick = async () => {
  const item = file;
  const seq = version;
  try {
    const response = await fetch('/api/v1/files/' + item.fileId,{cache:'no-store'});
    if (!response.ok) throw Object.assign(new Error((await response.json()).message),{status:response.status});
    const blob = await response.blob();
    if (seq !== version) return;
    const link = document.createElement('a');
    link.download = item.originalName;
    link.href = URL.createObjectURL(blob);
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href),30000);
  } catch (err) { if (seq === version) fail(err); }
};

function showEditor(mode) {
  editForm.reset();
  const remove = mode === 'delete', add = mode === 'upload';
  edit = {mode,section,file,courseId,seq:version};
  $('editor-title').textContent = remove ? '删除课件' : add ? '上传课件' : '编辑课件';
  $('destination').textContent = $('course').selectedOptions[0].text + ' / ' + label(section) +
    (remove ? '。确认删除“' + file.originalName + '”？删除后原链接将失效。' : '');
  $('fields').hidden = remove;
  $('file').required = add;
  $('title').value = add || remove ? '' : file.title;
  $('choose-label').textContent = add ? '选择文件' : '替换原件（只改标题可留空）';
  $('save').className = remove ? 'danger' : 'primary';
  $('save').textContent = remove ? '确认删除' : add ? '上传并发布' : '保存更改';
  $('editor-notice').hidden = true;
  editor.showModal();
}
for (const action of ['upload','edit','delete']) $(action).onclick = () => showEditor(action);
$('close').onclick = $('cancel').onclick = () => editor.close();
editor.oncancel = event => { if (saving) event.preventDefault(); };
editForm.onsubmit = async event => {
  event.preventDefault();
  if (saving || version !== edit.seq) return;
  const ctx = edit;
  const isAdd = ctx.mode === 'upload', remove = ctx.mode === 'delete';
  const part = $('file').files[0];
  const data = new FormData();
  if (part) data.append('file',part);
  if ($('title').value.trim()) data.append('title',$('title').value.trim());
  const path = isAdd ? '/chapters/' + ctx.section.id + '/materials' : '/materials/' + ctx.file.id + '?fileId=' + ctx.file.fileId;
  saving = true;
  editForm.inert = true;
  $('editor-notice').hidden = true;
  try {
    const result = await api(path,{method:remove ? 'DELETE' : isAdd ? 'POST' : 'PUT',csrf:session.csrfToken,
      body:remove ? undefined : data});
    if (version !== ctx.seq) return;
    editor.close();
    toast(remove ? '课件已删除' : isAdd ? '课件已发布' : '课件已更新','success');
    await loadCourse(ctx.courseId,ctx.section.id,result?.id);
  } catch (error) {
    if (error.status === 401) return identityChanged();
    $('editor-notice').textContent = error.message;
    $('editor-notice').hidden = false;
  } finally {
    saving = false;
    editForm.inert = false;
  }
};

async function start() {
  session = await loadSession();
  renderShell({active:'materials',courseId,session});
  if (!session) return message('请先登录学生或教师账号，再查看课程课件。','info');
  if (session.account.role === 'ADMIN') return message('请使用任课教师或在课学生账号查看课件。','info');
  teacher = session.account.role === 'TEACHER';
  document.title = (teacher ? '课件管理' : '课件学习') + ' · SPM 在线学习';
  $('heading').textContent = teacher ? '课件管理' : '课件学习';
  const courses = await api('/me/courses');
  if (!courses.length) return message('你还没有加入开课中的课程，请联系管理员。','info');
  $('course-field').hidden = false;
  $('course').replaceChildren(...courses.map(c => new Option(c.title,c.id)));
  const requested = courses.find(c => c.id === courseId);
  if (!requested && query.has('courseId')) {
    $('course').prepend(new Option('请选择已加入的课程','',true,true));
    $('course').options[0].disabled = true;
    return message('你无权查看这门课，请切换到已加入的课程。','info');
  }
  $('course').value = (requested || courses[0]).id;
  await loadCourse(Number($('course').value),Number(query.get('chapterId')));
}

if (typeof BroadcastChannel === 'function') new BroadcastChannel('spm-session').onmessage = identityChanged;
window.addEventListener('blur', () => { tracking?.clock.active(false); flush(); });
window.addEventListener('focus',checkIdentity);
document.addEventListener('visibilitychange',() => {
  if (document.hidden) { tracking?.clock.active(false); flush(); }
  else checkIdentity();
});
window.addEventListener('pagehide',() => { tracking?.clock.active(false); flush(); });
window.addEventListener('pageshow',event => { if (event.persisted) location.reload(); });
setInterval(() => {
  if (tracking) $('time').textContent = '本章已学 ' + duration(tracking.clock.seconds());
},1000);
setInterval(() => { if (!document.hidden) flush(); },10000);
start().catch(fail);
