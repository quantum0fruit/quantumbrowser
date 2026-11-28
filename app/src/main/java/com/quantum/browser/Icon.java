package com.quantum.browser;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Små linje-ikoner tegnet i kode (24x24-gitter), så appen ser ens ud på alle telefoner. */
final class Icon extends View {
    static final int BACK = 1, FORWARD = 2, RELOAD = 3, CLOSE = 4, PLUS = 5, MENU = 6, STAR = 7, STAR_FILL = 8, SHARE = 9,
            SEARCH = 10, SHIELD = 11, SPARKLE = 12, CLOCK = 13, DOWNLOAD = 14, SLIDERS = 15, BOOKMARK = 16, GHOST = 17,
            GLOBE = 18, HOME = 19, LOCK = 20, GRID = 21, COPY = 22, DESKTOP = 23, CHEVRON = 24, BOLT = 25, CHAT = 26,
            WARN = 27, TRASH = 28;

    private int type;
    private int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    Icon(Context c, int type, int color) {
        super(c);
        this.type = type;
        this.color = color;
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    void set(int type, int color) {
        this.type = type;
        this.color = color;
        invalidate();
    }

    private void stroke() { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f); p.setColor(color); }
    private void fill() { p.setStyle(Paint.Style.FILL); p.setColor(color); }

