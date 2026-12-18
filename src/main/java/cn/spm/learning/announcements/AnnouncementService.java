package cn.spm.learning.announcements;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.platform.AuditLog;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

import static cn.spm.learning.announcements.AnnouncementDtos.*;
import static cn.spm.learning.announcements.AnnouncementEventHub.CREATED;
import static cn.spm.learning.announcements.AnnouncementEventHub.DELETED;
import static cn.spm.learning.announcements.AnnouncementEventHub.OFFLINE;
import static cn.spm.learning.announcements.AnnouncementEventHub.UPDATED;
import static cn.spm.learning.platform.AuditLog.Action.DELETE;
import static cn.spm.learning.platform.AuditLog.Action.PUBLISH;
import static cn.spm.learning.platform.AuditLog.Action.UPDATE;
import static cn.spm.learning.platform.AuditLog.Target.ANNOUNCEMENT;

/** 首页、教师公告管理与管理员异常公告处理的业务规则集中在这里。 */
@Service
@Transactional(readOnly = true)
class AnnouncementService {
    private static final int MAX_TITLE = 160;
    private static final int MAX_CONTENT = 10_000;

    private final AnnouncementRepository repository;
    private final CurrentUser currentUser;
    private final AuditLog audit;
    private final AnnouncementEventHub events;

    AnnouncementService(AnnouncementRepository repository, CurrentUser currentUser, AuditLog audit,
                        AnnouncementEventHub events) {
        this.repository = repository;
        this.currentUser = currentUser;
        this.audit = audit;
        this.events = events;
    }

    List<AnnouncementView> published(long courseId) {
        requireActiveCourse(courseId);
        return repository.listPublished(courseId);
    }

    AnnouncementView detail(long id) {
        positive(id);
        return repository.findPublished(id)
                .orElseThrow(() -> AnnouncementException.notFound("公告不存在、已下线或已删除"));
    }

    List<AnnouncementView> teachingList(long courseId) {
        Actor actor = reader();
        requireCourse(courseId);
        requireManage(actor, courseId);
        return repository.listByCourse(courseId);
    }

    List<AnnouncementView> adminList(Long courseId, String status) {
        currentUser.requireAdmin();
        if (courseId != null) positive(courseId);
        String normalized = status == null || status.isBlank()
                ? null : status.strip().toUpperCase(Locale.ROOT);
        if (normalized != null && !List.of("PUBLISHED", "OFFLINE").contains(normalized)) {
            throw AnnouncementException.invalid("公告状态只支持 PUBLISHED 或 OFFLINE");
        }
        return repository.listAll(courseId, normalized);
    }

    SseEmitter stream(long courseId) {
        requireActiveCourse(courseId);
        return events.subscribe(courseId);
    }

    @Transactional
    AnnouncementView create(long courseId, AnnouncementInput input, String csrf) {
        Actor actor = writer(csrf);
        AnnouncementRepository.CourseRow course = requireCourse(courseId);
        requireManage(actor, courseId);
        if (!"ACTIVE".equals(course.status())) {
            throw AnnouncementException.conflict("课程已归档，不能发布公告");
        }
        String title = requiredText(input == null ? null : input.title(), "公告标题", MAX_TITLE);
        String content = requiredText(input == null ? null : input.content(), "公告正文", MAX_CONTENT);
        long id = repository.insert(courseId, actor.id(), title, content, Instant.now());
        audit.record(actor.id(), PUBLISH, ANNOUNCEMENT, id, true);
        events.publishAfterCommit(courseId, CREATED, id);
        return repository.findViewById(id).orElseThrow();
    }

    @Transactional
    AnnouncementView update(long id, AnnouncementPatch input, String csrf) {
        Actor actor = writer(csrf);
        positive(id);
        AnnouncementRepository.LockedAnnouncement old = lock(id);
        requireManage(actor, old.courseId());
        requireEditableCourse(old.courseId());
        if (old.status().equals("OFFLINE")) {
            throw AnnouncementException.conflict("公告已下线，不能再修改");
        }
        if (input == null || (input.title() == null && input.content() == null)) {
            throw AnnouncementException.invalid("请提供要修改的标题或正文");
        }
        String title = input.title() == null ? old.title()
                : requiredText(input.title(), "公告标题", MAX_TITLE);
        String content = input.content() == null ? old.content()
                : requiredText(input.content(), "公告正文", MAX_CONTENT);
        if (!repository.updatePublished(id, title, content)) {
            throw AnnouncementException.conflict("公告状态已变化，请刷新后重试");
        }
        audit.record(actor.id(), UPDATE, ANNOUNCEMENT, id, true);
        events.publishAfterCommit(old.courseId(), UPDATED, id);
        return repository.findViewById(id).orElseThrow();
    }

