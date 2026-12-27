package com.railflow.common;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One provider quota for all Pi processes and the remaining migration callers in this server. */
public final class ModelSlots implements AutoCloseable {
    private static final Semaphore SLOTS = new Semaphore(2);
    private final AtomicBoolean held = new AtomicBoolean(true);

    private ModelSlots() {}

    public static ModelSlots acquire() {
        if (!SLOTS.tryAcquire()) throw new ApiException(ErrorCode.AI_BUSY);
        return new ModelSlots();
    }

    @Override public void close() {
        if (held.compareAndSet(true, false)) SLOTS.release();
    }

    /** JDK 17 stops the request timer on headers. Bound the legacy buffered body independently. */
    public static HttpResponse.BodyHandler<byte[]> boundedBody(Duration timeout) {
        long end = System.nanoTime() + timeout.toNanos();
        return info -> new HttpResponse.BodySubscriber<>() {
            private final HttpResponse.BodySubscriber<byte[]> body = HttpResponse.BodySubscribers.ofByteArray();
            private Flow.Subscription subscription;
            private int left = 2_097_152;

            public CompletionStage<byte[]> getBody() { return body.getBody(); }
            public synchronized void onSubscribe(Flow.Subscription value) {
                subscription = value;
                body.onSubscribe(value);
                CompletableFuture.delayedExecutor(Math.max(0, end - System.nanoTime()), TimeUnit.NANOSECONDS)
                        .execute(() -> onError(new HttpTimeoutException("Model body timeout")));
            }
            public synchronized void onNext(List<ByteBuffer> buffers) {
                if (subscription == null) return;
                for (var buffer : buffers) if ((left -= buffer.remaining()) < 0) {
                    onError(new IOException("Model response too large"));
                    return;
                }
                body.onNext(buffers);
            }
            public synchronized void onError(Throwable error) {
                if (subscription == null) return;
                var active = subscription;
                subscription = null;
                active.cancel();
                body.onError(error);
            }
            public synchronized void onComplete() {
                if (subscription == null) return;
                subscription = null;
                body.onComplete();
            }
        };
    }
}
