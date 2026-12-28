package com.example.gearmarket;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

/** Flat phone screen. Also lets you test installs without the headset. */
public class SetupActivity extends Activity {
    private TextView status;
    private Store store;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            status.setText((Store.shizukuReady() ? "Shizuku: ready\n" : "Shizuku: not ready\n")
                    + store.status);
            status.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = Store.get(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setPadding(32, 32, 32, 32);
        column.addView(status);

        add(column, "1. Allow Shizuku", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Shizuku.pingBinder()) {
                    store.say("Open the Shizuku app and start it first");
                } else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    Shizuku.requestPermission(1);
                }
            }
        });
        add(column, "2. Enter VR", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(SetupActivity.this, VrActivity.class));
            }
        });
        for (final Store.Game g : store.games) {
            add(column, "Install " + g.title, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    store.install(g);
                }
            });
        }

        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        setContentView(scroll);
    }

    private void add(LinearLayout column, String text, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(click);
        column.addView(b);
    }

    @Override
    protected void onResume() {
        super.onResume();
        status.post(refresh);
    }

    @Override
    protected void onPause() {
        status.removeCallbacks(refresh);
        super.onPause();
    }
}
