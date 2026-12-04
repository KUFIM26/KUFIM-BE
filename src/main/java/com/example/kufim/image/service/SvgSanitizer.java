package com.example.kufim.image.service;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * SVG에서 실행될 수 있는 것을 걷어냅니다.
 *
 * <p>SVG는 이미지처럼 보이지만 사실 문서입니다. 스크립트와 이벤트 속성을 담을 수 있어, 서비스와
 * 같은 주소에서 그대로 내보내면 관리자 세션을 훔치는 데 쓰일 수 있습니다. 그래서 두 겹으로 막습니다.
 *
 * <ol>
 *   <li>여기서 스크립트·이벤트 속성·외부 참조를 지웁니다.</li>
 *   <li>내보낼 때 {@code Content-Security-Policy: sandbox}와 {@code nosniff}를 붙입니다
 *       (<code>ImageApiController</code>). 걸러내기를 빠져나간 것이 있어도 브라우저가 실행하지 않습니다.</li>
 * </ol>
 *
 * <p>걸러내기만으로는 충분하지 않다고 보고 두 번째 겹을 함께 둡니다.
 */
public final class SvgSanitizer {
    private static final Pattern SCRIPT = Pattern.compile("<\\s*script\\b[\\s\\S]*?<\\s*/\\s*script\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCRIPT_OPEN = Pattern.compile("<\\s*/?\\s*script\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOREIGN_OBJECT = Pattern.compile("<\\s*foreignObject\\b[\\s\\S]*?<\\s*/\\s*foreignObject\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOREIGN_OPEN = Pattern.compile("<\\s*/?\\s*(foreignObject|iframe|object|embed|handler|set|animate)\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    /** on으로 시작하는 속성 전부(onload, onclick, onmouseover …). */
    private static final Pattern EVENT_ATTRIBUTE = Pattern.compile("\\son[a-zA-Z]+\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)", Pattern.CASE_INSENSITIVE);
    /** javascript: 같은 실행 가능한 주소. 공백·개선문자를 끼워 넣는 우회까지 봅니다. */
    private static final Pattern DANGEROUS_URI = Pattern.compile("(?i)j[\\s\\u0000-\\u001f]*a[\\s\\u0000-\\u001f]*v[\\s\\u0000-\\u001f]*a[\\s\\u0000-\\u001f]*s[\\s\\u0000-\\u001f]*c[\\s\\u0000-\\u001f]*r[\\s\\u0000-\\u001f]*i[\\s\\u0000-\\u001f]*p[\\s\\u0000-\\u001f]*t[\\s\\u0000-\\u001f]*:");
    /** 외부에서 끌어오는 참조. 추적에 쓰일 수 있어 끊습니다. */
    private static final Pattern EXTERNAL_REFERENCE = Pattern.compile("(?i)(xlink:href|href|src)\\s*=\\s*([\"'])\\s*(?!#|data:image/)[^\"']*\\2");
    private static final Pattern ENTITY = Pattern.compile("<!\\s*ENTITY\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    /** 숫자 문자 참조로 적은 콜론. {@code javascript&#58;}가 위 패턴을 비켜 가지 않게 먼저 되돌립니다. */
    private static final Pattern COLON_ENTITY = Pattern.compile("&#(?:0*58|[xX]0*3[aA]);");

    private SvgSanitizer() {}

    public static byte[] clean(byte[] bytes) {
        String svg = new String(bytes, StandardCharsets.UTF_8);
        svg = SCRIPT.matcher(svg).replaceAll("");
        svg = SCRIPT_OPEN.matcher(svg).replaceAll("");
        svg = FOREIGN_OBJECT.matcher(svg).replaceAll("");
        svg = FOREIGN_OPEN.matcher(svg).replaceAll("");
        svg = EVENT_ATTRIBUTE.matcher(svg).replaceAll("");
        svg = COLON_ENTITY.matcher(svg).replaceAll(":");
        svg = DANGEROUS_URI.matcher(svg).replaceAll("about:blank#");
        svg = EXTERNAL_REFERENCE.matcher(svg).replaceAll("$1=\"#\"");
        svg = ENTITY.matcher(svg).replaceAll("");
        return svg.getBytes(StandardCharsets.UTF_8);
    }
}
