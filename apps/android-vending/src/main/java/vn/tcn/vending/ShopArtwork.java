package vn.tcn.vending;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/** The shopping banner drawn from the supplied portrait design. */
public final class ShopArtwork extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final Path clip = new Path();

    public ShopArtwork(Context context, AttributeSet attributes) {
        super(context, attributes);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        clip.addRoundRect(new RectF(0, 0, 648, 293), 20, 20, Path.Direction.CW);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(resolveSize(width, widthSpec),
                resolveSize(Math.round(width * 293f / 648f), heightSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(getWidth() / 648f, getHeight() / 293f);
        canvas.clipPath(clip);
        canvas.drawColor(0xFF142735);
        paint.setColor(0xFF087E72);
        canvas.drawCircle(616, 123, 177, paint);
        paint.setColor(0xFF1E9B88);
        canvas.drawCircle(588, 254, 89, paint);
        paint.setColor(0xFF9EE7D6);
        canvas.drawCircle(602, 66, 7, paint);
        canvas.drawCircle(611, 92, 4, paint);
        rounded(canvas, 27, 29, 173, 65, 18, 0xFF1C3443);
        write(canvas, "QUẢNG CÁO", 50, 53, 17, 0xFF9EE7D6);
        write(canvas, "Mát lạnh", 28, 132, 52, Color.WHITE);
        write(canvas, "mỗi ngày", 28, 194, 52, Color.WHITE);
        write(canvas, "Nước giải khát và đồ ăn nhẹ", 29, 247, 18, 0xFFB6C9D2);
        canvas.translate(439, 49);
        canvas.rotate(-10);
        rounded(canvas, 0, 14, 113, 211, 19, 0xFF9EE7D6);
        rounded(canvas, 4, 9, 109, 24, 6, 0xFFD8FAEF);
        rounded(canvas, 5, 197, 108, 211, 6, 0xFF7ACCB9);
        paint.setColor(Color.WHITE);
        canvas.drawRect(0, 78, 113, 153, paint);
        write(canvas, "MÁT", 29, 124, 25, 0xFF087E72);
        canvas.restore();
    }

    private void rounded(Canvas canvas, int left, int top, int right, int bottom, int radius, int color) {
        paint.setColor(color);
        box.set(left, top, right, bottom);
        canvas.drawRoundRect(box, radius, radius, paint);
    }

    private void write(Canvas canvas, String value, int x, int y, int size, int color) {
        paint.setColor(color);
        paint.setTextSize(size);
        canvas.drawText(value, x, y, paint);
    }
}
