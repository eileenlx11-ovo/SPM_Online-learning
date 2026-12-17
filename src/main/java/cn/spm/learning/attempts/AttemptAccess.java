package cn.spm.learning.attempts;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class AttemptAccess {
    private final ObjectProvider<CurrentUser> identities;
    private final JdbcClient db;

    AttemptAccess(ObjectProvider<CurrentUser> identities, JdbcClient db) {
        this.identities = identities;
        this.db = db;
    }

    record Actor(long id, String role, String status) {}

    Actor actor() {
        CurrentUser identity = identities.getIfAvailable();
        if (identity == null) throw AttemptException.unauthenticated();
        long id = identity.requireId();
        Actor actor = db.sql("SELECT id, role, status FROM users WHERE id = ?").param(id)
                .query(Actor.class).optional().orElseThrow(AttemptException::unauthenticated);
        if (!"ACTIVE".equals(actor.status())) throw AttemptException.unauthenticated();
        return actor;
    }

    long student() {
        Actor actor = actor();
        if (!"STUDENT".equals(actor.role())) throw AttemptException.forbidden("此操作仅限学生本人");
        return actor.id();
    }

    long teacher(long courseId) {
        Actor actor = actor();
        if (!"TEACHER".equals(actor.role())) throw AttemptException.forbidden("此操作仅限任课教师");
        member(courseId, actor.id());
        return actor.id();
    }

    void member(long courseId, long userId) {
        if (courseId <= 0 || db.sql("SELECT COUNT(*) FROM course_members WHERE course_id = ? AND user_id = ?")
                .params(courseId, userId).query(Long.class).single() == 0) throw AttemptException.missing();
    }
}
