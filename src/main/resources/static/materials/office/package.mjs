import {archive, bitmap, targetPath} from './archive.mjs';

export const children = (node, name) => [...(node?.children || [])].filter(x => !name || x.localName===name);
export const child = (node, name) => children(node,name)[0];
export const first = (node, name) => node?.getElementsByTagNameNS('*',name)[0];
export const all = (node, name) => [...(node?.getElementsByTagNameNS('*',name) || [])];
export const attr = (node, name) => node?.getAttribute(name) ?? node?.getAttribute('w:'+name)
  ?? (node && [...node.attributes].find(a=>a.localName===name)?.value);
export const relId = node => node?.getAttribute('r:id') ?? (node && [...node.attributes]
  .find(a=>a.localName==='id' && a.namespaceURI?.endsWith('/relationships'))?.value);
export const num = (value, fallback=0) => value!=null && Number.isFinite(Number(value)) ? Number(value) : fallback;
export const bound = (n,min,max) => Math.min(max,Math.max(min,n));
export const emu = value => bound(num(value) / 9525,-50000,50000);
export const px = n => n + 'px';
export const rgb = s => /^[a-f\d]{6}$/i.test(s) ? '#'+s : '';
export const element = (tag, cls) => {
  const el=document.createElement(tag);
  if (cls) el.className=cls;
  return el;
};

export function fontFamily(el, name) {
  if (name && /^[\p{L}\p{N} ._-]{1,70}$/u.test(name))
    el.style.fontFamily='"'+name+'","Microsoft YaHei","PingFang SC",sans-serif';
}

export function columnWidths(table, widths) {
  const sum=widths.reduce((a,b)=>a+b,0);
  if (!sum) return;
  const group=element('colgroup');
  for (const width of widths) {
    const col=element('col');
    col.style.width=width/sum*100+'%';
    group.append(col);
  }
  table.append(group);
}

export function officePackage(bytes,signal) {
  const zip=archive(bytes,signal);
  const urls=new Map();
  let imagePixels=0, cost=0;
  const warnings=new Set();
  function warn(detail) { warnings.add(detail); }
  async function xml(name) {
    signal?.throwIfAborted();
    if (!name || !zip.has(name)) return null;
    const raw=await zip.read(name);
    signal?.throwIfAborted();
    const encoding = raw[0]===0xff && raw[1]===0xfe ? 'utf-16le'
      : raw[0]===0xfe && raw[1]===0xff ? 'utf-16be' : 'utf-8';
    const text=new TextDecoder(encoding,{fatal:true}).decode(raw);
    if (/<!DOCTYPE|<!ENTITY/i.test(text) || text.split('<',250001).length>250000)
      throw new Error('文档过于复杂');
    const doc=new DOMParser().parseFromString(text,'application/xml');
    if (doc.getElementsByTagNameNS('*','parsererror').length) throw new Error('文档内容无法读取');
    return doc.documentElement;
  }
  async function relations(path) {
    const i=path.lastIndexOf('/')+1;
    const root=await xml(path.slice(0,i)+'_rels/'+path.slice(i)+'.rels');
    const map=new Map(), types=new Map();
    for (const rel of children(root,'Relationship')) {
      if ((attr(rel,'TargetMode') || '').toLowerCase()==='external') continue;
      const target=targetPath(path,attr(rel,'Target'));
      if (!target || !zip.has(target)) continue;
      map.set(attr(rel,'Id'),target);
      types.set(attr(rel,'Type')?.split('/').pop(),target);
    }
    return {get:id=>map.get(id),type:t=>types.get(t)};
  }
  async function image(path) {
    if (!path || !zip.has(path)) return null;
    if (!urls.has(path)) {
      const bytes=await zip.read(path, 30*1024*1024);
      signal?.throwIfAborted();
      const info=bitmap(bytes);
      if (!info || (imagePixels+=info.w*info.h) > 64000000 || (cost+=bytes.length)>64000000) return null;
      const url=URL.createObjectURL(new Blob([bytes],{type:info.mime}));
      urls.set(path,url);
    }
    const img=element('img');
    img.src=urls.get(path);
    try { await img.decode(); } catch { return null; }
    return img;
  }
  function inspect(root) {
    for (const [name,label] of [
      ['chart','图表'],['oleObj','嵌入对象'],['object','嵌入对象'],['oMath','公式'],['relIds','智能图形'],
      ['audioFile','音频'],['videoFile','视频'],['timing','动画'],['altChunk','外部内容'],['pict','旧式图形'],
      ['footnoteReference','脚注'],['endnoteReference','尾注'],['headerReference','页眉'],['footerReference','页脚'],
      ['txbxContent','浮动文本框'],['commentReference','批注'],['AlternateContent','兼容对象']
    ]) if (first(root,name)) warn(label);
  }
  function close() {
    for (const url of urls.values()) URL.revokeObjectURL(url);
    urls.clear();
  }
  return {xml,relations,image,inspect,close,warn,warnings,signal};
}

export async function picture(pkg, rels, shape, width, height, name) {
  const ref=first(shape,'blip');
  const img=await pkg.image(rels.get(attr(ref,'embed')));
  if (!img) {
    pkg.warn(!ref ? '绘图对象' : attr(ref,'link') ? '外部图片' : '部分图片');
    const omitted=element('span','missing');
    omitted.textContent='[图片未显示]';
    return omitted;
  }
  img.alt=name || '课件插图';
  const frame=element('span','picture');
  const w0=width>0 ? width : img.naturalWidth, h0=height>0 ? height : img.naturalHeight;
  frame.style.width=px(w0);
  frame.style.aspectRatio=w0+' / '+h0;
  const crop=first(shape,'srcRect');
  const [l,t,r,b]=['l','t','r','b'].map(k=>bound(num(attr(crop,k))/100000,-1,0.99));
  const w=Math.max(0.01,1-l-r), h=Math.max(0.01,1-t-b);
  Object.assign(img.style,{width:100/w+'%',height:100/h+'%',left:-100*l/w+'%',top:-100*t/h+'%'});
  frame.append(img);
  return frame;
}
