package com.feel.backend.controller;

import com.feel.backend.service.AuthService;
import com.feel.backend.service.FinanceReportService;
import com.feel.backend.service.GalleryService;
import com.feel.backend.service.NoticeService;
import com.feel.backend.service.ResourceFileService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 서비스가 파일을 거부하면 500이 아니라 400과 사유를 반환해야 한다. */
@WebMvcTest({NoticeController.class, GalleryController.class, ResourceFileController.class})
class UploadRejectionTest {

    private static final IllegalArgumentException REJECTED = new IllegalArgumentException("거부됨");

    @Autowired
    private MockMvc mockMvc;
    @MockBean
    private AuthService authService;
    @MockBean
    private NoticeService noticeService;
    @MockBean
    private GalleryService galleryService;
    @MockBean
    private FinanceReportService financeReportService;
    @MockBean
    private ResourceFileService resourceFileService;

    @Test
    void noticeReturnsBadRequest() throws Exception {
        when(noticeService.createNotice(any(), any())).thenThrow(REJECTED);
        when(noticeService.updateNotice(any(), any(), any())).thenThrow(REJECTED);

        expectBadRequest(notice(HttpMethod.POST, "/api/notices"));
        expectBadRequest(notice(HttpMethod.PUT, "/api/notices/1"));
    }

    @Test
    void galleryReturnsBadRequest() throws Exception {
        when(galleryService.createGallery(any(), any())).thenThrow(REJECTED);
        when(galleryService.updateGallery(any(), any(), any())).thenThrow(REJECTED);

        expectBadRequest(gallery(HttpMethod.POST, "/api/gallery"));
        expectBadRequest(gallery(HttpMethod.PUT, "/api/gallery/1"));
    }

    @Test
    void resourceReturnsBadRequest() throws Exception {
        when(resourceFileService.uploadFile(any(), any(), any(), any(), any(), any(), any())).thenThrow(REJECTED);

        expectBadRequest(multipart("/api/resources/upload").file(file("file")).param("category", "gallery"));
        expectBadRequest(multipart("/api/resources/upload-multiple").file(file("files")).param("category", "gallery"));
    }

    private void expectBadRequest(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("거부됨"));
    }

    private static MockHttpServletRequestBuilder notice(HttpMethod method, String url) {
        return multipart(method, url).file(file("image"))
                .param("title", "제목").param("content", "내용").param("author", "작성자");
    }

    private static MockHttpServletRequestBuilder gallery(HttpMethod method, String url) {
        return multipart(method, url).file(file("image"))
                .param("title", "제목").param("description", "설명").param("photographer", "작성자").param("category", "행사");
    }

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile(name, "x.html", "text/html", "x".getBytes());
    }
}
