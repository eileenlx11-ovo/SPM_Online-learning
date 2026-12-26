import assert from 'node:assert/strict';
import test from 'node:test';
import { analyse, recentResults } from '../src/main/resources/static/grades/scores.mjs';

function paper(id, scores, points=[30,20,50]) {
  const items = points.map((n,index) => ({
    positionNo:index+1, points:n, score:scores[index], type:index===2?'SHORT':'SINGLE', content:'题目'+index
  }));
  return {items, attemptId:id, studentId:101, publishedAt:'2026-12-'+String(id).padStart(2,'0')+'T10:00:00Z',
    totalScore:scores.includes(null)?null:scores.reduce((a,b)=>a+b,0)};
}

test('分布按答卷统计，多次提交分别计数，不把待批当零分', () => {
  const result = analyse([paper(1,[30,0,40]),paper(2,[30,20,50]),paper(3,[0,0,null])]);
  assert.equal(result.count,2);
  assert.deepEqual(result.bins.map(b=>b.ids),[[],[],[1],[],[2]]);
  assert.deepEqual(result.questions.map(q=>q.percent),[100,50,90]);
  assert.deepEqual(analyse([]),{count:0,questions:[],bins:[]});
});

test('分值按百分比归档，含零分、非百分制、小数边界和满分', () => {
  const result = analyse([0,5.99,6,7,8,9,10].map((score,i)=>paper(i+1,[score],[10])));
  assert.deepEqual(result.bins.map(b=>b.ids.length),[2,1,1,1,2]);
  assert.equal(result.count,7);
  assert.equal(analyse([paper(1,[0.1,0.2],[0.1,0.4])]).bins[1].ids.length,1);
});

test('个人成绩图只展示已发布的最近八份，按时间升序，不修改原始列表', () => {
  const rows = Array.from({length:11},(_,i)=>paper(11-i,[10],[20]));
  rows[0].publishedAt=null;
  rows[1].submittedAt='2026-12-08T01:00:00Z';
  const points = recentResults(rows);
  assert.deepEqual(points.map(p=>p.attemptId),[3,4,5,6,7,8,9,10]);
  assert.ok(points.every(p=>p.percent===50));
  assert.equal(rows[0].attemptId,11);
});
