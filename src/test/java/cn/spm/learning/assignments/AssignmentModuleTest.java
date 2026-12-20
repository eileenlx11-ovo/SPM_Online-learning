package cn.spm.learning.assignments;

import cn.spm.learning.TestAccounts;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * E · 作业与批改 模块的接口级测试，覆盖第一周 WBS 的 8 个验收项：
 * 1.2.2.1 查看作业、1.2.2.2 文件提交、1.2.2.3 提交记录、1.2.2.4 查看教师评语、
 * 1.3.3.1 发布作业、1.3.3.2 设置截止时间、1.3.3.3 批量下载提交文件、1.3.3.4 作业评分与评语。
 * 使用 B 的正式登录：每个用例前由管理员重置样例账号密码并登录，写请求携带 X-CSRF-Token；
 * 未登录的请求不带会话，按访客处理。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:assignments_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE",
        "spm.storage-root=target/test-uploads"
})
@ActiveProfiles("local")
@AutoConfigureMockMvc
class AssignmentModuleTest {
    private static final String TEACHER = "2";
    private static final String TEACHER_OUTSIDER = "103";
    private static final String STUDENT_A = "101";
    private static final String STUDENT_B = "102";
    private static final String STUDENT_OUTSIDER = "104";
    private static final String STUDENT_DISABLED = "105";
    private static final String GUEST = "0";
    private static final long COURSE = 1001L;

    @Autowired MockMvc mock;
    @Autowired JdbcTemplate jdbc;
    @Autowired AssignmentGradeReader gradeReader;
    @Value("${spm.storage-root}") Path storageRoot;

    /** 用例内可用的登录会话，键为账号编号：2 教师、101 学生甲、102 学生乙，其余在用例中按需创建。 */
    private final Map<String, TestAccounts> accounts = new HashMap<>();

    @BeforeEach
    void signInAccounts() throws Exception {
        accounts.clear();
        TestAccounts admin = TestAccounts.admin(mock);
        accounts.put(TEACHER, admin.resetAndLogin(mock, 2L, "demo-teacher"));
        accounts.put(STUDENT_A, admin.resetAndLogin(mock, 101L, "demo-a"));
        accounts.put(STUDENT_B, admin.resetAndLogin(mock, 102L, "demo-b"));
        accounts.put(TEACHER_OUTSIDER, loginAccount(103L, "demo-teacher-3", "外聘教师", "TEACHER", "ACTIVE"));
        accounts.put(STUDENT_OUTSIDER, loginAccount(104L, "demo-student-4", "未选课学生", "STUDENT", "ACTIVE"));
    }

