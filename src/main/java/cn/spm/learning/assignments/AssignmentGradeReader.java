package cn.spm.learning.assignments;

import java.util.List;
import java.util.Optional;

/**
 * 向 H（成绩与学情）提供的作业成绩读取接口。
 * H 在服务端注入本接口即可按课程取回全部作业提交与评分，不需要访问 assignments 模块的页面或表结构。
 */
public interface AssignmentGradeReader {

    /** 某门课程下全部已提交的作业记录（含未批改的记录，未批改时 score 为 null）。 */
    List<AssignmentGradeRecord> listByCourse(long courseId);

    /** 按提交编号读取单条评分结果。 */
    Optional<AssignmentGradeRecord> findBySubmissionId(long submissionId);
}
