package com.example.kufim.image.controller;

import com.example.kufim.admin.entity.AdminRole;
import com.example.kufim.common.dto.ApiResponse;
import com.example.kufim.common.exception.ContractException;
import com.example.kufim.image.service.ImageStore;
import com.example.kufim.security.AdminAccess;
import io.swagger.v3.oas.annotations.Operation;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * 이미지 업로드와 내보내기.
 *
 * <p>돌려주는 {@code imageUrl}은 서버 주소를 적지 않은 상대 경로입니다. 프런트가 {@code /api}를
 * 서버로 넘기고 있으므로 그대로 {@code <img src>}에 넣을 수 있고, 배포 주소가 바뀌어도 이미 저장된
 * 값이 깨지지 않습니다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ImageApiController {
    private final AdminAccess access;
    private final ImageStore images;

    @PostMapping(value = "/admin/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "이미지 업로드",
            description = "학교 로고·축제 로고·대표 이미지·지도 도면에 함께 씁니다. PNG·JPEG·WebP·SVG, 10MB 이하.",
            tags = "관리자 · 이미지")
    public ResponseEntity<ApiResponse<Map<String, Object>>> upload(@RequestParam("file") MultipartFile file) {
        var actor = access.current();
        // 부스 담당자는 로고나 도면을 올릴 일이 없습니다. 저장 공간을 쓰는 기능은 범위를 좁혀 둡니다.
        if (actor.getRole() == AdminRole.BOOTH_ADMIN)
            throw new ContractException(HttpStatus.FORBIDDEN, "A003", "이미지를 올릴 권한이 없습니다.");
        var stored = images.save(file);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("imageUrl", "/api/v1/images/" + stored.key().substring("images/".length()));
        view.put("width", stored.width());
        view.put("height", stored.height());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(view));
    }

    /**
     * 업로드된 이미지를 내보냅니다.
     *
     * <p>SVG가 섞여 있으므로 샌드박스와 nosniff를 붙입니다. 걸러내기를 빠져나간 스크립트가 있어도
     * 브라우저가 이 응답을 서비스와 같은 출처로 보지 않습니다.
     */
    @GetMapping("/images/{year}/{name}")
    public ResponseEntity<byte[]> serve(@PathVariable String year, @PathVariable String name) {
        if (!year.matches("[0-9]{4}") || !name.matches("[0-9a-f]{32}\\.(png|jpg|webp|svg)"))
            return ResponseEntity.notFound().build();
        byte[] bytes = images.read(year + "/" + name);
        if (bytes == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .header("Content-Type", images.contentType(year + "/" + name))
                .header("Content-Security-Policy", "sandbox; default-src 'none'; style-src 'unsafe-inline'")
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePublic())
                .body(bytes);
    }
}
