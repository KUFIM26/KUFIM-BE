package com.example.kufim.image.service;

import com.example.kufim.common.exception.ContractException;
import com.example.kufim.common.util.ApiClock;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/**
 * 학교 로고·축제 로고·대표 이미지·지도 도면을 저장합니다.
 *
 * <p>습득물 사진({@code LostItemImageStore})과 따로 둡니다. 습득물은 개인정보에 가까워 비공개로
 * 다루고 축제가 끝나면 지우지만, 여기 올라오는 것은 공개용이고 계속 남아 있어야 합니다.
 * 습득물은 EXIF를 떼기 위해 JPEG로 다시 쓰는데, 로고는 다시 쓰면 투명 배경이 사라집니다.
 */
@Slf4j
@Component
public class ImageStore {
    private static final long MAX_BYTES = 10L * 1024 * 1024;
    private static final String PREFIX = "images";

    private final Path root;

    public ImageStore(@Value("${app.image.upload-dir:${app.lost-item.upload-dir}}") String uploadDir) {
        this.root = Path.of(uploadDir).toAbsolutePath().normalize();
    }

    public record Stored(String key, int width, int height) {}

    public Stored save(MultipartFile file) {
        if (file == null || file.isEmpty()) throw ImageFormat.unsupported();
        if (file.getSize() > MAX_BYTES) throw tooLarge();

        byte[] bytes;
        try (InputStream in = file.getInputStream()) {
            bytes = in.readAllBytes();
        } catch (IOException e) {
            throw ImageFormat.unsupported();
        }
        if (bytes.length > MAX_BYTES) throw tooLarge();

        var info = ImageFormat.read(bytes);
        if (info.kind() == ImageFormat.Kind.SVG) bytes = SvgSanitizer.clean(bytes);

        String key = "%s/%d/%s.%s".formatted(PREFIX, ApiClock.now().getYear(),
                UUID.randomUUID().toString().replace("-", ""), info.kind().extension);
        try {
            Path target = resolve(key);
            Files.createDirectories(target.getParent());
            Path temp = Files.createTempFile(target.getParent(), "upload", ".part");
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("이미지 저장 실패 key={}", key, e);
            throw new ContractException(HttpStatus.INTERNAL_SERVER_ERROR, "C005", "이미지를 저장하지 못했습니다.");
        }
        return new Stored(key, info.width(), info.height());
    }

    /** 저장된 바이트. 없으면 null. */
    public byte[] read(String key) {
        Path path = resolve(PREFIX + "/" + key);
        try {
            return Files.isRegularFile(path) ? Files.readAllBytes(path) : null;
        } catch (IOException e) {
            log.warn("이미지 읽기 실패 key={}", key, e);
            return null;
        }
    }

    /** 내보낼 때 쓸 Content-Type. 저장할 때 확인한 확장자만 쓰므로 추측이 아닙니다. */
    public String contentType(String key) {
        for (var kind : ImageFormat.Kind.values())
            if (key.endsWith("." + kind.extension)) return kind.contentType;
        return "application/octet-stream";
    }

    /** 주소에 들어온 키는 서버가 만든 모양이어야 합니다. 경로 탈출을 막습니다. */
    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root.resolve(PREFIX))) throw ImageFormat.unsupported();
        return path;
    }

    private ContractException tooLarge() {
        return new ContractException(HttpStatus.PAYLOAD_TOO_LARGE, "I002", "이미지는 10MB 이하만 올릴 수 있습니다.");
    }
}
