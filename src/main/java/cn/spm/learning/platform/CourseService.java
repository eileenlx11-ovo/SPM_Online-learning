package cn.spm.learning.platform;

import cn.spm.learning.accounts.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;

import static cn.spm.learning.platform.AuditLog.*;
import static cn.spm.learning.platform.Courses.*;
import static cn.spm.learning.platform.PlatformException.*;

@Service
@Transactional(readOnly = true)
class CourseService {
    private final CourseRepository courses;
    private final CurrentUser user;
    private final AuditLog audit;

    CourseService(CourseRepository courses, CurrentUser user, AuditLog audit) {
        this.courses = courses;
        this.user = user;
        this.audit = audit;
    }

    List<Summary> activeCourses() {
        return courses.list(Status.ACTIVE);
    }

    List<Summary> mine() {
        return courses.mine(user.requireId());
    }

    List<Summary> adminList(Status status) {
        user.requireAdmin();
        return courses.list(status);
    }

    Detail detail(long id) {
        return detail(courses.find(positive(id), true), true);
    }

    Roster roster(long id) {
        user.requireAdmin();
        return new Roster(detail(courses.find(positive(id), false), false), courses.members(id, "STUDENT"));
    }

    List<Chapter> chapters(long id) {
        courses.find(positive(id), true);
        return courses.chapters(id);
    }

    @Transactional
    Detail create(Input input, String token) {
        long actor = admin(token);
        if (input.status() == Status.ARCHIVED) throw invalid("新课程必须处于开课状态");
        long id = courses.insert(required(input.title()), required(input.description()));
        setMembers(id, input);
        if (input.chapters() != null) {
            for (String title : input.chapters()) courses.append(id, title.strip());
        }
        audit.record(actor, Action.CREATE, Target.COURSE, id, true);
        return detail(id);
    }

    @Transactional
    Detail update(long id, Input input, String token) {
        long actor = admin(token);
        Summary course = open(id);
        if (input.chapters() != null) throw invalid("请通过章节入口追加章节");
        if (input.title() == null && input.description() == null && input.team() == null &&
                input.studentIds() == null && input.status() == null) throw invalid("请提供要修改的资料");
        boolean archive = input.status() == Status.ARCHIVED;
        var updated = new Summary(id, input.title() == null ? course.title() : required(input.title()),
                input.description() == null ? course.description() : required(input.description()),
                archive ? Status.ARCHIVED : Status.ACTIVE);
        courses.update(updated);
        setMembers(id, input);
        audit.record(actor, archive ? Action.ARCHIVE : Action.UPDATE, Target.COURSE, id, true);
        return detail(updated, false);
    }

    @Transactional
    Chapter append(long id, NewChapter input, String token) {
        long actor = admin(token);
        open(id);
        Chapter chapter = courses.append(id, input.title().strip());
        audit.record(actor, Action.CREATE, Target.CHAPTER, chapter.id(), true);
        return chapter;
    }

    private Summary open(long id) {
        Summary course = courses.lock(positive(id));
        if (course.status() == Status.ARCHIVED) throw conflict("课程已归档，不能再修改");
        return course;
    }

    private long admin(String token) {
        long id = user.requireAdmin();
        user.requireCsrf(token);
        return id;
    }

    private Detail detail(Summary row, boolean activeOnly) {
        return new Detail(row.id(), row.title(), row.description(), row.status(), courses.team(row.id(), activeOnly));
    }

    private void setMembers(long id, Input input) {
        if (input.team() != null) {
            var team = new LinkedHashMap<Long, String>();
            for (Teacher teacher : input.team()) {
                if (team.put(teacher.userId(), teacher.responsibility().strip()) != null) throw invalid("教师重复");
            }
            courses.replaceMembers(id, "TEACHER", team);
        }
        if (input.studentIds() != null) {
            var students = new LinkedHashMap<Long, String>();
            for (long student : input.studentIds()) {
                if (students.containsKey(student)) throw invalid("学生重复");
                students.put(student, null);
            }
            courses.replaceMembers(id, "STUDENT", students);
        }
    }

    private static long positive(long id) {
        if (id < 1) throw invalid("课程编号必须为正整数");
        return id;
    }

    private static String required(String text) {
        if (text == null || text.isBlank()) throw invalid("请填写课程名称和简介");
        return text.strip();
    }
}
