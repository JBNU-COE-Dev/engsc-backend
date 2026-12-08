package com.feel.backend.service;

import com.feel.backend.dto.ResourceFileDto;
import com.feel.backend.repository.ResourceFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ResourceFileServiceTest {

    @TempDir
    Path uploads;

    private final ResourceFileRepository repository = mock(ResourceFileRepository.class);
    private ResourceFileService service;

    @BeforeEach
    void setUp() {
        service = new ResourceFileService(repository);
        ReflectionTestUtils.setField(service, "uploadDir", uploads.toString());
        ReflectionTestUtils.setField(service, "baseUrl", "http://localhost");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @ParameterizedTest
    @CsvSource({
            "gallery, x.html, image/png, GIF89a data",
            "gallery, x.png, image/png, <script>alert(1)</script>",
            "gallery, x.pdf, image/png, %PDF-1.7",
            "finance, x.html, application/pdf, %PDF-1.7",
            "finance, x.pdf, application/pdf, <script>alert(1)</script>",
            "finance, x.gif, application/pdf, GIF89a data"
    })
    void rejectsFilesThatOnlyClaimAnAllowedContentType(
            String category, String name, String contentType, String content) {
        assertThatThrownBy(() -> service.uploadFile(category, "t", null, file(name, contentType, content)))
                .isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).save(any());
        assertThat(uploads).isEmptyDirectory();
    }

    @Test
    void storesImageWithDetectedExtensionAndType() {
        ResourceFileDto.Response response =
                service.uploadFile("gallery", "t", null, file("x.png", "text/html", "GIF89a data"));

        assertThat(response.getFileUrl()).matches("http://localhost/uploads/resources/gallery/[0-9a-f-]{36}\\.gif");
        assertThat(response.getFileType()).isEqualTo("image/gif");
    }

    @Test
    void storesPdfForFinance() {
        ResourceFileDto.Response response =
                service.uploadFile("finance", "t", null, file("report.PDF", "application/pdf", "%PDF-1.7"));

        assertThat(response.getFileUrl()).endsWith(".pdf");
        assertThat(response.getFileType()).isEqualTo("application/pdf");
    }

    private static MockMultipartFile file(String name, String contentType, String content) {
        return new MockMultipartFile("file", name, contentType, content.getBytes(StandardCharsets.ISO_8859_1));
    }
}
