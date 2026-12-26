const $ = id => document.getElementById(id);
const host = $('viewer');
let serial = 0;
let drawVersion = 0;
let pending, documentTask, renderTask, pdf, office, changed;
let page = 1, zoom = 1, lastWidth = 0, scroll = 0, reading = false;

function resume(position) {
  if (page !== position) scroll = 0;
  page = position;
  const range = host.scrollHeight - host.clientHeight;
  host.scrollTo({left:0,top:Math.round(range * scroll / 10000),behavior:'instant'});
  reading = true;
  changed?.(page,scroll);
}

host.addEventListener('scroll', () => {
  const range = host.scrollHeight - host.clientHeight;
  if (!reading || range <= 0 || Math.round(range * scroll / 10000) === Math.round(host.scrollTop)) return;
  scroll = Math.max(0,Math.min(10000,Math.round(host.scrollTop / range * 10000)));
  changed?.(page,scroll,true);
},{passive:true});

function note(text) {
  const p = document.createElement('p');
  p.textContent = text;
  host.replaceChildren(p);
}

export function closeDocument() {
  serial++;
  reading = false;
  drawVersion++;
  pending?.abort();
  renderTask?.cancel();
  documentTask?.destroy().catch(() => {});
  office?.close();
  pending = documentTask = renderTask = pdf = office = changed = null;
  $('preview-info').hidden = true;
  $('preview-info').textContent = '';
  $('pdf-tools').hidden = true;
  host.replaceChildren();
}

