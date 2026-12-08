package com.vanmypq.laze;

import java.util.ArrayList;

/**
 * Nhận dạng nét vẽ tay (kiểu QuickShape): đường thẳng, tam giác, tứ giác, hình chữ nhật/vuông,
 * đa giác nhỏ (tới 8 cạnh), hình tròn/elip. Trả về dãy điểm đã "làm đẹp" (hình khép kín có điểm cuối = điểm đầu),
 * hoặc null nếu không nhận ra.
 */
final class ShapeRecognizer {
    private ShapeRecognizer() { }

    static ArrayList<float[]> recognize(ArrayList<float[]> in, float dp) {
        if (in == null || in.size() < 5) return null;
        ArrayList<float[]> p = new ArrayList<>();
        for (float[] q : in) {
            if (p.isEmpty() || dist(p.get(p.size() - 1), q) >= 1f) p.add(q);
        }
        if (p.size() < 5) return null;
        float len = 0;
        for (int i = 1; i < p.size(); i++) len += dist(p.get(i - 1), p.get(i));
        if (len < 40 * dp) return null;

        float[] s = p.get(0), e = p.get(p.size() - 1);
        if (dist(s, e) > 0.22f * len) return line(p, s, e, len, dp);
        return closed(p, len, dp);
    }

    // ---------------------------------------------------------------- đường thẳng
    private static ArrayList<float[]> line(ArrayList<float[]> p, float[] s, float[] e, float len, float dp) {
        float chord = dist(s, e);
        if (chord < 30 * dp || len > chord * 1.6f) return null;
        float maxDev = 0;
        for (float[] q : p) maxDev = Math.max(maxDev, distToLine(q, s, e));
        if (maxDev > Math.max(0.08f * chord, 4 * dp)) return null;

        float x1 = s[0], y1 = s[1], x2 = e[0], y2 = e[1];
        double a = Math.abs(Math.toDegrees(Math.atan2(y2 - y1, x2 - x1)));
        if (a < 6 || a > 174) {            // gần nằm ngang → bắt ngang
            float y = (y1 + y2) / 2f;
            y1 = y;
            y2 = y;
        } else if (Math.abs(a - 90) < 6) { // gần thẳng đứng → bắt dọc
            float x = (x1 + x2) / 2f;
            x1 = x;
            x2 = x;
        }
        ArrayList<float[]> r = new ArrayList<>();
        r.add(new float[]{x1, y1});
        r.add(new float[]{x2, y2});
        return r;
    }

