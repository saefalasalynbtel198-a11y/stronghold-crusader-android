package io.github.saefalasalynbtel198.shcport.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import io.github.saefalasalynbtel198.shcport.core.OverlaySettings;
import io.github.saefalasalynbtel198.shcport.core.PerfSnapshot;

/**
 * The Performance overlay panel: text and an optional FPS graph on a semi-transparent dark background, in a corner
 * of the game area. It never takes a touch ({@link #dispatchTouchEvent} returns false), so every touch reaches the
 * game surface underneath unchanged. Updated at most once a second; no drawing loop of its own.
 */
final class PerformanceOverlayView extends LinearLayout {
    static final int GOOD = 0xff7ee081, FAIR = 0xffffd166, POOR = 0xffff6b6b, TEXT = 0xffe8e8e8;

    private final TextView text;
    private final Graph graph;
    private final GradientDrawable bg = new GradientDrawable();
    private OverlaySettings settings = OverlaySettings.DEFAULTS;

    PerformanceOverlayView(Context c) {
        super(c);
        setOrientation(VERTICAL);
        setClickable(false);
        setFocusable(false);
        setLongClickable(false);
        int pad = dp(6);
        setPadding(pad, pad / 2, pad, pad / 2);
        bg.setCornerRadius(dp(6));
        setBackground(bg);
        text = new TextView(c);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        text.setTextColor(TEXT);
        text.setIncludeFontPadding(false);
        text.setClickable(false);
        text.setFocusable(false);
        addView(text, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        graph = new Graph(c);
        addView(graph, new LayoutParams(dp(150), dp(28)));
        setVisibility(GONE);
    }

    /** Touches always go to the game below: the overlay is display only. */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) { return false; }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) { return false; }

    void apply(OverlaySettings s) {
        settings = s;
        bg.setColor(Color.argb(Math.round(s.opacity * 2.55f), 8, 8, 10));
        graph.setVisibility(s.graph ? VISIBLE : GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                (s.corner.top() ? Gravity.TOP : Gravity.BOTTOM) | (s.corner.left() ? Gravity.START : Gravity.END));
        int m = dp(8);
        lp.setMargins(m, m, m, m);
        setLayoutParams(lp);
    }

    void show(PerfSnapshot p) {
        List<String> lines = settings.detailed ? p.detailed() : p.compact();
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) b.append('\n');
            int start = b.length();
            b.append(lines.get(i));
            int color = i == 0 ? levelColor(p.level()) : lines.get(i).contains("THROTTLING") || lines.get(i).contains("THERMAL")
                    || lines.get(i).contains("error") ? POOR : TEXT;
            b.setSpan(new ForegroundColorSpan(color), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text.setText(b);
        if (settings.graph) graph.set(p.frames == null ? null : p.frames.history);
    }

    static int levelColor(PerfSnapshot.Level l) {
        switch (l) {
            case GOOD: return GOOD;
            case FAIR: return FAIR;
            case POOR: return POOR;
            default: return TEXT;
        }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Game FPS of the last 60 s, one bar per second (30 and 60 fps marked). */
    static final class Graph extends View {
        private final Paint bar = new Paint(), line = new Paint();
        private int[] values;

        Graph(Context c) {
            super(c);
            line.setColor(0x55ffffff);
            line.setStrokeWidth(1);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) { return false; }

        void set(int[] v) {
            values = v;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            float top = 60f;
            c.drawLine(0, h - h * 30 / top, w, h - h * 30 / top, line);
            if (values == null || values.length == 0) return;
            float bw = (float) w / values.length;
            for (int i = 0; i < values.length; i++) {
                int v = values[i];
                bar.setColor(levelColor(PerfSnapshot.fpsLevel(v)));
                float bh = Math.min(h, h * v / top);
                c.drawRect(i * bw, h - bh, (i + 1) * bw - 1, h, bar);
            }
        }
    }
}
