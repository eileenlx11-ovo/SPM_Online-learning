import { analyse, recentResults } from './scores.mjs';
import { labels, displayValue } from '/site/answers.mjs'
import { renderNav, courseFromUrl, courseLink, setCourse } from "/site/navigation.js";
const $ = selector => document.querySelector(selector)
const app = $('#app')
const message = $('#message')
const esc = value => String(value ?? '').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;')
const date = value => new Date(value).toLocaleString('zh-CN',{hour12:false})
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
  renderNav('grades',null)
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

const dialog = $('dialog')
const query = new URLSearchParams(location.search)
const courseOptions = courses => courses.map(c=>
  `<option value="${c.id}">${esc(c.title)}${c.status==='ARCHIVED'?'（已归档）':''}</option>`).join('')
let detailVersion = 0
dialog.addEventListener('close',()=>{
  if (!dialog.open) { detailVersion++; $('article').replaceChildren() }
})

function syncCourse(course,quiz) {
  const url=new URL(location.href)
  for(const [key,id] of Object.entries({courseId:course,quizId:quiz,attemptId:null})){
    if(id)url.searchParams.set(key,id)
    else url.searchParams.delete(key)
  }
  history.replaceState(null,'',url)
  if(course)setCourse(course)
  renderNav('grades',session.account,course)
}

async function showDetail(g,onlyMistakes) {
  const seq=++detailVersion
  const mine=session.account.role==='STUDENT'
  const article=$('article')
  article.innerHTML=`<h2 id="detail-title">${esc(g.title)}</h2>
    <p>${esc(g.displayName)} · 第 ${g.attemptNo} 次提交 · 总分 ${score(g)}</p>
    ${mine?`<div class="filters">
      <button data-id="${g.attemptId}" aria-pressed="${!onlyMistakes}">评分详情</button>
      <button data-id="${g.attemptId}" data-mistakes aria-pressed="${onlyMistakes}">本次错题</button></div>`:''}
    <div id="detail-items" aria-live="polite">正在读取…</div>`
  if(!dialog.open)dialog.showModal()
  else article.querySelector('[aria-pressed=true]')?.focus()
  dialog.scrollTop=0
  const target=$('#detail-items')
  try {
    const wrong=onlyMistakes?await request('/me/grades/'+g.attemptId+'/mistakes'):[]
    if(seq!==detailVersion||!dialog.open||reloading)return
    const answers=new Map(wrong.map(item=>[item.positionNo,item]))
    const items=g.items.filter(i=>!onlyMistakes||answers.has(i.positionNo))
    target.innerHTML=items.map(i=>{
      const w=answers.get(i.positionNo)
      return `<hr><div class="row"><b>第 ${i.positionNo} 题 · ${labels[i.type]}</b>
        <b>${i.score??'待批'} / ${i.points}</b></div><p>${esc(i.content)}</p>
        ${w?`<p class="mine">我的答案　${esc(displayValue(i.type,w.answerText,w.options))}</p>
             <p class="key">正确答案　${esc(displayValue(i.type,w.correctAnswer,w.options))}</p>`:''}
        ${i.feedback?'<p>教师评语 · '+esc(i.feedback)+'</p>':''}`
    }).join('')||'<p>本次没有答错的客观题。</p>'
    if(onlyMistakes&&wrong.length) {
      if(g.items.some(i=>i.type==='SHORT')) target.insertAdjacentHTML('afterbegin','<p>仅显示答错的客观题，简答题评语见「评分详情」。</p>')
      target.insertAdjacentHTML('beforeend',
        `<a href="${courseLink('/attempts/study.html',g.courseId)}#wrong">去错题本练习</a>`)
    }
  } catch(err) { if(seq===detailVersion)target.textContent=err.message }
}

