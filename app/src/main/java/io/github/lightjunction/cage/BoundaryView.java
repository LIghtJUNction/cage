package io.github.lightjunction.cage;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.animation.PathInterpolator;

/** The two breaks represent verified network access and available document trees. */
final class BoundaryView extends View {
    private static final int DIM = 0xffa5acb8, BLUE = 0xffadcbff;
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private String network = "待核验", folders = "文档目录";
    private boolean verified, personal;
    private float netOpen, treeOpen;
    private ValueAnimator transition;

    BoundaryView(Context c) {
        super(c);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setStrokeJoin(Paint.Join.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void show(boolean personal, boolean verified, String iface, int trees) {
        this.personal = personal;
        this.verified = verified;
        network = personal ? "网络接口" : !verified ? "待核验" : iface.isEmpty() ? "已阻断" : iface;
        folders = personal ? "目录挂载" : trees < 0 ? "待核验" : "文档 × " + trees;
        float n = verified && !iface.isEmpty() ? 1f : 0f;
        float t = trees > 0 ? 1f : 0f;
        if (transition != null) transition.cancel();
        // Close immediately on loss of verification. Animate only confirmed changes.
        if (!verified) netOpen = 0;
        if (trees < 0) treeOpen = 0;
        if (!ValueAnimator.areAnimatorsEnabled() || (n == netOpen && t == treeOpen)) {
            netOpen = n;
            treeOpen = t;
            invalidate();
            return;
        }
        final float fromNet = netOpen, fromTree = treeOpen;
        transition = ValueAnimator.ofFloat(0f, 1f);
        transition.setInterpolator(new PathInterpolator(.2f, 0f, .1f, 1f));
        transition.setDuration(360);
        transition.addUpdateListener(v -> {
            float p = (float)v.getAnimatedValue();
            netOpen = fromNet + p * (n - fromNet);
            treeOpen = fromTree + p * (t - fromTree);
            invalidate();
        });
        transition.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (transition != null) transition.cancel();
        super.onDetachedFromWindow();
    }

    private void stroke(int color, float width) {
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(width);
        pen.setColor(color);
    }

    @Override protected void onDraw(Canvas canvas) {
        float s = Math.min(getWidth() / 336f, getHeight() / 166f);
        canvas.translate((getWidth() - s * 336) / 2, (getHeight() - s * 166) / 2);
        canvas.scale(s, s);
        stroke(0xff34373d, 1.45f);
        for (int x = 4; x < 336; x += 12) for (int y = 6; y < 166; y += 12)
            canvas.drawPoint(x, y, pen);
        int edge = verified || personal ? BLUE : DIM;
        for (int i = 4; i >= 0; i--) {
            float x = 28 + i * 9, y = 14 + i * 4.5f;
            path.reset();
            path.moveTo(x, y);
            path.rLineTo(65, 33);
            path.rLineTo(0, 84);
            path.rLineTo(-65, -33);
            path.close();
            pen.setStyle(Paint.Style.FILL);
            pen.setColor(0xff151a22);
            canvas.drawPath(path, pen);
            stroke(edge, 1.4f);
            canvas.drawPath(path, pen);
        }
        stroke(edge, 2);
        for (int i = 0; i < 3; i++)
            canvas.drawLine(42 + 12*i, 42 + 6*i, 42 + 12*i, 82 + 6*i, pen);
        port(canvas, 46, netOpen, network, verified && network.equals("已阻断"));
        port(canvas, 120, treeOpen, folders, false);
    }

    private void port(Canvas canvas, float y, float open, String label, boolean blocked) {
        int ink = open > 0 ? BLUE : DIM;
        stroke(ink, 1.65f);
        path.reset();
        path.moveTo(129, 84);
        path.cubicTo(158, 84, 140, y, 179, y);
        path.lineTo(189 + 9*open, y);
        canvas.drawPath(path, pen);
        canvas.drawLine(207 - 9*open, y, 229, y, pen);
        if (blocked) {
            stroke(0xffffd79e, 2);
            canvas.drawLine(195, y - 5, 195, y + 5, pen);
            canvas.drawLine(201, y - 5, 201, y + 5, pen);
        }
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(ink);
        pen.setTextSize(14);
        if (pen.measureText(label) > 96) pen.setTextSize(14 * 96 / pen.measureText(label));
        canvas.drawText(label, 239, y - (pen.ascent() + pen.descent()) / 2, pen);
    }
}
