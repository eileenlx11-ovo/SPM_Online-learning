CREATE TABLE discussion_topics (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    title VARCHAR(100) NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL,
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    FOREIGN KEY (course_id) REFERENCES courses(id),
    FOREIGN KEY (author_id) REFERENCES users(id)
);
CREATE INDEX idx_discussion_course ON discussion_topics(course_id, visible, created_at);

CREATE TABLE discussion_replies (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    topic_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    created_at TIMESTAMP(3) NOT NULL,
    visible BOOLEAN NOT NULL DEFAULT TRUE,
    FOREIGN KEY (topic_id) REFERENCES discussion_topics(id),
    FOREIGN KEY (author_id) REFERENCES users(id)
);
CREATE INDEX idx_reply_topic ON discussion_replies(topic_id, visible, id);
