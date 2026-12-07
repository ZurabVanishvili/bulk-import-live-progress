package dev.zurab.bulkimport.imports;

import dev.zurab.bulkimport.auth.Roles;
import java.security.Principal;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/**
 * Authorizes STOMP SUBSCRIBE frames for job progress: only the job owner, or an ADMIN, may subscribe to
 * {@code /user/queue/imports/{jobId}}. A denied subscription produces a STOMP ERROR frame.
 */
@Component
public class ImportSubscriptionInterceptor implements ChannelInterceptor {

    private static final Pattern JOB_DESTINATION = Pattern.compile(
            Pattern.quote(ProgressPublisher.USER_DESTINATION_PREFIX) + "([0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12})");

    private final ImportJobRepository jobs;

    public ImportSubscriptionInterceptor(ImportJobRepository jobs) {
        this.jobs = jobs;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() != StompCommand.SUBSCRIBE) {
            return message;
        }
        String destination = accessor.getDestination();
        Matcher matcher = JOB_DESTINATION.matcher(destination == null ? "" : destination);
        if (!matcher.matches()) {
            throw new AccessDeniedException("Subscriptions are only allowed to " + ProgressPublisher.USER_DESTINATION_PREFIX + "{jobId}");
        }
        Principal principal = accessor.getUser();
        if (!(principal instanceof Authentication user) || !user.isAuthenticated()) {
            throw new AccessDeniedException("Authentication required");
        }
        if (Roles.isAdmin(user)) {
            return message;
        }
        UUID jobId = UUID.fromString(matcher.group(1));
        boolean owner = jobs.findById(jobId).map(job -> job.owner().equals(user.getName())).orElse(false);
        if (!owner) {
            throw new AccessDeniedException("Not allowed to subscribe to import " + jobId);
        }
        return message;
    }
}
