package erekirassistant.ui;

import arc.util.Time;
import mindustry.Vars;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Serialized toast notification queue so bot alerts and status messages never overlap on screen.
 */
public final class BotToast {
    private static final int MAX_QUEUE = 6;
    private static final Deque<Entry> queue = new ArrayDeque<>();
    private static float activeRemainingSec = 0f;
    private static String activeText = null;

    private record Entry(String text, float durationSec) {}

    private BotToast() {}

    public static void show(String text, float durationSec) {
        if (text == null || text.isBlank() || Vars.ui == null) return;
        float dur = Math.max(1.2f, durationSec);

        if (activeRemainingSec > 0.35f && text.equals(activeText)) {
            return;
        }
        for (Entry e : queue) {
            if (text.equals(e.text)) return;
        }

        if (activeRemainingSec <= 0f && queue.isEmpty()) {
            displayNow(text, dur);
            return;
        }

        if (queue.size() >= MAX_QUEUE) {
            queue.pollFirst();
        }
        queue.addLast(new Entry(text, dur));
    }

    public static void update() {
        if (activeRemainingSec > 0f) {
            activeRemainingSec -= Math.min(0.1f, Time.delta / 60f);
            if (activeRemainingSec <= 0f) {
                activeRemainingSec = 0f;
                activeText = null;
            }
        }
        if (activeRemainingSec <= 0f && !queue.isEmpty() && Vars.ui != null) {
            Entry next = queue.pollFirst();
            if (next != null) {
                float dur = queue.size() >= 2 ? Math.min(next.durationSec, 3.0f) : next.durationSec;
                displayNow(next.text, dur);
            }
        }
    }

    public static void clear() {
        queue.clear();
        activeRemainingSec = 0f;
        activeText = null;
    }

    private static void displayNow(String text, float durationSec) {
        if (Vars.ui == null) return;
        Vars.ui.showInfoToast(text, durationSec);
        activeText = text;
        activeRemainingSec = durationSec + 0.25f;
    }
}
