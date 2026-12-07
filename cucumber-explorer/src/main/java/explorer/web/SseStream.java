package explorer.web;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe {@code text/event-stream} (SSE) framing writer with disconnect detection and keepalive comments.
 */
public final class SseStream implements AutoCloseable {

    public static final String CONTENT_TYPE = "text/event-stream; charset=utf-8";

    private final OutputStream out;
    private final AtomicBoolean open;

    public SseStream(OutputStream out) {
        this.out = Objects.requireNonNull(out, "out");
        this.open = new AtomicBoolean(true);
    }

    public static String formatFrame(String event, String data) {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(data, "data");
        String sanitizedEvent = event.replace("\r", "").replace("\n", "");
        StringBuilder sb = new StringBuilder(sanitizedEvent.length() + data.length() + 24);
        sb.append("event: ").append(sanitizedEvent).append('\n');
        String normalized = data.replace("\r\n", "\n").replace('\r', '\n');
        for (String line : normalized.split("\n", -1)) {
            sb.append("data: ").append(line).append('\n');
        }
        sb.append('\n');
        return sb.toString();
    }

    public synchronized boolean send(String event, String data) {
        if (!open.get()) {
            return false;
        }
        return writeBytes(formatFrame(event, data).getBytes(StandardCharsets.UTF_8));
    }

    public synchronized boolean sendComment(String comment) {
        Objects.requireNonNull(comment, "comment");
        if (!open.get()) {
            return false;
        }
        String sanitized = comment.replace("\r", "").replace("\n", "");
        return writeBytes((": " + sanitized + "\n\n").getBytes(StandardCharsets.UTF_8));
    }

    public boolean isOpen() {
        return open.get();
    }

    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            try {
                out.close();
            } catch (IOException ignored) {
                // Best-effort close on client disconnect or server shutdown.
            }
        }
    }

    private boolean writeBytes(byte[] frame) {
        try {
            out.write(frame);
            out.flush();
            return true;
        } catch (IOException ex) {
            open.set(false);
            return false;
        }
    }
}
