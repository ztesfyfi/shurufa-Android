package com.ztesfyfi.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** One-character ink canvas. Each completed pen stroke triggers offline recognition. */
public final class HandwritingCanvasView extends View {
    public interface Listener {
        void onInkChanged(float[][] strokes, float width, float height);
    }

    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<List<PointF>> strokes = new ArrayList<>();
    private List<PointF> active;
    private Listener listener;

    public HandwritingCanvasView(Context context) {
        super(context);
        setBackgroundColor(Color.WHITE);
        ink.setColor(Color.rgb(35, 38, 44));
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(7f);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        hint.setColor(Color.rgb(220, 224, 230));
        hint.setStyle(Paint.Style.STROKE);
        hint.setStrokeWidth(1.5f);
        setFocusable(true);
    }

    public void setListener(Listener value) { listener = value; }

    public void clearInk() {
        strokes.clear();
        active = null;
        invalidate();
        notifyInk();
    }

    public void undoStroke() {
        if (!strokes.isEmpty()) strokes.remove(strokes.size() - 1);
        active = null;
        invalidate();
        notifyInk();
    }

    private void notifyInk() {
        if (listener == null || getWidth() <= 0 || getHeight() <= 0) return;
        float[][] data = new float[strokes.size()][];
        for (int i = 0; i < strokes.size(); i++) {
            List<PointF> points = strokes.get(i);
            float[] values = new float[points.size() * 2];
            for (int p = 0; p < points.size(); p++) {
                values[p * 2] = points.get(p).x;
                values[p * 2 + 1] = points.get(p).y;
            }
            data[i] = values;
        }
        listener.onInkChanged(data, getWidth(), getHeight());
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float inset = 18f;
        canvas.drawLine(inset, getHeight() / 2f, getWidth() - inset, getHeight() / 2f, hint);
        canvas.drawLine(getWidth() / 2f, inset, getWidth() / 2f, getHeight() - inset, hint);
        for (List<PointF> stroke : strokes) {
            if (stroke.isEmpty()) continue;
            Path path = new Path();
            path.moveTo(stroke.get(0).x, stroke.get(0).y);
            for (int i = 1; i < stroke.size(); i++) path.lineTo(stroke.get(i).x, stroke.get(i).y);
            canvas.drawPath(path, ink);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = Math.max(0, Math.min(getWidth(), event.getX()));
        float y = Math.max(0, Math.min(getHeight(), event.getY()));
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                active = new ArrayList<>();
                active.add(new PointF(x, y));
                strokes.add(active);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (active != null) {
                    for (int i = 0; i < event.getHistorySize(); i++) {
                        active.add(new PointF(event.getHistoricalX(i), event.getHistoricalY(i)));
                    }
                    active.add(new PointF(x, y));
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (active != null) {
                    active.add(new PointF(x, y));
                    active = null;
                    invalidate();
                    notifyInk();
                }
                return true;
            default:
                return true;
        }
    }
}
