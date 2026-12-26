import { api, formatTime, getCourseId, loadSession, node, renderShell, setMessage, toast } from '/announcements/app.js';
import { setCourse } from '/site/navigation.js';

const $ = id => document.getElementById(id);
const params = new URLSearchParams(location.search);
const topicId = Number(params.get('topic'));
const mine = params.get('mine') === '1';
const query = (params.get('q') || '').trim().slice(0,100);
const page = Math.max(1,Number(params.get('page')) || 1);
let session, courseId = getCourseId(), boardPath, threadPath, saving = false;

function address(changes = {}) {
  const url = new URL(location.href);
  for (const [key,value] of Object.entries(changes)) {
    if (!value) url.searchParams.delete(key);
    else url.searchParams.set(key,value);
  }
  return url.pathname + url.search;
}
function showError(error) {
  if ([401,403,409].includes(error.status)) {
    $('thread').hidden = $('board').hidden = true;
    $('editor').close();
  }
  setMessage($('message'),error.message,'error');
  if (topicId) {
    const back = node('a','text-link','返回讨论列表');
    back.href = address({topic:null,replies:null});
    $('message').append(back);
  }
}
function meta(post) {
  const line = node('div','byline');
  const who = node('div','identity');
  const initial = node('span','initial',Array.from(post.author)[0]);
  initial.setAttribute('aria-hidden','true');
  who.append(initial,node('span','author',post.author));
  if (post.role === 'TEACHER') who.append(node('span','teacher','教师'));
  if (post.mine) who.append(node('span','self','我'));
  const date = node('time','',formatTime(post.createdAt));
  date.dateTime = post.createdAt;
  line.append(who,date);
  return line;
}
function pagination(container, key, current, more) {
  container.replaceChildren();
  if (current <= 1 && !more) return;
  const nav = (label,value) => {
    const a = node('a','button button-small',label);
    a.href = address({[key]:value});
    return a;
  };
  if (current > 1) container.append(nav('上一页',current-1));
  container.append(node('span','',`第 ${current} 页`));
  if (more) container.append(nav('下一页',current+1));
}
function row(post) {
  const article = node('article','row');
  const lead = node('div');
  const title = node('a','',post.title);
  title.href = address({topic:post.id,replies:null});
  const latest = node('time','',formatTime(post.lastActivity));
  latest.dateTime = post.lastActivity;
  const count = node('span','count',String(post.replyCount));
  count.setAttribute('aria-label',post.replyCount + ' 条回复');
  lead.append(title,node('p','',post.content),meta(post));
  article.append(lead,count,latest);
  return article;
}
async function list() {
  const qs = new URLSearchParams({q:query,mine,page});
  const result = await api(boardPath+'?'+qs);
  $('query').value = query;
  $('mine').setAttribute('aria-pressed',String(mine));
  $('all').setAttribute('aria-pressed',String(!mine));
  $('items').replaceChildren(...result.items.map(row));
  $('empty').hidden = !!result.items.length;
  $('empty-title').textContent = query || page>1 ? '没有找到相关讨论' : mine ? '你还没有发起讨论' : '这门课还没有讨论';
  $('hint').textContent = query || page>1 ? '换个关键词，或返回全部讨论。' : '发起一个话题，邀请本课师生一起交流。';
  pagination($('board-pages'),'page',result.page,result.more);
  $('board').hidden = false;
}
async function withdraw(post,isTopic) {
  if (saving) return;
  const action = post.mine ? '撤回' : '撤下';
  if (!confirm(isTopic ? `确定${action}这条讨论吗？本课成员将无法再查看主题和所有回复。` : `确定${action}这条回复吗？`)) return;
  saving = true;
  try {
    await api(isTopic ? threadPath : threadPath+'/replies/'+post.id,{method:'DELETE',csrf:session.csrfToken});
    if (isTopic) location.replace($('back').href);
    else await displayThread(Number(params.get('replies')) || 0);
  } catch (error) { showError(error); }
  finally { saving = false; }
}
function entry(post,isTopic = false) {
  const area = isTopic ? $('topic') : node('article');
  area.replaceChildren();
  if (isTopic) area.append(node('h2','',post.title));
  const head = node('div','entry-head');
  head.append(meta(post));
  if (post.mine || session.account.role === 'TEACHER') {
    const button = node('button','button-ghost button-small',post.mine ? '撤回' : '撤下');
    button.onclick = () => withdraw(post,isTopic);
    head.append(button);
  }
  area.append(head,node('p','body-copy',post.content));
  return area;
}
async function displayThread(at = 0) {
  const data = await api(threadPath + '?page=' + at);
  document.title = data.topic.title+' · 课程讨论 · SPM 在线学习';
  $('back').href = address({topic:null,replies:null});
  entry(data.topic,true);
  $('reply-count').textContent = data.topic.replyCount ? data.topic.replyCount+' 条回复' : '还没有回复';
  $('replies').replaceChildren(...data.replies.map(post => entry(post)));
  pagination($('reply-pages'),'replies',data.page,data.page<data.pages);
  $('thread').hidden = false;
}
function submit(id,errorId,request) {
  $(id).onsubmit = async e => {
    e.preventDefault();
    if (saving) return;
    const btn = e.currentTarget.querySelector('[type=submit]');
    btn.disabled = saving = true;
    setMessage($(errorId),'');
    try { await request(); }
    catch (error) {
      if ([401,403,409].includes(error.status)) showError(error);
      else setMessage($(errorId),error.message,'error');
    } finally { btn.disabled = saving = false; }
  };
}
submit('compose','create-error',async () => {
  const body = {title:$('title').value,content:$('content').value};
  const post = await api(boardPath,{method:'POST',csrf:session.csrfToken,body});
  location.assign(address({topic:post.id,q:null,page:null,replies:null}));
});
submit('answer','reply-error',async () => {
  const body = {content:$('response').value};
  await api(threadPath+'/replies',{method:'POST',csrf:session.csrfToken,body});
  $('response').value = '';
  history.replaceState(null,'',address({replies:null}));
  params.delete('replies');
  try {
    await displayThread();
    $('replies').lastElementChild?.scrollIntoView({block:'nearest'});
    toast('回复已发送','success');
  } catch { setMessage($('reply-error'),'回复已发送，刷新页面查看最新内容。','info'); }
});
$('create').onclick = () => {
  $('audience').textContent = '仅《'+$('course').selectedOptions[0].text+'》的师生可见';
  $('editor').showModal();
  $('title').focus();
};
$('editor').oncancel = e => { if (saving) e.preventDefault(); };
$('close').onclick = $('cancel').onclick = () => { if (!saving) $('editor').close(); };
$('search').onsubmit = e => { e.preventDefault(); location.assign(address({q:$('query').value.trim(),page:null})); };
$('query').onsearch = () => { if (!$('query').value && query) $('search').requestSubmit(); };
$('mine').onclick = () => location.assign(address({mine:1,page:null,q:null}));
$('all').onclick = () => location.assign(address({mine:null,page:null,q:null}));
$('course').onchange = () => location.assign('./index.html?courseId='+$('course').value);

async function start() {
  session = await loadSession();
  renderShell({active:'discussions',courseId,session});
  if (!session || session.account.role === 'ADMIN') {
    return setMessage($('message'),'请使用本课程的学生或教师账号登录后参与讨论。');
  }
  const courses = await api('/me/courses');
  if (!courses.length) return setMessage($('message'),'你还没有加入开课中的课程，请联系管理员。');
  $('course-field').hidden = false;
  $('course').replaceChildren(...courses.map(c => new Option(c.title,c.id)));
  if (!courses.some(c => c.id === courseId)) {
    if (topicId) throw new Error('你不在这门课程中，或课程已归档。');
    courseId = courses[0].id;
  }
  $('course').value = courseId;
  setCourse(courseId);
  renderShell({active:'discussions',courseId,session});
  boardPath = '/courses/'+courseId+'/discussions';
  threadPath = boardPath+'/'+topicId;
  if (topicId) await displayThread(Number(params.get('replies')) || 0);
  else await list();
  setMessage($('message'),'');
}
if (typeof BroadcastChannel === 'function') new BroadcastChannel('spm-session').onmessage = () => location.reload();
window.addEventListener('pageshow',event => { if (event.persisted) location.reload(); });
start().catch(showError);
