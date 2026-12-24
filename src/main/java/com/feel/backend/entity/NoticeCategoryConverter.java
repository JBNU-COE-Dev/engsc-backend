package com.feel.backend.entity;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

// DB에는 enum 상수 이름이 아닌 한글 표시 이름(예: 학사공지)을 저장한다.
@Converter
public class NoticeCategoryConverter implements AttributeConverter<NoticeCategory, String> {

    @Override
    public String convertToDatabaseColumn(NoticeCategory category) {
        return category == null ? null : category.getDisplayName();
    }

    @Override
    public NoticeCategory convertToEntityAttribute(String displayName) {
        return NoticeCategory.fromDisplayName(displayName);
    }
}
