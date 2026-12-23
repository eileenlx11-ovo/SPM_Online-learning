package cn.spm.learning.announcements;

import cn.spm.learning.announcements.AnnouncementDtos.RealtimeEvent;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class AnnouncementEventHubTest {
    @Test
    void announcementEventIsSentOnlyWhenTheTransactionCommits() throws Exception {
        var hub = new AnnouncementEventHub();
        var emitter = new CapturingEmitter();
        hub.attach(1001L, emitter);
        assertThat(hub.subscriberCount(1001L)).isOne();

        TransactionSynchronizationManager.initSynchronization();
        try {
            hub.publishAfterCommit(1001L, AnnouncementEventHub.UPDATED, 1201L);
            assertThat(emitter.realtimeEvents()).isEmpty();
            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            assertThat(synchronizations).hasSize(1);
            synchronizations.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        assertThat(emitter.realtimeEvents()).hasSize(1);
        RealtimeEvent event = emitter.realtimeEvents().get(0);
        assertThat(event.type()).isEqualTo("UPDATED");
        assertThat(event.announcementId()).isEqualTo(1201L);
        assertThat(event.courseId()).isEqualTo(1001L);
        assertThat(event.eventId()).isPositive();

        hub.publish(1002L, AnnouncementEventHub.OFFLINE, 99L);
        assertThat(emitter.realtimeEvents()).hasSize(1);
    }

    static class CapturingEmitter extends SseEmitter {
        private final List<SseEventBuilder> sent = new CopyOnWriteArrayList<>();

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            sent.add(builder);
        }

        List<RealtimeEvent> realtimeEvents() {
            return sent.stream()
                    .flatMap(builder -> builder.build().stream())
                    .map(DataWithMediaType::getData)
                    .filter(RealtimeEvent.class::isInstance)
                    .map(RealtimeEvent.class::cast)
                    .toList();
        }
    }

    @Test
    void brokenBrowserConnectionDoesNotBreakPublishing() throws Exception {
        var hub = new AnnouncementEventHub();
        var emitter = new FailingAfterReadyEmitter();
        hub.attach(1001L, emitter);
        assertThat(hub.subscriberCount(1001L)).isOne();

        hub.publish(1001L, AnnouncementEventHub.DELETED, 1201L);

        assertThat(hub.subscriberCount(1001L)).isZero();
    }

    static class FailingAfterReadyEmitter extends SseEmitter {
        private int sends;

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            sends++;
            if (sends > 1) throw new IOException("browser closed");
        }
    }}
