import assert from 'node:assert/strict';
import test from 'node:test';
import { displayValue, responseValue } from '../src/main/resources/static/site/answers.mjs';
import { StudyClock, recentSection, matches, duration } from '../src/main/resources/static/materials/progress.mjs';
import { statusText, pending, selectAttempts } from '../src/main/resources/static/site/quiz-state.mjs';

test('前台累计时间保留零头，失焦和重复上报不增加秒数', () => {
  let ms = 0;
  const clock = new StudyClock(360, () => ms);
  clock.active(true);
  ms += 850;
  clock.active(true);
  clock.active(false);
  ms += 80000;
  clock.active(false);
  assert.equal(clock.seconds(),360);
  clock.active(true);
  ms += 256;
  assert.equal(clock.seconds(),361);
  assert.equal(clock.seconds(),361);
  assert.equal(duration(361), '06:01');
  assert.equal(duration(36001),'10:00:01');
});

test('按真实时间选最近阅读章节，跳过失效课件，指定章节优先', () => {
  const sections = ['12:00:00Z','12:00:00.500Z','13:00:00Z'].map((time,id)=>({
    id:id+1,materials:id===2?[]:[{id:45}],progress:{updatedAt:'2026-12-24T'+time,lastMaterialId:45}
  }));
  assert.equal(recentSection(sections).id,2);
  assert.equal(recentSection(sections,1).id,1);
  assert.equal(recentSection([]),undefined);
});

test('标题或原文件名均能按字面匹配，不把特殊字符当通配符', () => {
  const material={title:'范围管理',originalName:'WBS_100%.PDF'};
  for(const term of ['围管',' wbs_1 ', '%.pdf',''])assert.ok(matches(material,term));
  for(const term of ['WBS_%','管理1','*'])assert.ok(!matches(material,term));
});

test('已批改和已出分是两种状态，成绩发布后不能把未交卷标成已出分', () => {
  assert.equal(statusText({status:'SUBMITTED'}),'待批改');
  assert.equal(statusText({status:'GRADED'}),'已批改，待发布');
  assert.equal(statusText({status:'GRADED',gradesPublished:true}),'已出分');
  assert.equal(statusText({status:'NOT_STARTED',gradesPublished:true}),'已结束，未交卷');
  assert.equal(statusText({status:'DRAFT',gradesPublished:true}),'已结束，未交卷');
  assert.equal(statusText({status:'DRAFT',usedAttempts:1,gradesPublished:true}),'已出分');
});

test('零分已批答卷不进待批列表，多道简答批完后切换到下一份', () => {
  const a={id:1,status:'GRADED',totalScore:0,pendingCount:0};
  const b={id:2,status:'SUBMITTED',pendingCount:2};
  const c={id:3,status:'SUBMITTED',pendingCount:1};
  const all=[a,b,c];
  assert.equal(pending(a),false);
  assert.deepEqual(selectAttempts(all,'all',null),{rows:all,selected:b});
  assert.deepEqual(selectAttempts(all,'pending',1),{rows:[b,c],selected:b});
  assert.deepEqual(selectAttempts(all,'graded',null),{rows:[a],selected:a});
  assert.equal(selectAttempts(all,'all',1).selected,a);
  b.pendingCount=0; b.status='GRADED';
  assert.equal(selectAttempts(all,'pending',2).selected,c);
  c.pendingCount=0; c.status='GRADED';
  assert.deepEqual(selectAttempts(all,'pending',3),{rows:[],selected:undefined});
});

test('同名多选框完整保存并逐项回显，未答不计入已作答', () => {
  const data = new FormData();
  assert.equal(responseValue(data,'q-1','MULTIPLE'),'');
  data.append('q-1','A');
  data.append('q-1','C');
  data.append('q-2','TRUE');
  assert.equal(responseValue(data,'q-1','MULTIPLE'),'A,C');
  assert.equal(responseValue(data,'q-2','TRUE_FALSE'),'TRUE');
  assert.equal(displayValue('MULTIPLE','A,C',['甲','乙','丙']),'A · 甲、C · 丙');
});

test('填空答案按文本显示，只有判断题才把 TRUE 换成正确', () => {
  assert.equal(displayValue('FILL','TRUE'),'TRUE');
  assert.equal(displayValue('TRUE_FALSE','TRUE'),'正确');
  assert.equal(displayValue('FILL','WBS\n工作分解结构'),'WBS 或 工作分解结构');
  assert.equal(displayValue('FILL','  '),'未作答');
});
