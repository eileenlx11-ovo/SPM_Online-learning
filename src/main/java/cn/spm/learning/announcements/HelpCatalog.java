package cn.spm.learning.announcements;

import org.springframework.core.io.ClassPathResource;

import java.util.List;

/** 帮助中心内容。入口名称与 F「出卷与阅卷」、G「答卷与错题」页面保持一致。 */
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
        return new ClassPathResource("static" + path).exists() ? path + "?courseId={courseId}" : null;
    }

    public static Catalog load() {
        String studyPage = coursePage("/attempts/study.html");
        List<Guide> guides = List.of(
                new Guide("teacher-publish-quiz", "教师发卷", "教师", "出卷与阅卷",
                        coursePage("/quizzes/index.html"),
                        List.of("使用教师账号登录，回到课程首页并选择要发卷的课程。",
                                "进入「出卷与阅卷」，新增题目或从题库选择题目，分别设置单选题、判断题和简答题及分值。",
                                "按知识点组卷并核对总分，保存后再点击「发布测验」。",
                                "发布后检查学生端已出现对应测验，且作答页面不显示标准答案。")),
                new Guide("student-submit-quiz", "学生交卷", "学生", "答卷与错题",
                        studyPage,
                        List.of("使用学生账号登录，进入「答卷与错题」并核对当前课程。",
                                "点击「查看测验要求」，核对题型、分值和限交次数。",
                                "答题后点击「保存草稿」，确认无遗漏后点击「提交试卷」。",
                                "交卷后核对提交状态，成绩发布后查看得分和错题。"))
        );
        List<Faq> faq = List.of(
                new Faq("login-failed", "登录失败怎么办", "提示账号或密码错误、账号待审核或账号已停用。",
                        "先核对登录名和密码；新注册师生需等待管理员审核，已停用账号请联系管理员重新启用或重置密码。",
                        "/accounts/index.html"),
                new Faq("material-unavailable", "课件打不开怎么办", "点击课件后没有内容、加载失败或提示无权限。",
                        "确认已登录并选择正确课程和章节，刷新页面后重试；访客不能下载原件。仍无法打开时联系任课教师检查课件发布状态。",
                        "/announcements/index.html?courseId={courseId}"),
                new Faq("submission-exception", "交卷异常怎么办", "网络中断、重复点击或页面提示交卷失败。",
                        "不要连续重复点击提交；先重新进入「答卷与错题」查看是否已有答卷回执或草稿，保留页面提示并联系教师核对答卷状态。",
                        studyPage)
        );
        List<About> about = List.of(
                new About("project", "项目介绍",
                        "SPM 在线学习网站面向《项目过程管理》课程，提供课程介绍、公告与帮助、课件学习、作业提交、在线测验、错题练习和成绩分析。"),
                new About("team", "团队说明",
                        "项目由八名成员协作完成，分别负责课程与部署、账号权限、首页公告与帮助、课件进度、作业批改、出卷阅卷、答卷错题和成绩学情。公共导航统一连接各模块。")
        );
        return new Catalog(guides, faq, about);
    }
}
