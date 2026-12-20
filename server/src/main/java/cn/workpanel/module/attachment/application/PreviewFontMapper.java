package cn.workpanel.module.attachment.application;

import org.apache.fontbox.FontBoxFont;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.font.CIDFontMapping;
import org.apache.pdfbox.pdmodel.font.FontMapper;
import org.apache.pdfbox.pdmodel.font.FontMappers;
import org.apache.pdfbox.pdmodel.font.FontMapping;
import org.apache.pdfbox.pdmodel.font.PDCIDSystemInfo;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Set;

final class PreviewFontMapper implements FontMapper {
    private static final Set<String> CJK = Set.of("Adobe-GB1", "Adobe-CNS1", "Adobe-Japan1", "Adobe-Korea1");
    private static final String FALLBACK_FONT = "/fonts/SourceHanSansCN-Normal.ttf";
    private final FontMapper delegate;
    private volatile TrueTypeFont fallback;

    private PreviewFontMapper(FontMapper delegate) {
        this.delegate = delegate;
    }

    static void install() {
        FontMapper current = FontMappers.instance();
        if (current instanceof PreviewFontMapper) return;
        synchronized (PreviewFontMapper.class) {
            current = FontMappers.instance();
            if (!(current instanceof PreviewFontMapper)) FontMappers.set(new PreviewFontMapper(current));
        }
    }

    private TrueTypeFont fallback() {
        TrueTypeFont loaded = fallback;
        if (loaded == null) {
            synchronized (this) {
                loaded = fallback;
                if (loaded == null) {
                    try (InputStream in = PreviewFontMapper.class.getResourceAsStream(FALLBACK_FONT)) {
                        if (in == null) throw new IllegalStateException("missing CJK font: " + FALLBACK_FONT);
                        fallback = loaded = new TTFParser().parse(RandomAccessReadBuffer.createBufferFromStream(in));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            }
        }
        return loaded;
    }

    private static boolean cjk(PDCIDSystemInfo info) {
        return info != null && CJK.contains(info.getRegistry() + "-" + info.getOrdering());
    }

    @Override
    public FontMapping<TrueTypeFont> getTrueTypeFont(String name, PDFontDescriptor descriptor) {
        return delegate.getTrueTypeFont(name, descriptor);
    }

    @Override
    public FontMapping<FontBoxFont> getFontBoxFont(String name, PDFontDescriptor descriptor) {
        return delegate.getFontBoxFont(name, descriptor);
    }

    @Override
    public CIDFontMapping getCIDFont(String name, PDFontDescriptor descriptor, PDCIDSystemInfo info) {
        if (!cjk(info)) return delegate.getCIDFont(name, descriptor, info);
        return new CIDFontMapping(null, fallback(), true);
    }
}
