package com.notonotes.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A transparent note layer. Paths use density-independent document coordinates. */
final class InkPad extends View {
    private static final class Stroke {
        final Path path = new Path();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Stroke(int color, float width) {
            paint.setColor(color);
            if (color == 0) paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(width);
        }
    }

    private final ArrayList<Stroke> strokes = new ArrayList<>();
    private final Consumer<byte[]> save;
    private final float density;
    private final ByteBuffer pair = ByteBuffer.allocate(8);
    private final ByteArrayOutputStream recording = new ByteArrayOutputStream();
    private Stroke current;
    private int pointer;
    private float bottom;
    private float horizontalScale() {
        return Math.max(1, getWidth()) / 360f;
    }

    private void updateExtent() {
        if (getParent() instanceof View sheet)
            sheet.setMinimumHeight((int) Math.ceil((bottom + 3) * density));
    }

    boolean drawing;
    boolean erasing;
    int eraserWidth = 12;
    int color;
    int width;

    InkPad(Context context, Consumer<byte[]> save) {
        super(context);
        this.save = save;
        density = getResources().getDisplayMetrics().density;
        setContentDescription(context.getString(R.string.cd_note_drawing));
    }

    void restore(List<byte[]> stored) {
        ArrayList<Stroke> loaded = new ArrayList<>();
        for (byte[] bytes : stored) {
            ByteBuffer data = ByteBuffer.wrap(bytes);
            Stroke stroke = new Stroke(data.getInt(), data.getFloat());
            float x = data.getFloat();
            float y = data.getFloat();
            stroke.path.moveTo(x, y);
            stroke.path.lineTo(x + 0.01f, y);
            bottom = Math.max(bottom, y);
            while (data.hasRemaining()) {
                float nextX = data.getFloat();
                float nextY = data.getFloat();
                stroke.path.lineTo(nextX, nextY);
                bottom = Math.max(bottom, nextY);
            }
            loaded.add(stroke);
        }
        strokes.addAll(0, loaded);
        updateExtent();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.saveLayer(null, null);
        canvas.scale(horizontalScale(), density);
        for (Stroke stroke : strokes) canvas.drawPath(stroke.path, stroke.paint);
        if (current != null)
            canvas.drawPath(current.path, current.paint);
        canvas.restore();
    }

    private void point(float px, float py, boolean first) {
        float x = px / horizontalScale();
        float y = py / density;
        bottom = Math.max(bottom, y);
        if (first)
            current.path.moveTo(x, y);
        current.path.lineTo(first ? x + 0.01f : x, y);
        pair.clear();
        pair.putFloat(x).putFloat(y);
        recording.write(pair.array(), 0, 8);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!drawing)
            return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            pointer = event.getPointerId(0);
            recording.reset();
            pair.clear();
            int ink = erasing ? 0 : color;
            int diameter = erasing ? eraserWidth : width;
            pair.putInt(ink).putFloat(diameter);
            recording.write(pair.array(), 0, 8);
            current = new Stroke(ink, diameter);
            point(event.getX(), event.getY(), true);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            current = null;
            getParent().requestDisallowInterceptTouchEvent(false);
        } else if (current != null) {
            int index = event.findPointerIndex(pointer);
            if (index < 0)
                return true;
            if (action == MotionEvent.ACTION_MOVE) {
                for (int i = 0; i < event.getHistorySize(); i++)
                    point(event.getHistoricalX(index, i), event.getHistoricalY(index, i), false);
                point(event.getX(index), event.getY(index), false);
            } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                && event.getActionIndex() == index) {
                point(event.getX(index), event.getY(index), false);
                strokes.add(current);
                updateExtent();
                save.accept(recording.toByteArray());
                current = null;
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        invalidate();
        return true;
    }
}
