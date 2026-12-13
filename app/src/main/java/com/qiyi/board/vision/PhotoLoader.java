package com.qiyi.board.vision;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.util.Size;

import java.io.IOException;

/** Decode only the single result of ACTION_OPEN_DOCUMENT with EXTRA_LOCAL_ONLY. Call off the UI thread. */
public final class PhotoLoader {
    private PhotoLoader() {}

    public static Bitmap load(ContentResolver resolver, Uri uri) throws IOException {
        if (resolver == null || uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || uri.getAuthority() == null || uri.getAuthority().isEmpty()) {
            throw new IOException("请通过系统文件选择器选择本地截图");
        }
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(resolver, uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
                if (info.isAnimated()) throw new IllegalArgumentException("请选择静态截图");
                Size size = info.getSize();
                PhotoSize target = new PhotoSize(size.getWidth(), size.getHeight());
                // getPixels() requires a software bitmap. Scale at decode, not after full allocation.
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                decoder.setTargetSize(target.width, target.height);
                decoder.setOnPartialImageListener(error -> false);
            });
        } catch (RuntimeException error) {
            throw new IOException("无法读取截图，请选择有效的本地静态图片", error);
        } catch (OutOfMemoryError error) {
            throw new IOException("内存不足，请选择较小的截图", error);
        }
    }
}
