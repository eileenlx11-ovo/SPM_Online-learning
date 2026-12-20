-- F 模块本地演示数据：题号与选项均为占位模拟，不改动 3001/5001/5002 验收基准。
-- 3002/3003 保持草稿，避免进入 G 的已发布测验列表影响“课程 1001 仅 3001 已发布”的测试基准。
-- 仅在 local（H2 内存库）加载；Flyway 重复迁移按名称排序，本文件排在 sample 之后。

INSERT INTO questions (id, course_id, chapter_id, teacher_id, type, knowledge_point, difficulty, content, options_json, correct_answer) VALUES
    (4011, 1001, 1101, 2, 'SINGLE', '模拟知识点一', 'EASY', '1.3.4.1 模拟单选题（知识点一）', '["A. 选项一","B. 选项二","C. 选项三","D. 选项四"]', 'A'),
    (4012, 1001, 1101, 2, 'TRUE_FALSE', '模拟知识点一', 'MEDIUM', '1.3.4.2 模拟判断题（知识点一）', NULL, 'TRUE'),
    (4013, 1001, 1101, 2, 'SHORT', '模拟知识点一', 'HARD', '1.3.4.3 模拟简答题（知识点一）', NULL, NULL),
    (4014, 1001, 1101, 2, 'SINGLE', '模拟知识点二', 'MEDIUM', '1.3.4.4 模拟单选题（知识点二）', '["A. 选项一","B. 选项二","C. 选项三","D. 选项四"]', 'B'),
    (4015, 1001, 1101, 2, 'TRUE_FALSE', '模拟知识点二', 'HARD', '1.3.4.5 模拟判断题（知识点二）', NULL, 'FALSE'),
    (4016, 1001, 1101, 2, 'SHORT', '模拟知识点二', 'EASY', '1.3.4.6 模拟简答题（知识点二）', NULL, NULL),
    (4017, 1001, 1101, 2, 'SINGLE', '模拟知识点三', 'HARD', '1.3.4.7 模拟单选题（知识点三）', '["A. 选项一","B. 选项二","C. 选项三","D. 选项四"]', 'C'),
    (4018, 1001, 1101, 2, 'TRUE_FALSE', '模拟知识点三', 'EASY', '1.3.4.8 模拟判断题（知识点三）', NULL, 'TRUE'),
    (4019, 1001, 1101, 2, 'SHORT', '模拟知识点三', 'MEDIUM', '1.3.4.9 模拟简答题（知识点三）', NULL, NULL);

INSERT INTO quizzes (id, course_id, chapter_id, teacher_id, title, requirements, status, max_attempts, published_at) VALUES
    (3002, 1001, 1101, 2, '1.3.4 模拟草稿测验', '模拟组卷草稿，仅教师可见。', 'DRAFT', 1, NULL),
    (3003, 1001, 1101, 2, '1.3.4 模拟草稿测验（含简答）', '单选 30 分、判断 20 分、简答 50 分，供批改联调测试使用。', 'DRAFT', 1, NULL);

INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type, knowledge_point, difficulty, content, options_json, correct_answer)
SELECT 3002, id, course_id, id - 4010,
       CASE id WHEN 4011 THEN 30.00 WHEN 4012 THEN 20.00 ELSE 50.00 END,
       type, knowledge_point, difficulty, content, options_json, correct_answer
FROM questions WHERE id IN (4011, 4012, 4013);

INSERT INTO quiz_questions (quiz_id, question_id, course_id, position_no, points, type, knowledge_point, difficulty, content, options_json, correct_answer)
SELECT 3003, id, course_id, id - 4013,
       CASE id WHEN 4014 THEN 30.00 WHEN 4015 THEN 20.00 ELSE 50.00 END,
       type, knowledge_point, difficulty, content, options_json, correct_answer
FROM questions WHERE id IN (4014, 4015, 4016);

-- 不在公共本地样例里新增 attempts/answers：现有 ModuleContractTest 对全部答卷总分有精确断言，
-- 待批答卷由联调时 G 的提交接口产生，F 的批改测试在测试事务内自建数据。