    @Transactional
    DeleteResult delete(long id, String csrf) {
        Actor actor = writer(csrf);
        positive(id);
        AnnouncementRepository.LockedAnnouncement old = lock(id);
        requireManage(actor, old.courseId());
        requireEditableCourse(old.courseId());
        if (old.status().equals("OFFLINE")) {
            throw AnnouncementException.conflict("已下线公告应保留处理记录，不能删除");
        }
        if (!repository.deletePublished(id)) {
            throw AnnouncementException.conflict("公告状态已变化，请刷新后重试");
        }
        audit.record(actor.id(), DELETE, ANNOUNCEMENT, id, true);
        events.publishAfterCommit(old.courseId(), DELETED, id);
        return new DeleteResult(id, old.courseId());
    }

    @Transactional
    AnnouncementView offline(long id, String csrf) {
        long actorId = currentUser.requireAdmin();
        currentUser.requireCsrf(csrf);
        positive(id);
        AnnouncementRepository.LockedAnnouncement old = lock(id);
        if (old.status().equals("OFFLINE")) {
            throw AnnouncementException.conflict("公告已经下线");
        }
        if (!repository.offline(id)) {
            throw AnnouncementException.conflict("公告状态已变化，请刷新后重试");
        }
        audit.record(actorId, AuditLog.Action.OFFLINE, ANNOUNCEMENT, id, true);
        events.publishAfterCommit(old.courseId(), OFFLINE, id);
        return repository.findViewById(id).orElseThrow();
    }

    private Actor reader() {
        long id = currentUser.requireId();
        String role = repository.roleOf(id)
                .orElseThrow(() -> AnnouncementException.forbidden("当前账号不可用"));
        if (!"TEACHER".equals(role) && !"ADMIN".equals(role)) {
            throw AnnouncementException.forbidden("只有教师或管理员可以维护公告");
        }
        return new Actor(id, role);
    }

    private Actor writer(String csrf) {
        long id = currentUser.requireId();
        currentUser.requireCsrf(csrf);
        String role = repository.roleOf(id)
                .orElseThrow(() -> AnnouncementException.forbidden("当前账号不可用"));
        if (!"TEACHER".equals(role) && !"ADMIN".equals(role)) {
            throw AnnouncementException.forbidden("只有教师或管理员可以维护公告");
        }
        return new Actor(id, role);
    }

    private AnnouncementRepository.CourseRow requireCourse(long courseId) {
        positive(courseId);
        return repository.findCourse(courseId)
                .orElseThrow(() -> AnnouncementException.notFound("课程不存在"));
    }

    private void requireActiveCourse(long courseId) {
        AnnouncementRepository.CourseRow course = requireCourse(courseId);
        if (!"ACTIVE".equals(course.status())) {
            throw AnnouncementException.notFound("课程不存在或已归档");
        }
    }

    private void requireEditableCourse(long courseId) {
        AnnouncementRepository.CourseRow course = requireCourse(courseId);
        if (!"ACTIVE".equals(course.status())) {
            throw AnnouncementException.conflict("课程已归档，不能维护公告");
        }
    }

    private void requireManage(Actor actor, long courseId) {
        if ("ADMIN".equals(actor.role())) return;
        if (!"TEACHER".equals(actor.role()) || !repository.teaches(courseId, actor.id())) {
            throw AnnouncementException.forbidden("只有本课程教师或管理员可以维护公告");
        }
    }

    private AnnouncementRepository.LockedAnnouncement lock(long id) {
        return repository.lock(id)
                .orElseThrow(() -> AnnouncementException.notFound("公告不存在或已删除"));
    }

    private static String requiredText(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) throw AnnouncementException.invalid(label + "不能为空");
        String text = value.strip();
        if (text.length() > maxLength) {
            throw AnnouncementException.invalid(label + "不能超过 " + maxLength + " 个字符");
        }
        return text;
    }

    private static long positive(long id) {
        if (id < 1) throw AnnouncementException.invalid("编号必须为正整数");
        return id;
    }

    private record Actor(long id, String role) {
    }
}
