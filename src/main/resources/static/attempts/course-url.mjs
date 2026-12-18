export function initialCourse(courses, href) {
  const requested = new URL(href).searchParams.get('courseId');
  if (courses.some((course) => String(course.id) === requested)) return requested;
  return courses.length ? String(courses[0].id) : '';
}

// 旧版答卷链接仅含 #attempt，允许根据答卷详情恢复所属课程。
export function matchesCourse(href, courseId) {
  const requested = new URL(href).searchParams.get('courseId');
  return !requested || requested === String(courseId);
}

export function studyUrl(href, courseId, attemptId) {
  const url = new URL(href);
  if (courseId) url.searchParams.set('courseId', courseId);
  else url.searchParams.delete('courseId');
  url.hash = attemptId ? 'attempt=' + attemptId : '';
  return url;
}
