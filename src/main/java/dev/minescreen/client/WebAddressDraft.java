package dev.minescreen.client;

import java.util.concurrent.TimeUnit;

/** Separates typed text from browser redirects, including during a widget rebuild. */
final class WebAddressDraft {
    private String synced = "";
    private String pending;
    private long deadline;
    private int tab = -1;

    static String normalize(String value) {
        String trimmed = value.trim();
        if (trimmed.equalsIgnoreCase("about:blank") || trimmed.equalsIgnoreCase("about://blank")) {
            return "about:blank";
        }
        return !trimmed.isEmpty() && !trimmed.contains("://") ? "https://" + trimmed : trimmed;
    }

    void sync(String address) {
        synced = address;
        pending = null;
    }

    void navigating(String url, long now) {
        synced = pending = url;
        deadline = now + TimeUnit.SECONDS.toNanos(3);
    }

    void detach() {
        tab = -1;
    }

    int tab() {
        return tab;
    }

    boolean accept(String value, boolean focused, boolean force, String url, int active, long now) {
        if (!force && (focused || !synced.equals(value))) {
            return false;
        }
        if (url == null || url.isBlank() || url.equalsIgnoreCase("about:blank")) {
            // Retry next tick until a newly-created MCEF tab exposes its real URL.
            return false;
        }
        if (!force && pending != null && !pending.equals(url) && now - deadline < 0) {
            return false;
        }
        sync(url);
        tab = active;
        return true;
    }

    static int firstVisible(int active, int count, int slots) {
        return Math.clamp(active - slots / 2, 0, Math.max(0, count - slots));
    }
}
