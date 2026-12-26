import {attr, all, bound, child, children, columnWidths, element, emu, first, fontFamily, num, picture, px, rgb} from './package.mjs';

const val=(node,tag)=>attr(child(node,tag),'val');
const enabled=tag=>tag && !['0','false','off','none'].includes(attr(tag,'val'));
const twips=(v,def=0)=>bound(num(v,def)/15,-3000,6000);
const align={both:'justify',distribute:'justify',center:'center',left:'left',right:'right',start:'start',end:'end'};
const vertical={center:'middle',top:'top',bottom:'bottom'};

function runFormat(el,props) {
  if (!props) return;
  const size=val(props,'sz'), color=rgb(val(props,'color')), bg=rgb(attr(child(props,'shd'),'fill'));
  const font=child(props,'rFonts');
  fontFamily(el,attr(font,'eastAsia') || attr(font,'ascii'));
  if (size) el.style.fontSize=px(bound(num(size)*2/3,3,480));
  if (color) el.style.color=color;
  if (bg) el.style.backgroundColor=bg;
  if (child(props,'b')) el.style.fontWeight=enabled(child(props,'b')) ? 'bold' : 'normal';
  if (child(props,'i')) el.style.fontStyle=enabled(child(props,'i')) ? 'italic' : 'normal';
  if (enabled(child(props,'u'))) el.style.textDecoration='underline';
  if (enabled(child(props,'strike'))) el.style.textDecoration='line-through';
  const mode=val(props,'vertAlign');
  if (mode==='superscript' || mode==='subscript') {
    el.style.verticalAlign=mode==='subscript' ? 'sub' : 'super';
    el.style.fontSize='75%';
  }
  const highlight=val(props,'highlight');
  if (highlight && /^[a-z]+$/i.test(highlight)) el.style.backgroundColor=highlight;
}

function paragraphFormat(el,props) {
  if (!props) return;
  const indent=child(props,'ind'), sp=child(props,'spacing'), jc=val(props,'jc');
  if (align[jc]) el.style.textAlign=align[jc];
  if (indent) {
    el.style.paddingLeft=px(twips(attr(indent,'left') ?? attr(indent,'start')));
    el.style.paddingRight=px(twips(attr(indent,'right') ?? attr(indent,'end')));
    el.style.textIndent=px(twips(attr(indent,'firstLine'))-twips(attr(indent,'hanging')));
    if (attr(indent,'firstLineChars')) el.style.textIndent=bound(num(attr(indent,'firstLineChars'))/100,-12,12)+'em';
  }
  if (attr(sp,'before')) el.style.marginTop=px(twips(attr(sp,'before')));
  if (attr(sp,'after')) el.style.marginBottom=px(twips(attr(sp,'after')));
  const line=num(attr(sp,'line'));
  if (line>0) el.style.lineHeight=['exact','atLeast'].includes(attr(sp,'lineRule'))
    ? px(twips(line)) : bound(line/240*1.16,0.5,8);
}

function styles(root) {
  const map=new Map(children(root,'style').map(s=>[attr(s,'styleId'),s]));
  const normal=children(root,'style').find(s=>attr(s,'type')==='paragraph' && attr(s,'default')==='1');
  const defaults=child(root,'docDefaults');
  const baseRun=first(child(defaults,'rPrDefault'),'rPr');
  const basePara=first(child(defaults,'pPrDefault'),'pPr');
  function chain(id) {
    const result=[];
    let current=map.get(id);
    while (current && result.length<20 && !result.includes(current)) {
      result.unshift(current);
      current=map.get(val(current,'basedOn'));
    }
    return result;
  }
  function paragraph(props) {
    const p=element('p');
    runFormat(p,baseRun);
    paragraphFormat(p,basePara);
    for (const s of chain(val(props,'pStyle') || attr(normal,'styleId'))) {
      runFormat(p,child(s,'rPr'));
      paragraphFormat(p,child(s,'pPr'));
    }
    paragraphFormat(p,props);
    return p;
  }
  function span(props) {
    const r=element('span');
    for (const s of chain(val(props,'rStyle'))) runFormat(r,child(s,'rPr'));
    runFormat(r,props);
    return r;
  }
  return {paragraph,span};
}

