export const labels = Object.freeze({
  SINGLE:'单选题', MULTIPLE:'多选题', TRUE_FALSE:'判断题', FILL:'填空题', SHORT:'简答题'
});
export const instructions = Object.freeze({
  MULTIPLE:'多选题须选全正确选项，少选或错选均不得分。',
  FILL:'填空题每题一空，忽略首尾空格、英文字母大小写和全半角差异。'
});

export function responseValue(data, name, type) {
  return type === 'MULTIPLE' ? data.getAll(name).join(',') : data.get(name) || '';
}

export function displayValue(type, value, options = []) {
  if (value == null || !String(value).trim()) return '未作答';
  if (type === 'TRUE_FALSE') return value === 'TRUE' ? '正确' : '错误';
  if (type === 'FILL') return value.split('\n').join(' 或 ');
  if (type === 'SINGLE' || type === 'MULTIPLE') {
    return value.split(',').map(letter => {
      const option = options?.[letter.charCodeAt(0)-65];
      return option ? letter+' · '+option : letter;
    }).join('、');
  }
  return String(value);
}
