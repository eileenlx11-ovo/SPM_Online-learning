import assert from 'node:assert/strict';
import {test} from 'node:test';
import {readdirSync} from 'node:fs';
import {loginTarget} from '../src/main/resources/static/site/navigation.js';

test('从每个业务页面登录后回到原课程，保留锚点',()=>{
  const base=new URL('../src/main/resources/static/',import.meta.url);
  const paths=readdirSync(base,{recursive:true}).map(n=>'/'+n.replaceAll('\\','/'))
    .filter(n=>n.endsWith('.html') && !['/accounts/login.html','/accounts/register.html'].includes(n));
  assert.ok(paths.includes('/discussions/index.html'));
  paths.push('/attempts/index.html');
  for (const path of paths) {
    const next=path+'?courseId=1002#section';
    assert.equal(loginTarget(next),next,'请把业务页面注册到登录返回路径中');
  }
});

test('登录后只返回站内业务页，拒绝站外链接、未知页面和重复登录',()=>{
  for(const path of [null,'','//example.invalid','https://example.invalid','/imaginary/index.html',
      '/accounts/login.html?next=/','/accounts/register.html','/grades/../index.html','/accounts/index.html/suffix'])
    assert.equal(loginTarget(path),'/accounts/index.html');
});