async function table(xml,blocks) {
  const t=element('table');
  const props=child(xml,'tblPr'), width=child(props,'tblW');
  const grid=children(child(xml,'tblGrid'),'gridCol').map(c=>twips(attr(c,'w')));
  columnWidths(t,grid);
  const total=grid.reduce((a,b)=>a+b,0);
  const type=attr(width,'type'), amount=num(attr(width,'w'));
  if (type==='pct' && amount) t.style.width=bound(amount/50,1,100)+'%';
  else if (type==='dxa' && amount || total) t.style.width=px(type==='dxa' && amount ? twips(amount) : total);
  const jc=val(props,'jc');
  if (jc==='center' || jc==='right') t.style.marginLeft='auto';
  if (jc==='center') t.style.marginRight='auto';
  const merged=new Map();
  for (const row of children(xml,'tr')) {
    const tr=element('tr');
    const height=val(child(row,'trPr'),'trHeight');
    if (height) tr.style.height=px(twips(height));
    let col=0;
    for (const cell of children(row,'tc')) {
      const tcPr=child(cell,'tcPr'), join=child(tcPr,'vMerge');
      const span=bound(num(val(tcPr,'gridSpan'),1),1,200);
      if (join && attr(join,'val')!=='restart' && merged.has(col)) {
        merged.get(col).rowSpan++;
      } else {
        const td=element('td');
        td.colSpan=span;
        if (join) merged.set(col,td); else merged.delete(col);
        td.style.backgroundColor=rgb(attr(child(tcPr,'shd'),'fill'));
        td.style.verticalAlign=vertical[val(tcPr,'vAlign')] || 'top';
        const margins=child(tcPr,'tcMar') || child(props,'tblCellMar');
        for (const side of ['left','right','top','bottom']) {
          const pad=attr(child(margins,side),'w');
          if (pad) td.style.setProperty('padding-'+side,px(twips(pad)));
        }
        await blocks(cell,td);
        tr.append(td);
      }
      col+=span;
    }
    t.append(tr);
  }
  return t;
}

export async function readWord(pkg) {
  const path='word/document.xml';
  const root=await pkg.xml(path);
  const body=child(root,'body');
  if (!body) throw new Error('没有找到正文');
  pkg.inspect(root);
  const rels=await pkg.relations(path);
  const format=styles(await pkg.xml(rels.type('styles') || 'word/styles.xml'));
  const section=child(body,'sectPr') || first(body,'sectPr');
  const paper=child(section,'pgSz'), margins=child(section,'pgMar');
  const width=bound(twips(attr(paper,'w'),11906),240,4800);
  const height=bound(twips(attr(paper,'h'),16838),240,6000);
  const padding=['top','right','bottom','left'].map(side=>px(bound(twips(attr(margins,side),1440),0,width*0.35))).join(' ');
  if (all(body,'sectPr').length>1 || num(attr(child(section,'cols'),'num'))>1) pkg.warn('分节或分栏版式');
  const sheets=[];
  function next() {
    const page=element('article','sheet word');
    page.style.width=px(width);
    page.style.minHeight=px(height);
    page.style.padding=padding;
    sheets.push(page);
  }
  next();
  async function paragraph(node,cell) {
    const props=child(node,'pPr');
    let p=format.paragraph(props);
    const append=()=> (cell || sheets.at(-1)).append(p);
    let pageBreak=false;
    if (child(props,'numPr')) {
      pkg.warn('原列表编号');
      p.append('•  ');
    }
    async function runs(container) {
      for (const r of children(container)) {
        if (['hyperlink','ins','smartTag','sdt','sdtContent','fldSimple','customXml','moveTo'].includes(r.localName)) {
          await runs(r);
          continue;
        }
        if (r.localName!=='r') continue;
        const style=child(r,'rPr');
        if (enabled(child(style,'vanish'))) continue;
        let span=format.span(style);
        for (const part of children(r)) {
          switch (part.localName) {
            case 't': span.append(part.textContent); break;
            case 'tab': span.append('\t'); break;
            case 'noBreakHyphen': span.append('‑'); break;
            case 'cr':
            case 'br':
              if (!cell && attr(part,'type')==='page') {
                if (span.hasChildNodes()) p.append(span);
                if (p.hasChildNodes()) append();
                next();
                pageBreak=true;
                p=format.paragraph(props);
                span=format.span(style);
              } else span.append(element('br'));
              break;
            case 'drawing': {
              const bounds=first(part,'extent'), description=first(part,'docPr');
              if (first(part,'anchor')) pkg.warn('图片环绕排版');
              const img=await picture(pkg,rels,part,emu(attr(bounds,'cx')),emu(attr(bounds,'cy')),attr(description,'descr'));
              span.append(img);
              break;
            }
            case 'sym': pkg.warn('特殊符号'); break;
          }
        }
        if (span.hasChildNodes()) p.append(span);
      }
    }
    await runs(node);
    if (!pageBreak || p.hasChildNodes()) append();
  }
  async function blocks(container,cell) {
    for (const node of children(container)) {
      pkg.signal?.throwIfAborted();
      if (node.localName==='p') await paragraph(node,cell);
      if (node.localName==='tbl') (cell || sheets.at(-1)).append(await table(node,blocks));
      if (['sdt','sdtContent','customXml','ins'].includes(node.localName)) await blocks(node,cell);
      if (node.localName==='sectPr' && first(node,'titlePg')) pkg.warn('首页样式');
    }
  }
  await blocks(body);
  return {width,numPages:sheets.length,word:true,getPage:async n=>sheets[n-1]};
}
