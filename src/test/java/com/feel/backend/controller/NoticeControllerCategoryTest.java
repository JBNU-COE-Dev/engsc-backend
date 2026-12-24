package com.feel.backend.controller;

import com.feel.backend.service.AuthService;
import com.feel.backend.service.NoticeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(NoticeController.class)
class NoticeControllerCategoryTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private NoticeService noticeService;

    @MockBean
    private AuthService authService;

    @Test
    void 단건_생성에서_허용되지_않은_카테고리는_400을_반환한다() throws Exception {
        mockMvc.perform(multipart("/api/notices")
                .param("title", "제목")
                .param("content", "내용")
                .param("author", "작성자")
                .param("category", "없는값"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(noticeService);
    }

    @Test
    void 일괄_생성에서_허용되지_않은_카테고리는_400을_반환한다() throws Exception {
        mockMvc.perform(post("/api/notices/batch")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    [{"title":"제목","content":"내용","author":"작성자","isPinned":false,"category":"없는값"}]
                    """))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(noticeService);
    }
}
