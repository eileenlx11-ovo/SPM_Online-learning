-- 仅供空的开发库使用。示例账号没有密码，随应用提供 PDF、Word 和演示文稿示例。
INSERT INTO users (id, login_name, display_name, role, status, password_hash) VALUES
    (1, 'demo-admin', '管理员', 'ADMIN', 'ACTIVE', NULL),
    (2, 'demo-teacher', '示例教师', 'TEACHER', 'ACTIVE', NULL),
    (101, 'demo-a', '学生甲', 'STUDENT', 'ACTIVE', NULL),
    (102, 'demo-b', '学生乙', 'STUDENT', 'ACTIVE', NULL);

INSERT INTO courses (id, title, description) VALUES
    (1001, '项目过程管理', '学习项目范围管理和工作分解。'),
    (1002, '项目管理实践', '用于验证不同课程的内容隔离。');
INSERT INTO course_members (course_id, user_id, responsibility) VALUES
    (1001, 2, '主讲教师'), (1001, 101, NULL), (1001, 102, NULL),
    (1002, 2, '实践指导'), (1002, 101, NULL), (1002, 102, NULL);
INSERT INTO chapters (id, course_id, title, position_no) VALUES
    (1101, 1001, '项目范围管理', 1);
INSERT INTO announcements (id, course_id, author_id, title, content, status, published_at) VALUES
    (1201, 1001, 2, '工作分解结构学习安排', '请阅读课件并完成作业和测验。', 'PUBLISHED', '2026-01-05 08:00:00');
INSERT INTO audit_logs (actor_id, action, target_type, target_id, success, created_at) VALUES
    (2, 'PUBLISH', 'ANNOUNCEMENT', 1201, TRUE, '2026-01-05 08:00:00');

INSERT INTO stored_files (id, uploaded_by, original_name, storage_key, content_type, size_bytes) VALUES
    (1301, 2, '工作分解结构.pdf', 'demo/materials/1301.pdf', 'application/pdf', 28338),
    (1302, 101, '作业.pdf', 'demo/submissions/1302.pdf', 'application/pdf', 2048),
    (1303, 102, '作业.pdf', 'demo/submissions/1303.pdf', 'application/pdf', 3072),
    (1304, 2, '验收条件练习.docx', 'demo/materials/1304.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', 71433),
    (1305, 2, '工作包估算示例.pptx', 'demo/materials/1305.pptx', 'application/vnd.openxmlformats-officedocument.presentationml.presentation', 68556);
INSERT INTO materials (id, chapter_id, file_id, title, position_no, page_count) VALUES
    (1401, 1101, 1301, '工作分解结构', 1, 3),
    (1402, 1101, 1304, '验收条件练习', 2, 2),
    (1403, 1101, 1305, '工作包估算示例', 3, 4);
INSERT INTO learning_progress (student_id, chapter_id, completed, study_seconds, last_material_id, last_page) VALUES
    (101, 1101, TRUE, 360, 1401, 3),
    (102, 1101, FALSE, 0, NULL, NULL);

INSERT INTO assignments (id, course_id, teacher_id, title, description, max_score, due_at, status) VALUES
    (2001, 1001, 2, '绘制工作分解结构图', '为学习网站划分可验收的工作包。', 100, '2026-01-12 12:00:00', 'PUBLISHED');
INSERT INTO submissions (id, assignment_id, student_id, file_id, submitted_at, max_score, score, feedback) VALUES
    (2101, 2001, 101, 1302, '2026-01-09 03:00:00', 100, 86, '请补充各工作包的验收标准。'),
    (2102, 2001, 102, 1303, '2026-01-10 04:00:00', 100, 95, '工作包划分完整，责任清楚。');

INSERT INTO questions (id, course_id, chapter_id, teacher_id, type, knowledge_point, difficulty, content, options_json, correct_answer) VALUES
    (4001, 1001, 1101, 2, 'SINGLE', '工作分解结构', 'EASY', 'WBS 的最底层通常称为什么？', '["工作包","里程碑","关键路径"]', 'A'),
    (4002, 1001, 1101, 2, 'TRUE_FALSE', '工作分解结构', 'MEDIUM', 'WBS 中的子项应覆盖父项的全部工作范围。', NULL, 'TRUE'),
    (4003, 1001, 1101, 2, 'SHORT', '工作分解结构', 'HARD', '如何判断一个工作包的划分是否合适？', NULL, NULL);
INSERT INTO quizzes (id, course_id, chapter_id, teacher_id, title, requirements, status, max_attempts, published_at) VALUES
    (3001, 1001, 1101, 2, '工作分解结构', '单选 30 分、判断 20 分、简答 50 分，每人限交一次。', 'PUBLISHED', 1, '2026-01-12 08:00:00');
INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type, knowledge_point, difficulty, content, options_json, correct_answer)
SELECT 3001, id, course_id, id - 4000, CASE id WHEN 4001 THEN 30 WHEN 4002 THEN 20 ELSE 50 END,
       type, knowledge_point, difficulty, content, options_json, correct_answer
FROM questions WHERE id IN (4001, 4002, 4003);

INSERT INTO attempts (id, quiz_id, student_id, attempt_no, status, submitted_at, graded_at) VALUES
    (5001, 3001, 101, 1, 'GRADED', '2026-01-13 08:00:00', '2026-01-13 09:00:00'),
    (5002, 3001, 102, 1, 'GRADED', '2026-01-13 08:05:00', '2026-01-13 09:05:00');
INSERT INTO answers (attempt_id, quiz_id, question_id, answer_text, points, score, feedback) VALUES
    (5001, 3001, 4001, 'A', 30, 30, NULL),
    (5001, 3001, 4002, 'FALSE', 20, 0, NULL),
    (5001, 3001, 4003, '工作要能分配给具体负责人，并能估算工作量。', 50, 40, '还需要明确交付物和验收标准。'),
    (5002, 3001, 4001, 'A', 30, 30, NULL),
    (5002, 3001, 4002, 'TRUE', 20, 20, NULL),
    (5002, 3001, 4003, '明确负责人、交付物和验收标准，可以估算成本与工时并独立检查完成情况。', 50, 50, '要点齐全。');
INSERT INTO grade_publications (quiz_id, published_by, published_at) VALUES
    (3001, 2, '2026-01-13 10:00:00');
INSERT INTO wrong_questions (student_id, question_id, attempt_id) VALUES
    (101, 4002, 5001);
