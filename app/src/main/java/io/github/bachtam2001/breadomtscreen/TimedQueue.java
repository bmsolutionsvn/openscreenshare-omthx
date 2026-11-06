package io.github.bachtam2001.breadomtscreen;

import java.util.ArrayDeque;

/**
 * Runs sends at given times, in order, on its own thread: how pictures and sound are held back so
 * they leave the phone together. Each send runs under the queue's lock, so one sent straight away
 * (sendNowIfFree) can never overtake one still held.
 */
final class TimedQueue {

    private static final class Held {
        final long dueNs;
        final Runnable send;

        Held(long dueNs, Runnable send) {
            this.dueNs = dueNs;
            this.send = send;
        }
    }

    private final ArrayDeque<Held> queue = new ArrayDeque<>();
    private final Thread thread;
    private boolean running = true;

    TimedQueue(String name) {
        thread = new Thread(this::loop, name);
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Runs `send` now when it is due and nothing is held ahead of it, and says so; otherwise the
     * caller holds it with push (after copying what the send needs, if that is only valid now).
     */
    synchronized boolean sendNowIfFree(long dueNs, long nowNs, Runnable send) {
        if (!running) return true;  // stopped: nothing to send to
        if (!queue.isEmpty() || dueNs > nowNs) return false;
        send.run();
        return true;
    }

    /** Runs `send` once System.nanoTime() reaches `dueNs`, after everything pushed before it. */
    synchronized void push(long dueNs, Runnable send) {
        if (!running) return;
        queue.addLast(new Held(dueNs, send));
        notifyAll();
    }

    /** Drops what is held and ends the thread. */
    void stop() {
        synchronized (this) {
            running = false;
            queue.clear();
            notifyAll();
        }
        try {
            thread.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private synchronized void loop() {
        while (running) {
            final Held head = queue.peekFirst();
            final long waitNs = head == null ? 0 : head.dueNs - System.nanoTime();
            if (head != null && waitNs <= 0) {
                queue.pollFirst();
                head.send.run();
                continue;
            }
            try {
                wait(head == null ? 0 : Math.max(1, waitNs / 1_000_000));
            } catch (InterruptedException e) {
                return;
            }
        }
    }
}
