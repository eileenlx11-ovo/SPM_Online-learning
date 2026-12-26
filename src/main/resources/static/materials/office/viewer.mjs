import {element,officePackage,px} from './package.mjs';
import {readWord} from './word.mjs';
import {readSlides} from './slides.mjs';

// 只使用重新创建的文本、表格和受限的位图。预览与站点样式隔离，缩放不改变换行。
const css=`
  :host {display:block; overflow:clip; margin:0 auto; box-shadow:0 3px 14px #17322f22; color-scheme:light;}
  * {box-sizing:border-box;}
  .sheet {position:relative; margin:0; color:#111; background:white; transform-origin:top left;
    font:16px/1.18 "Microsoft YaHei","PingFang SC",Arial,sans-serif; text-align:left; letter-spacing:normal;}
  p {margin:0; padding:0; white-space:inherit; overflow-wrap:anywhere; tab-size:4;}
  p:empty::before {content:'\\a0';}
  .word {white-space:pre-wrap; display:flow-root;}
  .word .picture {vertical-align:baseline; max-width:100%;}
  .word td {padding:0 7px; border:1px solid #c9d3d1;}
  table {width:100%; max-width:100%; border-collapse:collapse; table-layout:fixed;}
  .slide {overflow:hidden; font-size:24px; line-height:1.34; white-space:pre-wrap;}
  .slide td {padding:0; border:1px solid #c5d0d0;}
  .shape {position:absolute;}
  .group {transform-origin:top left;}
  .shape>.text {position:absolute; inset:0; display:flex; flex-direction:column;}
  .text>p {flex-shrink:0;}
  .picture {display:inline-block; position:relative; overflow:hidden; vertical-align:top;}
  .picture img {position:absolute; max-width:none;}
  .unavailable {display:grid; place-items:center; text-align:center; color:#704415; font-size:18px;
    padding:8px; background:#fff7e8; border:1px dashed #b48248; overflow:hidden;}
  .missing {background:#fff5dd;color:#743b04;font:14px/1.5 sans-serif;}
`;

export async function openOffice(buffer,word,signal) {
  const pkg=officePackage(buffer,signal);
  try {
    const doc=await (word ? readWord(pkg) : readSlides(pkg));
    function show(host,page,number,width) {
      const frame=element('div','office-page');
      const root=frame.attachShadow({mode:'open'});
      const style=element('style');
      style.textContent=css;
      page.setAttribute('aria-label',word ? '正文第 '+number+' 段' : '幻灯片第 '+number+' 页');
      root.append(style,page);
      frame.style.width=px(Math.floor(width));
      const factor=width/doc.width;
      page.style.transform='scale('+factor+')';
      host.replaceChildren(frame);
      frame.style.height=px(Math.ceil(page.offsetHeight*factor));
      const warnings=new Set(pkg.warnings);
      if ([...root.querySelectorAll('.text, .shape, td')].some(el=>el.scrollWidth>el.clientWidth+2
          || el.scrollHeight>el.clientHeight+2)) warnings.add('部分内容超出原框');
      const brief=word ? 'Word 简化预览，按手动分页符分段。字体、自动分页和浮动排版可能有差异。'
        : 'PPT 简化预览。字体、母版和复杂图形可能有差异，不播放动画。';
      const extra=warnings.size ? '未完整显示的内容包括'+[...warnings].join('、')+'。' : '';
      return brief+extra+'请以下载的原件为准。';
    }
    return {...doc,show,close:pkg.close};
  } catch (error) {
    pkg.close();
    throw error;
  }
}
