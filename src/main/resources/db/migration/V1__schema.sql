-- MySQL 8.0 与 H2 MySQL 模式共用。连接时区设为 UTC。
CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    login_name VARCHAR(80) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('ADMIN','TEACHER','STUDENT')),
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','ACTIVE','DISABLED','REJECTED')),
    password_hash VARCHAR(255),
    avatar_file_id BIGINT,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
);

CREATE TABLE stored_files (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    uploaded_by BIGINT NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    storage_key VARCHAR(255) NOT NULL UNIQUE,
    content_type VARCHAR(128) NOT NULL,
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0),
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (uploaded_by) REFERENCES users(id)
);

ALTER TABLE users ADD CONSTRAINT fk_avatar_file
    FOREIGN KEY (avatar_file_id) REFERENCES stored_files(id);

CREATE TABLE courses (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(160) NOT NULL,
    description TEXT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED'))
);

CREATE TABLE course_members (
    course_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    responsibility VARCHAR(160),
    PRIMARY KEY (course_id, user_id),
    FOREIGN KEY (course_id) REFERENCES courses(id),
    FOREIGN KEY (user_id) REFERENCES users(id)
);

CREATE TABLE chapters (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    position_no INT NOT NULL CHECK (position_no > 0),
    UNIQUE (course_id, position_no),
    UNIQUE (id, course_id),
    FOREIGN KEY (course_id) REFERENCES courses(id)
);

-- 未找到账号的登录失败事件允许 actor_id 为空，禁止写入密码与会话凭据。
CREATE TABLE audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(64) NOT NULL,
    target_id BIGINT,
    success BOOLEAN NOT NULL,
    created_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (actor_id) REFERENCES users(id)
);
CREATE INDEX idx_audit_target ON audit_logs (target_type, target_id, created_at);

CREATE TABLE announcements (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    content TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PUBLISHED','OFFLINE')),
    published_at TIMESTAMP(3) NOT NULL,
    FOREIGN KEY (course_id) REFERENCES courses(id),
    FOREIGN KEY (author_id) REFERENCES users(id)
);
CREATE INDEX idx_announcements_course ON announcements (course_id, status, published_at);

CREATE TABLE materials (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    chapter_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    position_no INT NOT NULL CHECK (position_no > 0),
    UNIQUE (chapter_id, position_no),
    UNIQUE (id, chapter_id),
    FOREIGN KEY (chapter_id) REFERENCES chapters(id),
    FOREIGN KEY (file_id) REFERENCES stored_files(id)
);

CREATE TABLE learning_progress (
    student_id BIGINT NOT NULL,
    chapter_id BIGINT NOT NULL,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    study_seconds BIGINT NOT NULL DEFAULT 0 CHECK (study_seconds >= 0),
    last_material_id BIGINT,
    last_page INT CHECK (last_page > 0),
    PRIMARY KEY (student_id, chapter_id),
    FOREIGN KEY (student_id) REFERENCES users(id),
    FOREIGN KEY (chapter_id) REFERENCES chapters(id),
    FOREIGN KEY (last_material_id, chapter_id) REFERENCES materials(id, chapter_id)
);

CREATE TABLE assignments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    teacher_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    description TEXT NOT NULL,
    attachment_file_id BIGINT,
    max_score DECIMAL(7,2) NOT NULL DEFAULT 100 CHECK (max_score > 0),
    due_at TIMESTAMP(3) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT','PUBLISHED')),
    UNIQUE (id, max_score),
    FOREIGN KEY (course_id, teacher_id) REFERENCES course_members(course_id, user_id),
    FOREIGN KEY (attachment_file_id) REFERENCES stored_files(id)
);

CREATE TABLE submissions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    assignment_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    file_id BIGINT NOT NULL,
    submitted_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    max_score DECIMAL(7,2) NOT NULL,
    score DECIMAL(7,2),
    feedback TEXT,
    CHECK (score IS NULL OR score BETWEEN 0 AND max_score),
    UNIQUE (assignment_id, student_id),
    FOREIGN KEY (assignment_id, max_score) REFERENCES assignments(id, max_score),
    FOREIGN KEY (student_id) REFERENCES users(id),
    FOREIGN KEY (file_id) REFERENCES stored_files(id)
);

CREATE TABLE questions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    chapter_id BIGINT,
    teacher_id BIGINT NOT NULL,
    type VARCHAR(16) NOT NULL CHECK (type IN ('SINGLE','TRUE_FALSE','SHORT')),
    knowledge_point VARCHAR(160) NOT NULL,
    difficulty VARCHAR(16) NOT NULL CHECK (difficulty IN ('EASY','MEDIUM','HARD')),
    content TEXT NOT NULL,
    options_json TEXT,
    correct_answer TEXT,
    CHECK (type = 'SHORT' OR (correct_answer IS NOT NULL AND CHAR_LENGTH(TRIM(correct_answer)) > 0)),
    CHECK (type <> 'SINGLE' OR options_json IS NOT NULL),
    UNIQUE (id, course_id),
    FOREIGN KEY (course_id, teacher_id) REFERENCES course_members(course_id, user_id),
    FOREIGN KEY (chapter_id, course_id) REFERENCES chapters(id, course_id)
);

