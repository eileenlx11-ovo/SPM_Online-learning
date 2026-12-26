const $ = id => document.getElementById(id);
const host = $('viewer');
let serial = 0;
let drawVersion = 0;
let pending, documentTask, renderTask, pdf, changed;
let page = 1, zoom = 1, lastWidth = 0;

function note(text) {
  const p = document.createElement('p');
  p.textContent = text;
  host.replaceChildren(p);
}

export function closeDocument() {
  serial++;
  drawVersion++;
  pending?.abort();
  renderTask?.cancel();
  documentTask?.destroy().catch(() => {});
  pending = documentTask = renderTask = pdf = changed = null;
  $('pdf-tools').hidden = true;
  host.replaceChildren();
}

async function draw(nextPage, scale) {
  if (!pdf || !Number.isInteger(nextPage) || nextPage < 1 || nextPage > pdf.numPages) {
    $('page').value = page;
    return;
  }
  const version = ++drawVersion;
  renderTask?.cancel();
  try {
    const sheet = await pdf.getPage(nextPage);
    if (version !== drawVersion) return;
    const natural = sheet.getViewport({ scale: 1 });
    const width = host.clientWidth - 2 * parseFloat(getComputedStyle(host).paddingLeft);
    if (width < 1) return;
    lastWidth = host.clientWidth;
    const view = sheet.getViewport({scale: width * scale / natural.width});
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
    if (page !== nextPage) host.scrollTo(0,0);
    page = nextPage;
    zoom = scale;
    $('page').value = page;
    $('page').max = pdf.numPages;
    $('page-count').textContent = '/ ' + pdf.numPages;
    $('zoom').textContent = Math.round(zoom * 100) + '%';
    $('prev').disabled = page === 1;
    $('next').disabled = page === pdf.numPages;
    $('smaller').disabled = zoom <= 0.5;
    $('larger').disabled = zoom >= 3;
    $('pdf-tools').hidden = false;
    changed?.(page);
  } catch (error) {
    if (version !== drawVersion || error.name === 'RenderingCancelledException') return;
    note('这一页无法显示，请下载原件查看。');
    changed?.(undefined);
  }
}

export async function openDocument(file, initialPage, base, onChange, onError) {
  closeDocument();
  const id = serial;
  page = initialPage || 1;
  zoom = 1;
  host.scrollTo(0,0);
  const isPdf = file.contentType === 'application/pdf';
  if (!isPdf && file.contentType !== 'text/markdown') {
    note('请下载原件，使用 Word 或 PowerPoint 打开。');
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
    if (!isPdf) {
      const pre = document.createElement('pre');
      pre.textContent = new TextDecoder().decode(buffer);
      host.replaceChildren(pre);
      onChange(null);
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
  if (pdf && ['ArrowLeft','ArrowRight'].includes(event.key) && zoom <= 1) {
    event.preventDefault();
    draw(page + (event.key === 'ArrowLeft' ? -1 : 1),zoom);
  }
};
let resizeTimer;
new ResizeObserver(() => {
  if (!pdf || lastWidth === host.clientWidth) return;
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => { if (pdf && lastWidth !== host.clientWidth) draw(page,zoom); },120);
}).observe(host);