function openClicked(e) {
  const button=e.target.closest('button[data-id]')
  if(!button)return
  const grade=grades.find(item=>String(item.attemptId)===button.dataset.id)
  if(grade)showDetail(grade,button.hasAttribute('data-mistakes'))
}
app.addEventListener('click',openClicked)
dialog.addEventListener('click',openClicked)

function timeline(rows) {
  const history=recentResults(rows)
  if(history.length<2)return ''
  const x=i=>100*(i+.5)/history.length
  const coords=history.map((p,i)=>x(i)+','+(100-p.percent)).join(' ')
  return `<div class="timeline">
    <h2>最近 ${history.length} 份答卷的得分率</h2>
    <div class="trend-scroll"><div class="trend" style="--count:${history.length}">
    <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true">
      <polyline points="${coords}" fill="none" vector-effect="non-scaling-stroke" stroke="currentColor" stroke-width="2.5"/>
    </svg>${history.map(g=>{
      const d=new Date(g.publishedAt)
      const name=esc(g.title+' · 第 '+g.attemptNo+' 次 · '+g.totalScore+' / '+g.max)
      return `<button data-id="${g.attemptId}" title="${name}" aria-label="${name}，得分率 ${g.percent}%，查看评分详情">
        <span class="point" style="bottom:${g.percent}%"><b>${g.percent}%</b></span>
        <span class="caption">${d.getMonth()+1}/${d.getDate()}<small>${esc(g.title)}</small></span>
      </button>`
    }).join('')}</div></div>
  </div>`
}

function student(ctx) {
  $('h1').textContent='我的成绩'
  document.title='我的成绩 · SPM 在线学习'
  app.innerHTML=`<section><div class="filters">
    <select id="course" aria-label="选择课程"><option value="">全部课程</option>${courseOptions(ctx.courses)}</select>
    <input id="search" type="search" aria-label="测验名称" placeholder="搜索测验名称">
    <label>发布日期 <input type="date" id="date"></label></div>
    <p id="found" role="status"></p><div id="trend"></div><div id="history"></div></section>`
  const course=$('#course')
  if(ctx.courses.some(c=>c.id===courseFromUrl()))course.value=String(courseFromUrl())
  const requested=grades.find(g=>g.quizId===Number(query.get('quizId'))&&(!course.value||String(g.courseId)===course.value))
  if(requested)$('#search').value=requested.title
  function filter(){
    const rows=grades.filter(g=>(!course.value||String(g.courseId)===course.value)&&
      g.title.toLowerCase().includes($('#search').value.trim().toLowerCase()) &&
      (!$('#date').value || new Date(g.publishedAt).toLocaleDateString('sv-SE')===$('#date').value))
    $('#found').textContent=rows.length?'共 '+rows.length+' 份已发布的成绩':grades.length?
      '没有符合条件的成绩，请调整筛选条件。':'教师发布成绩后，你可以在这里查看得分、评语和本次错题。'
    $('#trend').innerHTML=timeline(rows)
    const scroll=$('.trend-scroll')
    if(scroll)scroll.scrollLeft=scroll.scrollWidth
    $('#history').innerHTML=rows.map(g=>`<div class="grade-row">
      <div><strong>${esc(g.title)}</strong> · 第 ${g.attemptNo} 次
      <small>${esc(g.courseTitle)} · ${date(g.publishedAt).split(' ')[0]} 发布</small></div>
      <b>${score(g)} <small>/ ${Number(g.items.reduce((sum,i)=>sum+i.points,0).toFixed(2))}</small></b>
      <div class="filters">${detail(g)}<button data-id="${g.attemptId}" data-mistakes>本次错题</button></div>
    </div>`).join('')
  }
  course.onchange=()=>{syncCourse(course.value);$('#search').value='';filter()}
  app.querySelectorAll('input').forEach(input=>input.oninput=filter)
  filter()
  const target=grades.find(g=>g.attemptId===Number(query.get('attemptId')))
  if(target&&(!requested||requested.quizId===target.quizId)&&(!course.value||String(target.courseId)===course.value))
    showDetail(target,false)
}

