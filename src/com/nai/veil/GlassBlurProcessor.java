package com.nai.veil;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.BlurMaskFilter;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

public class GlassBlurProcessor {
    public static Drawable getBlurredBackground(View view, float radius) {
        Bitmap original = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(original);
        view.draw(canvas);

        Bitmap blurred = Bitmap.createBitmap(original.getWidth(), original.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas blurCanvas = new Canvas(blurred);
        Paint paint = new Paint();
        paint.setMaskFilter(new BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL));
        blurCanvas.drawBitmap(original, 0, 0, paint);
        
        // Add a slight dark tint for that modern glass look
        Canvas finalCanvas = new Canvas(blurred);
        finalCanvas.drawColor(0x66000000); 

        return new BitmapDrawable(view.getResources(), blurred);
    }
}