    @Override
    protected void onDraw(Canvas cv) {
        float s = Math.min(getWidth(), getHeight()) / 24f;
        if (s <= 0) return;
        cv.save();
        cv.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
        cv.scale(s, s);
        stroke();
        path.reset();
        switch (type) {
            case BACK:
                cv.drawLine(19, 12, 5, 12, p);
                path.moveTo(11, 6); path.lineTo(5, 12); path.lineTo(11, 18);
                cv.drawPath(path, p);
                break;
            case FORWARD:
                cv.drawLine(5, 12, 19, 12, p);
                path.moveTo(13, 6); path.lineTo(19, 12); path.lineTo(13, 18);
                cv.drawPath(path, p);
                break;
            case RELOAD: {
                r.set(5, 5, 19, 19);
                cv.drawArc(r, 20, 290, false, p);
                double th = Math.toRadians(310);
                float ex = (float) (12 + 7 * Math.cos(th)), ey = (float) (12 + 7 * Math.sin(th));
                float dx = (float) -Math.sin(th), dy = (float) Math.cos(th);
                float px = -dy, py = dx;
                fill();
                path.moveTo(ex + dx * 3.2f, ey + dy * 3.2f);
                path.lineTo(ex + px * 3f, ey + py * 3f);
                path.lineTo(ex - px * 3f, ey - py * 3f);
                path.close();
                cv.drawPath(path, p);
                break;
            }
            case CLOSE:
                cv.drawLine(6, 6, 18, 18, p);
                cv.drawLine(18, 6, 6, 18, p);
                break;
            case PLUS:
                cv.drawLine(12, 5, 12, 19, p);
                cv.drawLine(5, 12, 19, 12, p);
                break;
            case MENU:
                fill();
                cv.drawCircle(12, 5, 1.9f, p);
                cv.drawCircle(12, 12, 1.9f, p);
                cv.drawCircle(12, 19, 1.9f, p);
                break;
            case STAR:
            case STAR_FILL:
                for (int i = 0; i < 10; i++) {
                    double a = Math.toRadians(-90 + 36 * i);
                    float rad = i % 2 == 0 ? 9f : 4f;
                    float x = (float) (12 + rad * Math.cos(a)), y = (float) (12.5 + rad * Math.sin(a));
                    if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
                }
                path.close();
                if (type == STAR_FILL) fill();
                cv.drawPath(path, p);
                break;
            case SHARE:
                cv.drawLine(16, 6.2f, 8, 10.8f, p);
                cv.drawLine(8, 13.2f, 16, 17.8f, p);
                fill();
                cv.drawCircle(18, 5, 2.6f, p);
                cv.drawCircle(6, 12, 2.6f, p);
                cv.drawCircle(18, 19, 2.6f, p);
                break;
            case SEARCH:
                cv.drawCircle(11, 11, 6.5f, p);
                cv.drawLine(16, 16, 20, 20, p);
                break;
            case SHIELD:
                path.moveTo(12, 3); path.lineTo(20, 6); path.lineTo(20, 12);
                path.cubicTo(20, 17, 16, 20, 12, 21);
                path.cubicTo(8, 20, 4, 17, 4, 12);
                path.lineTo(4, 6); path.close();
                cv.drawPath(path, p);
                break;
            case SPARKLE:
                path.moveTo(12, 3); path.lineTo(14, 10); path.lineTo(21, 12); path.lineTo(14, 14);
                path.lineTo(12, 21); path.lineTo(10, 14); path.lineTo(3, 12); path.lineTo(10, 10); path.close();
                cv.drawPath(path, p);
                break;
            case CLOCK:
                cv.drawCircle(12, 12, 9, p);
                path.moveTo(12, 7); path.lineTo(12, 12); path.lineTo(16, 14);
                cv.drawPath(path, p);
                break;
            case DOWNLOAD:
                cv.drawLine(12, 4, 12, 15, p);
                path.moveTo(7, 10); path.lineTo(12, 15); path.lineTo(17, 10);
                cv.drawPath(path, p);
                cv.drawLine(5, 20, 19, 20, p);
                break;
            case SLIDERS:
                cv.drawLine(4, 7, 20, 7, p);
                cv.drawLine(4, 12, 20, 12, p);
                cv.drawLine(4, 17, 20, 17, p);
                fill();
                cv.drawCircle(9, 7, 2.4f, p);
                cv.drawCircle(15, 12, 2.4f, p);
                cv.drawCircle(8, 17, 2.4f, p);
                break;
            case BOOKMARK:
                path.moveTo(7, 4); path.lineTo(17, 4); path.lineTo(17, 21); path.lineTo(12, 17); path.lineTo(7, 21); path.close();
                cv.drawPath(path, p);
                break;
            case GHOST:
                path.moveTo(5, 20); path.lineTo(5, 11);
                r.set(5, 4, 19, 18);
                path.arcTo(r, 180, 180);
                path.lineTo(19, 20); path.lineTo(16.5f, 17.5f); path.lineTo(14, 20); path.lineTo(12, 17.5f);
                path.lineTo(10, 20); path.lineTo(7.5f, 17.5f); path.close();
                cv.drawPath(path, p);
                fill();
                cv.drawCircle(9.5f, 11, 1.3f, p);
                cv.drawCircle(14.5f, 11, 1.3f, p);
                break;
            case GLOBE:
                cv.drawCircle(12, 12, 9, p);
                r.set(8, 3, 16, 21);
                cv.drawOval(r, p);
                cv.drawLine(3, 12, 21, 12, p);
                break;
            case HOME:
                path.moveTo(4, 11); path.lineTo(12, 4); path.lineTo(20, 11); path.lineTo(20, 20); path.lineTo(4, 20); path.close();
                cv.drawPath(path, p);
                break;
            case LOCK:
                r.set(6, 11, 18, 20);
                cv.drawRoundRect(r, 2, 2, p);
                r.set(8, 4, 16, 14);
                cv.drawArc(r, 180, 180, false, p);
                break;
            case GRID:
                for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
                    r.set(4 + i * 9, 4 + j * 9, 11 + i * 9, 11 + j * 9);
                    cv.drawRoundRect(r, 1.8f, 1.8f, p);
                }
                break;
            case COPY:
                r.set(8, 8, 19, 20);
                cv.drawRoundRect(r, 2, 2, p);
                path.moveTo(5, 15); path.lineTo(5, 6); path.quadTo(5, 4, 7, 4); path.lineTo(15, 4);
                cv.drawPath(path, p);
                break;
            case DESKTOP:
                r.set(3, 5, 21, 16);
                cv.drawRoundRect(r, 2, 2, p);
                cv.drawLine(12, 16, 12, 20, p);
                cv.drawLine(8, 20, 16, 20, p);
                break;
            case CHEVRON:
                path.moveTo(9, 6); path.lineTo(15, 12); path.lineTo(9, 18);
                cv.drawPath(path, p);
                break;
            case BOLT:
                path.moveTo(13, 3); path.lineTo(5, 13); path.lineTo(11, 13); path.lineTo(10, 21); path.lineTo(19, 10); path.lineTo(13, 10); path.close();
                cv.drawPath(path, p);
                break;
            case CHAT:
                r.set(4, 4, 20, 16);
                cv.drawRoundRect(r, 3, 3, p);
                path.moveTo(9, 16); path.lineTo(9, 20); path.lineTo(13, 16);
                cv.drawPath(path, p);
                break;
            case WARN:
                path.moveTo(12, 4); path.lineTo(21, 20); path.lineTo(3, 20); path.close();
                cv.drawPath(path, p);
                cv.drawLine(12, 10, 12, 14, p);
                fill();
                cv.drawCircle(12, 17, 1f, p);
                break;
            case TRASH:
                cv.drawLine(5, 7, 19, 7, p);
                path.moveTo(7, 7); path.lineTo(8, 20); path.lineTo(16, 20); path.lineTo(17, 7);
                cv.drawPath(path, p);
                cv.drawLine(10, 4, 14, 4, p);
                break;
            default:
                break;
        }
        cv.restore();
    }
}