function chapterChart(r) {
  return `<section><h2>章节完成人数</h2>${r.chapters.map(c=>bar(c.title,c.completed,r.students.length)).join('')||'暂无章节'}</section>`
}

function classCharts(summary) {
  if(!summary.count)return ''
  return `<div class="analysis-charts">
    <section><h2>答卷得分率分布</h2>
      <p>共 ${summary.count} 份已批答卷，选择分数段查看明细。</p>
      <div class="histogram">${summary.bins.map((bin,i)=>`
        <button data-bin="${i}" aria-pressed="false" ${bin.ids.length?'':'disabled'}>
          <span>${bin.label}</span>
          <span class="track"><span style="width:${100*bin.ids.length/summary.count}%"></span></span>
          <b>${bin.ids.length} 份</b>
        </button>`).join('')}</div>
    </section>
    <section><h2>各题平均得分率</h2>
      <p>按该题满分折算，展开可看题干和平均分。</p>
      <div class="item-rates">${summary.questions.map(q=>`
        <details>
          <summary>
            <span>第 ${q.number} 题 · ${labels[q.type]}</span>
            <span class="track"><span style="width:${q.percent}%"></span></span>
            <b>${q.percent}%</b>
          </summary>
          <div>${esc(q.content)}<p>平均 ${q.mean} 分，满分 ${q.points} 分</p></div>
        </details>`).join('')}</div>
    </section>
  </div>`
}

function bindDistribution(root,summary) {
  const bars=root.querySelectorAll('button[data-bin]')
  function select(index) {
    const current=summary.bins[index]
    bars.forEach(button=>button.setAttribute('aria-pressed',String(Number(button.dataset.bin)===index)))
    const ids=current?new Set(current.ids):null
    root.querySelectorAll('#score-table tbody tr').forEach(row=>{
      row.hidden=!!ids&&!ids.has(Number(row.querySelector('[data-id]')?.dataset.id))
    })
    $('#selection').hidden=!current
    $('#selected-bin').textContent=current?current.label+' · '+current.ids.length+' 份答卷':''
  }
  bars.forEach(button=>button.onclick=()=>select(button.getAttribute('aria-pressed')==='true'?-1:Number(button.dataset.bin)))
  $('#all-scores').onclick=()=>select(-1)
}

