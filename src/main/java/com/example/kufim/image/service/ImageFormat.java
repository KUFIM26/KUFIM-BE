package com.example.kufim.image.service;

import com.example.kufim.common.exception.ContractException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * 업로드된 이미지의 종류와 크기를 바이트에서 직접 읽습니다.
 *
 * <p>확장자나 Content-Type은 올리는 쪽이 정하는 값이라 믿을 수 없습니다. 헤더를 직접 읽으면
 * 이름이 {@code logo.png}인 실행 파일을 걸러낼 수 있습니다.
 *
 * <p>{@code ImageIO}를 쓰지 않습니다. 표준 JDK에는 WebP 디코더가 없어 크기를 못 읽고, 크기만
 * 알면 되는데 이미지 전체를 메모리에 펼칠 이유도 없습니다. 원본 바이트를 그대로 저장하므로
 * 로고의 투명 배경도 유지됩니다.
 */
public final class ImageFormat {
    public enum Kind {
        PNG("png", "image/png"),
        JPEG("jpg", "image/jpeg"),
        WEBP("webp", "image/webp"),
        SVG("svg", "image/svg+xml");

        public final String extension;
        public final String contentType;
        Kind(String extension, String contentType) { this.extension = extension; this.contentType = contentType; }
    }

    public record Info(Kind kind, int width, int height) {}

    private static final Pattern VIEW_BOX = Pattern.compile(
            "viewBox\\s*=\\s*[\"']\\s*[-+0-9.eE]+[ ,]+[-+0-9.eE]+[ ,]+([0-9.eE+]+)[ ,]+([0-9.eE+]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SVG_WIDTH = Pattern.compile(
            "<svg[^>]*\\swidth\\s*=\\s*[\"']\\s*([0-9.]+)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SVG_HEIGHT = Pattern.compile(
            "<svg[^>]*\\sheight\\s*=\\s*[\"']\\s*([0-9.]+)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private ImageFormat() {}

    public static Info read(byte[] b) {
        if (b.length >= 24 && u(b[0]) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G')
            return new Info(Kind.PNG, int32(b, 16), int32(b, 20));
        if (b.length >= 4 && u(b[0]) == 0xFF && u(b[1]) == 0xD8) return jpeg(b);
        if (b.length >= 16 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return webp(b);
        if (looksLikeSvg(b)) return svg(b);
        throw unsupported();
    }

    /** SVG는 텍스트라 매직 바이트가 없습니다. 선언·주석·공백을 지나 {@code <svg}가 나오는지 봅니다. */
    private static boolean looksLikeSvg(byte[] b) {
        String head = new String(b, 0, Math.min(b.length, 2048), StandardCharsets.UTF_8);
        return head.toLowerCase().contains("<svg");
    }

    private static Info jpeg(byte[] b) {
        int i = 2;
        while (i + 9 < b.length) {
            if (u(b[i]) != 0xFF) { i++; continue; }
            int marker = u(b[i + 1]);
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { i += 2; continue; }
            int length = (u(b[i + 2]) << 8) | u(b[i + 3]);
            boolean sof = marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
            if (sof) return new Info(Kind.JPEG, (u(b[i + 7]) << 8) | u(b[i + 8]), (u(b[i + 5]) << 8) | u(b[i + 6]));
            if (length < 2) throw unsupported();
            i += 2 + length;
        }
        throw unsupported();
    }

    private static Info webp(byte[] b) {
        String chunk = new String(b, 12, 4, StandardCharsets.US_ASCII);
        if (chunk.equals("VP8X") && b.length >= 30)
            return new Info(Kind.WEBP, int24(b, 24) + 1, int24(b, 27) + 1);
        if (chunk.equals("VP8 ") && b.length >= 30)
            return new Info(Kind.WEBP, ((u(b[26]) | (u(b[27]) << 8)) & 0x3FFF) , ((u(b[28]) | (u(b[29]) << 8)) & 0x3FFF));
        if (chunk.equals("VP8L") && b.length >= 25) {
            int bits = u(b[21]) | (u(b[22]) << 8) | (u(b[23]) << 16) | (u(b[24]) << 24);
            return new Info(Kind.WEBP, (bits & 0x3FFF) + 1, ((bits >> 14) & 0x3FFF) + 1);
        }
        throw unsupported();
    }

    private static Info svg(byte[] b) {
        String text = new String(b, StandardCharsets.UTF_8);
        Matcher box = VIEW_BOX.matcher(text);
        if (box.find()) return new Info(Kind.SVG, round(box.group(1)), round(box.group(2)));
        Matcher w = SVG_WIDTH.matcher(text);
        Matcher h = SVG_HEIGHT.matcher(text);
        if (w.find() && h.find()) return new Info(Kind.SVG, round(w.group(1)), round(h.group(1)));
        // 크기를 알 수 없는 SVG도 화면에서는 늘어나 그려집니다. 0을 주면 프런트가 나누기에 쓸 수 없어 1로 둡니다.
        return new Info(Kind.SVG, 1, 1);
    }

    private static int round(String value) {
        double parsed = Double.parseDouble(value);
        return Math.max(1, (int) Math.round(parsed));
    }
    private static int int32(byte[] b, int at) {
        return (u(b[at]) << 24) | (u(b[at + 1]) << 16) | (u(b[at + 2]) << 8) | u(b[at + 3]);
    }
    private static int int24(byte[] b, int at) {
        return u(b[at]) | (u(b[at + 1]) << 8) | (u(b[at + 2]) << 16);
    }
    private static int u(byte value) { return value & 0xFF; }

    static ContractException unsupported() {
        return new ContractException(HttpStatus.BAD_REQUEST, "I001", "지원하지 않는 이미지입니다. PNG·JPEG·WebP·SVG만 올릴 수 있습니다.");
    }
}