async function drawPdf(sheet, width, version, nextPage) {
  const natural = sheet.getViewport({ scale: 1 });
  const view = sheet.getViewport({scale: width / natural.width});
  const ratio = Math.min(window.devicePixelRatio || 1.5, 2, Math.sqrt(12000000 / (view.width * view.height)),
    8192 / Math.max(view.width,view.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.max(1, Math.round(view.width * ratio));
  canvas.height = Math.max(1, Math.round(view.height * ratio));
  canvas.style.width = Math.floor(view.width) + 'px';
  canvas.style.height = Math.floor(view.height) + 'px';
  canvas.setAttribute('role','img');
  canvas.setAttribute('aria-label', '课件第 ' + nextPage + ' 页');
  renderTask = sheet.render({canvasContext:canvas.getContext('2d'), viewport:view, transform:[ratio,0,0,ratio,0,0]});
  await renderTask.promise;
  if (version !== drawVersion) return;
  renderTask = null;
  host.replaceChildren(canvas);
}

function showTools(doc,nextPage,scale) {
  zoom = scale;
  $('page').value = nextPage;
  $('page').max = doc.numPages;
  $('page-count').textContent = '/ ' + doc.numPages + (doc.word ? ' 段' : '');
  $('page').setAttribute('aria-label',doc.word ? '当前段号' : '当前页码');
  $('prev').setAttribute('aria-label',doc.word ? '上一段' : '上一页');
  $('next').setAttribute('aria-label',doc.word ? '下一段' : '下一页');
  $('zoom').textContent = Math.round(zoom * 100) + '%';
  $('prev').disabled = nextPage === 1;
  $('next').disabled = nextPage === doc.numPages;
  $('smaller').disabled = zoom <= 0.5;
  $('larger').disabled = zoom >= 3;
  $('pdf-tools').hidden = false;
}

async function draw(nextPage, scale) {
  const doc=pdf || office;
  if (!doc || !Number.isInteger(nextPage) || nextPage < 1 || nextPage > doc.numPages) {
    $('page').value = page;
    return;
  }
  const version = ++drawVersion;
  renderTask?.cancel();
  try {
    const sheet = await doc.getPage(nextPage);
    if (version !== drawVersion) return;
    const width = host.clientWidth - 2 * parseFloat(getComputedStyle(host).paddingLeft);
    if (width < 1) return;
    lastWidth = host.clientWidth;
    if (office) {
      $('preview-info').textContent=office.show(host,sheet,nextPage,width*scale);
      $('preview-info').hidden=false;
    } else await drawPdf(sheet,width*scale,version,nextPage);
    if (version !== drawVersion) return;
    showTools(doc,nextPage,scale);
    resume(nextPage);
  } catch (error) {
    if (version !== drawVersion || error.name === 'RenderingCancelledException' || error.name === 'AbortError') return;
    $('preview-info').hidden=true;
    reading = false;
    page = nextPage;
    scroll = 0;
    note('这一页无法显示，请下载原件查看。');
    showTools(doc,nextPage,scale);
    changed?.(undefined);
  }
}

export async function openDocument(file, progress, base, onChange, onError) {
  closeDocument();
  const id = serial;
  page = progress?.lastPage || 1;
  scroll = progress?.lastScroll || 0;
  zoom = 1;
  host.scrollTo(0,0);
  const isPdf = file.contentType === 'application/pdf';
  const word = file.contentType === 'application/vnd.openxmlformats-officedocument.wordprocessingml.document';
  const slides = file.contentType === 'application/vnd.openxmlformats-officedocument.presentationml.presentation';
  if (!isPdf && !word && !slides && file.contentType !== 'text/markdown') {
    const ext=file.originalName.split('.').pop().toLowerCase();
    note(['doc','ppt'].includes(ext) ? '旧版 .'+ext+' 暂不支持在线预览。请下载原件查看，或另存为 .'+ext+'x 后上传。'
      : '此格式暂不支持在线预览，请下载原件查看。');
    return;
  }
  pending = new AbortController();
  note('正在打开课件…');
  try {
    const res = await fetch('/api/v1/files/' + file.fileId, { cache:'no-store', signal:pending.signal });
    if (!res.ok) {
      const message = (await res.json()).message;
      throw Object.assign(new Error(message), {status:res.status});
    }
    const buffer = await res.arrayBuffer();
    if (id !== serial) return;
    changed = onChange;
    if (word || slides) {
      const {openOffice}=await import('./office/viewer.mjs');
      if (id !== serial) return;
      const doc=await openOffice(buffer,word,pending.signal);
      if (id !== serial) { doc.close(); return; }
      if (file.pageCount && doc.numPages!==file.pageCount) {
        doc.close();
        throw new Error('文档分页不一致');
      }
      office=doc;
      await draw(Math.min(page,doc.numPages),1);
      return;
    }
    if (!isPdf) {
      const pre = document.createElement('pre');
      pre.textContent = new TextDecoder().decode(buffer);
      host.replaceChildren(pre);
      page = null;
      resume(null);
      return;
    }
    const viewer = await import(base + 'legacy/build/pdf.min.mjs');
    if (id !== serial) return;
    viewer.GlobalWorkerOptions.workerSrc = base + 'legacy/build/pdf.worker.min.mjs';
    documentTask = viewer.getDocument({data:new Uint8Array(buffer), cMapUrl:base+'cmaps/', cMapPacked:true,
      standardFontDataUrl:base+'standard_fonts/', wasmUrl:base+'wasm/', isEvalSupported:false});
    const doc = await documentTask.promise;
    if (id !== serial) return;
    pdf = doc;
    await draw(Math.min(page,doc.numPages),1);
  } catch (error) {
    if (id !== serial || error.name === 'AbortError') return;
    note(error.status ? error.message : '暂时无法预览，请下载原件或刷新后重试。');
    onError(error);
  }
}

$('prev').onclick = () => draw(page-1,zoom);
$('next').onclick = () => draw(page+1,zoom);
$('page').onchange = event => draw(Number(event.target.value),zoom);
$('page').onkeydown = event => { if (event.key === 'Enter') event.target.blur(); };
$('larger').onclick = () => draw(page,Math.min(3,zoom+0.25));
$('smaller').onclick = () => draw(page,Math.max(0.5,zoom-0.25));
$('zoom').onclick = () => draw(page,1);
host.onkeydown = event => {
  if ((pdf || office) && ['ArrowLeft','ArrowRight'].includes(event.key) && zoom <= 1) {
    event.preventDefault();
    draw(page + (event.key === 'ArrowLeft' ? -1 : 1),zoom);
  }
};
let resizeTimer;
new ResizeObserver(() => {
  if ((!pdf && !office) || lastWidth === host.clientWidth) return;
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => { if ((pdf || office) && lastWidth !== host.clientWidth) draw(page,zoom); },120);
}).observe(host);