    @Test
    void gradeRequiresTheFileOpenedByTheTeacher() throws Exception {
        long id = createOk("重交", "附件", future(), "100", null, "PUBLISHED");
        var old = submitRaw(STUDENT_A, id, "first.txt", new byte[]{65});
        long submission = readLong(old, "$.data.id");
        var next = submitRaw(STUDENT_A, id, "second.txt", new byte[]{66});
        assertThat(readLong(next, "$.data.id")).isEqualTo(submission);
        long oldFile = readLong(old, "$.data.fileId");
        expectGradeRejected(submission, json(Map.of("score", 85, "fileId", oldFile)), 409);
        expectGradeRejected(submission, "{\"score\":85}", 400);
        assertThat(jdbc.queryForObject("SELECT score FROM submissions WHERE id = ?", Integer.class, submission)).isNull();
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submission))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("score", 81.01, "fileId", readLong(next, "$.data.fileId")))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.score").value(81.01));
    }

    @Test
    void attachmentIsBoundToUploadCourse() throws Exception {
        long file = uploadAttachment(TEACHER, 1002, "brief.txt", new byte[]{65});
        expectBadRequest(createRequestBody("跨课附件", "作业", future(), "100", file, "PUBLISHED"));
    }

    @Test
    void deadlineMustFitMysqlTimestamp() throws Exception {
        for (String timestamp : List.of("2040-01-01T00:00:00Z", "1970-01-01T00:00:00Z")) {
            expectBadRequest(createRequestBody("时间", "作业", Instant.parse(timestamp), "100", null, "DRAFT"));
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void formerStudentCannotReadSubmissionOrNewFeedback() throws Exception {
        long id = createOk("退课", "附件", future(), "100", null, "PUBLISHED");
        long submission = readLong(submitRaw(STUDENT_A, id, "mine.txt", new byte[]{65}), "$.data.id");
        jdbc.update("DELETE FROM course_members WHERE course_id = ? AND user_id = 101", COURSE);
        jdbc.update("UPDATE submissions SET score = 80, feedback = '退课后' WHERE id = ?", submission);
        assertThat(findById(listJson(STUDENT_A, "/api/v1/me/submissions"), submission)).isNull();
        mock.perform(as(STUDENT_A, get("/api/v1/me/submissions?courseId=1001"))).andExpect(status().isForbidden());
        for (String suffix : List.of("", "/file", "/grade")) {
            mock.perform(as(STUDENT_A, get("/api/v1/submissions/" + submission + suffix))).andExpect(status().isForbidden());
        }
    }

    // ---------- 1.2.2.1 查看作业 ----------

    @Test
    void viewAssignment_showsRequirementAttachmentAndDeadline_andHidesDraft() throws Exception {
        ensureUser(103L, "demo-teacher-3", "外聘教师", "TEACHER", "ACTIVE");
        ensureUser(104L, "demo-student-4", "未选课学生", "STUDENT", "ACTIVE");
        byte[] pdf = "%PDF-1.4 作业任务书".getBytes(StandardCharsets.UTF_8);
        long attachmentFileId = uploadAttachment(TEACHER, COURSE, "作业任务书.pdf", pdf);
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long publishedId = createOk("查看作业-已发布", "请阅读任务书并绘制工作分解结构图。", dueAt, "100", attachmentFileId, "PUBLISHED");
        long draftId = createOk("查看作业-草稿", "尚未发布的草稿内容", dueAt, "100", null, "DRAFT");

        // 学生列表：能看到已发布作业的要求、附件和截止时间，看不到草稿
        List<Map<String, Object>> studentList = listJson(STUDENT_A, "/api/v1/courses/{courseId}/assignments", COURSE);
        Map<String, Object> published = findById(studentList, publishedId);
        assertThat(published).isNotNull();
        assertThat(published.get("title")).isEqualTo("查看作业-已发布");
        assertThat(published.get("description")).isEqualTo("请阅读任务书并绘制工作分解结构图。");
        assertThat(published.get("dueAt")).isEqualTo(dueAt.toString());
        assertThat(((Number) published.get("maxScore")).doubleValue()).isEqualTo(100.0);
        assertThat(((Number) published.get("maxScore")).doubleValue()).isEqualTo(100.0);
        assertThat(published.get("status")).isEqualTo("PUBLISHED");
        @SuppressWarnings("unchecked")
        Map<String, Object> attachment = (Map<String, Object>) published.get("attachment");
        assertThat(attachment.get("originalName")).isEqualTo("作业任务书.pdf");
        assertThat(((Number) attachment.get("fileId")).longValue()).isEqualTo(attachmentFileId);
        assertThat(findById(studentList, draftId)).isNull();
        assertThat(studentList).noneMatch(row -> "查看作业-草稿".equals(row.get("title")));
        assertThat(studentList).noneMatch(row -> row.containsKey("passwordHash") || row.containsKey("correctAnswer"));

        // 学生查看已发布作业详情与下载附件
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}", publishedId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(publishedId))
                .andExpect(jsonPath("$.data.description").value("请阅读任务书并绘制工作分解结构图。"))
                .andExpect(jsonPath("$.data.mySubmission").doesNotExist());
        MvcResult download = mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}/attachment", publishedId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("filename*=")))
                .andReturn();
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(pdf);
        assertThat(download.getResponse().getContentType()).isEqualTo("application/pdf");

        // 草稿对学生的列表、详情、附件、提交全部不可见
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}", draftId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}/attachment", draftId)))
                .andExpect(status().isNotFound());
        MvcResult draftSubmit = submitRaw(STUDENT_A, draftId, "作业.pdf", "内容".getBytes(StandardCharsets.UTF_8));
        assertThat(draftSubmit.getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE assignment_id = ?", Integer.class, draftId)).isZero();

        // 教师可以看到草稿与全部作业，并看到提交统计
        List<Map<String, Object>> teacherList = listJson(TEACHER, "/api/v1/courses/{courseId}/assignments", COURSE);
        Map<String, Object> draftRow = findById(teacherList, draftId);
        assertThat(draftRow).isNotNull();
        assertThat(draftRow.get("status")).isEqualTo("DRAFT");
        assertThat(draftRow.get("submissionCount")).isNotNull();
        assertThat(findById(teacherList, publishedId)).isNotNull();
    }

    // ---------- 1.3.3.1 发布作业 ----------

    @Test
    void publishAssignment_validatesRequiredFields_andDraftBecomesVisibleAfterPublish() throws Exception {
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long before = countAssignments();

        // 缺少必填内容不能发布，也不留下任何记录
        expectBadRequest(createRequestBody(null, "有要求", dueAt, "100", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("   ", "有要求", dueAt, "100", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("缺少要求", null, dueAt, "100", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("缺少要求", "  ", dueAt, "100", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("缺少截止时间", "有要求", null, "100", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("缺少满分", "有要求", dueAt, null, null, "PUBLISHED"));
        expectBadRequest(createRequestBody("满分为零", "有要求", dueAt, "0", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("满分为负", "有要求", dueAt, "-5", null, "PUBLISHED"));
        expectBadRequest(createRequestBody("满分三位小数", "有要求", dueAt, "100.123", null, "PUBLISHED"));
        Map<String, Object> badStatus = createRequestBody("状态非法", "有要求", dueAt, "100", null, "ARCHIVED");
        mock.perform(as(TEACHER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(json(badStatus)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        // 不存在的附件、以及冒用其他教师上传的附件都不能发布
        expectBadRequest(createRequestBody("附件不存在", "有要求", dueAt, "100", 999999L, "PUBLISHED"));
        long otherTeacherFileId = uploadAttachmentFromOtherTeacher();
        expectBadRequest(createRequestBody("冒用附件", "有要求", dueAt, "100", otherTeacherFileId, "PUBLISHED"));
        assertThat(countAssignments()).isEqualTo(before);

        // 角色与登录校验
        mock.perform(as(STUDENT_A, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(createRequestBody("学生发布", "要求", dueAt, "100", null, "PUBLISHED"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mock.perform(as(TEACHER_OUTSIDER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(createRequestBody("外聘教师发布", "要求", dueAt, "100", null, "PUBLISHED"))))
                .andExpect(status().isForbidden());
        mock.perform(as(GUEST, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(createRequestBody("访客发布", "要求", dueAt, "100", null, "PUBLISHED"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // 合法草稿：学生不可见；教师发布后学生可见并可提交
        long draftId = createOk("发布作业-草稿", "草稿阶段的要求", dueAt, "100", null, "DRAFT");
        assertThat(findById(listJson(STUDENT_A, "/api/v1/courses/{courseId}/assignments", COURSE), draftId)).isNull();
        mock.perform(as(TEACHER, post("/api/v1/assignments/{id}/publish", draftId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        assertThat(findById(listJson(STUDENT_A, "/api/v1/courses/{courseId}/assignments", COURSE), draftId)).isNotNull();
        // 重复发布保持幂等
        mock.perform(as(TEACHER, post("/api/v1/assignments/{id}/publish", draftId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        MvcResult submitted = submitRaw(STUDENT_A, draftId, "作业.pdf", "提交内容".getBytes(StandardCharsets.UTF_8));
        assertThat(submitted.getResponse().getStatus()).isEqualTo(200);

        // 省略 status 时默认直接发布
        Map<String, Object> body = createRequestBody("发布作业-默认发布", "默认直接发布的要求", dueAt, "100", null, null);
        MvcResult created = mock.perform(as(TEACHER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"))
                .andReturn();
        assertThat(readLong(created, "$.data.id")).isPositive();
    }

    // ---------- 1.2.2.2 文件提交 ----------

    @Test
    void teacherAttachmentAndStudentSubmissionUseBackupRoot() throws Exception {
        byte[] task = "教师任务书".getBytes(StandardCharsets.UTF_8);
        byte[] answer = "学生作业".getBytes(StandardCharsets.UTF_8);
        long attachmentId = uploadAttachment(TEACHER, COURSE, "task.txt", task);
        long assignmentId = createOk("备份目录核对", "提交文件", future(), "100", attachmentId, "PUBLISHED");
        MvcResult submitted = submitRaw(STUDENT_A, assignmentId, "answer.txt", answer);
        assertThat(submitted.getResponse().getStatus()).isEqualTo(200);

        assertBackedUpFile(attachmentId, task);
        assertBackedUpFile(readLong(submitted, "$.data.fileId"), answer);
    }

    private void assertBackedUpFile(long fileId, byte[] expected) {
        String key = jdbc.queryForObject("SELECT storage_key FROM stored_files WHERE id = ?", String.class, fileId);
        Path file = storageRoot.resolve(key).normalize();
        assertThat(file).as("上传文件应存入 spm.storage-root").isRegularFile().startsWith(storageRoot).hasBinaryContent(expected);
    }

    @Test
    void submitFile_validFileIsStoredAndDownloadable_emptyFileRejectedWithoutRecord() throws Exception {
        long assignmentId = createOk("文件提交-正常与空文件", "提交一份 PDF 作业。", future(), "100", null, "PUBLISHED");
        byte[] first = "%PDF-1.4 学生甲的作业".getBytes(StandardCharsets.UTF_8);
        long storedBefore = countStoredFiles();

        // 有效文件提交成功，学生本人和教师都能下载到一致的原件
        MvcResult result = submitRaw(STUDENT_A, assignmentId, "作业.pdf", first);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        long submissionId = readLong(result, "$.data.id");
        long fileId = readLong(result, "$.data.fileId");
        assertThat(readString(result, "$.data.originalName")).isEqualTo("作业.pdf");
        assertThat(readLong(result, "$.data.sizeBytes")).isEqualTo(first.length);
        assertThat(readString(result, "$.data.status")).isEqualTo("SUBMITTED");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("passwordHash");
        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}", submissionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.assignmentId").value(assignmentId))
                .andExpect(jsonPath("$.data.originalName").value("作业.pdf"));
        byte[] ownDownload = mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}/file", submissionId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("filename*=")))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(ownDownload).isEqualTo(first);
        byte[] teacherDownload = mock.perform(as(TEACHER, get("/api/v1/submissions/{id}/file", submissionId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(teacherDownload).isEqualTo(first);

        // 空文件被拒，不新增文件元数据，也不改动已有提交记录
        long storedAfterFirst = countStoredFiles();
        MvcResult empty = submitRaw(STUDENT_A, assignmentId, "空文件.pdf", new byte[0]);
        assertThat(empty.getResponse().getStatus()).isEqualTo(400);
        assertThat(empty.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("INVALID_ARGUMENT");
        assertThat(countStoredFiles()).isEqualTo(storedAfterFirst);
        assertThat(jdbc.queryForObject("SELECT file_id FROM submissions WHERE id = ?", Long.class, submissionId)).isEqualTo(fileId);

        // 未提交过的新作业收到空文件时，不产生成功记录
        long otherAssignment = createOk("文件提交-空文件无记录", "提交一份文件。", future(), "100", null, "PUBLISHED");
        MvcResult emptyNew = submitRaw(STUDENT_B, otherAssignment, "空文件.pdf", new byte[0]);
        assertThat(emptyNew.getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE assignment_id = ?", Integer.class, otherAssignment)).isZero();
        assertThat(countStoredFiles()).isEqualTo(storedAfterFirst);

        // 已上传文件按 fileId 提交（JSON 方式）也走同一套校验：只能提交本人上传的文件
        Map<String, Object> ownFile = new LinkedHashMap<>();
        ownFile.put("fileId", fileId);
        mock.perform(as(STUDENT_A, put("/api/v1/assignments/{id}/submission", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(ownFile)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(submissionId))
                .andExpect(jsonPath("$.data.fileId").value(fileId));
        mock.perform(as(STUDENT_B, put("/api/v1/assignments/{id}/submission", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(ownFile)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
        mock.perform(as(STUDENT_B, put("/api/v1/assignments/{id}/submission", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        // 他人提交记录与原件不可读取
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}", submissionId))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}/file", submissionId))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}/grade", submissionId))).andExpect(status().isNotFound());
        // 教师不能代替学生提交
        MvcResult teacherSubmit = submitRaw(TEACHER, assignmentId, "教师提交.pdf", "x".getBytes(StandardCharsets.UTF_8));
        assertThat(teacherSubmit.getResponse().getStatus()).isEqualTo(403);
        assertThat(countStoredFiles()).isEqualTo(storedBefore + 1);
    }

    // ---------- 1.3.3.2 设置截止时间 ----------

    @Test
    void deadline_isEnforcedByServer_andResubmitBeforeDeadlineOverwrites() throws Exception {
        // 已截止的作业：服务端拒收且不留记录
        long expiredId = createOk("截止时间-已截止", "已过截止时间。", Instant.now().minus(1, ChronoUnit.HOURS), "100", null, "PUBLISHED");
        MvcResult expired = submitRaw(STUDENT_A, expiredId, "作业.pdf", "迟到的作业".getBytes(StandardCharsets.UTF_8));
        assertThat(expired.getResponse().getStatus()).isEqualTo(409);
        assertThat(expired.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("CONFLICT").contains("截止");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE assignment_id = ?", Integer.class, expiredId)).isZero();

        // 截止前提交成功
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long assignmentId = createOk("截止时间-可调整", "先在截止前提交，再调整截止时间。", dueAt, "100", null, "PUBLISHED");
        byte[] v1 = "第一版作业".getBytes(StandardCharsets.UTF_8);
        byte[] v2 = "第二版作业（截止前覆盖）".getBytes(StandardCharsets.UTF_8);
        MvcResult first = submitRaw(STUDENT_A, assignmentId, "作业.pdf", v1);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        long submissionId = readLong(first, "$.data.id");
        long firstFileId = readLong(first, "$.data.fileId");
        String firstSubmittedAt = readString(first, "$.data.submittedAt");

        // 截止前重复提交覆盖原记录：仍是同一条提交，文件换成新版，旧文件被清理
        MvcResult second = submitRaw(STUDENT_A, assignmentId, "作业-修改版.pdf", v2);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        assertThat(readLong(second, "$.data.id")).isEqualTo(submissionId);
        long secondFileId = readLong(second, "$.data.fileId");
        assertThat(secondFileId).isNotEqualTo(firstFileId);
        assertThat(readString(second, "$.data.originalName")).isEqualTo("作业-修改版.pdf");
        assertThat(mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}/file", submissionId)))
                .andReturn().getResponse().getContentAsByteArray()).isEqualTo(v2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stored_files WHERE id = ?", Integer.class, firstFileId)).isZero();
        // 同一个学生在同一作业下只有一份记录
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE assignment_id = ? AND student_id = 101",
                Integer.class, assignmentId)).isEqualTo(1);
        String secondSubmittedAt = readString(second, "$.data.submittedAt");

        // 教师把截止时间调到过去：原记录保留，新的提交被服务端拒绝
        Map<String, Object> closed = new LinkedHashMap<>();
        closed.put("dueAt", Instant.now().minus(30, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString());
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(closed)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overdue").value(true));
        byte[] v3 = "第三版作业（截止后）".getBytes(StandardCharsets.UTF_8);
        MvcResult late = submitRaw(STUDENT_A, assignmentId, "作业-第三版.pdf", v3);
        assertThat(late.getResponse().getStatus()).isEqualTo(409);
        assertThat(late.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("截止");
        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}", submissionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fileId").value(secondFileId))
                .andExpect(jsonPath("$.data.originalName").value("作业-修改版.pdf"))
                .andExpect(jsonPath("$.data.submittedAt").value(secondSubmittedAt));
        assertThat(mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}/file", submissionId)))
                .andReturn().getResponse().getContentAsByteArray()).isEqualTo(v2);
        assertThat(secondSubmittedAt).isNotEqualTo(firstSubmittedAt);

        // 已有学生提交后不能修改满分；调整标题与说明不受影响
        Map<String, Object> changeScore = new LinkedHashMap<>();
        changeScore.put("maxScore", "120");
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(changeScore)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
        Map<String, Object> reopen = new LinkedHashMap<>();
        reopen.put("title", "截止时间-重新开放");
        reopen.put("dueAt", future().truncatedTo(ChronoUnit.SECONDS).toString());
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(reopen)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("截止时间-重新开放"))
                .andExpect(jsonPath("$.data.overdue").value(false));
        assertThat(submitRaw(STUDENT_A, assignmentId, "作业-第四版.pdf", v3).getResponse().getStatus()).isEqualTo(200);

        // 修改作业的权限与入参校验
        mock.perform(as(STUDENT_A, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(reopen)))
                .andExpect(status().isForbidden());
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dueAt\":\"不是时间\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    // ---------- 1.2.2.3 提交记录 / 1.2.2.4 查看教师评语 ----------

    @Test
    void submissionRecords_onlyOwnerCanRead_andTeacherFeedbackIsReturnedVerbatim() throws Exception {
        long assignmentId = createOk("提交记录与评语", "提交后等待教师批改。", future(), "100", null, "PUBLISHED");
        MvcResult aSubmit = submitRaw(STUDENT_A, assignmentId, "甲作业.pdf", "学生甲的内容".getBytes(StandardCharsets.UTF_8));
        MvcResult bSubmit = submitRaw(STUDENT_B, assignmentId, "乙作业.pdf", "学生乙的内容".getBytes(StandardCharsets.UTF_8));
        long aSubmission = readLong(aSubmit, "$.data.id");
        long bSubmission = readLong(bSubmit, "$.data.id");
        String aSubmittedAt = readString(aSubmit, "$.data.submittedAt");

        // 学生甲重新查询只能看到本人的记录，即使显式传入他人的学号参数也无效
        List<Map<String, Object>> aRecords = listJson(STUDENT_A, "/api/v1/me/submissions?studentId=102");
        assertThat(aRecords).extracting(row -> ((Number) row.get("id")).longValue())
                .contains(aSubmission).doesNotContain(bSubmission);
        Map<String, Object> aRecord = findById(aRecords, aSubmission);
        assertThat(aRecord.get("assignmentId")).isEqualTo((int) assignmentId);
        assertThat(aRecord.get("assignmentTitle")).isEqualTo("提交记录与评语");
        assertThat(aRecord.get("submittedAt")).isEqualTo(aSubmittedAt);
        assertThat(aRecord.get("originalName")).isEqualTo("甲作业.pdf");
        assertThat(aRecord.get("status")).isEqualTo("SUBMITTED");
        assertThat(aRecord.get("score")).isNull();
        assertThat(aRecord.get("feedback")).isNull();
        List<Map<String, Object>> bRecords = listJson(STUDENT_B, "/api/v1/me/submissions?courseId=1001");
        assertThat(bRecords).extracting(row -> ((Number) row.get("id")).longValue())
                .contains(bSubmission).doesNotContain(aSubmission);
        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}", bSubmission))).andExpect(status().isNotFound());

        // 教师端提交列表：includeMissing=true 时能看到已提交状态与未提交学生
        List<Map<String, Object>> rows = listJson(TEACHER, "/api/v1/assignments/{id}/submissions?includeMissing=true", assignmentId);
        Map<String, Object> aRow = rows.stream().filter(r -> ((Number) r.get("studentId")).longValue() == 101).findFirst().orElseThrow();
        assertThat(aRow.get("id")).isEqualTo((int) aSubmission);
        assertThat(aRow.get("submitted")).isEqualTo(true);
        assertThat(aRow.get("studentName")).isEqualTo("学生甲");
        assertThat(aRow.get("status")).isEqualTo("SUBMITTED");
        assertThat(aRow.get("score")).isNull();
        assertThat(rows).anyMatch(r -> ((Number) r.get("studentId")).longValue() == 102 && Boolean.TRUE.equals(r.get("submitted")));
        List<Map<String, Object>> onlySubmitted = listJson(TEACHER, "/api/v1/assignments/{id}/submissions", assignmentId);
        assertThat(onlySubmitted).hasSize(2);

        // 教师保存评分与评语后，对应学生看到原文与分数
        String feedback = "思路清楚，请补充各工作包的验收标准。";
        Map<String, Object> grade = new LinkedHashMap<>();
        grade.put("fileId", aRow.get("fileId"));
        grade.put("score", new java.math.BigDecimal("86.5"));
        grade.put("feedback", feedback);
        MvcResult graded = mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", aSubmission))
                        .contentType(MediaType.APPLICATION_JSON).content(json(grade)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.submissionId").value(aSubmission))
                .andExpect(jsonPath("$.data.score").value(86.5))
                .andExpect(jsonPath("$.data.feedback").value(feedback))
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andReturn();
        assertThat(graded.getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("passwordHash");

        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}", aSubmission)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.score").value(86.5))
                .andExpect(jsonPath("$.data.feedback").value(feedback));
        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}/grade", aSubmission)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(86.5))
                .andExpect(jsonPath("$.data.feedback").value(feedback));
        Map<String, Object> afterGrade = findById(listJson(STUDENT_A, "/api/v1/me/submissions"), aSubmission);
        assertThat(afterGrade.get("status")).isEqualTo("GRADED");
        assertThat(((Number) afterGrade.get("score")).doubleValue()).isEqualTo(86.5);
        assertThat(afterGrade.get("feedback")).isEqualTo(feedback);

        // 尚未批改的学生乙仍看不到分数与评语，也读不到甲的评语
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}", bSubmission)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").doesNotExist())
                .andExpect(jsonPath("$.data.feedback").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}", aSubmission))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/{id}/grade", aSubmission))).andExpect(status().isNotFound());
        mock.perform(as(TEACHER, get("/api/v1/submissions/{id}/grade", bSubmission)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));

        // 教师列表里的评语与分数与保存结果一致
        List<Map<String, Object>> rowsAfter = listJson(TEACHER, "/api/v1/assignments/{id}/submissions?includeMissing=true", assignmentId);
        Map<String, Object> aRowAfter = rowsAfter.stream().filter(r -> ((Number) r.get("studentId")).longValue() == 101).findFirst().orElseThrow();
        assertThat(aRowAfter.get("status")).isEqualTo("GRADED");
        assertThat(((Number) aRowAfter.get("score")).doubleValue()).isEqualTo(86.5);
        assertThat(aRowAfter.get("feedback")).isEqualTo(feedback);
    }

    // ---------- 1.3.3.4 作业评分与评语 ----------

    @Test
    void grade_validatesRangeAndPermissions_andRepeatSaveOverwrites() throws Exception {
        long assignmentId = createOk("评分与评语校验", "满分 100 分。", future(), "100", null, "PUBLISHED");
        long submissionId = readLong(submitRaw(STUDENT_A, assignmentId, "作业.pdf", "作答内容".getBytes(StandardCharsets.UTF_8)), "$.data.id");

        // 超分、负分、缺分数、三位小数、非数字全部被拒
        expectGradeRejected(submissionId, "{\"score\":100.01,\"feedback\":\"超分\"}", 400);
        expectGradeRejected(submissionId, "{\"score\":-1,\"feedback\":\"负分\"}", 400);
        expectGradeRejected(submissionId, "{\"feedback\":\"没有分数\"}", 400);
        expectGradeRejected(submissionId, "{\"score\":86.555,\"feedback\":\"三位小数\"}", 400);
        expectGradeRejected(submissionId, "{\"score\":\"不是数字\"}", 400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE id = ? AND score IS NULL AND feedback IS NULL",
                Integer.class, submissionId)).isEqualTo(1);

        // 权限与不存在
        expectGradeRejected(999999L, "{\"score\":80,\"feedback\":\"不存在\"}", 404);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("score", 80);
        body.put("feedback", "ok");
        mock.perform(as(STUDENT_A, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mock.perform(as(TEACHER_OUTSIDER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isForbidden());
        mock.perform(as(GUEST, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                .andExpect(status().isUnauthorized());

        // 正常保存后，重复保存覆盖原值而不是累加
        Map<String, Object> first = new LinkedHashMap<>();
        long fileId = jdbc.queryForObject("SELECT file_id FROM submissions WHERE id = ?", Long.class, submissionId);
        first.put("fileId", fileId);
        first.put("score", new java.math.BigDecimal("86.5"));
        first.put("feedback", "第一次评语：结构完整。");
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(first)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(86.5))
                .andExpect(jsonPath("$.data.status").value("GRADED"));
        Map<String, Object> second = new LinkedHashMap<>();
        second.put("fileId", fileId);
        second.put("score", 100);
        second.put("feedback", "第二次评语：补充验收标准后满分。");
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(second)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(100.0))
                .andExpect(jsonPath("$.data.feedback").value("第二次评语：补充验收标准后满分。"));
        Map<String, Object> dbRow = jdbc.queryForMap("SELECT score, feedback FROM submissions WHERE id = ?", submissionId);
        assertThat(((Number) dbRow.get("score")).doubleValue()).isEqualTo(100.0);
        assertThat(dbRow.get("feedback")).isEqualTo("第二次评语：补充验收标准后满分。");

        // 零分是合法成绩，状态为已批改；评语留空存为空
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("fileId", fileId, "score", 0, "feedback", "   "))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").value(0.0))
                .andExpect(jsonPath("$.data.status").value("GRADED"))
                .andExpect(jsonPath("$.data.feedback").doesNotExist());

        // 已批改后，学生在截止前重新提交：成绩清空等待重新批改
        MvcResult resubmit = submitRaw(STUDENT_A, assignmentId, "作业-更新.pdf", "更新后的作答".getBytes(StandardCharsets.UTF_8));
        assertThat(resubmit.getResponse().getStatus()).isEqualTo(200);
        assertThat(readString(resubmit, "$.data.status")).isEqualTo("SUBMITTED");
        mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}", submissionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.score").doesNotExist())
                .andExpect(jsonPath("$.data.feedback").doesNotExist());
    }

    // ---------- 1.3.3.3 批量下载提交文件 ----------

    @Test
    void batchArchive_containsBothSameNamedOriginalFilesDistinctAndReadable() throws Exception {
        long assignmentId = createOk("批量下载-同名文件", "两名学生提交同名文件。", future(), "100", null, "PUBLISHED");
        byte[] aContent = "学生甲提交的同名 PDF 内容".getBytes(StandardCharsets.UTF_8);
        byte[] bContent = "学生乙提交的同名 PDF 内容（不同版本）".getBytes(StandardCharsets.UTF_8);
        long aSubmission = readLong(submitRaw(STUDENT_A, assignmentId, "作业.pdf", aContent), "$.data.id");
        long bSubmission = readLong(submitRaw(STUDENT_B, assignmentId, "作业.pdf", bContent), "$.data.id");

        MvcResult archive = mock.perform(as(TEACHER, get("/api/v1/assignments/{id}/submissions/archive", assignmentId)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/zip")))
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("filename*=")))
                .andReturn();
        byte[] zipBytes = archive.getResponse().getContentAsByteArray();
        assertThat(zipBytes.length).isGreaterThan(4);
        assertThat(zipBytes[0]).isEqualTo((byte) 'P');
        assertThat(zipBytes[1]).isEqualTo((byte) 'K');

        Map<String, byte[]> entries = unzip(zipBytes);
        assertThat(entries).hasSize(2);
        List<String> names = new ArrayList<>(entries.keySet());
        assertThat(names).doesNotHaveDuplicates();
        String aName = names.stream().filter(n -> n.startsWith(aSubmission + "_101_")).findFirst().orElseThrow();
        String bName = names.stream().filter(n -> n.startsWith(bSubmission + "_102_")).findFirst().orElseThrow();
        assertThat(aName).endsWith("作业.pdf");
        assertThat(bName).endsWith("作业.pdf");
        assertThat(entries.get(aName)).isEqualTo(aContent);
        assertThat(entries.get(bName)).isEqualTo(bContent);

        // 学生、访客和外聘教师不能批量下载
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}/submissions/archive", assignmentId)))
                .andExpect(status().isForbidden());
        mock.perform(as(GUEST, get("/api/v1/assignments/{id}/submissions/archive", assignmentId)))
                .andExpect(status().isUnauthorized());
        mock.perform(as(TEACHER_OUTSIDER, get("/api/v1/assignments/{id}/submissions/archive", assignmentId)))
                .andExpect(status().isForbidden());

        // 尚无提交的作业不能打包
        long emptyId = createOk("批量下载-暂无提交", "还没有人提交。", future(), "100", null, "PUBLISHED");
        mock.perform(as(TEACHER, get("/api/v1/assignments/{id}/submissions/archive", emptyId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    // ---------- 样例数据：演示提交文件可以下载 ----------

    @Test
    void seededSampleSubmissions_haveDownloadablePdfContent() throws Exception {
        // R__sample.sql 只有 stored_files 元数据，演示提交文件的内容在下载时按元数据生成合法 PDF
        MvcResult a = mock.perform(as(STUDENT_A, get("/api/v1/submissions/2101/file")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Length", "2048"))
                .andReturn();
        byte[] aBytes = a.getResponse().getContentAsByteArray();
        assertThat(aBytes).hasSize(2048);
        assertThat(new String(aBytes, 0, 8, StandardCharsets.US_ASCII)).isEqualTo("%PDF-1.4");
        assertThat(new String(aBytes, StandardCharsets.ISO_8859_1)).contains("startxref").endsWith("%%EOF\n");

        // 学生乙不能下载学生甲的样例提交，但可以下载自己的
        mock.perform(as(STUDENT_B, get("/api/v1/submissions/2101/file")))
                .andExpect(status().isNotFound());
        MvcResult b = mock.perform(as(STUDENT_B, get("/api/v1/submissions/2102/file")))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andReturn();
        byte[] bBytes = b.getResponse().getContentAsByteArray();
        assertThat(bBytes).hasSize(3072);
        assertThat(bBytes).isNotEqualTo(aBytes);

        // 教师可以下载任一学生的样例提交，批量打包里两份文件都能取出且是 PDF
        mock.perform(as(TEACHER, get("/api/v1/submissions/2102/file")))
                .andExpect(status().isOk());
        MvcResult archive = mock.perform(as(TEACHER, get("/api/v1/assignments/2001/submissions/archive")))
                .andExpect(status().isOk())
                .andReturn();
        Map<String, byte[]> entries = unzip(archive.getResponse().getContentAsByteArray());
        assertThat(entries).hasSize(2);
        assertThat(entries.values()).allSatisfy(bytes ->
                assertThat(new String(bytes, 0, 8, StandardCharsets.US_ASCII)).isEqualTo("%PDF-1.4"));
    }

    // ---------- 课程归档后的作业边界 ----------

    @Test
    void archivedCourse_blocksNewAssignmentAndSubmission_butKeepsOldRecordReadable() throws Exception {
        // 课程 1002 与 1001 共用教师 2、学生甲和乙：先正常发布作业，由甲提交并评分
        try {
            Map<String, Object> body = createRequestBody("归档课程作业", "用于验证归档后的提交限制。", future(), "100", null, "PUBLISHED");
            MvcResult created = mock.perform(as(TEACHER, post("/api/v1/courses/{courseId}/assignments", 1002L))
                            .contentType(MediaType.APPLICATION_JSON).content(json(body)))
                    .andExpect(status().isCreated())
                    .andReturn();
            long assignmentId = readLong(created, "$.data.id");
            MvcResult submitted = submitRaw(STUDENT_A, assignmentId, "归档前.pdf", "归档前提交的作业".getBytes(StandardCharsets.UTF_8));
            assertThat(submitted.getResponse().getStatus()).isEqualTo(200);
            long submissionId = readLong(submitted, "$.data.id");
            mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId)
                            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("fileId", readLong(submitted, "$.data.fileId"),
                                    "score", 88, "feedback", "归档前评语")))))
                    .andExpect(status().isOk());

            // 归档后：不能发布新作业，乙不能再提交，数据不新增
            jdbc.update("UPDATE courses SET status = 'ARCHIVED' WHERE id = 1002");
            mock.perform(as(TEACHER, post("/api/v1/courses/{courseId}/assignments", 1002L)
                            .contentType(MediaType.APPLICATION_JSON).content(json(body))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CONFLICT"));
            // 归档后也不能修改作业或上传新附件
            mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", assignmentId)
                            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("title", "归档后改名")))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("课程已归档，不能修改作业"));
            int filesBeforeArchiveUpload = jdbc.queryForObject("SELECT COUNT(*) FROM stored_files", Integer.class);
            mock.perform(as(TEACHER, multipart("/api/v1/courses/{courseId}/assignments/attachments", 1002L)
                            .file(new MockMultipartFile("file", "归档后附件.pdf", "application/pdf",
                                    "归档后上传的附件".getBytes(StandardCharsets.UTF_8)))))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("课程已归档，不能上传附件"));
            assertThat(jdbc.queryForObject("SELECT title FROM assignments WHERE id = ?", String.class, assignmentId))
                    .isEqualTo("归档课程作业");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stored_files", Integer.class))
                    .isEqualTo(filesBeforeArchiveUpload);
            MvcResult blocked = submitRaw(STUDENT_B, assignmentId, "归档后.pdf", "归档后提交".getBytes(StandardCharsets.UTF_8));
            assertThat(blocked.getResponse().getStatus()).isEqualTo(409);
            assertThat(blocked.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("归档");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM submissions WHERE assignment_id = ?", Integer.class, assignmentId))
                    .isEqualTo(1);

            // 原提交记录、分数、评语与文件仍可查询下载
            mock.perform(as(STUDENT_A, get("/api/v1/me/submissions?courseId=1002")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].id").value(submissionId))
                    .andExpect(jsonPath("$.data[0].score").value(88.0))
                    .andExpect(jsonPath("$.data[0].feedback").value("归档前评语"));
            mock.perform(as(STUDENT_A, get("/api/v1/submissions/{id}/file", submissionId)))
                    .andExpect(status().isOk());
        } finally {
            jdbc.update("UPDATE courses SET status = 'ACTIVE' WHERE id = 1002");
        }
    }

    // ---------- 交给 H 的作业成绩读取接口 ----------

    @Test
    void gradeReader_returnsSeededAssignmentScoresAndFeedbackForH() {
        List<AssignmentGradeRecord> records = gradeReader.listByCourse(COURSE);
        AssignmentGradeRecord a = records.stream().filter(r -> r.submissionId() == 2101L).findFirst().orElseThrow();
        assertThat(a.assignmentId()).isEqualTo(2001L);
        assertThat(a.assignmentTitle()).isEqualTo("绘制工作分解结构图");
        assertThat(a.studentId()).isEqualTo(101L);
        assertThat(a.score()).isEqualByComparingTo("86");
        assertThat(a.maxScore()).isEqualByComparingTo("100");
        assertThat(a.feedback()).isEqualTo("请补充各工作包的验收标准。");
        assertThat(a.status()).isEqualTo("GRADED");

        AssignmentGradeRecord b = gradeReader.findBySubmissionId(2102L).orElseThrow();
        assertThat(b.studentId()).isEqualTo(102L);
        assertThat(b.score()).isEqualByComparingTo("95");
        assertThat(b.feedback()).isEqualTo("工作包划分完整，责任清楚。");
        assertThat(gradeReader.findBySubmissionId(999_999L)).isEmpty();
    }

    // ---------- CSRF、替换附件与操作日志 ----------

    @Test
    void writeRequests_requireCsrfToken_andRejectMissingOrWrongToken() throws Exception {
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long before = countAssignments();
        String body = json(createRequestBody("缺少CSRF令牌", "要求", dueAt, "100", null, "PUBLISHED"));

        mock.perform(withoutCsrf(TEACHER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mock.perform(as(TEACHER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                        .header("X-CSRF-Token", "wrong-token")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        assertThat(countAssignments()).isEqualTo(before);

        // 读接口不需要 CSRF；写接口带正确令牌可成功
        mock.perform(withoutCsrf(TEACHER, get("/api/v1/courses/{courseId}/assignments", COURSE)))
                .andExpect(status().isOk());
        long created = createOk("带CSRF令牌发布", "要求", dueAt, "100", null, "PUBLISHED");
        assertThat(created).isPositive();
    }

    @Test
    void updateAssignment_canReplaceAttachment_andDraftStaysHiddenUntilPublished() throws Exception {
        byte[] first = "%PDF-1.4 第一版任务书".getBytes(StandardCharsets.UTF_8);
        byte[] second = "%PDF-1.4 第二版任务书".getBytes(StandardCharsets.UTF_8);
        long firstFileId = uploadAttachment(TEACHER, COURSE, "任务书-第一版.pdf", first);
        long secondFileId = uploadAttachment(TEACHER, COURSE, "任务书-第二版.pdf", second);
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long draftId = createOk("替换附件-草稿", "先存草稿。", dueAt, "100", firstFileId, "DRAFT");

        // 草稿替换附件：学生仍看不到作业与附件
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", draftId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attachmentFileId\":" + secondFileId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachment.fileId").value(secondFileId))
                .andExpect(jsonPath("$.data.attachment.originalName").value("任务书-第二版.pdf"));
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}", draftId))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}/attachment", draftId))).andExpect(status().isNotFound());
        // 被替换的旧附件已无引用，元数据被清理
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM stored_files WHERE id = ?", Integer.class, firstFileId)).isZero();

        // 发布后学生下载到替换后的新附件，与第二次上传的文件逐字节一致
        mock.perform(as(TEACHER, post("/api/v1/assignments/{id}/publish", draftId))).andExpect(status().isOk());
        MvcResult download = mock.perform(as(STUDENT_A, get("/api/v1/assignments/{id}/attachment", draftId)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(download.getResponse().getContentAsByteArray()).isEqualTo(second);
        Map<String, Object> row = findById(listJson(STUDENT_A, "/api/v1/courses/{courseId}/assignments", COURSE), draftId);
        @SuppressWarnings("unchecked")
        Map<String, Object> attachment = (Map<String, Object>) row.get("attachment");
        assertThat(attachment.get("originalName")).isEqualTo("任务书-第二版.pdf");

        // 只改标题不传附件时保留原附件
        mock.perform(as(TEACHER, patch("/api/v1/assignments/{id}", draftId))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"替换附件-已发布\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachment.fileId").value(secondFileId));

        // 操作日志：发布、编辑都能追溯到教师 2
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'PUBLISH' AND target_type = 'ASSIGNMENT' AND target_id = ? AND success = TRUE",
                Integer.class, draftId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'UPDATE' AND target_type = 'ASSIGNMENT' AND target_id = ? AND success = TRUE",
                Integer.class, draftId)).isEqualTo(2);
    }

    @Test
    void auditLog_recordsAssignmentCreateAndGradeOperations() throws Exception {
        Instant dueAt = future().truncatedTo(ChronoUnit.SECONDS);
        long draftId = createOk("操作日志-草稿", "用于核对操作日志。", dueAt, "100", null, "DRAFT");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'CREATE' AND target_type = 'ASSIGNMENT' AND target_id = ? AND success = TRUE",
                Integer.class, draftId)).isEqualTo(1);
        mock.perform(as(TEACHER, post("/api/v1/assignments/{id}/publish", draftId))).andExpect(status().isOk());
        // 重复发布不改变状态，也不重复记日志
        mock.perform(as(TEACHER, post("/api/v1/assignments/{id}/publish", draftId))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'PUBLISH' AND target_type = 'ASSIGNMENT' AND target_id = ? AND success = TRUE",
                Integer.class, draftId)).isEqualTo(1);

        MvcResult submitted = submitRaw(STUDENT_A, draftId, "日志作业.pdf", "日志测试内容".getBytes(StandardCharsets.UTF_8));
        assertThat(submitted.getResponse().getStatus()).isEqualTo(200);
        long submissionId = readLong(submitted, "$.data.id");
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("fileId", readLong(submitted, "$.data.fileId"),
                                "score", 91, "feedback", "日志测试评语"))))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE actor_id = 2 AND action = 'UPDATE' AND target_type = 'ASSIGNMENT_GRADE' AND target_id = ? AND success = TRUE",
                Integer.class, submissionId)).isEqualTo(1);
    }

    // ---------- 权限与越权总检查 ----------

    @Test
    void accessControl_guestNonMemberAndRoleBoundaries() throws Exception {
        ensureUser(103L, "demo-teacher-3", "外聘教师", "TEACHER", "ACTIVE");
        ensureUser(104L, "demo-student-4", "未选课学生", "STUDENT", "ACTIVE");
        loginAccount(105L, "demo-student-5", "已禁用学生", "STUDENT", "ACTIVE");
        jdbc.update("UPDATE users SET status = 'DISABLED' WHERE id = 105");

        // 访客未登录：全部接口返回 401
        mock.perform(as(GUEST, get("/api/v1/courses/1001/assignments")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mock.perform(as(GUEST, get("/api/v1/assignments/2001"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/me/submissions"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/assignments/2001/submissions"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/assignments/2001/submissions/archive"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/submissions/2101"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/submissions/2101/file"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, get("/api/v1/assignments/2001/attachment"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, post("/api/v1/courses/1001/assignments").contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, post("/api/v1/assignments/2001/publish"))).andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, put("/api/v1/submissions/2101/grade").contentType(MediaType.APPLICATION_JSON).content("{\"score\":80}")))
                .andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, multipart("/api/v1/courses/1001/assignments/attachments")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", "x".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isUnauthorized());
        mock.perform(as(GUEST, multipart(HttpMethod.PUT, "/api/v1/assignments/2001/submission")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", "x".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isUnauthorized());
        mock.perform(as("abc", get("/api/v1/courses/1001/assignments"))).andExpect(status().isUnauthorized());

        // 已禁用账号与不存在的用户不能继续访问
        mock.perform(as(STUDENT_DISABLED, get("/api/v1/courses/1001/assignments"))).andExpect(status().isUnauthorized());
        mock.perform(as("99999", get("/api/v1/courses/1001/assignments"))).andExpect(status().isUnauthorized());

        // 未选课学生：看不到课程作业，不能查看作业、提交或读取他人提交
        mock.perform(as(STUDENT_OUTSIDER, get("/api/v1/courses/1001/assignments")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mock.perform(as(STUDENT_OUTSIDER, get("/api/v1/assignments/2001"))).andExpect(status().isForbidden());
        MvcResult outsiderSubmit = submitRaw(STUDENT_OUTSIDER, 2001L, "作业.pdf", "x".getBytes(StandardCharsets.UTF_8));
        assertThat(outsiderSubmit.getResponse().getStatus()).isEqualTo(403);
        mock.perform(as(STUDENT_OUTSIDER, get("/api/v1/submissions/2101"))).andExpect(status().isNotFound());

        // 学生不能调用任何教师接口
        mock.perform(as(STUDENT_A, post("/api/v1/assignments/2001/publish"))).andExpect(status().isForbidden());
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/2001/submissions"))).andExpect(status().isForbidden());
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/2001/submissions/archive"))).andExpect(status().isForbidden());
        mock.perform(as(STUDENT_A, patch("/api/v1/assignments/2001").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"改名\"}"))).andExpect(status().isForbidden());
        mock.perform(as(STUDENT_A, put("/api/v1/submissions/2101/grade").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":100}"))).andExpect(status().isForbidden());
        mock.perform(as(STUDENT_A, multipart("/api/v1/courses/1001/assignments/attachments")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", "x".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isForbidden());

        // 教师不能读取学生端的“我的提交记录”，不能代替学生提交
        mock.perform(as(TEACHER, get("/api/v1/me/submissions"))).andExpect(status().isForbidden());
        assertThat(submitRaw(TEACHER, 2001L, "作业.pdf", "x".getBytes(StandardCharsets.UTF_8)).getResponse().getStatus()).isEqualTo(403);

        // 外聘教师不在课程成员中：教师端接口全部拒绝
        mock.perform(as(TEACHER_OUTSIDER, get("/api/v1/assignments/2001"))).andExpect(status().isForbidden());
        mock.perform(as(TEACHER_OUTSIDER, get("/api/v1/assignments/2001/submissions"))).andExpect(status().isForbidden());
        mock.perform(as(TEACHER_OUTSIDER, multipart("/api/v1/courses/1001/assignments/attachments")
                        .file(new MockMultipartFile("file", "a.pdf", "application/pdf", "x".getBytes(StandardCharsets.UTF_8)))))
                .andExpect(status().isForbidden());

        // 不存在的资源与非法编号
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/999999"))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_A, get("/api/v1/courses/999999/assignments"))).andExpect(status().isNotFound());
        mock.perform(as(TEACHER, get("/api/v1/submissions/999999"))).andExpect(status().isNotFound());
        mock.perform(as(TEACHER, get("/api/v1/submissions/999999/grade"))).andExpect(status().isNotFound());
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/abc")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));

        // 不带登录会话访问受保护接口返回 401；学生登录后可读取样例作业 2001
        mock.perform(get("/api/v1/assignments/2001")).andExpect(status().isUnauthorized());
        mock.perform(as(STUDENT_A, get("/api/v1/assignments/2001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.maxScore").value(100.0))
                .andExpect(jsonPath("$.data.dueAt").value("2026-01-12T12:00:00Z"));
    }

    // ---------- 工具方法 ----------

    /** 已登录账号的请求带上会话和 CSRF 令牌；未登记的编号当作访客，不带会话。 */
    private MockHttpServletRequestBuilder as(String userId, MockHttpServletRequestBuilder builder) {
        TestAccounts account = accounts.get(userId);
        if (account == null) {
            return builder;
        }
        return builder.session(account.session()).header("X-CSRF-Token", account.csrf());
    }

    /** 仅带会话、不带 CSRF 令牌的写请求，用于验证 CSRF 校验。 */
    private MockHttpServletRequestBuilder withoutCsrf(String userId, MockHttpServletRequestBuilder builder) {
        return builder.session(accounts.get(userId).session());
    }

    /** 创建（或复用）账号，由管理员重置密码后登录，返回可用的会话与 CSRF 令牌。 */
    private TestAccounts loginAccount(long id, String loginName, String displayName, String role, String status)
            throws Exception {
        ensureUser(id, loginName, displayName, role, status);
        TestAccounts admin = TestAccounts.admin(mock);
        TestAccounts account = admin.resetAndLogin(mock, id, loginName);
        accounts.put(String.valueOf(id), account);
        return account;
    }

    private static Instant future() {
        return Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
    }

    private static String json(Object value) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);
    }

    private MockHttpServletRequestBuilder postCreate(Object body) throws Exception {
        return as(TEACHER, post("/api/v1/courses/{courseId}/assignments", COURSE))
                .contentType(MediaType.APPLICATION_JSON).content(json(body));
    }

    private Map<String, Object> createRequestBody(String title, String description, Instant dueAt, String maxScore,
                                                  Long attachmentFileId, String status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("description", description);
        body.put("dueAt", dueAt == null ? null : dueAt.toString());
        if (maxScore != null) {
            body.put("maxScore", new java.math.BigDecimal(maxScore));
        }
        if (attachmentFileId != null) {
            body.put("attachmentFileId", attachmentFileId);
        }
        if (status != null) {
            body.put("status", status);
        }
        return body;
    }

    private long createOk(String title, String description, Instant dueAt, String maxScore,
                          Long attachmentFileId, String status) throws Exception {
        MvcResult result = mock.perform(postCreate(createRequestBody(title, description, dueAt, maxScore, attachmentFileId, status)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OK"))
                .andReturn();
        return readLong(result, "$.data.id");
    }

    private void expectBadRequest(Map<String, Object> body) throws Exception {
        mock.perform(postCreate(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_ARGUMENT"));
    }

    private long uploadAttachment(String user, long courseId, String filename, byte[] content) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/pdf", content);
        MvcResult result = mock.perform(as(user, multipart("/api/v1/courses/{courseId}/assignments/attachments", courseId).file(file)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.originalName").value(filename))
                .andReturn();
        return readLong(result, "$.data.fileId");
    }

    /** 同课程的位另一位教师上传附件，用于验证不能冒用他人上传的文件。 */
    private long uploadAttachmentFromOtherTeacher() throws Exception {
        loginAccount(106L, "demo-teacher-6", "协同教师", "TEACHER", "ACTIVE");
        Integer member = jdbc.queryForObject(
                "SELECT COUNT(*) FROM course_members WHERE course_id = ? AND user_id = 106", Integer.class, COURSE);
        if (member == null || member == 0) {
            jdbc.update("INSERT INTO course_members (course_id, user_id, responsibility) VALUES (?, 106, '协同教师')", COURSE);
        }
        byte[] content = "另一位教师上传的附件".getBytes(StandardCharsets.UTF_8);
        MvcResult result = mock.perform(as("106", multipart("/api/v1/courses/{courseId}/assignments/attachments", COURSE)
                        .file(new MockMultipartFile("file", "协同教师附件.pdf", "application/pdf", content))))
                .andExpect(status().isOk())
                .andReturn();
        return readLong(result, "$.data.fileId");
    }

    private MvcResult submitRaw(String user, long assignmentId, String filename, byte[] content) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/pdf", content);
        return mock.perform(as(user, multipart(HttpMethod.PUT, "/api/v1/assignments/{assignmentId}/submission", assignmentId).file(file)))
                .andReturn();
    }

    private List<Map<String, Object>> listJson(String user, String url, Object... vars) throws Exception {
        MvcResult result = mock.perform(as(user, get(url, vars)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data");
    }

    private static Map<String, Object> findById(List<Map<String, Object>> rows, long id) {
        return rows.stream()
                .filter(row -> row.get("id") != null && ((Number) row.get("id")).longValue() == id)
                .findFirst().orElse(null);
    }

    private static long readLong(MvcResult result, String path) throws Exception {
        Object value = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        return ((Number) value).longValue();
    }

    private static String readString(MvcResult result, String path) throws Exception {
        Object value = JsonPath.read(result.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
        return String.valueOf(value);
    }

    private void expectGradeRejected(long submissionId, String body, int expectedStatus) throws Exception {
        mock.perform(as(TEACHER, put("/api/v1/submissions/{id}/grade", submissionId))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expectedStatus));
    }

    private long countAssignments() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM assignments", Long.class);
    }

    private long countStoredFiles() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM stored_files", Long.class);
    }

    private void ensureUser(long id, String loginName, String displayName, String role, String status) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE id = ?", Integer.class, id);
        if (count == null || count == 0) {
            jdbc.update("INSERT INTO users (id, login_name, display_name, role, status) VALUES (?, ?, ?, ?, ?)",
                    id, loginName, displayName, role, status);
        }
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                zip.transferTo(out);
                entries.put(entry.getName(), out.toByteArray());
                zip.closeEntry();
            }
        }
        return entries;
    }
}
