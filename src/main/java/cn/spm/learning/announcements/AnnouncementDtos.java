package cn.spm.learning.announcements;

import java.time.Instant;
import java.util.List;

/** 公告模块对外的请求和响应结构，字段使用与全站一致的小驼峰命名。 */
public final class AnnouncementDtos {
    private AnnouncementDtos() {
    }

    public record AnnouncementView(long id, long courseId, long authorId, String authorName,
                                   String title, String content, String status, Instant publishedAt) {
    }

    public record AnnouncementInput(String title, String content) {
    }

    public record AnnouncementPatch(String title, String content) {
    }

    public record DeleteResult(long id, long courseId) {
    }

    public record RealtimeEvent(String type, long announcementId, long courseId, long eventId) {
    }
}
