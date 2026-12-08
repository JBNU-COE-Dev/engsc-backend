package com.feel.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileStorageServiceTest {

    private static final String JPEG = "ÿØÿà image data";
    private static final String PNG = "\u0089PNG\r\n\u001A\n image data";
    private static final String HTML = "<script>alert(1)</script>";

    @TempDir
    Path tempDir;

    private Path uploads;
    private FileStorageService service;

    @BeforeEach
    void setUp() {
        uploads = tempDir.resolve("uploads");
        service = new FileStorageService(uploads.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"x.html", "x.svg", "x.png.html", "x.pdf", "png.", "png", ""})
    void rejectsExtensionOutsideAllowlistEvenWithImageContent(String name) throws IOException {
        assertRejected(name, PNG);
    }

    @ParameterizedTest
    @ValueSource(strings = {HTML, "%PDF-1.7 document", "RIFF0000WAVE", "GIF"})
    void rejectsContentWithoutImageSignature(String content) throws IOException {
        assertRejected("x.png", content);
    }

    @ParameterizedTest
    @CsvSource({"photo.jpg,jpg", "photo.JPEG,jpg", "photo.png,jpg"})
    void storedExtensionFollowsSignatureNotClientName(String name, String expected) {
        assertThat(service.storeFile(file(name, JPEG))).matches("[0-9a-f-]{36}\\." + expected);
    }

    @Test
    void storesEveryAllowedImageTypeWithFullContent() throws IOException {
        assertThat(service.storeFile(file("a.gif", "GIF89a data"))).endsWith(".gif");
        assertThat(service.storeFile(file("a.webp", "RIFF0000WEBPVP8 "))).endsWith(".webp");

        String path = service.storeFileInSubdir(file("a.png", PNG), "activities");
        assertThat(path).matches("activities/[0-9a-f-]{36}\\.png");
        assertThat(Files.readAllBytes(uploads.resolve(path))).isEqualTo(bytes(PNG));
    }

    @Test
    void deleteRemovesFilesInsideUploads() throws IOException {
        String path = service.storeFileInSubdir(file("a.png", PNG), "activities");

        service.deleteFile(path);

        assertThat(uploads.resolve(path)).doesNotExist();
    }

    @Test
    void deleteIgnoresPathsOutsideUploads() throws IOException {
        Path victim = Files.writeString(tempDir.resolve("victim"), "x");
        // 문자열 접두사만 같은 형제 디렉토리
        Path sibling = Files.createDirectory(tempDir.resolve("uploads-other"));
        Path siblingFile = Files.writeString(sibling.resolve("victim"), "x");

        service.deleteFile("../victim");
        service.deleteFile("activities/../../victim");
        service.deleteFile(victim.toString());
        service.deleteFile("../uploads-other/victim");

        assertThat(victim).exists();
        assertThat(siblingFile).exists();
    }

    @Test
    void deleteIgnoresUploadsDirectoryItself() {
        service.deleteFile(".");

        assertThat(uploads).exists();
    }

    private void assertRejected(String name, String content) throws IOException {
        assertThatThrownBy(() -> service.storeFile(file(name, content)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.storeFileInSubdir(file(name, content), "activities"))
                .isInstanceOf(IllegalArgumentException.class);
        try (Stream<Path> stored = Files.walk(uploads)) {
            assertThat(stored.filter(Files::isRegularFile)).isEmpty();
        }
    }

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("image", name, "image/png", bytes(content));
    }

    private static byte[] bytes(String content) {
        return content.getBytes(StandardCharsets.ISO_8859_1);
    }
}
