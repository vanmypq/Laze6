package com.vanmypq.laze;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;

/** Lớp phủ toàn màn hình: chấm laze (giữ ngón tay) + vẽ chú thích (nét cũ lưu trong bitmap cho nhẹ máy). */
public class OverlayView extends View {

    public interface Host {
        /** Chế độ Laze: thao tác nhanh (chạm/vuốt) được phát lại xuống ứng dụng bên dưới. */
        void onReplay(ArrayList<float[]> pts, long durationMs);
        /** Giữ ngón tay khi đang dùng bút/dạ quang → yêu cầu chuyển sang tẩy (service cập nhật nút). */
        void onModeRequest(int newMode);
        /** Kích thước màn hình đổi (xoay ngang/dọc). */
        void onViewSizeChanged();
        /** Chấm laze hiện/ẩn (service đổi biểu tượng 👆 ⇄ 🔴). */
        void onLaserShown(boolean on);
    }

    public static final int PASS = 0, LASER = 1, PEN = 2, HILITE = 3, ERASER = 4;

    private static class Stroke {
        final Path path = new Path();
        final ArrayList<float[]> pts = new ArrayList<>();
        int color;
        float width;
        boolean hl;

        /** Thay nét bằng đường gấp khúc đã nhận dạng (hình khép kín nếu điểm cuối = điểm đầu); rải điểm để tẩy trúng được. */
        void setPolyline(ArrayList<float[]> poly, float step) {
            path.reset();
            pts.clear();
            float[] a = poly.get(0);
            path.moveTo(a[0], a[1]);
            pts.add(new float[]{a[0], a[1]});
            for (int i = 1; i < poly.size(); i++) {
                float[] pr = poly.get(i - 1), b = poly.get(i);
                path.lineTo(b[0], b[1]);
                float d = (float) Math.hypot(b[0] - pr[0], b[1] - pr[1]);
                int k = (int) (d / step);
                for (int t = 1; t <= k; t++) {
                    float f = t / (float) (k + 1);
                    pts.add(new float[]{pr[0] + (b[0] - pr[0]) * f, pr[1] + (b[1] - pr[1]) * f});
                }
                pts.add(new float[]{b[0], b[1]});
            }
            float[] z = poly.get(poly.size() - 1);
            if (poly.size() > 2 && Math.hypot(z[0] - a[0], z[1] - a[1]) < 1f) path.close();
        }

        void add(float x, float y) {
            if (pts.isEmpty()) {
                path.moveTo(x, y);
            } else {
                float[] l = pts.get(pts.size() - 1);
                path.quadTo(l[0], l[1], (x + l[0]) / 2f, (y + l[1]) / 2f);
            }
            pts.add(new float[]{x, y});
        }
    }

    private static final long LONG_PRESS_MS = 350;   // giữ để hiện laze
    private static final long HOLD_ERASE_MS = 600;   // giữ để chuyển sang tẩy
    private static final long SNAP_HOLD_MS = 450;    // vẽ xong giữ yên để bắt thẳng/nhận dạng hình

    public Host host;
    private boolean snapped = false;
    private float snapX, snapY;
    private int revertTo = -1; // công cụ vẽ trước khi tự chuyển sang tẩy (giữ ngón tay)
    private int mode = PASS;
    public int color = 0xFFE53935;
    public float width;

    private final ArrayList<Stroke> strokes = new ArrayList<>();
    private Stroke cur;
    private Bitmap cache;
    private Canvas cacheCanvas;

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint laserPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int slop;
    private final float laserR;

    // laze
    private boolean laserOn = false;
    private float lx, ly;
    private final ArrayList<float[]> replayPts = new ArrayList<>();
    private long downTime;
    private boolean moved;
    private float downX, downY;

    private final Runnable longPress = new Runnable() {
        @Override public void run() {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            setLaser(true);
            invLaser();
        }
    };

