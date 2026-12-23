const $ = selector => document.querySelector(selector)
const app = $('#app')
const message = $('#message')
const esc = value => String(value ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const date = value => new Date(value).toLocaleString('zh-CN',{hour12:false})
const types = {SINGLE:'单选',TRUE_FALSE:'判断',SHORT:'简答'}
const score = g => g.totalScore ?? '待批'
const table = (heads,rows) => '<table><thead><tr>'+heads.map(h=>'<th>'+h+'</th>').join('')+
  '</tr></thead><tbody>'+rows.map(row=>'<tr>'+row.map(v=>'<td>'+v+'</td>').join('')+'</tr>').join('')+'</tbody></table>'
const stats = pairs => '<div class="stats">'+pairs.map(([label,value])=>
  `<section>${label}<b>${value}</b></section>`).join('')+'</div>'
const bar = (name,n,max) => `<div class="chart"><span>${esc(name)}</span>
  <progress value="${n}" max="${max||1}"></progress><b>${n} / ${max}</b></div>`
const detail = g => `<button data-id="${g.attemptId}">评分详情</button>`
let grades = []
let version = 0
let session
let reloading = false

function resetSession(){
  if(reloading)return
  reloading=true
  version++
  grades=[]
  $('dialog').close()
  $('article').replaceChildren()
  app.replaceChildren()
  $('#identity').textContent=''
  location.reload()
}

async function checkSession(){
  if(!session || reloading)return
  try{
    const current=await request('/auth/session')
    if(current?.csrfToken!==session.csrfToken)resetSession()
  }catch{resetSession()}
}

if(typeof BroadcastChannel==='function'){
  new BroadcastChannel('spm-session').addEventListener('message',resetSession)
}
window.addEventListener('focus',checkSession)
window.addEventListener('pageshow',event=>{if(event.persisted)checkSession()})
document.addEventListener('visibilitychange',()=>{if(!document.hidden)checkSession()})

async function request(path,options={}) {
  const response = await fetch('/api/v1'+path,{cache:'no-store',...options})
  if(response.ok && path.endsWith('.csv')) return response.blob()
  const result = await response.json()
  if(!response.ok) throw Error(result.message)
  return result.data
}

app.addEventListener('click',e=>{
  const g=grades.find(item=>String(item.attemptId)===e.target.dataset.id)
  if(!g) return
  $('article').innerHTML=`<h2>${esc(g.title)}</h2>${esc(g.displayName)} · 答卷 #${g.attemptId} · 总分 ${score(g)}
    ${g.items.map(i=>`<hr><div class="row"><b>第 ${i.positionNo} 题 · ${types[i.type]}</b>
    <b>${i.score??'待批'} / ${i.points}</b></div><p>${esc(i.content)}</p>
    ${i.feedback?'<p>教师评语 · '+esc(i.feedback)+'</p>':''}`).join('')}`
  $('dialog').showModal()
})

function student() {
  app.innerHTML=`<section><h2>我的成绩 · 已发布 ${grades.length} 份</h2>
    <div class="row"><input type="search" aria-label="测验名称" placeholder="搜索测验名称">
    <label>发布日期 <input type="date"></label></div><p></p><div id="history"></div></section>`
  function filter(){
    const rows=grades.filter(g=>g.title.includes($('input').value.trim()) &&
      (!$('[type=date]').value || new Date(g.publishedAt).toLocaleDateString('sv-SE')===$('[type=date]').value))
    $('#history').innerHTML=rows.length?table(['测验','课程','发布时间','总分','操作'],
      rows.map(g=>[esc(g.title),esc(g.courseTitle),date(g.publishedAt),score(g),detail(g)])):'暂无符合条件的成绩'
  }
  app.querySelectorAll('input').forEach(input=>input.oninput=filter)
  filter()
}

async function teacher(ctx) {
  if(!ctx.quizzes.length){app.textContent='暂无已发布的测验';return}
  app.innerHTML='<select aria-label="选择测验">'+ctx.quizzes.map(q=>
    `<option value="${q.id}">${esc(q.courseTitle)} · ${esc(q.title)} #${q.id}</option>`).join('')+'</select><div id="report"></div>'
  const select=$('select')
  select.onchange=render
  async function render(){
    const seq=++version
    grades=[]
    $('dialog').close()
    $('article').replaceChildren()
    const root=$('#report')
    const path='/quizzes/'+select.value+'/grades'
    root.textContent='正在汇总…'
    message.textContent=''
    try {
      const r=await request(path)
      if(seq!==version)return
      grades=r.grades
      const rows=r.students.flatMap(s=>{
        const attempts=grades.filter(g=>g.studentId===s.id)
        const work=r.homework.filter(h=>h.studentId===s.id).map(h=>
          esc(h.title)+' · '+(h.submissionId==null?'缺交':(h.score??'待批')+' / '+h.maxScore)).join('<br>')||'暂无作业'
        const who=esc(s.displayName)+' #'+s.id
        return attempts.length?attempts.map(g=>[who,work,'#'+g.attemptId,
          g.items.map(i=>'第'+i.positionNo+'题 '+(i.score??'待批')).join(' · '),score(g),detail(g)]):
          [[who,work,'缺交','—','—','—']]
      })
      const blocked=!r.gradingComplete
      const hint=!grades.length?'暂无在课学生的答卷':r.pending?'全部批完后可发布':
        '还有退课学生的答卷未批完，请到阅卷页完成批改。'
      root.innerHTML=stats([['提交人数',r.submitted],['平均分',r.average??'—'],['在课学生待批答卷',r.pending]])+
        `<section><div class="row"><h2>成绩明细</h2><div>
        <button id="csv" ${blocked?'disabled':''}>导出 CSV</button>
        <button class="primary" id="publish" ${blocked||r.quiz.publishedAt?'disabled':''}>发布成绩</button></div></div>
        <p>${r.quiz.publishedAt?'已发布 · '+date(r.quiz.publishedAt):blocked?hint:'待发布'} · 均分按答卷计算</p>
        ${table(['学生','作业','答卷','逐题得分','测验总分','操作'],rows)}</section>
        <section><h2>测验得分</h2>${grades.map(g=>g.totalScore==null?'':bar(g.displayName+' #'+g.attemptId,g.totalScore,
          Number(g.items.reduce((sum,i)=>sum+i.points,0).toFixed(2)))).join('')||'暂无已批答卷'}</section>
        <section><h2>章节完成人数</h2>${r.chapters.map(c=>bar(c.title,c.completed,r.students.length)).join('')||'暂无章节'}</section>`
      $('#publish').onclick=async e=>{
        if(!confirm('确认发布「'+r.quiz.title+'」的成绩？发布后学生可查看本人得分。'))return
        e.target.disabled=true
        try{
          await request(path+'/publish',{method:'POST',headers:{'X-CSRF-Token':ctx.csrfToken}})
          if(seq===version)await render()
        }catch(err){if(seq===version){message.textContent=err.message;e.target.disabled=false}}
      }
      $('#csv').onclick=async()=>{
        try{
          const link=document.createElement('a')
          const csv=await request(path+'.csv')
          if(seq!==version)return
          link.href=URL.createObjectURL(csv)
          link.download='成绩-'+r.quiz.id+'.csv'
          link.click()
          setTimeout(()=>URL.revokeObjectURL(link.href),30000)
        }catch(err){if(seq===version)message.textContent=err.message}
      }
    }catch(err){if(seq===version)root.textContent=err.message}
  }
  await render()
}

$('#reload').onclick=()=>location.reload()
try{
  session=await request('/auth/session')
  if(!session) throw Error('请先登录，再刷新成绩页面。')
  const ctx=await request('/grades/context')
  if(ctx.user.id!==session.account.id) resetSession()
  else if(!reloading) await renderAccount(ctx)
}catch(err){message.textContent=err.message}

async function renderAccount(ctx){
  $('#identity').textContent=ctx.user.displayName
  message.textContent=''
  if(ctx.user.role==='STUDENT'){
    const rows=await request('/me/grades')
    if(reloading)return
    grades=rows
    student()
  }
  else if(ctx.user.role==='TEACHER')await teacher({...ctx,csrfToken:session.csrfToken})
  else message.textContent='请使用学生或教师账号查看成绩。'
}
