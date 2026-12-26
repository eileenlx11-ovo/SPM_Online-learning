// OOXML 部件只在内存中按需读取。拒绝加密、多卷、ZIP64 和可逃出包内的路径。
const decoder = new TextDecoder('utf-8', {fatal:true});
const MB = 1024 * 1024;

function check(ok) {
  if (!ok) throw new Error('无法安全读取此文档');
}

export function targetPath(source, target) {
  if (!target) return null;
  try { target = decodeURIComponent(target); } catch { return null; }
  if (/[:\\\u0000-\u001f?#]/.test(target) || target.startsWith('//')) return null;
  const parts = target.startsWith('/') ? [] : source.split('/').slice(0,-1);
  for (const name of target.split('/')) {
    if (!name || name === '.') continue;
    if (name !== '..') parts.push(name);
    else if (!parts.pop()) return null;
  }
  return parts.join('/') || null;
}

export function archive(buffer, signal) {
  const view = new DataView(buffer);
  const u16 = pos => view.getUint16(pos,true);
  const u32 = pos => view.getUint32(pos,true);
  const signature = 0x06054b50;
  let end = buffer.byteLength-22;
  for (const min=Math.max(0,end-65535); end>=min; end--) {
    if (u32(end)===signature && end+22+u16(end+20)===buffer.byteLength) break;
  }
  check(end>=0 && u32(end)===signature && end+22+u16(end+20)===buffer.byteLength && u32(end+4)===0);
  const count = u16(end+10);
  let offset = u32(end+16);
  check(count>0 && count<=10000 && u16(end+8)===count && offset+u32(end+12)===end);
  const entries = new Map();
  const limit = offset;
  let total=0;
  for (let i=0; i<count; i++) {
    check(offset+46 <= end && u32(offset)===0x02014b50 && !(u16(offset+8)&1));
    const packed = u32(offset+20), size = u32(offset+24), method = u16(offset+10);
    const length = u16(offset+28), local = u32(offset+42);
    total += size;
    check(total<=256*MB && local+30<=limit && u32(local)===0x04034b50 && u16(local+8)===method);
    const start = local+30+u16(local+26)+u16(local+28);
    check(start+packed<=limit && length>0 && length<=4096 && offset+46+length<=end);
    const name = decoder.decode(new Uint8Array(buffer,offset+46,length));
    check(!entries.has(name) && !name.startsWith('/') && !name.includes('\\') && !name.split('/').includes('..'));
    check(length===u16(local+26) && decoder.decode(new Uint8Array(buffer,local+30,length))===name);
    entries.set(name,{start,packed,size,method});
    offset += 46+length+u16(offset+30)+u16(offset+32);
  }
  check(offset===end && entries.has('[Content_Types].xml'));

  async function read(name, max=16*MB) {
    signal?.throwIfAborted();
    const part = entries.get(name);
    check(part && part.size<=max);
    const {start,packed,size,method} = part;
    const data = new Uint8Array(buffer,start,packed);
    if (method===0) { check(size===packed); return data; }
    check(method===8);
    const stream = new Blob([data]).stream().pipeThrough(new DecompressionStream('deflate-raw'));
    const reader = stream.getReader();
    const result = new Uint8Array(size);
    let n=0;
    try {
      for (;;) {
        signal?.throwIfAborted();
        const chunk=await reader.read();
        if (chunk.done) break;
        check(chunk.value.length<=size-n);
        result.set(chunk.value,n);
        n+=chunk.value.length;
      }
      check(n===size);
      return result;
    } finally { await reader.cancel().catch(() => {}); }
  }
  return {has:name => entries.has(name),read};
}

// 仅为几种位图建立临时地址，避免文档引用网页或把可执行标记作为图片加载。
export function bitmap(data) {
  if (data.length<24) return null;
  const view=new DataView(data.buffer,data.byteOffset,data.byteLength);
  const valid=(mime,w,h) => w>0 && h>0 && w<=16384 && h<=16384 && w*h<=24000000 ? {mime,w,h} : null;
  if (view.getUint32(0)===0x89504e47 && view.getUint32(4)===0x0d0a1a0a)
    return valid('image/png',view.getUint32(16),view.getUint32(20));
  if (view.getUint16(0)===0x424d && data.length>=26)
    return valid('image/bmp',view.getUint32(18,true),Math.abs(view.getInt32(22,true)));
  if (view.getUint32(0)===0x47494638) return valid('image/gif',view.getUint16(6,true),view.getUint16(8,true));
  if (view.getUint16(0)===0xffd8) {
    let pos=2;
    while (pos+9<data.length && data[pos]===0xff) {
      const tag=data[pos+1], length=view.getUint16(pos+2);
      if (tag===0xff) { pos++; continue; }
      if (length<2 || pos+2+length>data.length) break;
      if ([0xc0,0xc1,0xc2,0xc3].includes(tag))
        return valid('image/jpeg',view.getUint16(pos+7),view.getUint16(pos+5));
      pos+=length+2;
    }
  }
  return null;
}
