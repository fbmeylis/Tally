package app.tally.wallet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws the widgets' big figures.
 *
 * A widget can't stretch text itself, so the figure is drawn here into a picture: the same
 * typeface as in the app (Anybody), made narrower or wider until the amount spans the space
 * it is given. If anything here fails the widget shows the amount as ordinary text instead.
 */
final class WidgetArt {

    /** Picture height and baseline position, as parts of the text size. */
    private static final float LINE = 0.98f;
    private static final float BASE = 0.78f;
    private static final int WEIGHT = 800;

    private WidgetArt() {
    }

    /** The typeface comes as two files; this says which one holds a character. */
    private static boolean inSecondFile(int cp) {
        if (cp == 0x131 || cp == 0x152 || cp == 0x153 || cp == 0x20AC) {
            return false;
        }
        return (cp >= 0x100 && cp <= 0x24F) || (cp >= 0x1E00 && cp <= 0x1EFF) || (cp >= 0x20A0 && cp <= 0x20BF);
    }

    /** One line of text, cut into pieces that alternate between the two font files. */
    private static final class Text {
        final List<String> parts = new ArrayList<>();
        final List<Paint> paints = new ArrayList<>();
        final Paint first;
        final Paint second;

        Text(Context c, String s, int color) {
            first = paint(c.getResources().getFont(R.font.anybody_latin), color);
            second = paint(c.getResources().getFont(R.font.anybody_ext), color);
            StringBuilder run = new StringBuilder();
            Paint current = null;
            for (int i = 0; i < s.length(); ) {
                int cp = s.codePointAt(i);
                Paint p = inSecondFile(cp) ? second : first;
                if (p != current && run.length() > 0) {
                    parts.add(run.toString());
                    paints.add(current);
                    run.setLength(0);
                }
                current = p;
                run.appendCodePoint(cp);
                i += Character.charCount(cp);
            }
            if (run.length() > 0) {
                parts.add(run.toString());
                paints.add(current);
            }
        }

        private static Paint paint(Typeface face, int color) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            p.setTypeface(face);
            p.setColor(color);
            p.setFontFeatureSettings("'tnum'");
            return p;
        }

        /** Sets the text size and how wide the letters are drawn (50 = narrowest, 150 = widest). */
        void shape(float size, float width) {
            String axes = "'wght' " + WEIGHT + ", 'wdth' " + Math.round(width);
            first.setTextSize(size);
            second.setTextSize(size);
            if (!first.setFontVariationSettings(axes)) {
                throw new IllegalStateException("font can't be stretched here");
            }
            second.setFontVariationSettings(axes);
        }

        float width() {
            float w = 0;
            for (int i = 0; i < parts.size(); i++) {
                w += paints.get(i).measureText(parts.get(i));
            }
            return w;
        }

        void draw(Canvas cv, float x, float baseline) {
            for (int i = 0; i < parts.size(); i++) {
                cv.drawText(parts.get(i), x, baseline, paints.get(i));
                x += paints.get(i).measureText(parts.get(i));
            }
        }
    }

    /**
     * Finds the letter width at which the text spans the box, and leaves the text set to it.
     * Too short even at its widest: it may grow up to {@code grow} times. Too long even at
     * its narrowest: it shrinks. Returns the text size used.
     */
    private static float fit(Text t, float box, float size, float grow) {
        t.shape(size, 150);
        float wide = t.width();
        if (wide <= box) {
            float bigger = (float) Math.floor(size * Math.min(grow, box / wide));
            if (bigger > size) {
                size = bigger;
                t.shape(size, 150);
            }
            return size;
        }
        t.shape(size, 50);
        float narrow = t.width();
        if (narrow > box) {
            size = (float) Math.floor(size * box / narrow);
            t.shape(size, 50);
            return size;
        }
        float lo = 50;
        float hi = 150;
        for (int i = 0; i < 7; i++) {
            float mid = (lo + hi) / 2;
            t.shape(size, mid);
            if (t.width() <= box) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        t.shape(size, (float) Math.floor(lo));
        return size;
    }

    /** Just the figure, on a clear background, {@code boxDp} wide. */
    static Bitmap figure(Context c, String text, float boxDp, float sizeDp, float grow, int color) {
        return hero(c, text, boxDp, sizeDp, grow, color, 0, 0, null, null, null, null);
    }

    /**
     * The balance block's drawing: the figure and, when the two captions are given, a bar split
     * between the two sides with their totals underneath. The short captions are used when the
     * long ones don't fit next to each other.
     */
    static Bitmap hero(Context c, String text, float boxDp, float sizeDp, float grow, int color,
                       long in, long out, String left, String right, String leftShort, String rightShort) {
        float dp = c.getResources().getDisplayMetrics().density;
        int box = Math.max(48, Math.round(boxDp * dp));
        Text t = new Text(c, text, color);
        float size = fit(t, box, Math.max(8, sizeDp) * dp, grow);
        int figure = (int) Math.ceil(size * LINE);

        boolean details = left != null && right != null;
        float barTop = figure + 8 * dp;
        float barHeight = 6 * dp;
        float captionSize = 12.5f * dp;
        float captionBase = barTop + barHeight + 7 * dp + captionSize;
        int height = details ? (int) Math.ceil(captionBase + 4 * dp) : figure;

        Bitmap bmp = Bitmap.createBitmap(box, height, Bitmap.Config.ARGB_8888);
        bmp.setDensity(c.getResources().getDisplayMetrics().densityDpi);
        Canvas cv = new Canvas(bmp);
        t.draw(cv, 0, size * BASE);
        if (!details) {
            return bmp;
        }

        int soft = (color & 0x00FFFFFF) | 0x59000000;
        Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = barHeight / 2;
        if (in + out > 0) {
            float gap = in > 0 && out > 0 ? 3 * dp : 0;
            float split = in <= 0 ? 0 : out <= 0 ? box
                    : Math.max(barHeight, Math.min(box - barHeight - gap, (box - gap) * ((float) in / (in + out))));
            if (in > 0) {
                bar.setColor(color);
                cv.drawRoundRect(new RectF(0, barTop, split, barTop + barHeight), r, r, bar);
            }
            if (out > 0) {
                bar.setColor(soft);
                cv.drawRoundRect(new RectF(split + gap, barTop, box, barTop + barHeight), r, r, bar);
            }
        } else {
            bar.setColor(soft);
            cv.drawRoundRect(new RectF(0, barTop, box, barTop + barHeight), r, r, bar);
        }

        Paint cap = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        cap.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cap.setTextSize(captionSize);
        cap.setColor(color);
        float room = box - 12 * dp;
        if (cap.measureText(left) + cap.measureText(right) > room && leftShort != null && rightShort != null) {
            left = leftShort;
            right = rightShort;
        }
        float both = cap.measureText(left) + cap.measureText(right);
        if (both > room) {
            cap.setTextSize(Math.max(8 * dp, captionSize * room / both));
        }
        cv.drawText(left, 0, captionBase, cap);
        cap.setAlpha(0xD0);
        cv.drawText(right, box - cap.measureText(right), captionBase, cap);
        return bmp;
    }

    /** Width of a word in the heading typeface at text size 1, for fitting the section names in a row. */
    static float headingWidth(Context c, String word) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(c.getResources().getFont(R.font.anybody_head));
        p.setTextSize(100);
        return p.measureText(word) / 100f;
    }
}