CREATE TABLE quizzes (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    chapter_id BIGINT,
    teacher_id BIGINT NOT NULL,
    title VARCHAR(160) NOT NULL,
    requirements TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT','PUBLISHED')),
    max_attempts INT NOT NULL DEFAULT 1 CHECK (max_attempts > 0),
    published_at TIMESTAMP(3) NULL,
    CHECK (status <> 'PUBLISHED' OR published_at IS NOT NULL),
    UNIQUE (id, course_id),
    FOREIGN KEY (course_id, teacher_id) REFERENCES course_members(course_id, user_id),
    FOREIGN KEY (chapter_id, course_id) REFERENCES chapters(id, course_id)
);

-- 组卷时复制题干、选项及答案。发布后，展示与判分都从本表读，不回查题库。
CREATE TABLE quiz_questions (
    quiz_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    position_no INT NOT NULL CHECK (position_no > 0),
    points DECIMAL(7,2) NOT NULL CHECK (points > 0),
    type VARCHAR(16) NOT NULL CHECK (type IN ('SINGLE','TRUE_FALSE','SHORT')),
    knowledge_point VARCHAR(160) NOT NULL,
    difficulty VARCHAR(16) NOT NULL CHECK (difficulty IN ('EASY','MEDIUM','HARD')),
    content TEXT NOT NULL,
    options_json TEXT,
    correct_answer TEXT,
    CHECK (type = 'SHORT' OR (correct_answer IS NOT NULL AND CHAR_LENGTH(TRIM(correct_answer)) > 0)),
    CHECK (type <> 'SINGLE' OR options_json IS NOT NULL),
    PRIMARY KEY (quiz_id, question_id),
    UNIQUE (quiz_id, position_no),
    UNIQUE (quiz_id, question_id, points),
    FOREIGN KEY (quiz_id, course_id) REFERENCES quizzes(id, course_id),
    FOREIGN KEY (question_id, course_id) REFERENCES questions(id, course_id)
);

CREATE TABLE attempts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    quiz_id BIGINT NOT NULL,
    student_id BIGINT NOT NULL,
    attempt_no INT NOT NULL DEFAULT 1 CHECK (attempt_no > 0),
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT','SUBMITTED','GRADED')),
    submitted_at TIMESTAMP(3) NULL,
    graded_at TIMESTAMP(3) NULL,
    CHECK (status = 'DRAFT' OR submitted_at IS NOT NULL),
    CHECK (status <> 'GRADED' OR graded_at IS NOT NULL),
    UNIQUE (quiz_id, student_id, attempt_no),
    UNIQUE (id, quiz_id),
    UNIQUE (id, student_id),
    FOREIGN KEY (quiz_id) REFERENCES quizzes(id),
    FOREIGN KEY (student_id) REFERENCES users(id)
);

-- 未批分用 NULL，答错用 0。满分从试卷快照取值，防止修改分值绕过上限。
CREATE TABLE answers (
    attempt_id BIGINT NOT NULL,
    quiz_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    answer_text TEXT,
    points DECIMAL(7,2) NOT NULL,
    score DECIMAL(7,2),
    feedback TEXT,
    CHECK (score IS NULL OR score BETWEEN 0 AND points),
    PRIMARY KEY (attempt_id, question_id),
    FOREIGN KEY (attempt_id, quiz_id) REFERENCES attempts(id, quiz_id),
    FOREIGN KEY (quiz_id, question_id, points) REFERENCES quiz_questions(quiz_id, question_id, points)
);

CREATE TABLE wrong_questions (
    student_id BIGINT NOT NULL,
    question_id BIGINT NOT NULL,
    attempt_id BIGINT NOT NULL,
    practice_count INT NOT NULL DEFAULT 0 CHECK (practice_count >= 0),
    last_practiced_at TIMESTAMP(3) NULL,
    PRIMARY KEY (student_id, question_id),
    FOREIGN KEY (attempt_id, student_id) REFERENCES attempts(id, student_id),
    FOREIGN KEY (attempt_id, question_id) REFERENCES answers(attempt_id, question_id)
);

CREATE TABLE grade_publications (
    quiz_id BIGINT PRIMARY KEY,
    published_by BIGINT NOT NULL,
    published_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY (quiz_id) REFERENCES quizzes(id),
    FOREIGN KEY (published_by) REFERENCES users(id)
);
