package com.example.gearmarket;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;

/** The floating screen: first a keyboard for the list address, then the app list. */
final class Panel {
    static final int SIZE = 1024;
    private static final int ROWS = 5;
    private static final String[] KEYS = {
            "1234567890", "qwertyuiop", "asdfghjkl-", "zxcvbnm_./", ":?=&%~+#@,"};
    private static final int IDLE = Color.rgb(40, 46, 62);
    private static final int HOVER = Color.rgb(60, 90, 160);
    private static final int ARMED = Color.rgb(40, 130, 80);

    private static final class Button {
        RectF box;
        String action, label, note;
    }

    private final Store store;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<Button> buttons = new ArrayList<>();
    private final StringBuilder url;
    private boolean editing = true, shift;
    private int page, seenList;
    private String armed = "", hover = "";
    private float cursorX = -1, cursorY = -1;

    Panel(Store store) {
        this.store = store;
        url = new StringBuilder(store.savedUrl());
        seenList = store.listVersion;
        build();
    }

    /** u,v are 0..1 on the panel, or negative when the controller points elsewhere. */
    boolean point(float u, float v, boolean click) {
        float x = u < 0 ? -1 : u * SIZE, y = v < 0 ? -1 : v * SIZE;
        boolean changed = Math.abs(x - cursorX) > 2 || Math.abs(y - cursorY) > 2;
        if (changed) {
            cursorX = x;
            cursorY = y;
            hover = hit(x, y);
        }
        if (click) {
            click(hit(x, y));
            build();
            changed = true;
        }
        return changed;
    }

    private String hit(float x, float y) {
        for (Button b : buttons) {
            if (b.box.contains(x, y)) return b.action;
        }
        return "";
    }

    private void click(String action) {
        if (action.isEmpty() || store.busy) return;
        if (action.startsWith("app:")) {
            // First click selects, second click installs.
            int index = Integer.parseInt(action.substring(4));
            if (armed.equals(action)) {
                armed = "";
                store.install(store.games.get(index));
            } else {
                armed = action;
                store.say("Click again to install " + store.games.get(index).title);
            }
            return;
        }
        armed = "";
        if (action.startsWith("type:")) {
            if (url.length() < 500) url.append(action.substring(5));
            shift = false;
        } else if (action.equals("shift")) {
            shift = !shift;
        } else if (action.equals("delete")) {
            if (url.length() > 0) url.setLength(url.length() - 1);
        } else if (action.equals("clear")) {
            url.setLength(0);
        } else if (action.equals("paste")) {
            String pasted = store.clipboardText();
            if (pasted.isEmpty()) {
                store.say("Nothing to paste. Copy the address on the phone first");
            } else {
                url.setLength(0);
                url.append(pasted);
            }
        } else if (action.equals("load")) {
            store.load(url.toString().trim());
        } else if (action.equals("change")) {
            editing = true;
        } else if (action.equals("back")) {
            editing = false;
        } else if (action.equals("prev") || action.equals("next")) {
            int pages = Math.max(1, (store.games.size() + ROWS - 1) / ROWS);
            page = (page + (action.equals("next") ? 1 : pages - 1)) % pages;
        }
    }

    private Button add(String action, String label, float left, float top, float right, float bottom) {
        Button b = new Button();
        b.action = action;
        b.label = label;
        b.box = new RectF(left, top, right, bottom);
        buttons.add(b);
        return b;
    }

    private void build() {
        buttons.clear();
        if (editing) {
            for (int row = 0; row < KEYS.length; row++) {
                for (int col = 0; col < KEYS[row].length(); col++) {
                    String key = KEYS[row].substring(col, col + 1);
                    if (shift) key = key.toUpperCase();
                    float x = 32 + col * 96, y = 270 + row * 88;
                    add("type:" + key, key, x, y, x + 88, y + 80);
                }
            }
            add("shift", shift ? "SHIFT" : "Shift", 32, 710, 212, 790);
            add("type:https://", "https://", 222, 710, 422, 790);
            add("type:.com/", ".com/", 432, 710, 582, 790);
            add("type:.json", ".json", 592, 710, 742, 790);
            add("type:raw.githubusercontent.com/", "GitHub raw", 752, 710, 992, 790);
            add("paste", "Paste", 32, 805, 262, 890);
            add("delete", "Delete", 272, 805, 502, 890);
            add("clear", "Clear", 512, 805, 742, 890);
            add("load", "Load", 752, 805, 992, 890);
            if (!store.games.isEmpty()) add("back", "Back", 792, 30, 992, 110);
        } else {
            for (int row = 0; row < ROWS; row++) {
                int index = page * ROWS + row;
                if (index >= store.games.size()) break;
                Store.Game g = store.games.get(index);
                float y = 140 + row * 140;
                Button b = add("app:" + index, g.title, 30, y + 6, 994, y + 134);
                b.note = store.isInstalled(g) ? "Installed. " + g.description : g.description;
            }
            add("prev", "Previous", 30, 855, 340, 925);
            add("change", "Change list", 357, 855, 667, 925);
            add("next", "Next", 684, 855, 994, 925);
        }
    }

    void draw(Canvas c) {
        if (seenList != store.listVersion) {   // a new list has arrived
            seenList = store.listVersion;
            editing = false;
            page = 0;
            armed = "";
        }
        build();
        c.drawColor(Color.rgb(20, 24, 34));
        line(c, "Gear Market", 40, 90, 64, Color.WHITE, SIZE - 40);
        if (editing) {
            line(c, "Address of your app list (JSON)", 40, 160, 34, Color.LTGRAY, SIZE - 40);
            box(c, new RectF(30, 180, 994, 250), Color.BLACK);
            text.setTextSize(34);
            text.setColor(Color.WHITE);
            CharSequence shown = TextUtils.ellipsize(url + "_", text, 930, TextUtils.TruncateAt.START);
            c.drawText(shown, 0, shown.length(), 46, 227, text);
        }
        for (Button b : buttons) {
            boolean app = b.action.startsWith("app:");
            box(c, b.box, b.action.equals(armed) ? ARMED : b.action.equals(hover) ? HOVER : IDLE);
            if (app) {
                line(c, b.label, 60, b.box.top + 56, 44, Color.WHITE, 960);
                line(c, b.note, 60, b.box.top + 104, 30, Color.LTGRAY, 960);
            } else {
                text.setTextSize(36);
                text.setColor(Color.WHITE);
                float width = text.measureText(b.label);
                c.drawText(b.label, b.box.centerX() - width / 2, b.box.centerY() + 13, text);
            }
        }
        line(c, store.status, 40, 985, 34, Color.YELLOW, SIZE - 40);
        if (cursorX >= 0) {
            fill.setColor(Color.WHITE);
            c.drawCircle(cursorX, cursorY, 12, fill);
        }
    }

    private void box(Canvas c, RectF r, int color) {
        fill.setColor(color);
        c.drawRoundRect(r, 14, 14, fill);
    }

    private void line(Canvas c, String s, float x, float y, float size, int color, float right) {
        text.setTextSize(size);
        text.setColor(color);
        CharSequence fitted = TextUtils.ellipsize(s, text, right - x, TextUtils.TruncateAt.END);
        c.drawText(fitted, 0, fitted.length(), x, y, text);
    }
}
