package vn.tcn.vendingsim;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import static vn.tcn.vendingsim.SimulationActivity.BORDER;
import static vn.tcn.vendingsim.SimulationActivity.MINT;
import static vn.tcn.vendingsim.SimulationActivity.NAVY;
import static vn.tcn.vendingsim.SimulationActivity.PALE;
import static vn.tcn.vendingsim.SimulationActivity.TEAL;

final class SimulationArtwork {
    private SimulationArtwork() {}

    static final class Banner extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mask = new Path();

        Banner(Context context) {
            super(context);
            setLayerType(View.LAYER_TYPE_SOFTWARE, null);
            mask.addRoundRect(new RectF(0, 0, 648, 293), 20, 20, Path.Direction.CW);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.clipPath(mask);
            paint.setColor(TEAL);
            canvas.drawCircle(616, 123, 177, paint);
            paint.setColor(0xFF1E9B88);
            canvas.drawCircle(588, 254, 89, paint);
            paint.setColor(MINT);
            canvas.drawCircle(602, 66, 7, paint);
            canvas.drawCircle(611, 92, 4, paint);
            canvas.translate(438.84f, 49.47f);
            canvas.rotate(-10);
            drawRoundRect(canvas, paint, 0, 14, 113, 211, 19, MINT);
            drawRoundRect(canvas, paint, 4, 9, 109, 24, 6, 0xFFD8FAEF);
            drawRoundRect(canvas, paint, 5, 197, 108, 211, 6, 0xFF7ACCB9);
            paint.setColor(Color.WHITE);
            canvas.drawRect(0, 78, 113, 153, paint);
            paint.setColor(TEAL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(25);
            canvas.drawText("MÁT", 56.5f, 125, paint);
            canvas.restore();
        }
    }

    static final class PackageIcon extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path();

        PackageIcon(Context context) {
            super(context);
            paint.setColor(TEAL);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            outline.moveTo(13.5f, 3);
            outline.lineTo(22.5f, 7.5f);
            outline.lineTo(22.5f, 19.5f);
            outline.lineTo(13.5f, 24);
            outline.lineTo(4.5f, 19.5f);
            outline.lineTo(4.5f, 7.5f);
            outline.close();
            outline.moveTo(4.5f, 7.5f);
            outline.lineTo(13.5f, 12);
            outline.lineTo(22.5f, 7.5f);
            outline.moveTo(13.5f, 12);
            outline.lineTo(13.5f, 24);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawPath(outline, paint);
        }
    }

    static final class Motor extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ring = new RectF(128, 49, 340, 261);
        private final RectF rectangle = new RectF();
        private final Path arrow = new Path();
        private float rotation;
        private float drop;

        Motor(Context context) {
            super(context);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setStrokeCap(Paint.Cap.ROUND);
            arrow.moveTo(0, -13);
            arrow.lineTo(12, 3);
            arrow.lineTo(-12, 3);
            arrow.close();
        }

        void setProgress(float angle, float progress) {
            rotation = angle;
            drop = progress;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            rounded(canvas, 0, 0, 468, 490, 22, PALE);
            rounded(canvas, 17, 17, 451, 326, 18, Color.WHITE);

            paint.setColor(BORDER);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(5);
            canvas.drawCircle(234, 155, 106, paint);
            paint.setColor(TEAL);
            canvas.drawArc(ring, rotation - 92f, 122, false, paint);
            paint.setStyle(Paint.Style.FILL);

            canvas.save();
            canvas.rotate(rotation, 234, 155);
            paint.setColor(PALE);
            canvas.drawCircle(234, 155, 80, paint);
            for (int i = 0; i < 6; i++) {
                rounded(canvas, 218, 86, 250, 147, 10, TEAL);
                canvas.rotate(60, 234, 155);
            }
            paint.setColor(NAVY);
            canvas.drawCircle(234, 155, 27, paint);
            paint.setColor(MINT);
            canvas.drawCircle(234, 155, 10, paint);
            canvas.restore();

            canvas.save();
            canvas.rotate(rotation + 30f, 234, 155);
            canvas.translate(234, 49);
            canvas.rotate(90);
            paint.setColor(TEAL);
            canvas.drawPath(arrow, paint);
            canvas.restore();

            rounded(canvas, 111, 403, 357, 473, 17, NAVY);
            if (drop > 0f) {
                float y = 281 + drop * drop * 126;
                rounded(canvas, 211, y, 257, y + 46, 9, TEAL);
                rounded(canvas, 215, y + 13, 253, y + 32, 4, MINT);
            } else {
                paint.setStrokeWidth(4);
                paint.setColor(0xFF75BDAE);
                canvas.drawLine(234, 348, 234, 379, paint);
                canvas.drawLine(225, 370, 234, 379, paint);
                canvas.drawLine(243, 370, 234, 379, paint);
                paint.setColor(MINT);
                paint.setTextSize(21);
                canvas.drawText("Khay nhận", 234, 445, paint);
            }
        }

        private void rounded(Canvas canvas, int left, float top, int right, float bottom,
                             int radius, int color) {
            rectangle.set(left, top, right, bottom);
            paint.setColor(color);
            canvas.drawRoundRect(rectangle, radius, radius, paint);
        }
    }

    private static void drawRoundRect(Canvas canvas, Paint paint, int left, int top,
                                      int right, int bottom, int radius, int color) {
        paint.setColor(color);
        canvas.drawRoundRect(new RectF(left, top, right, bottom), radius, radius, paint);
    }
}
