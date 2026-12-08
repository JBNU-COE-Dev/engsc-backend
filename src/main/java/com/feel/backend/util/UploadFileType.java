package com.feel.backend.util;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 업로드를 허용하는 파일 형식.
 * 업로드 파일은 프론트와 같은 출처(/uploads/**)로 제공되므로, 클라이언트가 보낸 확장자·Content-Type을
 * 그대로 쓰지 않고 파일 시그니처로 판별한 형식의 확장자로만 저장한다.
 */
public enum UploadFileType {

    JPEG("jpg", "image/jpeg", "jpg", "jpeg"),
    PNG("png", "image/png", "png"),
    GIF("gif", "image/gif", "gif"),
    WEBP("webp", "image/webp", "webp"),
    PDF("pdf", "application/pdf", "pdf");

    public static final Set<UploadFileType> IMAGES =
            Collections.unmodifiableSet(EnumSet.of(JPEG, PNG, GIF, WEBP));
    public static final Set<UploadFileType> PDF_ONLY =
            Collections.unmodifiableSet(EnumSet.of(PDF));

    private static final int HEADER_LENGTH = 12;

    private final String extension;
    private final String contentType;
    private final List<String> acceptedExtensions;

    UploadFileType(String extension, String contentType, String... acceptedExtensions) {
        this.extension = extension;
        this.contentType = contentType;
        this.acceptedExtensions = List.of(acceptedExtensions);
    }

    /** 저장 시 사용할 확장자 (점 제외) */
    public String getExtension() {
        return extension;
    }

    public String getContentType() {
        return contentType;
    }

    /**
     * 확장자와 시그니처가 모두 허용 형식인지 확인하고, 시그니처로 판별한 형식을 반환합니다.
     *
     * @throws IllegalArgumentException 허용되지 않는 파일인 경우
     */
    public static UploadFileType requireAllowed(MultipartFile file, Set<UploadFileType> allowed, String message) {
        String clientExtension = extensionOf(file.getOriginalFilename());
        if (allowed.stream().noneMatch(type -> type.acceptedExtensions.contains(clientExtension))) {
            throw new IllegalArgumentException(message);
        }

        byte[] header;
        try (InputStream in = file.getInputStream()) {
            header = in.readNBytes(HEADER_LENGTH);
        } catch (IOException e) {
            throw new RuntimeException("파일을 읽을 수 없습니다.", e);
        }
        return allowed.stream()
                .filter(type -> type.matches(header))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(message));
    }

    private static String extensionOf(String fileName) {
        if (fileName == null || !fileName.contains(".")) {
            return "";
        }
        return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private boolean matches(byte[] header) {
        return switch (this) {
            case JPEG -> hasBytesAt(header, 0, "ÿØÿ");
            case PNG -> hasBytesAt(header, 0, "\u0089PNG\r\n\u001A\n");
            case GIF -> hasBytesAt(header, 0, "GIF87a") || hasBytesAt(header, 0, "GIF89a");
            case WEBP -> hasBytesAt(header, 0, "RIFF") && hasBytesAt(header, 8, "WEBP");
            case PDF -> hasBytesAt(header, 0, "%PDF-");
        };
    }

    private static boolean hasBytesAt(byte[] header, int offset, String signature) {
        byte[] expected = signature.getBytes(StandardCharsets.ISO_8859_1);
        int end = offset + expected.length;
        return header.length >= end && Arrays.equals(header, offset, end, expected, 0, expected.length);
    }
}
