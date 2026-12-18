export function initialCourse(courses, href) {
  const requested = new URL(href).searchParams.get('courseId');
  if (courses.some((course) => String(course.id) === requested)) return requested;
  return courses.length ? String(courses[0].id) : '';
}

export function studyUrl(href, courseId, attemptId) {
  const url = new URL(href);
  if (courseId) url.searchParams.set('courseId', courseId);
  else url.searchParams.delete('courseId');
  url.hash = attemptId ? 'attempt=' + attemptId : '';
  return url;
}
