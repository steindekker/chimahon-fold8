package tachiyomi.decoder;

import android.graphics.Bitmap;
import android.graphics.Rect;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

/**
 * Desktop implementation of tachiyomi.decoder.ImageDecoder (yomihon
 * image-decoder), backed by Skia (the engine Android itself uses —
 * native WebP/JPEG/PNG decode) with an ImageIO region-decode fallback.
 * The decoded Skia image is cached per instance, so tile/region requests
 * only draw subsets instead of re-decoding.
 */
public final class ImageDecoder {
    public static final Companion Companion = new Companion();

    private byte[] bytes;
    private final int originalWidth;
    private final int originalHeight;
    private final int cropX;
    private final int cropY;
    private final int width;
    private final int height;
    private final org.jetbrains.skia.Image skiaImage;
    private boolean recycled;

    private ImageDecoder(
            byte[] bytes,
            int originalWidth,
            int originalHeight,
            int cropX,
            int cropY,
            int width,
            int height,
            org.jetbrains.skia.Image skiaImage) {
        this.bytes = bytes;
        this.originalWidth = originalWidth;
        this.originalHeight = originalHeight;
        this.cropX = cropX;
        this.cropY = cropY;
        this.width = width;
        this.height = height;
        this.skiaImage = skiaImage;
    }