    // giữ khi vẽ → tẩy
    private final Runnable holdToErase = new Runnable() {
        @Override public void run() {
            if (moved || (mode != PEN && mode != HILITE)) return;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            revertTo = mode; // nhớ bút/dạ quang để quay lại khi nhấc tay
            if (host != null) host.onModeRequest(ERASER); // service gọi setMode(ERASER): hủy nét đang vẽ, cập nhật nút
            else setMode(ERASER);
            eraseAt(downX, downY);
            invalidate();
        }
    };

    // vẽ nét rồi giữ yên → nhận dạng đường thẳng / hình
    private final Runnable holdToSnap = new Runnable() {
        @Override public void run() {
            if (cur == null || snapped || !moved) return;
            ArrayList<float[]> poly = ShapeRecognizer.recognize(cur.pts, density);
            if (poly == null) return;
            cur.setPolyline(poly, 8 * density);
            snapped = true;
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            invalidate();
        }
    };

    public OverlayView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        laserR = 26 * density;
        width = 3 * density; // mặc định nét S
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        laserPaint.setStyle(Paint.Style.FILL);
        laserPaint.setShader(new RadialGradient(0, 0, laserR,
                new int[]{0xFFFFFFFF, 0xFFFF1010, 0x00FF0000},
                new float[]{0f, 0.38f, 1f}, Shader.TileMode.CLAMP));
    }

    public int getMode() { return mode; }

    public void setMode(int m) {
        mode = m;
        removeCallbacks(longPress);
        removeCallbacks(holdToErase);
        removeCallbacks(holdToSnap);
        snapped = false;
        setLaser(false);
        cur = null;
        invalidate();
    }

    public void undo() {
        if (!strokes.isEmpty()) {
            strokes.remove(strokes.size() - 1);
            rebuildCache();
            invalidate();
        }
    }

    public void clearAll() {
        strokes.clear();
        cur = null;
        rebuildCache();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w > 0 && h > 0) {
            if (cache != null) cache.recycle();
            cache = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            cacheCanvas = new Canvas(cache);
            rebuildCache();
        }
        if (host != null) host.onViewSizeChanged();
    }

    private void rebuildCache() {
        if (cache == null) return;
        cache.eraseColor(0);
        for (Stroke s : strokes) drawStroke(cacheCanvas, s);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (cache != null) c.drawBitmap(cache, 0, 0, null);
        if (cur != null) drawStroke(c, cur);
        if (laserOn) {
            c.save();
            c.translate(lx, ly);
            c.drawCircle(0, 0, laserR, laserPaint);
            c.restore();
        }
    }

    private void drawStroke(Canvas c, Stroke s) {
        float w = s.hl ? s.width * 3f : s.width;
        int a = s.hl ? 100 : 255;
        if (s.pts.size() == 1) {
            dotPaint.setColor(s.color);
            dotPaint.setAlpha(a);
            float[] p = s.pts.get(0);
            c.drawCircle(p[0], p[1], w / 2f, dotPaint);
        } else {
            strokePaint.setColor(s.color);
            strokePaint.setAlpha(a);
            strokePaint.setStrokeWidth(w);
            c.drawPath(s.path, strokePaint);
        }
    }

    private void setLaser(boolean on) {
        if (laserOn == on) return;
        laserOn = on;
        if (host != null) host.onLaserShown(on);
    }

    private void invLaser() {
        int r = (int) (laserR + 4);
        invalidate((int) lx - r, (int) ly - r, (int) lx + r, (int) ly + r);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (mode) {
            case LASER: return touchLaser(e, x, y);
            case PEN:
            case HILITE: return touchDraw(e, x, y);
            case ERASER: return touchErase(e, x, y);
            default: return false;
        }
    }

    private boolean touchLaser(MotionEvent e, float x, float y) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setLaser(false);
                lx = downX = x;
                ly = downY = y;
                downTime = e.getEventTime();
                moved = false;
                replayPts.clear();
                replayPts.add(new float[]{x, y});
                postDelayed(longPress, LONG_PRESS_MS);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (laserOn) {
                    invLaser();
                    lx = x;
                    ly = y;
                    invLaser();
                } else {
                    replayPts.add(new float[]{x, y});
                    if (!moved && Math.hypot(x - downX, y - downY) > slop) {
                        moved = true;
                        removeCallbacks(longPress);
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (laserOn) {
                    invLaser();
                    setLaser(false);      // thả tay là ẩn chấm laze ngay, nút về 👆
                } else if (host != null) {
                    replayPts.add(new float[]{x, y});
                    host.onReplay(new ArrayList<>(replayPts), e.getEventTime() - downTime);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (laserOn) {
                    invLaser();
                    setLaser(false);
                }
                return true;
        }
        return true;
    }

    private boolean touchDraw(MotionEvent e, float x, float y) {
        float pad = (mode == HILITE ? width * 3f : width) + 6 * density;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                moved = false;
                snapped = false;
                removeCallbacks(holdToSnap);
                cur = new Stroke();
                cur.color = color;
                cur.width = width;
                cur.hl = (mode == HILITE);
                cur.add(x, y);
                postDelayed(holdToErase, HOLD_ERASE_MS);
                invalidate((int) (x - pad), (int) (y - pad), (int) (x + pad), (int) (y + pad));
                return true;
            case MotionEvent.ACTION_MOVE:
                if (cur != null) {
                    if (snapped) return true; // đã bắt hình: giữ nguyên hình cho tới khi nhấc tay
                    if (!moved && Math.hypot(x - downX, y - downY) > slop) {
                        moved = true;
                        removeCallbacks(holdToErase);
                        snapX = x;
                        snapY = y;
                        postDelayed(holdToSnap, SNAP_HOLD_MS);
                    } else if (moved && Math.hypot(x - snapX, y - snapY) > slop * 1.5f) {
                        snapX = x;
                        snapY = y;
                        removeCallbacks(holdToSnap);
                        postDelayed(holdToSnap, SNAP_HOLD_MS);
                    }
                    float[] last = cur.pts.get(cur.pts.size() - 1);
                    float minX = Math.min(last[0], x), maxX = Math.max(last[0], x);
                    float minY = Math.min(last[1], y), maxY = Math.max(last[1], y);
                    for (int i = 0; i < e.getHistorySize(); i++) {
                        float hx = e.getHistoricalX(i), hy = e.getHistoricalY(i);
                        cur.add(hx, hy);
                        minX = Math.min(minX, hx); maxX = Math.max(maxX, hx);
                        minY = Math.min(minY, hy); maxY = Math.max(maxY, hy);
                    }
                    cur.add(x, y);
                    invalidate((int) (minX - pad), (int) (minY - pad), (int) (maxX + pad), (int) (maxY + pad));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(holdToErase);
                removeCallbacks(holdToSnap);
                if (cur != null) {
                    strokes.add(cur);
                    if (cacheCanvas != null) drawStroke(cacheCanvas, cur);
                    cur = null;
                    snapped = false;
                    invalidate();
                }
                return true;
        }
        return true;
    }

    private boolean touchErase(MotionEvent e, float x, float y) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN || a == MotionEvent.ACTION_MOVE) {
            if (eraseAt(x, y)) invalidate();
        } else if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && revertTo != -1) {
            int back = revertTo;   // nhấc tay: quay lại công cụ vẽ trước đó
            revertTo = -1;
            if (host != null) host.onModeRequest(back);
            else setMode(back);
        }
        return true;
    }

    private boolean eraseAt(float x, float y) {
        float r = 20 * density;
        boolean changed = false;
        for (int i = strokes.size() - 1; i >= 0; i--) {
            Stroke s = strokes.get(i);
            float rr = r + (s.hl ? s.width * 1.5f : s.width / 2f);
            for (float[] p : s.pts) {
                if (Math.hypot(p[0] - x, p[1] - y) <= rr) {
                    strokes.remove(i);
                    changed = true;
                    break;
                }
            }
        }
        if (changed) rebuildCache();
        return changed;
    }
}