    // ---------------------------------------------------------------- hình khép kín
    private static ArrayList<float[]> closed(ArrayList<float[]> p, float len, float dp) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (float[] q : p) {
            minX = Math.min(minX, q[0]);
            maxX = Math.max(maxX, q[0]);
            minY = Math.min(minY, q[1]);
            maxY = Math.max(maxY, q[1]);
        }
        if (maxX - minX < 20 * dp || maxY - minY < 20 * dp) return null;
        ArrayList<float[]> ell = ellipse(p, minX, minY, maxX, maxY);
        if (ell != null) return ell;
        return polygon(p, len, dp);
    }

    private static ArrayList<float[]> ellipse(ArrayList<float[]> p, float minX, float minY, float maxX, float maxY) {
        float cx = (minX + maxX) / 2f, cy = (minY + maxY) / 2f;
        float a = (maxX - minX) / 2f, b = (maxY - minY) / 2f;
        ArrayList<float[]> rs = resample(p, 72);
        if (rs.size() < 20) return null;
        double sum = 0, sum2 = 0;
        for (float[] q : rs) {
            double u = (q[0] - cx) / a, v = (q[1] - cy) / b;
            double r = Math.sqrt(u * u + v * v);
            sum += r;
            sum2 += r * r;
        }
        double n = rs.size();
        double mean = sum / n;
        double sd = Math.sqrt(Math.max(0, sum2 / n - mean * mean));
        if (mean < 0.9 || mean > 1.08 || sd > 0.075 * mean) return null;

        if (Math.abs(a - b) < 0.15f * Math.max(a, b)) { // gần tròn → hình tròn
            a = (a + b) / 2f;
            b = a;
        }
        ArrayList<float[]> out = new ArrayList<>();
        int steps = 72;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            out.add(new float[]{(float) (cx + a * Math.cos(t)), (float) (cy + b * Math.sin(t))});
        }
        return out;
    }

    private static ArrayList<float[]> polygon(ArrayList<float[]> p, float len, float dp) {
        ArrayList<float[]> c = new ArrayList<>(p);
        c.add(p.get(0));
        float eps = Math.max(0.045f * len, 6 * dp);
        ArrayList<float[]> v = rdp(c, eps);
        v.remove(v.size() - 1); // điểm cuối trùng điểm đầu

        boolean changed = true;
        while (changed && v.size() > 3) {
            changed = false;
            int n = v.size();
            for (int i = 0; i < n; i++) { // bỏ đỉnh gần thẳng hàng (điểm bắt đầu nằm giữa cạnh...)
                if (angle(v.get((i + n - 1) % n), v.get(i), v.get((i + 1) % n)) > 155) {
                    v.remove(i);
                    changed = true;
                    break;
                }
            }
            if (changed) continue;
            for (int i = 0; i < n; i++) { // gộp đỉnh quá gần nhau
                int j = (i + 1) % n;
                if (dist(v.get(i), v.get(j)) < 0.08f * len) {
                    float ai = angle(v.get((i + n - 1) % n), v.get(i), v.get(j));
                    float aj = angle(v.get(i), v.get(j), v.get((j + 1) % n));
                    v.remove(ai > aj ? i : j);
                    changed = true;
                    break;
                }
            }
        }
        int n = v.size();
        if (n < 3 || n > 8) return null;

        if (n == 4 && isRect(v)) {
            boolean axis = true;
            for (int i = 0; i < 4; i++) {
                float[] a = v.get(i), b = v.get((i + 1) % 4);
                double ang = Math.abs(Math.toDegrees(Math.atan2(b[1] - a[1], b[0] - a[0])));
                double m = ang % 90;
                if (!(m < 12 || m > 78)) axis = false;
            }
            if (axis) {
                float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
                for (float[] q : v) {
                    minX = Math.min(minX, q[0]);
                    maxX = Math.max(maxX, q[0]);
                    minY = Math.min(minY, q[1]);
                    maxY = Math.max(maxY, q[1]);
                }
                float w = maxX - minX, h = maxY - minY;
                if (Math.abs(w - h) < 0.15f * Math.max(w, h)) { // gần vuông → hình vuông
                    float cx = (minX + maxX) / 2f, cy = (minY + maxY) / 2f, side = (w + h) / 2f;
                    minX = cx - side / 2f;
                    maxX = cx + side / 2f;
                    minY = cy - side / 2f;
                    maxY = cy + side / 2f;
                }
                ArrayList<float[]> r = new ArrayList<>();
                r.add(new float[]{minX, minY});
                r.add(new float[]{maxX, minY});
                r.add(new float[]{maxX, maxY});
                r.add(new float[]{minX, maxY});
                r.add(new float[]{minX, minY});
                return r;
            }
        }
        ArrayList<float[]> r = new ArrayList<>();
        for (float[] q : v) r.add(new float[]{q[0], q[1]});
        r.add(new float[]{v.get(0)[0], v.get(0)[1]});
        return r;
    }

    private static boolean isRect(ArrayList<float[]> v) {
        for (int i = 0; i < 4; i++) {
            float a = angle(v.get((i + 3) % 4), v.get(i), v.get((i + 1) % 4));
            if (a < 68 || a > 112) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- tiện ích
    private static ArrayList<float[]> resample(ArrayList<float[]> p, int n) {
        float len = 0;
        for (int i = 1; i < p.size(); i++) len += dist(p.get(i - 1), p.get(i));
        ArrayList<float[]> out = new ArrayList<>();
        out.add(p.get(0));
        if (len <= 0) return out;
        float step = len / n, next = step, walked = 0;
        for (int i = 1; i < p.size(); i++) {
            float[] a = p.get(i - 1), b = p.get(i);
            float d = dist(a, b);
            while (d > 0 && walked + d >= next && out.size() < n) {
                float t = (next - walked) / d;
                out.add(new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t});
                next += step;
            }
            walked += d;
        }
        return out;
    }

    private static ArrayList<float[]> rdp(ArrayList<float[]> pts, float eps) {
        int n = pts.size();
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        rdpRec(pts, 0, n - 1, eps, keep);
        ArrayList<float[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) out.add(pts.get(i));
        return out;
    }

    private static void rdpRec(ArrayList<float[]> pts, int a, int b, float eps, boolean[] keep) {
        if (b <= a + 1) return;
        float maxD = -1;
        int idx = -1;
        for (int i = a + 1; i < b; i++) {
            float d = distToLine(pts.get(i), pts.get(a), pts.get(b));
            if (d > maxD) {
                maxD = d;
                idx = i;
            }
        }
        if (idx != -1 && maxD > eps) {
            keep[idx] = true;
            rdpRec(pts, a, idx, eps, keep);
            rdpRec(pts, idx, b, eps, keep);
        }
    }

    private static float dist(float[] a, float[] b) {
        return (float) Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    private static float distToLine(float[] p, float[] a, float[] b) {
        float dx = b[0] - a[0], dy = b[1] - a[1];
        float l = (float) Math.hypot(dx, dy);
        if (l < 1e-3f) return dist(p, a);
        return Math.abs(dx * (a[1] - p[1]) - (a[0] - p[0]) * dy) / l;
    }

    /** Góc (độ) tại đỉnh b giữa hai cạnh b→a và b→c. */
    private static float angle(float[] a, float[] b, float[] c) {
        double ux = a[0] - b[0], uy = a[1] - b[1], wx = c[0] - b[0], wy = c[1] - b[1];
        double d = Math.hypot(ux, uy) * Math.hypot(wx, wy);
        if (d == 0) return 180;
        double cos = Math.max(-1, Math.min(1, (ux * wx + uy * wy) / d));
        return (float) Math.toDegrees(Math.acos(cos));
    }
}