    private ImageDecoder(byte[] bytes, int width, int height) {
        this(bytes, width, height, 0, 0, width, height, null);
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getOriginalWidth() { return originalWidth; }
    public int getOriginalHeight() { return originalHeight; }
    public int getCropX() { return cropX; }
    public int getCropY() { return cropY; }
    public boolean isRecycled() { return recycled; }

    public Bitmap decode() {
        return decode(null, 1);
    }

    public Bitmap decode(Rect rect) {
        return decode(rect, 1);
    }

    public Bitmap decode(Rect rect, int sampleSize) {
        if (skiaImage != null) {
            Bitmap decoded = decodeWithSkia(rect, sampleSize);
            if (decoded != null) return decoded;
        }
        return decodeWithImageIo(rect, sampleSize);
    }

    private Bitmap decodeWithSkia(Rect rect, int sampleSize) {
        org.jetbrains.skia.Image img = this.skiaImage;
        if (img == null || recycled) return null;
        org.jetbrains.skia.Bitmap target = null;
        org.jetbrains.skia.Surface surface = null;
        try {
            int localX = rect != null ? Math.max(0, rect.left) : 0;
            int localY = rect != null ? Math.max(0, rect.top) : 0;
            int localR = rect != null ? Math.min(width, rect.right) : width;
            int localB = rect != null ? Math.min(height, rect.bottom) : height;
            int rx = cropX + localX;
            int ry = cropY + localY;
            int rw = Math.max(1, localR - localX);
            int rh = Math.max(1, localB - localY);
            int sample = Math.max(1, sampleSize);
            int tw = Math.max(1, (rw + sample - 1) / sample);
            int th = Math.max(1, (rh + sample - 1) / sample);
            target = new org.jetbrains.skia.Bitmap();
            target.allocN32Pixels(tw, th, false);
            if (sample == 1 && rx >= 0 && ry >= 0 && rx + rw <= originalWidth && ry + rh <= originalHeight) {
                if (img.readPixels(target, rx, ry)) {
                    Bitmap bmp = Bitmap.fromSkiaBitmapOwned(target);
                    target = null;
                    return bmp;
                }
            }
            surface = org.jetbrains.skia.Surface.Companion.makeRasterDirect(target.peekPixels());
            surface.getCanvas().drawImageRect(
                    img,
                    org.jetbrains.skia.Rect.makeLTRB(rx, ry, rx + rw, ry + rh),
                    org.jetbrains.skia.Rect.makeLTRB(0, 0, tw, th),
                    org.jetbrains.skia.SamplingMode.Companion.getLINEAR(),
                    null, true);
            surface.close();
            surface = null;
            Bitmap bmp = Bitmap.fromSkiaBitmapOwned(target);
            target = null;
            return bmp;
        } catch (Throwable t) {
            return null;
        } finally {
            if (surface != null) { try { surface.close(); } catch (Throwable ignored) { } }
            if (target != null) { try { target.close(); } catch (Throwable ignored) { } }
        }
    }

    private Bitmap decodeWithImageIo(Rect rect, int sampleSize) {
        try {
            if (bytes == null) throw new IOException("No encoded bytes");
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(detectFormatName(bytes));
            if (!readers.hasNext()) throw new IOException("No ImageReader for format");
            ImageReader reader = readers.next();
            try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                reader.setInput(iis);
                ImageReadParam param = reader.getDefaultReadParam();
                int localX = rect != null ? Math.max(0, rect.left) : 0;
                int localY = rect != null ? Math.max(0, rect.top) : 0;
                int localR = rect != null ? Math.min(width, rect.right) : width;
                int localB = rect != null ? Math.min(height, rect.bottom) : height;
                int rx = cropX + localX;
                int ry = cropY + localY;
                int rw = Math.max(1, localR - localX);
                int rh = Math.max(1, localB - localY);
                if (rect != null || cropX != 0 || cropY != 0 || width != originalWidth || height != originalHeight) {
                    param.setSourceRegion(new java.awt.Rectangle(rx, ry, rw, rh));
                }
                int s = Math.max(1, sampleSize);
                if (s > 1) param.setSourceSubsampling(s, s, 0, 0);
                BufferedImage img = reader.read(0, param);
                return new Bitmap(img, Bitmap.Config.ARGB_8888);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new RuntimeException("ImageDecoder.decode failed", e);
        }
    }

    /**
     * Detects uniform white or black page borders on [image], returning `{cropX, cropY, cropW, cropH}`.
     * Scans inward from each of the 4 edges independently (so bleed art on one side never blocks
     * cropping white/black margins on the other sides) while preserving furigana, page numbers,
     * and splash pages.
     */
    private static int[] detectBorders(org.jetbrains.skia.Image image) {
        int origW = image.getWidth();
        int origH = image.getHeight();
        if (origW < 16 || origH < 16) return new int[] { 0, 0, origW, origH };

        org.jetbrains.skia.Bitmap raster = new org.jetbrains.skia.Bitmap();
        try {
            raster.allocN32Pixels(origW, origH, false);
            if (!image.readPixels(raster, 0, 0)) {
                return new int[] { 0, 0, origW, origH };
            }
            byte[] bgra = raster.peekPixels().getBuffer().getBytes();
            int stride = origW * 4;

            final int whiteMin = 225;
            final int blackMax = 30;

            int topMode = classifyHorizontalEdge(bgra, origW, stride, 0, whiteMin, blackMax);
            int botMode = classifyHorizontalEdge(bgra, origW, stride, origH - 1, whiteMin, blackMax);
            int leftMode = classifyVerticalEdge(bgra, origH, stride, 0, whiteMin, blackMax);
            int rightMode = classifyVerticalEdge(bgra, origH, stride, origW - 1, whiteMin, blackMax);

            int top = topMode != 0 ? scanHorizontal(bgra, origW, origH, stride, 0, 1, topMode > 0, whiteMin, blackMax) : 0;
            int bottom = botMode != 0 ? scanHorizontal(bgra, origW, origH, stride, origH - 1, -1, botMode > 0, whiteMin, blackMax) : origH - 1;
            int left = leftMode != 0 ? scanVertical(bgra, origW, origH, stride, 0, 1, leftMode > 0, whiteMin, blackMax) : 0;
            int right = rightMode != 0 ? scanVertical(bgra, origW, origH, stride, origW - 1, -1, rightMode > 0, whiteMin, blackMax) : origW - 1;

            // Trim isolated small printed page numbers / folios sitting alone inside
            // top or bottom margins (separated from wide main panel content by a blank band).
            if (botMode != 0 && bottom < origH - 1) {
                bottom = trimIsolatedHorizontalFolio(bgra, origW, origH, stride, bottom, -1, botMode > 0, whiteMin, blackMax);
            }
            if (topMode != 0 && top > 0) {
                top = trimIsolatedHorizontalFolio(bgra, origW, origH, stride, top, 1, topMode > 0, whiteMin, blackMax);
            }

            // Re-tighten left/right slightly if trimming a page number exposed cleaner margins
            // isn't needed on sides, but keep a tiny 2px safety pad so dark panel rules are never shaved.
            final int pad = 2;
            if (top > 0) top = Math.max(0, top - pad);
            if (bottom < origH - 1) bottom = Math.min(origH - 1, bottom + pad);
            if (left > 0) left = Math.max(0, left - pad);
            if (right < origW - 1) right = Math.min(origW - 1, right + pad);

            int cropW = right - left + 1;
            int cropH = bottom - top + 1;

            // Guard against collapsing blank / mostly-white or mostly-black splash pages.
            if (cropW < (int) (origW * 0.45f) || cropH < (int) (origH * 0.45f)) {
                return new int[] { 0, 0, origW, origH };
            }
            // Ignore negligible 1-2px noise borders.
            if (left <= 2 && top <= 2 && right >= origW - 3 && bottom >= origH - 3) {
                return new int[] { 0, 0, origW, origH };
            }
            return new int[] { left, top, cropW, cropH };
        } catch (Throwable ignored) {
            return new int[] { 0, 0, origW, origH };
        } finally {
            try { raster.close(); } catch (Throwable ignored) { }
        }
    }

    /**
     * Checks if the content starting at [edgeY] (scanning inward by [stepY]) is an isolated
     * small page number / folio (height <= 3.5% H, horizontal span <= 9% W, within the outer
     * 12% of page height) separated by a clean full-width blank gap from wide panel content
     * (span >= 15% W). Returns the inward panel edge if confirmed, otherwise returns [edgeY].
     */
    private static int trimIsolatedHorizontalFolio(
            byte[] bgra, int w, int h, int stride, int edgeY, int stepY,
            boolean isWhite, int whiteMin, int blackMax) {
        int maxContent = Math.max(2, w / 200);
        int maxFolioH = Math.max(8, (int) (h * 0.035f));
        int maxFolioSpan = Math.max(16, (int) (w * 0.09f));
        int minGapRows = Math.max(3, h / 350);
        int minMainSpan = (int) (w * 0.15f);
        int outerLimit = (int) (h * 0.12f);

        int y = edgeY;
        int bandRows = 0;
        int minX = w;
        int maxX = -1;

        while (y >= 0 && y < h && bandRows <= maxFolioH) {
            int distFromEdge = stepY > 0 ? y : (h - 1 - y);
            if (distFromEdge > outerLimit) return edgeY;
            int[] rowSpan = measureRowContentSpan(bgra, w, stride, y, isWhite, whiteMin, blackMax, maxContent);
            if (rowSpan == null) break;
            if (rowSpan[0] < minX) minX = rowSpan[0];
            if (rowSpan[1] > maxX) maxX = rowSpan[1];
            if (maxX - minX + 1 > maxFolioSpan) return edgeY;
            bandRows++;
            y += stepY;
        }
        if (bandRows < 3 || bandRows > maxFolioH || maxX < minX) return edgeY;

        int gapRows = 0;
        while (y >= 0 && y < h) {
            int distFromEdge = stepY > 0 ? y : (h - 1 - y);
            if (distFromEdge > outerLimit + maxFolioH) return edgeY;
            int[] rowSpan = measureRowContentSpan(bgra, w, stride, y, isWhite, whiteMin, blackMax, maxContent);
            if (rowSpan != null) {
                if (gapRows < minGapRows) return edgeY;
                // Confirm real content past the gap is wider than an isolated glyph (look across up to 6 rows).
                int mainMinX = rowSpan[0];
                int mainMaxX = rowSpan[1];
                for (int k = 1; k < 6; k++) {
                    int ky = y + stepY * k;
                    if (ky < 0 || ky >= h) break;
                    int[] nextSpan = measureRowContentSpan(bgra, w, stride, ky, isWhite, whiteMin, blackMax, maxContent);
                    if (nextSpan != null) {
                        if (nextSpan[0] < mainMinX) mainMinX = nextSpan[0];
                        if (nextSpan[1] > mainMaxX) mainMaxX = nextSpan[1];
                    }
                }
                if (mainMaxX - mainMinX + 1 >= minMainSpan) {
                    return y;
                }
                return edgeY;
            }
            gapRows++;
            y += stepY;
        }
        return edgeY;
    }

    /** Returns {minX, maxX} of content pixels on row [y] if row has real content, else null. */
    private static int[] measureRowContentSpan(
            byte[] bgra, int w, int stride, int y,
            boolean isWhite, int whiteMin, int blackMax, int maxContent) {
        int row = y * stride;
        int content = 0;
        int run = 0;
        int maxRun = 0;
        int minX = w;
        int maxX = -1;
        for (int x = 0; x < w; x++) {
            int l = lumaAt(bgra, row + x * 4);
            boolean isContent = isWhite ? (l < whiteMin) : (l > blackMax);
            if (isContent) {
                content++;
                run++;
                if (run > maxRun) maxRun = run;
                if (x < minX) minX = x;
                if (x > maxX) maxX = x;
            } else {
                run = 0;
            }
        }
        if (content > maxContent || maxRun >= 3) {
            return new int[] { minX, maxX };
        }
        return null;
    }

    private static int lumaAt(byte[] bgra, int offset) {
        int b = bgra[offset] & 0xFF;
        int g = bgra[offset + 1] & 0xFF;
        int r = bgra[offset + 2] & 0xFF;
        return (299 * r + 587 * g + 114 * b) / 1000;
    }

    /** Returns +1 for white edge, -1 for black edge, 0 for mixed/artwork edge. */
    private static int classifyHorizontalEdge(byte[] bgra, int w, int stride, int y, int whiteMin, int blackMax) {
        int row = y * stride;
        int white = 0;
        int black = 0;
        for (int x = 0; x < w; x++) {
            int l = lumaAt(bgra, row + x * 4);
            if (l >= whiteMin) white++;
            else if (l <= blackMax) black++;
        }
        int threshold = (w * 9) / 10;
        if (white >= threshold) return 1;
        if (black >= threshold) return -1;
        return 0;
    }

    /** Returns +1 for white edge, -1 for black edge, 0 for mixed/artwork edge. */
    private static int classifyVerticalEdge(byte[] bgra, int h, int stride, int x, int whiteMin, int blackMax) {
        int colOff = x * 4;
        int white = 0;
        int black = 0;
        for (int y = 0; y < h; y++) {
            int l = lumaAt(bgra, y * stride + colOff);
            if (l >= whiteMin) white++;
            else if (l <= blackMax) black++;
        }
        int threshold = (h * 9) / 10;
        if (white >= threshold) return 1;
        if (black >= threshold) return -1;
        return 0;
    }

    private static int scanHorizontal(
            byte[] bgra, int w, int h, int stride, int startY, int stepY,
            boolean isWhite, int whiteMin, int blackMax) {
        int maxContent = Math.max(2, w / 200);
        int y = startY;
        while (y >= 0 && y < h) {
            int row = y * stride;
            int content = 0;
            int run = 0;
            boolean hasContent = false;
            for (int x = 0; x < w; x++) {
                int l = lumaAt(bgra, row + x * 4);
                boolean isContent = isWhite ? (l < whiteMin) : (l > blackMax);
                if (isContent) {
                    content++;
                    run++;
                    if (content > maxContent || run >= 3) {
                        hasContent = true;
                        break;
                    }
                } else {
                    run = 0;
                }
            }
            if (hasContent) return y;
            y += stepY;
        }
        return startY;
    }

    private static int scanVertical(
            byte[] bgra, int w, int h, int stride, int startX, int stepX,
            boolean isWhite, int whiteMin, int blackMax) {
        int maxContent = Math.max(2, h / 200);
        int x = startX;
        while (x >= 0 && x < w) {
            int colOff = x * 4;
            int content = 0;
            int run = 0;
            boolean hasContent = false;
            for (int y = 0; y < h; y++) {
                int l = lumaAt(bgra, y * stride + colOff);
                boolean isContent = isWhite ? (l < whiteMin) : (l > blackMax);
                if (isContent) {
                    content++;
                    run++;
                    if (content > maxContent || run >= 3) {
                        hasContent = true;
                        break;
                    }
                } else {
                    run = 0;
                }
            }
            if (hasContent) return x;
            x += stepX;
        }
        return startX;
    }

    public static Bitmap decode$default(ImageDecoder self, Rect rect, int sampleSize, int mask, Object marker) {
        if ((mask & 1) != 0) rect = new Rect(0, 0, self.width, self.height);
        if ((mask & 2) != 0) sampleSize = 1;
        return self.decode(rect, sampleSize);
    }

    public void recycle() {
        recycled = true;
        bytes = null;
        if (skiaImage != null) {
            try { skiaImage.close(); } catch (Throwable ignored) { }
        }
    }

    private static String detectFormatName(byte[] b) {
        ImageType t = sniff(b);
        switch (t.getFormat()) {
            case Jpeg: return "JPEG";
            case Png: return "PNG";
            case Gif: return "GIF";
            case Webp: return "WEBP";
            default: return "JPEG";
        }
    }

    static ImageType sniff(byte[] b) {
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'I' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return new ImageType(Format.Webp, false);
        }
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return new ImageType(Format.Png, false);
        }
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
            return new ImageType(Format.Gif, false);
        }
        if (b.length >= 12 && b[4] == 'f' && b[5] == 't' && b[6] == 'y' && b[7] == 'p') {
            String brand = new String(b, 8, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (brand.contains("avif")) return new ImageType(Format.Avif, false);
            return new ImageType(Format.Heif, false);
        }
        return new ImageType(Format.Jpeg, false);
    }

    public static final class Companion {
        public ImageDecoder newInstance(InputStream inputStream) {
            return newInstance(inputStream, false, null);
        }

        public ImageDecoder newInstance(InputStream inputStream, boolean cropBorders) {
            return newInstance(inputStream, cropBorders, null);
        }

        public ImageDecoder newInstance(InputStream inputStream, boolean cropBorders, byte[] displayProfile) {
            try {
                byte[] bytes = inputStream.readAllBytes();
                org.jetbrains.skia.Image skia = null;
                try {
                    skia = org.jetbrains.skia.Image.Companion.makeFromEncoded(bytes);
                } catch (Throwable ignored) {
                    skia = null;
                }
                if (skia != null) {
                    int origW = skia.getWidth();
                    int origH = skia.getHeight();
                    if (cropBorders) {
                        int[] crop = detectBorders(skia);
                        return new ImageDecoder(null, origW, origH, crop[0], crop[1], crop[2], crop[3], skia);
                    }
                    return new ImageDecoder(null, origW, origH, 0, 0, origW, origH, skia);
                }
                Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(
                        new ImageDecoder(bytes, 1, 1).detectFormatName(bytes));
                int w = 0, h = 0;
                if (readers.hasNext()) {
                    ImageReader reader = readers.next();
                    try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
                        reader.setInput(iis, true, true);
                        w = reader.getWidth(0);
                        h = reader.getHeight(0);
                    } finally {
                        reader.dispose();
                    }
                }
                return new ImageDecoder(bytes, w, h);
            } catch (IOException e) {
                throw new RuntimeException("ImageDecoder.newInstance failed", e);
            }
        }

        public static ImageDecoder newInstance$default(
                Companion self,
                InputStream inputStream,
                boolean cropBorders,
                byte[] displayProfile,
                int mask,
                Object marker) {
            if ((mask & 2) != 0) cropBorders = false;
            if ((mask & 4) != 0) displayProfile = null;
            return self.newInstance(inputStream, cropBorders, displayProfile);
        }

        public ImageType findType(byte[] bytes) {
            return sniff(bytes);
        }
    }
}
