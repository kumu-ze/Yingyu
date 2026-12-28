package com.connect_screen.shared;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.hardware.display.VirtualDisplay;
import android.os.Bundle;
import android.view.Display;
import android.view.MotionEvent;
import android.view.MotionEventHidden;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.Window;
import android.view.WindowManager;

import dev.rikka.tools.refine.Refine;

/** The physical output only hosts a Presentation. Tasks run on a separate virtual display. */
public final class WiredPresentation extends Presentation implements SurfaceHolder.Callback {
    public interface Session {
        VirtualDisplay create(Surface surface);
        void onReady(VirtualDisplay display);
        void onClosed(VirtualDisplay display);
        void onFailure(Throwable error);
        void sendTouch(MotionEvent event);
    }

    private final Session session;
    private final int width, height;
    private VirtualDisplay display;
    private boolean closed;

    public WiredPresentation(Context context, Display output, int width, int height, Session session) {
        super(context, output, android.R.style.Theme_Material_NoActionBar_Fullscreen);
        this.width = width;
        this.height = height;
        this.session = session;
        setCancelable(false);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SurfaceView canvas = new SurfaceView(getContext());
        canvas.getHolder().setFixedSize(width, height);
        canvas.getHolder().addCallback(this);
        canvas.setOnTouchListener((view, event) -> {
            if (display == null || view.getWidth() <= 0 || view.getHeight() <= 0) return false;
            MotionEvent mapped = MotionEvent.obtain(event);
            try {
                Display target = display.getDisplay();
                if (target == null || !target.isValid()) return false;
                Point size = new Point();
                target.getRealSize(size);
                android.graphics.Matrix matrix = new android.graphics.Matrix();
                matrix.setScale((float) size.x / view.getWidth(), (float) size.y / view.getHeight());
                mapped.transform(matrix);
                MotionEventHidden hidden = Refine.unsafeCast(mapped);
                hidden.setDisplayId(target.getDisplayId());
                session.sendTouch(mapped);
            } catch (Exception | LinkageError failure) {
                android.util.Log.w("ConnectScreen", "外屏触控不可用", failure);
            } finally {
                mapped.recycle();
            }
            return true;
        });
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
        setContentView(canvas);
        window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        if (closed) return;
        try {
            if (display == null) {
                display = session.create(holder.getSurface());
                if (display == null || display.getDisplay() == null) throw new IllegalStateException("副屏创建失败");
                session.onReady(display);
            } else {
                display.setSurface(holder.getSurface());
            }
        } catch (Exception | LinkageError error) {
            dismiss();
            session.onFailure(error);
        }
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {}

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        if (display != null && !closed) {
            try { display.setSurface(null); }
            catch (RuntimeException failure) { android.util.Log.w("ConnectScreen", "外屏已断开", failure); }
        }
    }

    @Override public void dismiss() {
        if (closed) return;
        closed = true;
        VirtualDisplay previous = display;
        display = null;
        try {
            super.dismiss();
        } finally {
            try { session.onClosed(previous); }
            finally {
                if (previous != null) {
                    try { previous.release(); }
                    catch (RuntimeException failure) { android.util.Log.w("ConnectScreen", "释放副屏失败", failure); }
                }
            }
        }
    }
}
