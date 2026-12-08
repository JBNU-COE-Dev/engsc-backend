package com.feel.backend.service;

import com.feel.backend.auth.AuthRole;
import com.feel.backend.dto.ActivityPostRequestDto;
import com.feel.backend.entity.ActivityCategory;
import com.feel.backend.entity.ActivityPost;
import com.feel.backend.entity.User;
import com.feel.backend.repository.ActivityPostRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ActivityPostServiceTest {

    private static final Long POST_ID = 1L;
    private static final Long USER_ID = 10L;
    private static final String STORED_URL = "/uploads/activities/3f2b8c1e-0000-4000-8000-123456789abc.JPG";

    @TempDir
    Path tempDir;

    private final ActivityPostRepository repository = mock(ActivityPostRepository.class);
    private Path uploads;
    private ActivityPostService service;

    @BeforeEach
    void setUp() {
        uploads = tempDir.resolve("uploads");
        service = new ActivityPostService(repository, new FileStorageService(uploads.toString()));
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void userCannotUploadHtmlThumbnail() {
        assertThatThrownBy(() -> service.create(request(null), html(), AuthRole.USER, user()))
                .isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {STORED_URL, "/uploads/../victim", "/etc/passwd", "../victim",
            "javascript:alert(1)", "data:text/html,x"})
    void rejectsThumbnailUrlThatIsNotExternal(String url) {
        givenPost(null);

        assertThatThrownBy(() -> service.create(request(url), null, AuthRole.USER, user()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.update(POST_ID, request(url), null, AuthRole.USER, USER_ID))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void acceptsExternalBlankAndUnchangedThumbnailUrl() {
        String external = "https://example.com/a.png";
        assertThat(service.create(request(external), null, AuthRole.USER, user()).getThumbnailUrl())
                .isEqualTo(external);

        ActivityPost post = givenPost(STORED_URL);
        service.update(POST_ID, request(STORED_URL), null, AuthRole.USER, USER_ID);
        assertThat(post.getThumbnailUrl()).isEqualTo(STORED_URL);
        service.update(POST_ID, request(""), null, AuthRole.USER, USER_ID);
        assertThat(post.getThumbnailUrl()).isEmpty();
    }

    /** 검증이 추가되기 전에 저장된 값도 다른 파일을 삭제할 수 없어야 한다. */
    @ParameterizedTest
    @ValueSource(strings = {"/uploads/../victim", "/uploads/notice.png", "notice.png",
            "/uploads/activities/../notice.png"})
    void existingForgedUrlNeverDeletesOtherFiles(String url) throws IOException {
        Path victim = Files.writeString(tempDir.resolve("victim"), "x");
        Path notice = Files.writeString(uploads.resolve("notice.png"), "x");

        givenPost(url);
        service.update(POST_ID, request(null), gif(), AuthRole.USER, USER_ID);
        givenPost(url);
        service.delete(POST_ID, AuthRole.USER, USER_ID);

        assertThat(victim).exists();
        assertThat(notice).exists();
    }

    @Test
    void deletesOwnStoredThumbnail() throws IOException {
        Path stored = storedThumbnail();
        givenPost(STORED_URL);

        service.delete(POST_ID, AuthRole.USER, USER_ID);

        assertThat(stored).doesNotExist();
        verify(repository).deleteById(POST_ID);
    }

    @Test
    void keepsThumbnailReferencedByAnotherPost() throws IOException {
        Path stored = storedThumbnail();
        when(repository.existsByThumbnailUrlAndIdNot(STORED_URL, POST_ID)).thenReturn(true);

        givenPost(STORED_URL);
        service.update(POST_ID, request(null), gif(), AuthRole.USER, USER_ID);
        givenPost(STORED_URL);
        service.delete(POST_ID, AuthRole.USER, USER_ID);

        assertThat(stored).exists();
    }

    @Test
    void replacingThumbnailDeletesOldFileOnlyAfterNewOneIsAccepted() throws IOException {
        Path stored = storedThumbnail();
        ActivityPost post = givenPost(STORED_URL);

        assertThatThrownBy(() -> service.update(POST_ID, request(null), html(), AuthRole.USER, USER_ID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(stored).exists();

        service.update(POST_ID, request(null), gif(), AuthRole.USER, USER_ID);
        assertThat(stored).doesNotExist();
        assertThat(post.getThumbnailUrl()).matches("/uploads/activities/[0-9a-f-]{36}\\.gif");
        assertThat(tempDir.resolve(post.getThumbnailUrl().substring(1))).exists();
    }

    private Path storedThumbnail() throws IOException {
        Path path = tempDir.resolve(STORED_URL.substring(1));
        Files.createDirectories(path.getParent());
        return Files.writeString(path, "x");
    }

    private ActivityPost givenPost(String thumbnailUrl) {
        ActivityPost post = ActivityPost.builder()
                .id(POST_ID)
                .category(ActivityCategory.TEAM_RECRUITMENT)
                .authorId(USER_ID)
                .thumbnailUrl(thumbnailUrl)
                .build();
        when(repository.findById(POST_ID)).thenReturn(Optional.of(post));
        return post;
    }

    private static ActivityPostRequestDto request(String thumbnailUrl) {
        return ActivityPostRequestDto.builder()
                .category(ActivityCategory.TEAM_RECRUITMENT)
                .title("제목")
                .content("내용")
                .thumbnailUrl(thumbnailUrl)
                .build();
    }

    private static User user() {
        User user = new User();
        user.setId(USER_ID);
        user.setNickname("nick");
        return user;
    }

    private static MockMultipartFile html() {
        return file("x.html", "<script>alert(1)</script>");
    }

    private static MockMultipartFile gif() {
        return file("x.gif", "GIF89a data");
    }

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("thumbnail", name, "image/png", content.getBytes(StandardCharsets.ISO_8859_1));
    }
}