async function teacher(ctx) {
  if(!ctx.courses.length){app.textContent='你还没有加入课程。';return}
  app.innerHTML=`<div class="filters">
    <select id="course" aria-label="选择课程">${courseOptions(ctx.courses)}</select>
    <select id="quiz" aria-label="选择测验"></select>
    <a id="grading" hidden>批改答卷</a></div><div id="report"></div>`
  const course=$('#course'),select=$('#quiz')
  if(ctx.courses.some(c=>c.id===courseFromUrl()))course.value=String(courseFromUrl())
  function setQuiz(id) {
    const quizzes=ctx.quizzes.filter(q=>String(q.courseId)===course.value)
    select.disabled=!quizzes.length
    select.innerHTML=quizzes.map(q=>`<option value="${q.id}">${esc(q.title)} #${q.id}</option>`).join('')||
      '<option value="">暂无已发布测验</option>'
    if(quizzes.some(q=>q.id===id))select.value=String(id)
    return render()
  }
  course.onchange=()=>setQuiz()
  select.onchange=render
  async function render(){
    const seq=++version
    grades=[]
    $('dialog').close()
    $('article').replaceChildren()
    const root=$('#report')
    const path=select.value?'/quizzes/'+select.value+'/grades':'/courses/'+course.value+'/learning'
    syncCourse(course.value,select.value)
    const link=$('#grading')
    link.hidden=!select.value
    link.href=courseLink('/quizzes/grading.html',course.value)+'&quizId='+select.value
    link.textContent='批改答卷'
    root.textContent='正在汇总…'
    message.textContent=''
    try {
      const r=await request(path)
      if(seq!==version)return
      grades=r.grades||[]
      const rows=r.students.flatMap(s=>{
        const attempts=grades.filter(g=>g.studentId===s.id)
        const work=r.homework.filter(h=>h.studentId===s.id).map(h=>
          esc(h.title)+' · '+(h.submissionId==null?'缺交':(h.score??'待批')+' / '+h.maxScore)).join('<br>')||'暂无作业'
        const who=esc(s.displayName)+' #'+s.id
        if(!r.quiz)return [[who,work]]
        return attempts.length?attempts.map(g=>[who,work,'#'+g.attemptId,
          g.items.map(i=>'第'+i.positionNo+'题 '+(i.score??'待批')).join(' · '),score(g),detail(g)]):
          [[who,work,'缺交','—','—','—']]
      })
      if(!r.quiz) {
        root.innerHTML=chapterChart(r)+`<section><h2>作业情况</h2>${rows.length?table(['学生','作业'],rows):'暂无在课学生'}</section>`
        return
      }
      if(r.pending){
        link.href+='&status=pending'
        link.textContent='查看待批答卷（'+r.pending+'）'
      } else link.textContent='查看答卷'
      const blocked=!r.gradingComplete
      const hint=!grades.length?'暂无在课学生的答卷':r.pending?'全部批完后可发布':
        '还有退课学生的答卷未批完，请到阅卷页完成批改。'
      const summary=analyse(grades)
      root.innerHTML=stats([['提交人数',r.submitted],['平均分',r.average??'—'],['在课学生待批答卷',r.pending]])+
        classCharts(summary)+
        `<section><div class="row"><h2>成绩明细</h2><div class="filters">
        <button id="csv" ${blocked?'disabled':''}>导出全部 CSV</button>
        <button class="primary" id="publish" ${blocked||r.quiz.publishedAt?'disabled':''}>发布成绩</button></div></div>
        <p>${r.quiz.publishedAt?'已发布 · '+date(r.quiz.publishedAt):blocked?hint:'待发布'} · 均分按答卷计算</p>
        <div id="selection" hidden><span id="selected-bin" role="status"></span> <button id="all-scores">显示全部</button></div>
        <div class="table-wrap" id="score-table">${table(['学生','作业','答卷','逐题得分','测验总分','操作'],rows)}</div></section>
        <section><h2>测验得分</h2>${grades.map(g=>g.totalScore==null?'':bar(g.displayName+' #'+g.attemptId,g.totalScore,
          Number(g.items.reduce((sum,i)=>sum+i.points,0).toFixed(2)))).join('')||'暂无已批答卷'}</section>
        ${chapterChart(r)}`
      bindDistribution(root,summary)
      $('#publish').onclick=async e=>{
        if(!confirm('确认发布「'+r.quiz.title+'」的成绩？发布后不能再作答或改分，学生可查看本人成绩及客观错题的正确答案。'))return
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
  await setQuiz(Number(query.get('quizId')))
}

$('#reload').onclick=()=>location.reload()
try{
  session=await request('/auth/session')
  renderNav('grades',session?.account)
  if(!session) throw Error('请先登录，再刷新成绩页面。')
  const ctx=await request('/grades/context')
  if(ctx.user.id!==session.account.id) resetSession()
  else if(!reloading) await renderAccount(ctx)
}catch(err){message.textContent=err.message}

async function renderAccount(ctx){
  renderNav('grades',session.account)
  message.textContent=''
  if(ctx.user.role==='STUDENT'){
    const rows=await request('/me/grades')
    if(reloading)return
    grades=rows
    student(ctx)
  }
  else if(ctx.user.role==='TEACHER')await teacher({...ctx,csrfToken:session.csrfToken})
  else message.textContent='请使用学生或教师账号查看成绩。'
}
