export function statusText(attempt) {
  if (attempt.gradesPublished) {
    return attempt.status === 'GRADED' || attempt.usedAttempts > 0 ? '已出分' : '已结束，未交卷';
  }
  return { NOT_STARTED:'未开始', DRAFT:'作答中', SUBMITTED:'待批改', GRADED:'已批改，待发布' }[attempt.status];
}

export function pending(attempt) {
  return attempt.status === 'SUBMITTED' || attempt.pendingCount > 0;
}

export function selectAttempts(attempts, filter, selectedId) {
  const rows = filter === 'all' ? attempts : attempts.filter(a => pending(a) === (filter === 'pending'));
  const selected = rows.find(a => a.id === selectedId) ?? rows.find(pending) ?? rows[0];
  return {rows, selected};
}
