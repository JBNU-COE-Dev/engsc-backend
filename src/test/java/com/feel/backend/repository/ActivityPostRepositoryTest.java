package com.feel.backend.repository;

import com.feel.backend.entity.ActivityCategory;
import com.feel.backend.entity.ActivityPost;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = "spring.sql.init.mode=never")
class ActivityPostRepositoryTest {

    private static final String URL = "/uploads/activities/a.png";

    @Autowired
    private ActivityPostRepository repository;

    @Test
    void findsThumbnailUsedByAnotherPostOnly() {
        Long first = save();
        assertThat(repository.existsByThumbnailUrlAndIdNot(URL, first)).isFalse();

        save();
        assertThat(repository.existsByThumbnailUrlAndIdNot(URL, first)).isTrue();
    }

    private Long save() {
        return repository.save(ActivityPost.builder()
                .category(ActivityCategory.TEAM_RECRUITMENT)
                .title("제목")
                .content("내용")
                .author("작성자")
                .thumbnailUrl(URL)
                .build()).getId();
    }
}
