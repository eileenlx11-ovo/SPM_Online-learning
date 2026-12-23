package cn.spm.learning.announcements;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/** 单实例内的公告变更广播。事件在数据库事务提交后才发送，回滚不会产生假通知。 */
@Service
class AnnouncementEventHub {
    static final String CREATED = "CREATED";
    static final String UPDATED = "UPDATED";
    static final String DELETED = "DELETED";
    static final String OFFLINE = "OFFLINE";

    private final Map<Long, List<SseEmitter>> subscribers = new ConcurrentHashMap<>();
    private final AtomicLong eventIds = new AtomicLong();

    SseEmitter subscribe(long courseId) {
        return attach(courseId, new SseEmitter(0L));
    }

    SseEmitter attach(long courseId, SseEmitter emitter) {
        subscribers.computeIfAbsent(courseId, ignored -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable remove = () -> remove(courseId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(error -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("ready")
                    .data(Map.of("courseId", courseId, "eventId", eventIds.get()), MediaType.APPLICATION_JSON));
        } catch (Exception error) {
            remove.run();
        }
        return emitter;
    }

    void publishAfterCommit(long courseId, String type, long announcementId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publish(courseId, type, announcementId);
                }
            });
        } else {
            publish(courseId, type, announcementId);
        }
    }

    void publish(long courseId, String type, long announcementId) {
        List<SseEmitter> targets = subscribers.get(courseId);
        if (targets == null || targets.isEmpty()) return;
        long eventId = eventIds.incrementAndGet();
        var event = new AnnouncementDtos.RealtimeEvent(type, announcementId, courseId, eventId);
        for (SseEmitter emitter : targets) {
            try {
                emitter.send(SseEmitter.event().name("announcement").id(Long.toString(eventId))
                        .data(event, MediaType.APPLICATION_JSON));
            } catch (Exception error) {
                // 浏览器关闭后连接可能已经不可用；只移除订阅，绝不影响已提交的写请求。
                remove(courseId, emitter);
            }
        }
    }

    int subscriberCount(long courseId) {
        return subscribers.getOrDefault(courseId, List.of()).size();
    }

    private void remove(long courseId, SseEmitter emitter) {
        List<SseEmitter> list = subscribers.get(courseId);
        if (list == null) return;
        list.remove(emitter);
        if (list.isEmpty()) subscribers.remove(courseId, list);
    }
}
