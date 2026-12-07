package dev.zurab.bulkimport.imports;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

/**
 * Sends progress to every user currently subscribed to the job's user destination. Only the owner and
 * admins can hold such a subscription ({@code ImportSubscriptionInterceptor}), so an admin watching
 * someone else's job receives the same messages as the owner.
 */
@Component
public class ProgressPublisher {

    public static final String QUEUE_PREFIX = "/queue/imports/";
    public static final String USER_DESTINATION_PREFIX = "/user" + QUEUE_PREFIX;

    private final SimpMessagingTemplate messaging;
    private final SimpUserRegistry userRegistry;

    public ProgressPublisher(SimpMessagingTemplate messaging, SimpUserRegistry userRegistry) {
        this.messaging = messaging;
        this.userRegistry = userRegistry;
    }

    public void publish(ImportJob job, long rowsPerSec) {
        String subscribed = USER_DESTINATION_PREFIX + job.id();
        Set<String> recipients = userRegistry.findSubscriptions(s -> subscribed.equals(s.getDestination())).stream()
                .map(s -> s.getSession().getUser().getName())
                .collect(Collectors.toSet());
        ProgressMessage message = ProgressMessage.of(job, rowsPerSec);
        recipients.forEach(user -> messaging.convertAndSendToUser(user, QUEUE_PREFIX + job.id(), message));
    }
}
