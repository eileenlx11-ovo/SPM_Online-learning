// 本章累计秒数由一个计时器维护，网络重试只提交绝对值，不重复增加时间。
export class StudyClock {
  constructor(seconds, now = () => performance.now()) {
    this.now = now;
    this.elapsed = seconds * 1000;
    this.start = null;
  }

  active(visible) {
    if (visible && this.start === null) this.start = this.now();
    if (!visible && this.start !== null) {
      this.elapsed += Math.max(0, this.now() - this.start);
      this.start = null;
    }
  }

  seconds() {
    return Math.floor((this.elapsed + (this.start === null ? 0 : Math.max(0, this.now() - this.start))) / 1000);
  }
}

export function recentSection(sections, requested) {
  const selected = sections.find(c => c.id === requested);
  if (selected) return selected;
  const reading = sections.filter(c => c.progress?.lastMaterialId &&
    c.materials.some(m => m.id === c.progress.lastMaterialId));
  const time = section => Date.parse(section.progress.updatedAt) || 0;
  return reading.sort((a, b) => time(b) - time(a))[0]
    ?? sections.find(c => c.materials.length) ?? sections[0];
}

export function matches(material, query) {
  const key = query.trim().toLowerCase();
  return [material.title, material.originalName].some(name => name.toLowerCase().includes(key));
}

export function duration(seconds) {
  const h = Math.floor(seconds / 3600);
  const mm = String(Math.floor(seconds / 60) % 60).padStart(2, '0');
  return (h ? h + ':' : '') + mm + ':' + String(seconds % 60).padStart(2, '0');
}
