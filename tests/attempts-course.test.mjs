import assert from 'node:assert/strict';
import test from 'node:test';
import { initialCourse, matchesCourse, studyUrl } from '../src/main/resources/static/attempts/course-url.mjs';

const courses = [{ id: 1001 }, { id: 1002 }];
const entry = 'https://example.org/attempts/study.html?courseId=1002';

test('从帮助页进入时按课程编号选择，不能选到未加入的课程', () => {
  assert.equal(initialCourse(courses, entry), '1002');
  assert.equal(initialCourse(courses, entry.replace('1002', '9999')), '1001');
  assert.equal(initialCourse(courses, entry.split('?')[0]), '1001');
  assert.equal(initialCourse([], entry), '');
});

test('切换课程、恢复答卷和返回列表时，地址始终保留所选课程', () => {
  const paper = studyUrl(entry, '1001', 5001);
  assert.equal(paper.search, '?courseId=1001');
  assert.equal(paper.hash, '#attempt=5001');
  const list = studyUrl(paper, '1001');
  assert.equal(list.hash, '');
  assert.equal(initialCourse(courses, list), '1001');
  assert.equal(studyUrl(list, '').search, '');
});

test('链接指定课程时只恢复该课答卷，旧链接按答卷所属课程恢复', () => {
  const mismatched = entry + '#attempt=5001';
  assert.equal(matchesCourse(mismatched, 1001), false);
  assert.equal(matchesCourse(mismatched, 1002), true);
  const legacy = entry.split('?')[0] + '#attempt=5001';
  assert.equal(matchesCourse(legacy, 1002), true);
  assert.equal(studyUrl(legacy, '1002', 5001).href, mismatched);
});
