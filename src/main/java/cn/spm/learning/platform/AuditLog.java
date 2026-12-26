package cn.spm.learning.platform;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** 仅供服务端使用。事件字段限定为编号、枚举和结果，时间由数据库生成。 */
@Service
public class AuditLog {
    public enum Action {
        LOGIN, REGISTER, APPROVE, REJECT, SET_STATUS, RESET_PASSWORD, CHANGE_PASSWORD,
        CREATE, PUBLISH, UPDATE, DELETE, OFFLINE, ARCHIVE
    }

    public enum Target { USER, COURSE, CHAPTER, ANNOUNCEMENT, MATERIAL, ASSIGNMENT, QUIZ, QUESTION, GRADE, ASSIGNMENT_GRADE, DISCUSSION, REPLY }

    private final JdbcClient db;

    public AuditLog(JdbcClient db) {
        this.db = db;
    }

    public void record(Long actorId, Action action, Target target, Long targetId, boolean success) {
        db.sql("INSERT INTO audit_logs(actor_id,action,target_type,target_id,success) VALUES (?,?,?,?,?)")
                .params(actorId, action.name(), target.name(), targetId, success).update();
    }
}
