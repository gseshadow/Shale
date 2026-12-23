package com.shale.ui.controller;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

import javafx.application.Platform;

/** In-process invalidation for open user editors after firm-wide definitions change. */
final class FirmWideRoleDefinitionRefresh {
    private static final CopyOnWriteArrayList<WeakReference<Subscription>> LISTENERS = new CopyOnWriteArrayList<>();
    private FirmWideRoleDefinitionRefresh() { }

    /** The view owns this handle. Neither the registry nor queued work should retain a view. */
    static Subscription subscribe(Listener listener) {
        Subscription subscription = new Subscription(Objects.requireNonNull(listener));
        LISTENERS.removeIf(reference -> reference.get() == null);
        LISTENERS.add(subscription.reference);
        return subscription;
    }

    static void publish(int tenantId) {
        LISTENERS.removeIf(reference -> reference.get() == null);
        for (var reference : LISTENERS) {
            if (Platform.isFxApplicationThread()) deliver(reference, tenantId);
            else Platform.runLater(() -> deliver(reference, tenantId));
        }
    }

    private static void deliver(WeakReference<Subscription> reference, int tenantId) {
        Subscription subscription = reference.get();
        if (subscription != null) subscription.notifyListener(tenantId);
    }

    static final class Subscription implements AutoCloseable {
        private final WeakReference<Subscription> reference = new WeakReference<>(this);
        private Listener listener;

        private Subscription(Listener listener) {
            this.listener = listener;
        }

        private synchronized void notifyListener(int tenantId) {
            if (listener != null) listener.definitionsChanged(tenantId);
        }

        @Override public synchronized void close() {
            listener = null;
            reference.clear();
            LISTENERS.remove(reference);
        }
    }

    @FunctionalInterface interface Listener { void definitionsChanged(int tenantId); }
}
