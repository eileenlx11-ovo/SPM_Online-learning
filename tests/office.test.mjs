import assert from 'node:assert/strict';
import {test} from 'node:test';
import {readFileSync, readdirSync} from 'node:fs';
import {deflateRawSync} from 'node:zlib';
import {archive, bitmap, targetPath} from '../src/main/resources/static/materials/office/archive.mjs';

// 固定的小型 ZIP，浏览器只读取目录中声明的范围。上传端另行核对 CRC。
function zip(text, {method=8,declaredSize,encrypted=false,path='word/document.xml'}={}) {
  const data=[], directory=[];
  let length=0;
  for (const [key,s] of [['[Content_Types].xml','<Types/>'],[path,text]]) {
    const name=Buffer.from(key), bytes=Buffer.from(s);
    const packed=method===8 ? deflateRawSync(bytes) : bytes;
    const header=Buffer.alloc(30);
    header.writeUInt32LE(0x04034b50);
    header.writeUInt16LE(20,4);
    header.writeUInt16LE(encrypted ? 1 : 0,6);
    header.writeUInt16LE(method,8);
    header.writeUInt32LE(packed.length,18);
    header.writeUInt32LE(key===path && declaredSize!=null ? declaredSize : bytes.length,22);
    header.writeUInt16LE(name.length,26);
    data.push(header,name,packed);
    const entry=Buffer.alloc(46);
    entry.writeUInt32LE(0x02014b50);
    header.copy(entry,6,4,30);
    entry.writeUInt32LE(length,42);
    length+=header.length+name.length+packed.length;
    directory.push(entry,name);
  }
  const end=Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50);
  end.writeUInt16LE(2,8); end.writeUInt16LE(2,10);
  end.writeUInt32LE(Buffer.concat(directory).length,12);
  end.writeUInt32LE(length,16);
  return Uint8Array.from(Buffer.concat([...data,...directory,end])).buffer;
}

test('课件处理不得再启动桌面转换程序，也不向外部服务上传文档', () => {
  for (const [dir,suffix] of [['java/cn/spm/learning/materials/','.java'],['resources/static/materials/office/','.mjs']]) {
    const base=new URL('../src/main/'+dir,import.meta.url);
    const names=readdirSync(base,{recursive:true}).filter(x=>x.endsWith(suffix));
    assert.ok(names.length>0);
    for (const name of names) {
      const body=readFileSync(new URL(name,base),'utf8');
      assert.doesNotMatch(body,/ProcessBuilder|Runtime\.getRuntime|soffice|libreoffice|ActiveXObject|XMLHttpRequest|fetch\s*\(|sendBeacon|WebSocket|innerHTML|insertAdjacentHTML/i,
        name+' 请在浏览器本地读取，无法预览时保留下载原件入口');
    }
  }
});

test('按需读取中文内容，校验长度，关闭文件会终止后续读取',async()=>{
  const body='<w:t>中文与标点。&lt;说明&gt;</w:t>';
  for(const method of [0,8]) {
    const controller=new AbortController();
    const pack=archive(zip(body,{method}),controller.signal);
    assert.equal(new TextDecoder().decode(await pack.read('word/document.xml')),body);
    await assert.rejects(pack.read('word/document.xml',4));
    controller.abort();
    await assert.rejects(pack.read('word/document.xml'),{name:'AbortError'});
  }
  assert.throws(()=>archive(new ArrayBuffer(64)));
  assert.throws(()=>archive(zip('abc',{encrypted:true})));
  assert.throws(()=>archive(zip('abc',{declaredSize:300*1024*1024})));
  assert.throws(()=>archive(zip('abc',{path:'../outside.xml'})));
  assert.throws(()=>archive(zip('abc',{path:'[Content_Types].xml'})));
  await assert.rejects(archive(zip('abc',{declaredSize:1})).read('word/document.xml'));
  await assert.rejects(archive(zip('abc',{declaredSize:8})).read('word/document.xml'));
});

test('接受包内相对引用，忽略外部链接、目录越界及非位图',()=>{
  const path='ppt/slides/slide1.xml';
  assert.equal(targetPath(path,'../media/%E5%9B%BE.png'),'ppt/media/图.png');
  assert.equal(targetPath(path,'/ppt/media/chart.jpg'),'ppt/media/chart.jpg');
  for(const target of ['../../../user','%2f%2fhost/image','file:///a','https://example.invalid/img','data:image/abc','..\\other','%00image'])
    assert.equal(targetPath(path,target),null);
  assert.equal(bitmap(Buffer.from('<svg><text>课件</text></svg>')),null);
  const png=Buffer.from('89504e470d0a1a0a0000000d494844520000040000000200','hex');
  assert.deepEqual(bitmap(png),{mime:'image/png',w:1024,h:512});
  png.writeUInt32BE(100000,16);
  assert.equal(bitmap(png),null);
});
