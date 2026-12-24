package com.feel.backend.service;

import com.feel.backend.dto.NoticeRequestDto;
import com.feel.backend.dto.NoticeResponseDto;
import com.feel.backend.entity.Notice;
import com.feel.backend.entity.NoticeCategory;
import com.feel.backend.repository.NoticeRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(NoticeService.class)
class NoticeServiceCategoryTest {

    @Autowired
    private NoticeService noticeService;

    @Autowired
    private NoticeRepository noticeRepository;

    @Autowired
    private EntityManager entityManager;

    @MockBean
    private FileStorageService fileStorageService;

    @ParameterizedTest
    @EnumSource(NoticeCategory.class)
    void 카테고리는_DB와_응답에서_한글_이름을_유지한다(NoticeCategory category) {
        Long id = create("제목", category.getDisplayName());

        assertThat(storedCategory(id)).isEqualTo(category.getDisplayName());
        assertThat(noticeRepository.findById(id).map(Notice::getCategory)).contains(category);
        assertThat(noticeService.getNoticeById(id).getCategory()).isEqualTo(category.getDisplayName());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void 카테고리가_비어_있으면_null로_저장한다(String category) {
        Long id = create("제목", category);

        assertThat(storedCategory(id)).isNull();
        assertThat(noticeService.getNoticeById(id).getCategory()).isNull();
    }

    @Test
    void 기존에_빈_문자열로_저장된_카테고리도_조회할_수_있다() {
        Long id = create("제목", null);
        entityManager.createNativeQuery("update notices set category = '' where id = :id")
            .setParameter("id", id)
            .executeUpdate();
        entityManager.clear();

        assertThat(noticeService.getNoticeById(id).getCategory()).isNull();
    }

    @Test
    void 카테고리를_수정한다() {
        Long id = create("제목", "학사공지");

        noticeService.updateNotice(id, request("제목", "취업정보"), null);
        flushAndClear();

        assertThat(storedCategory(id)).isEqualTo("취업정보");
    }

    @Test
    void 카테고리로_조회하고_검색한다() {
        create("장학금 안내", "학사공지");
        create("장학금 채용", "취업정보");
        create("수강신청", "학사공지");

        assertThat(noticeService.getAllNotices(0, 10, "학사공지").getContent())
            .extracting(NoticeResponseDto::getTitle)
            .containsExactlyInAnyOrder("장학금 안내", "수강신청");
        assertThat(noticeService.getNoticesByCategory("취업정보", 0, 10).getContent())
            .extracting(NoticeResponseDto::getTitle)
            .containsExactly("장학금 채용");
        assertThat(noticeService.searchNotices("장학금", 0, 10, "학사공지").getContent())
            .extracting(NoticeResponseDto::getTitle)
            .containsExactly("장학금 안내");
        assertThat(noticeService.getAllNotices(0, 10, "").getTotalElements()).isEqualTo(3);
    }

    @Test
    void 허용되지_않은_카테고리로_조회하면_빈_결과를_반환한다() {
        create("제목", "학사공지");
        create("미지정", null);

        assertThat(noticeService.getAllNotices(0, 10, "없는값")).isEmpty();
        assertThat(noticeService.getNoticesByCategory("없는값", 0, 10)).isEmpty();
        assertThat(noticeService.getNoticesByCategory(" ", 0, 10)).isEmpty();
        assertThat(noticeService.searchNotices("제목", 0, 10, "없는값")).isEmpty();
    }

    @Test
    void 일괄_생성도_카테고리를_변환한다() {
        List<NoticeResponseDto> created = noticeService.createNotices(
            List.of(request("하나", "학과소식"), request("둘", null)));

        assertThat(created).extracting(NoticeResponseDto::getCategory).containsExactly("학과소식", null);
    }

    private Long create(String title, String category) {
        Long id = noticeService.createNotice(request(title, category), null).getId();
        flushAndClear();
        return id;
    }

    private NoticeRequestDto request(String title, String category) {
        return NoticeRequestDto.builder()
            .title(title)
            .content("내용")
            .author("작성자")
            .isPinned(false)
            .category(category)
            .build();
    }

    private Object storedCategory(Long id) {
        return entityManager.createNativeQuery("select category from notices where id = :id")
            .setParameter("id", id)
            .getSingleResult();
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
