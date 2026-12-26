import {attr, bound, child, children, columnWidths, element, emu, first, fontFamily, num, picture, px, relId, rgb} from './package.mjs';

const align={ctr:'center',l:'left',r:'right',just:'justify',dist:'justify'};
const anchor={ctr:'center',b:'flex-end',t:'flex-start'};
const enabled=v=>['true','1','on'].includes(v);
const colors={lt1:'#ffffff',dk1:'#000000',lt2:'#e7e6e6',dk2:'#44546a',accent1:'#4472c4',accent2:'#ed7d31'};

function palette(theme, master, slide) {
  const map={...colors};
  for (const entry of children(first(theme,'clrScheme'))) {
    const c=entry.firstElementChild;
    const code=rgb(attr(c,'lastClr') || attr(c,'val'));
    if (code) map[entry.localName]=code;
  }
  const scheme=first(slide,'overrideClrMapping') || child(master,'clrMap');
  for (const [key,base] of Object.entries({tx1:'dk1',tx2:'dk2',bg1:'lt1',bg2:'lt2'}))
    map[key]=map[attr(scheme,key) || base];
  return node=>{
    const fill=child(node,'solidFill') || node;
    const key=attr(child(fill,'schemeClr'),'val');
    const color=rgb(attr(child(fill,'srgbClr'),'val') || attr(child(fill,'sysClr'),'lastClr')) ||
      (Object.hasOwn(map,key) ? map[key] : '');
    const alpha=attr(first(fill,'alpha'),'val');
    return color && alpha ? color+Math.round(bound(num(alpha),0,100000)*255/100000).toString(16).padStart(2,'0') : color;
  };
}

function textStyle(el,props,color) {
  if (!props) return;
  const size=num(attr(props,'sz'))/75;
  if (size) el.style.fontSize=px(bound(size,3,640));
  const ink=color(props);
  if (ink) el.style.color=ink;
  fontFamily(el,attr(child(props,'ea'),'typeface') || attr(child(props,'latin'),'typeface'));
  if (attr(props,'b')!=null) el.style.fontWeight=enabled(attr(props,'b')) ? 'bold' : 'normal';
  if (attr(props,'i')!=null) el.style.fontStyle=enabled(attr(props,'i')) ? 'italic' : 'normal';
  if (attr(props,'u') && attr(props,'u')!=='none') el.style.textDecoration='underline';
  if (num(attr(props,'baseline'))) el.style.verticalAlign=bound(num(attr(props,'baseline'))/1000,-100,100)+'%';
}

function textBody(el,body,color,defaults=[],cell=null) {
  const format=child(body,'bodyPr');
  const box=element('div','text');
  const anchorType=attr(cell,'anchor') || attr(format,'anchor') || defaults.map(d=>attr(d,'anchor')).find(Boolean);
  box.style.justifyContent=anchor[anchorType] || 'flex-start';
  if (cell && anchorType) el.style.verticalAlign=({ctr:'middle',t:'top',b:'bottom'})[anchorType] || 'top';
  if (attr(format,'wrap')==='none') box.style.whiteSpace='pre';
  box.style.padding=['t','r','b','l'].map(side=>{
    const prop=side+'Ins';
    const value=cell ? attr(cell,'mar'+side.toUpperCase()) : attr(format,prop) ?? defaults.map(d=>attr(d,prop)).find(Boolean);
    return px(value!=null ? emu(value) : 'tb'.includes(side) ? 4.8 : 9.6);
  }).join(' ');
  const list=child(body,'lstStyle');
  for (const node of children(body,'p')) {
    const p=element('p');
    const props=child(node,'pPr');
    const level='lvl'+(bound(num(attr(props,'lvl')),0,8)+1)+'pPr';
    const inherited=defaults.map(d=>child(d,level));
    for (const style of [...inherited,child(list,level),props]) {
      if (!style) continue;
      textStyle(p,child(style,'defRPr'),color);
      const alignment=align[attr(style,'algn')];
      if (alignment) p.style.textAlign=alignment;
      if (attr(style,'marL')) p.style.paddingLeft=px(emu(attr(style,'marL')));
      const spacing=child(style,'lnSpc');
      if (child(spacing,'spcPct')) p.style.lineHeight=bound(num(attr(child(spacing,'spcPct'),'val'))/100000*1.18,0.5,8);
      for (const [key,css] of [['spcBef','marginTop'],['spcAft','marginBottom'],['lnSpc','lineHeight']]) {
        const v=attr(child(child(style,key),'spcPts'),'val');
        if (v!=null) p.style[css]=px(bound(num(v)/75,0,1000));
      }
    }
    const bullet=attr(child(props,'buChar'),'char');
    if (bullet || child(props,'buAutoNum')) p.append((bullet || '•')+' ');
    for (const run of children(node)) {
      if (run.localName==='br') p.append(element('br'));
      if (!['r','fld'].includes(run.localName)) continue;
      const span=element('span');
      textStyle(span,child(run,'rPr'),color);
      span.textContent=child(run,'t')?.textContent || '';
      p.append(span);
    }
    if (!p.hasChildNodes()) textStyle(p,child(node,'endParaRPr'),color);
    box.append(p);
  }
  el.append(box);
}

