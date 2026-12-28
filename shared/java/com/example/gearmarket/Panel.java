package com.example.gearmarket;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;

/** Draws the floating screen and handles pointing and clicking. */
final class Panel {
    static final int SIZE = 1024;
    private static final int ROWS = 5, TOP = 140, ROW_H = 140;
    private static final int PREV = ROWS, NEXT = ROWS + 1;

    private final Store store;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int page, hover = -1, armed = -1;
    private float cursorX = -1, cursorY = -1;

    Panel(Store store) {
        this.store = store;
    }

    /** u,v are 0..1 on the panel, or negative when the controller points elsewhere. */
    boolean point(float u, float v, boolean click) {
        float x = u < 0 ? -1 : u * SIZE, y = v < 0 ? -1 : v * SIZE;
        boolean moved = Math.abs(x - cursorX) > 2 || Math.abs(y - cursorY) > 2;
        if (moved) {
            cursorX = x;
            cursorY = y;
            hover = hit(x, y);
        }
        if (click) click();
        return moved || click;
    }

    private int hit(float x, float y) {
        if (x < 0 || y < TOP) return -1;
        int row = (int) ((y - TOP) / ROW_H);
        if (row < ROWS) return page * ROWS + row < store.games.size() ? row : -1;
        if (y > 850 && y < 930) return x < SIZE / 2 ? PREV : NEXT;
        return -1;
    }

    // First click selects a game, second click installs it.
    private void click() {
        if (store.busy || hover < 0) {
            armed = -1;
            return;
        }
        int pages = Math.max(1, (store.games.size() + ROWS - 1) / ROWS);
        if (hover == PREV || hover == NEXT) {
            page = (page + (hover == NEXT ? 1 : pages - 1)) % pages;
            armed = -1;
            return;
        }
        int index = page * ROWS + hover;
        if (armed == index) {
            armed = -1;
            store.install(store.games.get(index));
        } else {
            armed = index;
            store.say("Click again to install " + store.games.get(index).title);
        }
    }

    void draw(Canvas c) {
        c.drawColor(Color.rgb(20, 24, 34));
        line(c, "Gear Market", 40, 90, 64, Color.WHITE);
        for (int row = 0; row < ROWS; row++) {
            int index = page * ROWS + row;
            if (index >= store.games.size()) break;
            Store.Game g = store.games.get(index);
            float y = TOP + row * ROW_H;
            box(c, 30, y + 6, SIZE - 30, y + ROW_H - 6,
                    index == armed ? Color.rgb(40, 130, 80)
                            : row == hover ? Color.rgb(60, 90, 160) : Color.rgb(40, 46, 62));
            line(c, g.title, 60, y + 62, 44, Color.WHITE);
            String note = store.isInstalled(g) ? "Installed. " + g.description : g.description;
            line(c, note, 60, y + 110, 30, Color.LTGRAY);
        }
        box(c, 30, 855, 492, 925, hover == PREV ? Color.rgb(60, 90, 160) : Color.rgb(40, 46, 62));
        box(c, 532, 855, 994, 925, hover == NEXT ? Color.rgb(60, 90, 160) : Color.rgb(40, 46, 62));
        line(c, "Previous", 180, 903, 40, Color.WHITE);
        line(c, "Next", 720, 903, 40, Color.WHITE);
        line(c, store.status, 40, 985, 34, Color.YELLOW);
        if (cursorX >= 0) {
            fill.setColor(Color.WHITE);
            c.drawCircle(cursorX, cursorY, 12, fill);
        }
    }

    private void box(Canvas c, float l, float t, float r, float b, int color) {
        fill.setColor(color);
        c.drawRoundRect(new RectF(l, t, r, b), 18, 18, fill);
    }

    private void line(Canvas c, String s, float x, float y, float size, int color) {
        text.setTextSize(size);
        text.setColor(color);
        CharSequence fitted = TextUtils.ellipsize(s, text, SIZE - x - 40, TextUtils.TruncateAt.END);
        c.drawText(fitted, 0, fitted.length(), x, y, text);
    }
}
