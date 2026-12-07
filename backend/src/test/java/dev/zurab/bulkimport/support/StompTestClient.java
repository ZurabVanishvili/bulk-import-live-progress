package dev.zurab.bulkimport.support;

import dev.zurab.bulkimport.imports.ProgressMessage;
import java.lang.reflect.Type;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.springframework.messaging.converter.CompositeMessageConverter;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.converter.StringMessageConverter;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/** A real STOMP-over-WebSocket client that authenticates with the HTTP session cookie, like the browser. */
public final class StompTestClient implements AutoCloseable {

    private final WebSocketStompClient client;
    private final StompSession session;
    private final BlockingQueue<String> errors;

    private StompTestClient(WebSocketStompClient client, StompSession session, BlockingQueue<String> errors) {
        this.client = client;
        this.session = session;
        this.errors = errors;
    }

    public static StompTestClient connect(ApiSession api) throws Exception {
        return connect(api, true);
    }

    public static StompTestClient connect(ApiSession api, boolean sendCsrfToken) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new CompositeMessageConverter(
                List.of(new StringMessageConverter(), new MappingJackson2MessageConverter())));

        WebSocketHttpHeaders handshakeHeaders = new WebSocketHttpHeaders();
        String csrf = api.stompCsrfToken();
        handshakeHeaders.add("Cookie", api.cookieHeader());
        StompHeaders connectHeaders = new StompHeaders();
        if (sendCsrfToken) {
            connectHeaders.add(ApiSession.CSRF_HEADER, csrf);
        }

        BlockingQueue<String> errors = new LinkedBlockingQueue<>();
        StompSession session = client.connectAsync("ws://localhost:" + api.port() + "/ws", handshakeHeaders,
                        connectHeaders, new ErrorCollector(errors))
                .get(10, TimeUnit.SECONDS);
        return new StompTestClient(client, session, errors);
    }

    public BlockingQueue<ProgressMessage> subscribe(UUID jobId) {
        BlockingQueue<ProgressMessage> messages = new LinkedBlockingQueue<>();
        session.subscribe("/user/queue/imports/" + jobId, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return ProgressMessage.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                messages.add((ProgressMessage) payload);
            }
        });
        return messages;
    }

    /** STOMP ERROR frames and transport failures received by this client. */
    public BlockingQueue<String> errors() {
        return errors;
    }

    @Override
    public void close() {
        if (session.isConnected()) {
            session.disconnect();
        }
        client.stop();
    }

    private static final class ErrorCollector extends StompSessionHandlerAdapter {

        private final BlockingQueue<String> errors;

        ErrorCollector(BlockingQueue<String> errors) {
            this.errors = errors;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return String.class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            errors.add("ERROR: " + headers.getFirst("message"));
        }

        @Override
        public void handleException(StompSession session, StompCommand command, StompHeaders headers,
                                    byte[] payload, Throwable exception) {
            errors.add(command + ": " + exception.getMessage());
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            errors.add("TRANSPORT: " + exception);
        }
    }
}
