export function el(tag, text, className) {
  const node = document.createElement(tag);
  if (text != null) node.textContent = text;
  if (className) node.className = className;
  return node;
}

export function answerFields(question, group, disabled) {
  const fieldset = el('fieldset', null, 'question');
  fieldset.disabled = disabled;
  const legend = el('legend');
  legend.append(el('div', question.content, 'question-content'));
  fieldset.append(legend);
  const answers =
    question.type === 'TRUE_FALSE'
      ? [
          ['TRUE', '正确'],
          ['FALSE', '错误']
        ]
      : (question.options ?? []).map((option, i) => [
          String.fromCharCode(65 + i),
          String.fromCharCode(65 + i) + '. ' + option
        ]);
  if (question.type === 'SHORT') {
    const input = el('textarea');
    input.name = group;
    input.maxLength = 20000;
    input.value = question.answerText || '';
    input.placeholder = '在这里填写你的答案…';
    input.setAttribute('aria-label', '简答题答案');
    fieldset.append(input);
  } else
    for (const [value, text] of answers) {
      const label = el('label', null, 'option');
      const input = el('input');
      input.type = 'radio';
      input.name = group;
      input.value = value;
      input.checked = question.answerText === value;
      label.append(input, el('span', text));
      fieldset.append(label);
    }
  return fieldset;
}
