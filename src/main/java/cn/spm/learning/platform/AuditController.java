package cn.spm.learning.platform;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static cn.spm.learning.platform.AuditLog.*;

@RestController
class AuditController {
    private final AuditQueries queries;

    AuditController(AuditQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/api/v1/admin/audit-logs")
    ApiResponse<Page> list(@RequestParam(required = false) Action action,
                           @RequestParam(required = false) Target targetType,
                           @RequestParam(required = false) Long targetId,
                           @RequestParam(required = false) Long actorId,
                           @RequestParam(required = false) Boolean success,
                           @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(queries.list(action, targetType, targetId, actorId, success, page, size));
    }

    record Entry(long id, Long actorId, String actorName, String action, String targetType,
                 Long targetId, boolean success, Instant createdAt) {}
    record Page(List<Entry> items, long total, int page, int size) {}

    @Repository
    static class AuditQueries {
        private final JdbcClient db;
        private final CurrentUser user;

        AuditQueries(JdbcClient db, CurrentUser user) {
            this.db = db;
            this.user = user;
        }

        @Transactional(readOnly = true)
        Page list(Action action, Target target, Long targetId, Long actorId, Boolean success, int page, int size) {
            user.requireAdmin();
            if (page < 1 || size < 1 || size > 100 || (targetId != null && targetId <= 0)
                    || (actorId != null && actorId <= 0)) throw PlatformException.invalid("请检查编号、页码和每页条数");
            var args = new ArrayList<Object>();
            String where = " WHERE 1=1";
            if (action != null) { where += " AND l.action=?"; args.add(action.name()); }
            if (target != null) { where += " AND l.target_type=?"; args.add(target.name()); }
            if (targetId != null) { where += " AND l.target_id=?"; args.add(targetId); }
            if (actorId != null) { where += " AND l.actor_id=?"; args.add(actorId); }
            if (success != null) { where += " AND l.success=?"; args.add(success); }
            long total = db.sql("SELECT COUNT(*) FROM audit_logs l" + where).params(args).query(Long.class).single();
            args.add(size);
            args.add(((long) page - 1) * size);
            var items = db.sql("""
                    SELECT l.id,l.actor_id,u.display_name,l.action,l.target_type,l.target_id,l.success,l.created_at
                    FROM audit_logs l LEFT JOIN users u ON u.id=l.actor_id
                    """ + where + " ORDER BY l.id DESC LIMIT ? OFFSET ?")
                    .params(args).query((rs,n) -> new Entry(rs.getLong(1), rs.getObject(2, Long.class),
                            rs.getString(3), rs.getString(4), rs.getString(5), rs.getObject(6, Long.class),
                            rs.getBoolean(7), rs.getTimestamp(8).toInstant())).list();
            return new Page(items, total, page, size);
        }
    }
}