function table(xml,color) {
  const table=element('table');
  columnWidths(table,children(child(xml,'tblGrid'),'gridCol').map(c=>num(attr(c,'w'))));
  for (const row of children(xml,'tr')) {
    const tr=element('tr');
    if (attr(row,'h')) tr.style.height=px(emu(attr(row,'h')));
    for (const cell of children(row,'tc')) {
      if (enabled(attr(cell,'hMerge')) || enabled(attr(cell,'vMerge'))) continue;
      const td=element('td'), props=child(cell,'tcPr');
      td.style.backgroundColor=color(props);
      td.colSpan=bound(num(attr(cell,'gridSpan'),1),1,200);
      td.rowSpan=bound(num(attr(cell,'rowSpan'),1),1,200);
      for (const side of ['Left','Right','Top','Bottom']) {
        const border=child(props,'ln'+side[0]);
        if (child(border,'noFill')) td.style['border'+side]='none';
        else if (border) td.style['border'+side]=px(emu(attr(border,'w')) || 1)+' solid '+(color(border)||'#888');
      }
      textBody(td,child(cell,'txBody'),color,[],props);
      tr.append(td);
    }
    table.append(tr);
  }
  return table;
}

const placeholder=shape=>first(child(shape,'nvSpPr') || child(shape,'nvPicPr') || child(shape,'nvGraphicFramePr'),'ph');
const transform=shape=>child(child(shape,'spPr') || child(shape,'grpSpPr') || shape,'xfrm');

function matchPlaceholder(root, ph, byIndex) {
  if (!ph) return null;
  const key=(node)=>byIndex ? attr(node,'idx') || '0' : (attr(node,'type') || 'body').replace('ctrTitle','title');
  return children(first(root,'spTree'),'sp').find(x=>placeholder(x) && key(placeholder(x))===key(ph));
}

function frame(xfrm) {
  const off=child(xfrm,'off'), ext=child(xfrm,'ext');
  const width=emu(attr(ext,'cx')), height=emu(attr(ext,'cy'));
  const box=element('div','shape');
  const angle=num(attr(xfrm,'rot'))/60000;
  const flipH=enabled(attr(xfrm,'flipH')), flipV=enabled(attr(xfrm,'flipV'));
  Object.assign(box.style,{
    left:px(emu(attr(off,'x'))),top:px(emu(attr(off,'y'))),width:px(width),height:px(height)
  });
  if (angle || flipH || flipV) box.style.transform='rotate('+angle+'deg) scale('+(flipH?-1:1)+','+(flipV?-1:1)+')';
  return {box,width,height};
}

