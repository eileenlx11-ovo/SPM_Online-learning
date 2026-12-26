package cn.spm.learning.assignments;

import cn.spm.learning.common.ApiException;
import cn.spm.learning.accounts.CurrentUser;
import org.springframework.stereotype.Component;

/** 从 CurrentUser 取得当前操作人，并统一核对账号状态、角色和课程成员关系。 */
@Component
class AssignmentAccess {
    record Actor(long id, String loginName, String displayName, String role) {}

    private final CurrentUser currentUser;
    private final AssignmentRepository repo;

    AssignmentAccess(CurrentUser currentUser, AssignmentRepository repo) {
        this.currentUser = currentUser;
        this.repo = repo;
    }

    /** 未登录、会话失效或账号未启用一律返回 401。 */
    Actor requireActor() {
        long id;
        try {
            id = currentUser.requireId();
        } catch (RuntimeException ex) {
            throw ApiException.unauthorized("请先登录");
        }
        if (id <= 0) {
            throw ApiException.unauthorized("请先登录");
        }
        AssignmentRepository.UserRow user = repo.findUser(id)
                .orElseThrow(() -> ApiException.unauthorized("登录状态已失效，请重新登录"));
        if (!"ACTIVE".equals(user.status())) {
            throw ApiException.unauthorized("账号不可用，请联系管理员");
        }
        return new Actor(user.id(), user.loginName(), user.displayName(), user.role());
    }

    /** 写操作（发布、编辑、上传、提交、评分）：先验登录身份，再核对会话 CSRF 令牌。 */
    Actor requireWriteActor(String csrfToken) {
        Actor actor = requireActor();
        currentUser.requireCsrf(csrfToken);
        return actor;
    }

    AssignmentRepository.CourseRow requireCourse(long courseId) {
        return repo.findCourse(courseId).orElseThrow(() -> ApiException.notFound("课程不存在"));
    }

    /** 教师端操作：必须是该课程的授课教师。 */
    AssignmentRepository.CourseRow requireTeacherOfCourse(long courseId, Actor actor) {
        AssignmentRepository.CourseRow course = requireCourse(courseId);
        if (!"TEACHER".equals(actor.role())) {
            throw ApiException.forbidden("只有教师可以执行该操作");
        }
        if (!repo.isCourseMember(courseId, actor.id())) {
            throw ApiException.forbidden("您不是该课程的教师");
        }
        return course;
    }

    /** 学生端操作：必须已选修该课程。 */
    AssignmentRepository.CourseRow requireStudentInCourse(long courseId, Actor actor) {
        AssignmentRepository.CourseRow course = requireCourse(courseId);
        if (!"STUDENT".equals(actor.role())) {
            throw ApiException.forbidden("只有学生可以执行该操作");
        }
        if (!repo.isCourseMember(courseId, actor.id())) {
            throw ApiException.forbidden("您未选修该课程");
        }
        return course;
    }

    /** 查看类操作：必须是该课程成员（授课教师或选课学生）。 */
    AssignmentRepository.CourseRow requireCourseMember(long courseId, Actor actor) {
        AssignmentRepository.CourseRow course = requireCourse(courseId);
        if (!repo.isCourseMember(courseId, actor.id())) {
            throw ApiException.forbidden("您不是该课程成员，无法查看该内容");
        }
        return course;
    }
}
