package cn.spm.learning.discussions;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiException;
import cn.spm.learning.platform.AuditLog;
import cn.spm.learning.platform.CourseAccess;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import static cn.spm.learning.platform.AuditLog.*;

@Service
@Transactional(readOnly = true)
class DiscussionService {
    record Post(String title, String content) {}
    record Message(String content) {}
    record Topic(long id, String title, String content, String author, String role, boolean mine,
                 Instant createdAt, Instant lastActivity, long replyCount) {}
    record Reply(long id, String content, String author, String role, boolean mine, Instant createdAt) {}
    record Board(List<Topic> items, int page, boolean more) {}
    record ThreadView(Topic topic, List<Reply> replies, int page, int pages) {}

    private static final int SIZE = 20;
    private static final String TOPICS = """
            SELECT t.id,t.title,t.content,u.display_name AS author,u.role,t.author_id=? AS mine,t.created_at,
                   COALESCE(last_reply.created_at,t.created_at) AS last_activity,
                   (SELECT COUNT(*) FROM discussion_replies r WHERE r.topic_id=t.id AND r.visible=TRUE) AS reply_count
            FROM discussion_topics t JOIN users u ON u.id=t.author_id
            LEFT JOIN discussion_replies last_reply ON last_reply.id=(
                SELECT MAX(r.id) FROM discussion_replies r WHERE r.topic_id=t.id AND r.visible=TRUE)
            WHERE t.course_id=? AND t.visible=TRUE
            """;
    private static final String REPLIES = """
            SELECT r.id,r.content,u.display_name AS author,u.role,r.author_id=? AS mine,r.created_at
            FROM discussion_replies r JOIN users u ON u.id=r.author_id
            WHERE r.topic_id=? AND r.visible=TRUE
            """;
    private final JdbcClient db;
    private final CurrentUser current;
    private final CourseAccess access;
    private final AuditLog audit;

    DiscussionService(JdbcClient db, CurrentUser current, CourseAccess access, AuditLog audit) {
        this.db = db;
        this.current = current;
        this.access = access;
        this.audit = audit;
    }

    private Topic topic(long user, long course, long id) {
        return db.sql(TOPICS + " AND t.id=?").params(user, course, id).query(Topic.class).optional()
                .orElseThrow(() -> ApiException.notFound("该讨论不存在或已撤下"));
    }

    private Reply reply(long user, long topic, long id) {
        return db.sql(REPLIES + " AND r.id=?").params(user, topic, id).query(Reply.class).optional()
                .orElseThrow(() -> ApiException.notFound("该回复不存在或已撤下"));
    }

    Board list(long course, String query, boolean mine, int page) {
        long user = current.requireId();
        access.memberRole(user, course, false);
        if (page < 1) throw ApiException.invalid("页码从 1 开始");
        if (query.length() > 100) throw ApiException.invalid("搜索内容不能超过 100 字");
        String filter = mine ? " AND t.author_id=?" : "";
        var request = db.sql(TOPICS + filter + """
                 AND (LOCATE(LOWER(?),LOWER(t.title))>0 OR LOCATE(LOWER(?),LOWER(t.content))>0)
                 ORDER BY last_activity DESC,COALESCE(last_reply.id,0) DESC,t.id DESC LIMIT ? OFFSET ?
                """).params(user, course);
        if (mine) request = request.param(user);
        var rows = request.params(query.strip(), query.strip(), SIZE+1, (long)(page-1)*SIZE).query(Topic.class).list();
        return new Board(rows.subList(0, Math.min(SIZE,rows.size())),page,rows.size()>SIZE);
    }

    ThreadView thread(long course, long topicId, int page) {
        long user = current.requireId();
        access.memberRole(user, course, false);
        Topic topic = topic(user,course,topicId);
        int pages = Math.max(1,Math.toIntExact(Math.ceilDiv(topic.replyCount(),SIZE)));
        if (page < 0) throw ApiException.invalid("无效页码");
        int active = page == 0 ? pages : Math.min(pages,page);
        List<Reply> replies = db.sql(REPLIES + " ORDER BY r.id LIMIT ? OFFSET ?")
                .params(user,topicId,SIZE,(long)(active-1)*SIZE).query(Reply.class).list();
        return new ThreadView(topic,replies,active,pages);
    }

    private String text(String value, String name, int limit) {
        String clean = value == null ? "" : value.strip();
        if (clean.isEmpty() || clean.length()>limit || clean.indexOf(0)>=0) {
            throw ApiException.invalid(name + "不能为空，最多 " + limit + " 字");
        }
        return clean;
    }

    private long writer(String csrf) {
        long user = current.requireId();
        current.requireCsrf(csrf);
        return user;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Topic create(long course, Post post, String csrf) {
        long user = writer(csrf);
        access.memberRole(user,course,true);
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO discussion_topics(course_id,author_id,title,content,created_at) VALUES(?,?,?,?,?)")
                .params(course,user,text(post.title(),"标题",100),text(post.content(),"讨论内容",4000),Instant.now())
                .update(key,"id");
        long id = Objects.requireNonNull(key.getKey()).longValue();
        audit.record(user,Action.CREATE,Target.DISCUSSION,id,true);
        return topic(user,course,id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Reply respond(long course, long topicId, Message message, String csrf) {
        long user = writer(csrf);
        access.memberRole(user,course,true);
        topic(user,course,topicId);
        var key = new GeneratedKeyHolder();
        db.sql("INSERT INTO discussion_replies(topic_id,author_id,content,created_at) VALUES(?,?,?,?)")
                .params(topicId,user,text(message.content(),"回复",4000),Instant.now()).update(key,"id");
        long id = Objects.requireNonNull(key.getKey()).longValue();
        audit.record(user,Action.CREATE,Target.REPLY,id,true);
        return reply(user,topicId,id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void withdraw(long course, long topicId, Long replyId, String csrf) {
        long user = writer(csrf);
        String role = access.memberRole(user,course,true);
        Topic topic = topic(user,course,topicId);
        boolean mine = replyId == null ? topic.mine() : reply(user,topicId,replyId).mine();
        if (!mine && !"TEACHER".equals(role)) throw ApiException.forbidden("只能撤回自己发布的内容");
        if (replyId == null) {
            db.sql("UPDATE discussion_topics SET visible=FALSE WHERE id=?").param(topicId).update();
            audit.record(user,Action.OFFLINE,Target.DISCUSSION,topicId,true);
        } else {
            db.sql("UPDATE discussion_replies SET visible=FALSE WHERE id=?").param(replyId).update();
            audit.record(user,Action.OFFLINE,Target.REPLY,replyId,true);
        }
    }
}