async function shapes(pkg, parent, tree, rels, color, layout, master, level=0) {
  if (level>12) { pkg.warn('深层组合图形'); return; }
  for (const shape of children(tree)) {
    pkg.signal?.throwIfAborted();
    const kind=shape.localName;
    if (!['sp','pic','graphicFrame','grpSp','cxnSp'].includes(kind)) continue;
    if (enabled(attr(first(shape,'cNvPr'),'hidden'))) continue;
    const ph=placeholder(shape);
    const template=matchPlaceholder(layout,ph,true);
    const base=matchPlaceholder(master,placeholder(template)||ph,false);
    const xfrm=transform(shape) || transform(template) || transform(base);
    if (!xfrm) { pkg.warn('无定位的对象'); continue; }
    const {box,width,height}=frame(xfrm);
    const props=child(shape,'spPr');
    if (kind==='grpSp') {
      const off=child(xfrm,'chOff'), ext=child(xfrm,'chExt');
      const sx=width/(emu(attr(ext,'cx')) || width || 1);
      const sy=height/(emu(attr(ext,'cy')) || height || 1);
      const group=element('div','group');
      group.style.transform='scale('+sx+','+sy+') translate('+px(-emu(attr(off,'x')))+','+px(-emu(attr(off,'y')))+')';
      await shapes(pkg,group,shape,rels,color,layout,master,level+1);
      box.append(group);
    } else if (kind==='graphicFrame') {
      const grid=first(shape,'tbl');
      if (grid) box.append(table(grid,color));
      else {
        const label=first(shape,'chart') ? '图表' : first(shape,'relIds') ? '智能图形' : '嵌入对象';
        pkg.warn(label);
        box.classList.add('unavailable');
        box.textContent=label+'未显示，请下载原件查看';
      }
    } else if (kind==='pic') {
      box.append(await picture(pkg,rels,shape,width,height,attr(first(shape,'cNvPr'),'descr')));
    } else {
      const geometry=attr(child(props,'prstGeom'),'prst');
      const line=child(props,'ln');
      if (geometry==='ellipse') box.style.borderRadius='50%';
      else if (geometry==='roundRect') box.style.borderRadius=px(Math.min(width,height)/6);
      else if (geometry && geometry!=='rect' || child(props,'custGeom') || kind==='cxnSp') pkg.warn('特殊形状或连线');
      if (child(props,'gradFill') || child(props,'pattFill')) pkg.warn('渐变或图案填充');
      if (!child(props,'noFill')) box.style.backgroundColor=color(props) || color(child(child(shape,'style'),'fillRef'));
      if (line && !child(line,'noFill') && color(line))
        box.style.boxShadow='inset 0 0 0 '+px(emu(attr(line,'w')) || 1)+' '+color(line);
      if (child(props,'blipFill')) box.append(await picture(pkg,rels,props,width,height));
      const body=child(shape,'txBody');
      if (first(body,'t')) {
        const title=['title','ctrTitle'].includes(attr(ph,'type'));
        const defaults=[first(master,title ? 'titleStyle' : ph ? 'bodyStyle' : 'otherStyle'),
          child(child(base,'txBody'),'lstStyle'),child(child(template,'txBody'),'lstStyle'),
          child(child(template,'txBody'),'bodyPr'),child(child(base,'txBody'),'bodyPr')];
        if (attr(child(body,'bodyPr'),'vert') && attr(child(body,'bodyPr'),'vert')!=='horz') pkg.warn('竖排文字');
        textBody(box,body,color,defaults);
      }
    }
    parent.append(box);
  }
}

export async function readSlides(pkg) {
  const path='ppt/presentation.xml';
  const root=await pkg.xml(path), rels=await pkg.relations(path);
  const ids=children(child(root,'sldIdLst'),'sldId').map(s=>rels.get(relId(s)));
  if (!ids.length) throw new Error('没有幻灯片');
  const size=child(root,'sldSz'), width=emu(attr(size,'cx')) || 960, height=emu(attr(size,'cy')) || 720;
  if (width<60 || height<60 || width>6000 || height>6000) throw new Error('幻灯片尺寸超出范围');
  async function getPage(n) {
    const path=ids[n-1], root=await pkg.xml(path);
    const tree=first(root,'spTree');
    if (!tree) throw new Error('幻灯片已损坏');
    pkg.warnings.clear();
    pkg.inspect(root);
    const links=await pkg.relations(path);
    const layoutPath=links.type('slideLayout');
    const layout=await pkg.xml(layoutPath);
    const masterPath=layout && (await pkg.relations(layoutPath)).type('slideMaster');
    const master=await pkg.xml(masterPath);
    const themePath=master && (await pkg.relations(masterPath)).type('theme');
    const theme=await pkg.xml(themePath || 'ppt/theme/theme1.xml');
    const color=palette(theme,master,root);
    const page=element('article','sheet slide');
    page.style.width=px(width);
    page.style.height=px(height);
    const bg=first(root,'bg') || first(layout,'bg') || first(master,'bg');
    const background=color(child(bg,'bgPr') || child(bg,'bgRef'));
    if (background) page.style.backgroundColor=background;
    if (first(bg,'blipFill') || first(bg,'gradFill')) pkg.warn('背景图或渐变');
    await shapes(pkg,page,tree,links,color,layout,master);
    return page;
  }
  return {width,numPages:ids.length,word:false,getPage};
}
