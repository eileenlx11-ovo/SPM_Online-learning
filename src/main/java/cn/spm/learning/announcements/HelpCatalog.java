package cn.spm.learning.announcements;

import java.util.List;

/** 帮助中心的课程链接由前端补上当前课程。 */
public final class HelpCatalog {
    private HelpCatalog() {
    }

    public record Guide(String id, String title, String audience, String entry, String entryPath, List<String> steps) {
    }

    public record Faq(String id, String title, String symptom, String solution, String entryPath) {
    }

    public record About(String id, String title, String content) {
    }

    public record Catalog(List<Guide> guides, List<Faq> faq, List<About> about) {
    }

    private static String coursePage(String path) {
        return path + "?courseId={courseId}";
    }

    public static Catalog load() {
        String studyPage = coursePage("/attempts/study.html");
        String materials = coursePage("/materials/index.html");
        String grades = coursePage("/grades/index.html");
        List<Guide> guides = List.of(
                new Guide("student-materials", "阅读课件", "学生", "课件学习", materials,
                        List.of("选好课程与章节，按标题或文件名搜索课件。",
                                "PDF 可翻页和缩放。DOCX 按手动分页符分段，PPTX 按幻灯片预览。字体、分页和复杂对象可能有差异，核对版式请下载原件。",
                                "离开时自动记录阅读位置和学习时长。学完一章后，点击「标记本章完成」。")),
                new Guide("student-assignment", "提交作业", "学生", "我的作业", coursePage("/assignments/student.html"),
                        List.of("核对要求和截止时间，下载作业附件。",
                                "选择文件并提交，核对「我的提交记录」里的文件名和时间。",
                                "截止前可以重新提交。教师批改后，在记录中查看得分和评语。")),
                new Guide("student-submit-quiz", "学生交卷", "学生", "答卷与错题", studyPage,
                        List.of("选择「查看测验要求」，核对题型、分值和限交次数，再开始作答。",
                                "页面会自动暂存答案，也可点击「保存草稿」。回来时选「继续作答」。",
                                "点击「提交试卷」，核对未答题数后确认交卷。简答题需等待教师批改。")),
                new Guide("student-grades", "查分与复习", "学生", "我的成绩", grades,
                        List.of("看到「已出分」后，按课程、测验名称或发布日期查找成绩。点击得分率图上的点也可查看详情。",
                                "打开「评分详情」看每题得分和评语，打开「本次错题」对照自己的答案和正确答案。",
                                "错题收录单选、多选、判断和填空题。进入错题本可反复练习，不改变原成绩。")),
                new Guide("discussion", "参与课程讨论", "师生", "课程讨论", coursePage("/discussions/index.html"),
                        List.of("选好课程，点击「发起讨论」，填写标题和内容后发布。只有本课程师生可见。",
                                "点标题查看讨论并回复。可撤回自己发布的内容，教师可撤下不合适的内容。")),
                new Guide("teacher-materials", "维护课件", "教师", "课件管理", materials,
                        List.of("选择课程和章节。没有章节时，请联系管理员添加。",
                                "点击「上传课件」，选择不超过 30 MB 的 PDF、Word、PowerPoint 或 Markdown 文件。",
                                "查看上传结果。可通过「编辑课件」改名或替换文件，删除后原链接失效。")),
                new Guide("teacher-assignment", "发布与批改作业", "教师", "作业与批改", coursePage("/assignments/teacher.html"),
                        List.of("选好课程，填写作业要求、满分和截止时间，可添加附件。",
                                "发布后从作业列表查看提交，按需批量下载。",
                                "为每份提交填写分数与评语，保存后学生就能查看。")),
                new Guide("teacher-publish-quiz", "教师发卷", "教师", "出卷与阅卷", coursePage("/quizzes/index.html"),
                        List.of("在题库录入题目。到「组卷与发布」按知识点筛选，勾选题目并设置分值和限交次数。",
                                "点击「保存为草稿」，按学生视角试答。需要调整时选「修改草稿」。",
                                "在预览中确认题目和总分后，点击「发布测验」。发布后试卷内容锁定。")),
                new Guide("teacher-grades", "阅卷与发布成绩", "教师", "批改简答", coursePage("/quizzes/grading.html"),
                        List.of("选择测验和「待批改」。客观题已自动判分，简答题需逐题保存分数和评语。",
                                "进入「成绩与学情」，选择分数段查看答卷，展开题目核对得分率。全部批完后可导出 CSV。",
                                "确认学生已完成作答再发布成绩。发布后不能继续作答或改分，学生能看本人成绩和客观错题答案。"))
        );
        List<Faq> faq = List.of(
                new Faq("login-failed", "登录失败怎么办", "提示账号或密码错误、账号待审核或账号已停用。",
                        "核对登录名和密码。新注册的账号需等待管理员审核，账号停用或忘记密码请联系管理员。",
                        "/accounts/login.html"),
                new Faq("material-unavailable", "课件打不开怎么办", "打开课件后没有内容、加载失败或提示无权限。",
                        "登录后确认已加入这门课，选对章节，再刷新页面。旧版 DOC 和 PPT 仅供下载。其他文档如有内容缺失，请下载原件查看。仍无法打开请联系任课教师。",
                        materials),
                new Faq("submission-exception", "交卷异常怎么办", "网络中断或提示交卷失败。",
                        "重新进入「答卷与错题」查看交卷状态。已有回执无需再交卷，仍为草稿时请检查答案。状态不明时请保留提示并联系教师。",
                        studyPage),
                new Faq("grades-unavailable", "已批改却看不到分数怎么办", "答卷显示已批改，成绩页还没有记录。",
                        "教师发布成绩后才会显示得分。看到「已出分」后，请确认课程、测验名称和发布日期筛选无误。", grades)
        );
        List<About> about = List.of(
                new About("project", "项目介绍",
                        "SPM 在线学习网站面向《项目过程管理》课程，提供课程介绍、公告与帮助、课件学习、作业提交、课程讨论、在线测验、错题练习和成绩分析。"),
                new About("team", "团队说明",
                        "教学团队负责发布资料、布置作业、组织测验和答疑。课程首页列出了授课教师及分工，注册审核、课程名单和账号问题请联系管理员。")
        );
        return new Catalog(guides, faq, about);
    }
}
